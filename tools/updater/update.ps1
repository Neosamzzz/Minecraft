param(
    [string]$BaseUrl = "https://java-studyweb.oss-cn-beijing.aliyuncs.com/newearth",
    [string]$Instance = (Split-Path -Parent $PSScriptRoot),
    [switch]$DryRun
)

# 旧清单可能含有配置和地形文件，更新和删除均只处理 JAR。
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem
try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 } catch { }

# 统一成绝对路径，后面截相对路径才不会错位。
$Instance = (Resolve-Path -LiteralPath $Instance).Path

$stateDir = Join-Path $Instance ".updater"
$logFile = Join-Path $stateDir "update.log"
$manifestUrl = ($BaseUrl.TrimEnd("/") + "/manifest.json")
$modsDir = Join-Path $Instance "mods"

# OneDrive 同步的文件也带 ReparsePoint 标记，只有符号链接和目录联接才算链接。
function Test-Link([string]$Path) {
    if (-not ([IO.File]::GetAttributes($Path) -band [IO.FileAttributes]::ReparsePoint)) { return $false }
    return @("SymbolicLink", "Junction") -contains (Get-Item -LiteralPath $Path -Force).LinkType
}

function Write-Log([string]$Message) {
    $line = "[{0}] {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $Message
    Write-Host $line
    try {
        Assert-RealDirectory $stateDir
        if ([IO.File]::Exists($logFile) -and (Test-Link $logFile)) { return }
        if ([System.IO.File]::Exists($logFile) -and (Get-Item -LiteralPath $logFile).Length -gt 1MB) {
            Move-Item -Force -LiteralPath $logFile -Destination ($logFile + ".1")
        }
        Add-Content -LiteralPath $logFile -Value $line -Encoding UTF8
    } catch { }
}

# 复用一个 SHA256 实例和一块缓冲区，避免每个文件都重新分配。
$script:sha = [System.Security.Cryptography.SHA256]::Create()
$script:buffer = New-Object byte[] 262144

function Get-FileSha256([string]$Path) {
    $sha = $script:sha
    $sha.Initialize()
    $stream = [System.IO.File]::OpenRead($Path)
    try {
        while (($read = $stream.Read($script:buffer, 0, $script:buffer.Length)) -gt 0) {
            [void]$sha.TransformBlock($script:buffer, 0, $read, $script:buffer, 0)
        }
        [void]$sha.TransformFinalBlock($script:buffer, 0, 0)
        return ([BitConverter]::ToString($sha.Hash) -replace "-", "").ToLower()
    } finally {
        $stream.Dispose()
    }
}

function Assert-RealDirectory([string]$Path) {
    if (-not [IO.Directory]::Exists($Path)) { return }
    if (Test-Link $Path) {
        throw "更新目录指向其他位置：$Path"
    }
}

function Get-ManagedPath([string]$Relative) {
    $segments = ($Relative.Replace("\", "/")).Split("/")
    if ($segments.Length -lt 2 -or $segments[0] -ine "mods") { throw "清单路径必须位于 mods/：$Relative" }
    foreach ($segment in $segments) {
        if ($segment -match '[<>:"|?*\x00-\x1f]' -or $segment -match '[. ]$' -or $segment.Length -eq 0 -or
            $segment -match '^(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\.|$)') {
            throw "清单中的 Windows 路径无效：$Relative"
        }
    }
    return ($segments[1..($segments.Length - 1)] -join [IO.Path]::DirectorySeparatorChar)
}

function Get-ModTree([string]$Root, [string]$Directory = $Root) {
    Assert-RealDirectory $Directory
    foreach ($path in [IO.Directory]::EnumerateFileSystemEntries($Directory)) {
        $isLink = Test-Link $path
        $relative = $path.Substring($Root.Length + 1)
        $isDirectory = [bool]([IO.File]::GetAttributes($path) -band [IO.FileAttributes]::Directory)
        [pscustomobject]@{ Path = $path; Relative = $relative; IsDirectory = $isDirectory; IsLink = $isLink }
        if ($isDirectory -and -not $isLink) { Get-ModTree $Root $path }
    }
}

$nextMods = Join-Path $stateDir "mods-next"
$previousMods = Join-Path $stateDir "mods-previous"
$cacheDir = Join-Path $stateDir "cache"
$rollbackDir = Join-Path $stateDir "rollback"
$journalFile = Join-Path $stateDir "apply.txt"
$replacedDir = Join-Path $stateDir "replaced"
$installedFile = Join-Path $stateDir "installed.txt"

# 损坏的 JAR 在不同系统上内层异常不同，沿整条异常链判断。
function Test-CorruptJar([Exception]$Failure) {
    for ($cause = $Failure; $null -ne $cause; $cause = $cause.InnerException) {
        if ($cause -is [IO.InvalidDataException]) { return $true }
    }
    return $false
}

# 杀毒软件或同步工具会短暂占用 JAR，稍等再试，最多约 10 秒。
function Invoke-FileRetry([scriptblock]$FileAction) {
    for ($fileTry = 1; ; $fileTry++) {
        try { return & $FileAction }
        catch {
            $cause = $_.Exception.GetBaseException()
            if ($fileTry -ge 20 -or (Test-CorruptJar $_.Exception) -or -not ($cause -is [IO.IOException] -or $cause -is [UnauthorizedAccessException])) { throw }
            Start-Sleep -Milliseconds 500
        }
    }
}

function Remove-LocalFile([string]$Path) {
    if (-not [IO.File]::Exists($Path)) { return }
    Invoke-FileRetry {
        [IO.File]::SetAttributes($Path, [IO.FileAttributes]::Normal)
        [IO.File]::Delete($Path)
    }
}

function Move-LocalFile([string]$Source, [string]$Target) {
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($Target))
    Invoke-FileRetry { [IO.File]::Move($Source, $Target) }
}

function Remove-StateTree([string]$Path) {
    if (-not [IO.Directory]::Exists($Path)) { return }
    $absolute = [IO.Path]::GetFullPath($Path)
    if (@($nextMods, $previousMods, $cacheDir, $rollbackDir) -inotcontains $absolute) {
        throw "目录不在更新暂存位置：$Path"
    }
    Assert-RealDirectory $stateDir
    foreach ($entry in @(Get-ModTree $absolute)) {
        if ($entry.IsLink) { throw "更新目录含链接：$($entry.Path)" }
        if (-not $entry.IsDirectory) { [IO.File]::SetAttributes($entry.Path, [IO.FileAttributes]::Normal) }
    }
    Invoke-FileRetry { [IO.Directory]::Delete($absolute, $true) }
}

# 暂存目录清不掉不影响已有模组，留到下次。
function Clear-StateTree([string]$Path) {
    try { Remove-StateTree $Path } catch { Write-Log "暂存目录留待下次清理：$($_.Exception.Message)" }
}

function Get-EncodedKey([string]$Key) {
    return (($Key.Split("/") | ForEach-Object { [Uri]::EscapeDataString($_) }) -join "/")
}

# 目标已有部分内容时从断点继续。偶数次尝试绕过系统代理直连。
function Receive-Url([string]$Url, [string]$Target, [int]$Attempt, [int]$TimeoutSeconds) {
    $offset = [long]0
    if ([IO.File]::Exists($Target)) { $offset = (New-Object IO.FileInfo $Target).Length }
    $request = [Net.HttpWebRequest][Net.WebRequest]::Create($Url)
    $request.Timeout = $TimeoutSeconds * 1000
    $request.ReadWriteTimeout = $TimeoutSeconds * 1000
    if ($Attempt % 2 -eq 0) { $request.Proxy = $null }
    if ($offset -gt 0) { $request.AddRange($offset) }
    $response = $request.GetResponse()
    try {
        $mode = [IO.FileMode]::Create
        if ([int]$response.StatusCode -eq 206) { $mode = [IO.FileMode]::Append }
        $source = $response.GetResponseStream()
        $output = New-Object IO.FileStream($Target, $mode, [IO.FileAccess]::Write)
        try {
            $block = New-Object byte[] 65536
            while (($count = $source.Read($block, 0, $block.Length)) -gt 0) { $output.Write($block, 0, $count) }
        } finally {
            $output.Dispose()
        }
    } finally {
        $response.Close()
    }
}

function Get-UpdateManifest {
    $temporary = Join-Path $stateDir "manifest.tmp"
    for ($attempt = 1; ; $attempt++) {
        try {
            Remove-LocalFile $temporary
            Receive-Url $manifestUrl $temporary $attempt 15
            $manifest = [IO.File]::ReadAllText($temporary, [Text.Encoding]::UTF8) | ConvertFrom-Json
            if ($null -eq $manifest -or $manifest.files -isnot [array]) { throw "清单缺少文件列表。" }
            return $manifest
        } catch {
            if ($attempt -ge 4) { throw }
            Write-Log "读取清单失败，重试（$attempt/4）：$($_.Exception.GetBaseException().Message)"
            Start-Sleep -Seconds $attempt
        } finally {
            [IO.File]::Delete($temporary)
        }
    }
}

# 下载到以 SHA-256 命名的缓存。校验通过才去掉 .part 后缀，失败时保留已下载的部分。
function Save-ModFile($File) {
    $sha256 = $File.sha256.ToLowerInvariant()
    $size = [long]$File.size
    $cached = Join-Path $cacheDir $sha256
    $partial = $cached + ".part"
    if ([IO.File]::Exists($cached)) {
        if ((Get-FileSha256 $cached) -eq $sha256) { return }
        Remove-LocalFile $cached
    }
    $url = $BaseUrl.TrimEnd("/") + "/" + (Get-EncodedKey $File.key)
    for ($attempt = 1; ; $attempt++) {
        try {
            if ([IO.File]::Exists($partial) -and (New-Object IO.FileInfo $partial).Length -ge $size) {
                Remove-LocalFile $partial
            }
            Receive-Url $url $partial $attempt 30
            $length = (New-Object IO.FileInfo $partial).Length
            if ($length -lt $size) { throw "连接中断，已下载 $length / $size 字节" }
            if ((Invoke-FileRetry { Get-FileSha256 $partial }) -ne $sha256) {
                Remove-LocalFile $partial
                throw "校验失败"
            }
            Move-LocalFile $partial $cached
            return
        } catch {
            $reason = $_.Exception.GetBaseException().Message
            if ($attempt -ge 6) { throw "下载失败：$($File.path)：$reason" }
            Write-Log "下载中断，重试（$attempt/6）：$($File.path)：$reason"
            Start-Sleep -Seconds ([Math]::Min(8, [Math]::Pow(2, $attempt - 1)))
        }
    }
}

# apply.txt 存在表示替换尚未完成，内容是本次新增的文件。旧文件都在 rollback/。
function Restore-Mods {
    if (-not [IO.File]::Exists($journalFile)) { return }
    foreach ($line in [IO.File]::ReadAllLines($journalFile)) {
        if ($line) { Remove-LocalFile (Join-Path $modsDir (Get-ManagedPath "mods/$line")) }
    }
    if ([IO.Directory]::Exists($rollbackDir)) {
        foreach ($entry in @(Get-ModTree $rollbackDir)) {
            if ($entry.IsDirectory) { continue }
            $target = Join-Path $modsDir $entry.Relative
            Remove-LocalFile $target
            Move-LocalFile $entry.Path $target
        }
    }
    Remove-LocalFile $journalFile
}

# 只动有变化的 JAR。任何一步失败都退回原样。
function Install-Mods($Downloads, $Removals, $Local) {
    Remove-StateTree $rollbackDir
    [void][IO.Directory]::CreateDirectory($modsDir)
    [void][IO.Directory]::CreateDirectory($rollbackDir)
    $added = [string[]]@($Downloads.Keys | Where-Object { -not $Local.ContainsKey($_) })
    $draft = $journalFile + ".tmp"
    Remove-LocalFile $draft
    [IO.File]::WriteAllLines($draft, $added)
    Move-LocalFile $draft $journalFile
    try {
        foreach ($relative in @($Downloads.Keys) + @($Removals)) {
            if ($Local.ContainsKey($relative)) {
                Move-LocalFile $Local[$relative].Path (Join-Path $rollbackDir $relative)
            }
        }
        foreach ($relative in $Downloads.Keys) {
            $sha256 = $Downloads[$relative].sha256.ToLowerInvariant()
            $target = Join-Path $modsDir $relative
            [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target))
            Invoke-FileRetry { [IO.File]::Copy((Join-Path $cacheDir $sha256), $target, $true) }
            if ((Invoke-FileRetry { Get-FileSha256 $target }) -ne $sha256) { throw "校验失败：mods\$relative" }
        }
        Remove-LocalFile $journalFile
    } catch {
        $failure = $_
        Restore-Mods
        throw $failure
    }
}

# 清单外的 JAR 若带有清单内某个模组的入口类，就是同一模组的另一个版本。
function Test-ModClass([string]$Path, $Classes) {
    try { $jar = Invoke-FileRetry { [IO.Compression.ZipFile]::OpenRead($Path) } }
    catch {
        if (Test-CorruptJar $_.Exception) { return $false }
        throw
    }
    try {
        foreach ($class in $Classes) { if ($null -ne $jar.GetEntry($class)) { return $true } }
        return $false
    } finally {
        $jar.Dispose()
    }
}

function Get-DuplicateMods($Desired, $Local) {
    $classes = @($Desired.Values | ForEach-Object { $_.classes } | Where-Object { $_ })
    foreach ($relative in $Local.Keys) {
        $entry = $Local[$relative]
        if ($entry.IsDirectory -or $entry.IsLink -or $relative -notlike "*.jar" -or $Desired.ContainsKey($relative)) { continue }
        try {
            $length = (New-Object IO.FileInfo $entry.Path).Length
            $sameSize = @($Desired.Values | Where-Object { [long]$_.size -eq $length } | ForEach-Object { $_.sha256 })
            if (($sameSize.Count -gt 0 -and $sameSize -contains (Invoke-FileRetry { Get-FileSha256 $entry.Path })) -or
                ($classes.Count -gt 0 -and (Test-ModClass $entry.Path $classes))) { $relative }
        } catch { Write-Log "跳过无法读取的模组：mods\$relative：$($_.Exception.Message)" }
    }
}

# installed.txt 记录更新器放进 mods/ 的文件，用来区分玩家自己装的同名模组。
function Get-InstalledMods {
    if (-not [IO.File]::Exists($installedFile)) { return $null }
    $installed = @{}
    foreach ($line in [IO.File]::ReadAllLines($installedFile)) {
        $sha256, $relative = $line.Split("`t", 2)
        if ($relative) { $installed[$relative] = $sha256 }
    }
    return $installed
}

function Save-InstalledMods($Desired) {
    try {
        $lines = [string[]]@($Desired.Keys | Sort-Object | ForEach-Object { $Desired[$_].sha256 + "`t" + $_ })
        $draft = $installedFile + ".tmp"
        Remove-LocalFile $draft
        [IO.File]::WriteAllLines($draft, $lines)
        Remove-LocalFile $installedFile
        Move-LocalFile $draft $installedFile
    } catch { Write-Log "安装记录未保存：$($_.Exception.Message)" }
}

# 要写入的位置不能是链接，也不能在链接目录里。
function Assert-ModTarget([string]$Relative, $Local) {
    for ($part = $Relative; $part; $part = [IO.Path]::GetDirectoryName($part)) {
        if ($Local.ContainsKey($part) -and $Local[$part].IsLink) { throw "整合包模组的位置是链接：mods\$part" }
    }
}

function Invoke-Update {
    foreach ($directory in @($modsDir, $nextMods, $previousMods, $cacheDir, $rollbackDir, $replacedDir)) { Assert-RealDirectory $directory }
    # 旧版更新器整体切换目录时中断会留下 mods-previous。
    if ([IO.Directory]::Exists($previousMods) -and -not [IO.Directory]::Exists($modsDir)) {
        if ($DryRun) { throw "发现需要恢复的旧 mods 目录，请运行正常更新。" }
        Invoke-FileRetry { [IO.Directory]::Move($previousMods, $modsDir) }
        Write-Log "已恢复上次切换前的 mods 目录。"
    }
    if ([IO.File]::Exists($journalFile)) {
        if ($DryRun) { throw "上次更新未完成，请运行正常更新。" }
        Restore-Mods
        Write-Log "已恢复上次中断前的模组。"
    }
    if (-not $DryRun) {
        foreach ($directory in @($nextMods, $previousMods, $rollbackDir)) { Clear-StateTree $directory }
    }

    $hadMods = [IO.Directory]::Exists($modsDir)
    try {
        $manifest = Get-UpdateManifest
        $desired = @{}
        foreach ($file in $manifest.files) {
            if ($file.path -notlike "*.jar") { continue }
            $relative = Get-ManagedPath $file.path
            if ($desired.ContainsKey($relative) -or $file.sha256 -notmatch '^[0-9a-f]{64}$' -or -not ([long]$file.size -gt 0)) {
                throw "清单文件条目无效：$($file.path)"
            }
            $contentKey = "files/sha256/" + $file.sha256.ToLowerInvariant()
            $previousKey = "files/mods/" + $relative.Replace("\", "/")
            if ($file.key -cne $contentKey -and $file.key -cne $previousKey) {
                throw "清单文件条目无效：$($file.path)"
            }
            $desired[$relative] = $file
        }
        $removed = @{}
        foreach ($path in @($manifest.removed)) {
            if ($path -notlike "*.jar") { continue }
            $relative = Get-ManagedPath $path
            if ($desired.ContainsKey($relative)) { throw "同一路径同时出现在更新和删除清单：$path" }
            $removed[$relative] = $true
        }

        $local = @{}
        if ($hadMods) { foreach ($entry in @(Get-ModTree $modsDir)) { $local[$entry.Relative] = $entry } }
        $installed = Get-InstalledMods
        $downloads = @{}
        $backups = @()
        foreach ($relative in $desired.Keys) {
            $file = $desired[$relative]
            Assert-ModTarget $relative $local
            $entry = $local[$relative]
            if ($null -ne $entry) {
                if ($entry.IsDirectory) { throw "整合包模组的位置是文件夹：mods\$relative" }
                $current = Invoke-FileRetry { Get-FileSha256 $entry.Path }
                if ($current -eq $file.sha256) { continue }
                if ($null -ne $installed -and $installed[$relative] -ne $current) { $backups += $relative }
            }
            $downloads[$relative] = $file
        }
        $duplicates = @(Get-DuplicateMods $desired $local)
        # 只删除更新器自己装的文件。没有安装记录时无法分辨，移到备份。
        $removals = @()
        foreach ($relative in $removed.Keys) {
            $entry = $local[$relative]
            if ($null -eq $entry -or $entry.IsDirectory -or $entry.IsLink -or $duplicates -contains $relative) { continue }
            if ($null -eq $installed) { $duplicates += $relative }
            elseif ($installed[$relative] -eq (Invoke-FileRetry { Get-FileSha256 $entry.Path })) { $removals += $relative }
        }
        if ($downloads.Count -eq 0 -and $removals.Count -eq 0 -and $duplicates.Count -eq 0) {
            Write-Log "已是最新（$($manifest.version)）"
            if (-not $DryRun) {
                Save-InstalledMods $desired
                Clear-StateTree $cacheDir
            }
            return
        }
        Write-Log ("需要下载 {0} 个，移除 {1} 个，移走旧版或重复模组 {2} 个（版本 {3}）" -f $downloads.Count, $removals.Count, $duplicates.Count, $manifest.version)
        if ($DryRun) {
            foreach ($file in $downloads.Values) { Write-Log "  将下载：$($file.path)" }
            foreach ($relative in $removals) { Write-Log "  将移除：mods\$relative" }
            foreach ($relative in $duplicates) { Write-Log "  将移到备份：mods\$relative" }
            return
        }

        [void][IO.Directory]::CreateDirectory($cacheDir)
        $wanted = @($downloads.Values | ForEach-Object { $_.sha256.ToLowerInvariant() })
        foreach ($entry in @(Get-ModTree $cacheDir)) {
            if (-not $entry.IsDirectory -and $wanted -notcontains ($entry.Relative -replace '\.part$', '')) { Remove-LocalFile $entry.Path }
        }
        $index = 0
        foreach ($file in $downloads.Values) {
            $index++
            Write-Log ("下载 {0}/{1}：{2}（{3:N1} MB）" -f $index, $downloads.Count, $file.path, ($file.size / 1MB))
            Save-ModFile $file
        }
        foreach ($relative in @($backups) + @($duplicates)) {
            $target = Join-Path $replacedDir $relative
            [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target))
            Remove-LocalFile $target
            Invoke-FileRetry { [IO.File]::Copy($local[$relative].Path, $target) }
        }
        Install-Mods $downloads (@($removals) + @($duplicates)) $local
        foreach ($relative in @($backups) + @($duplicates)) { Write-Log "已移到备份：mods\$relative → .updater\replaced\" }
    } catch {
        if ([IO.File]::Exists($journalFile)) { throw "模组未能恢复原状，请关闭占用 mods 的程序后重新启动：$($_.Exception.Message)" }
        if (-not $hadMods -or $DryRun) { throw }
        Write-Log "本次未更新，继续使用原有模组。已下载的内容会保留：$($_.Exception.Message)"
        return
    }
    Save-InstalledMods $desired
    Clear-StateTree $rollbackDir
    Clear-StateTree $cacheDir
    Write-Log "更新完成（版本 $($manifest.version)）"
}

try {
    Assert-RealDirectory $stateDir
    [void][IO.Directory]::CreateDirectory($stateDir)
    $lockPath = Join-Path $stateDir "update.lock"
    if ([IO.File]::Exists($lockPath) -and (Test-Link $lockPath)) {
        throw "更新锁指向其他位置。"
    }
    $lock = [IO.File]::Open($lockPath, "OpenOrCreate", "ReadWrite", "None")
    try {
        Write-Log "检查更新：$manifestUrl"
        Invoke-Update
    } finally {
        $lock.Dispose()
    }
    exit 0
} catch {
    Write-Log "更新失败：$($_.Exception.Message)"
    exit 1
}
