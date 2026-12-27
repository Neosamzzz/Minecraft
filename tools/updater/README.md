# 玩家更新器

`NewEarthUpdater.exe` 是给玩家用的单个程序，双击就能更新，不需要安装其他东西，也不依赖启动器。

## 结构

```
tools/updater/
├── client/                更新器源码（C#，需要 .NET Framework 4.6.1 以上，Windows 10 和 11 自带）
├── build.py               编译更新器
├── publish_one_click.py   双击发布
├── publish.py             发布命令和参数
├── update.ps1             旧版 PowerShell 更新器
├── test_server.py         测试服打包、更新和安装
└── README.md
```

OSS 上的布局：

```
newearth/manifest.json
newearth/NewEarthUpdater.exe      第一次使用的玩家从这里下载
newearth/files/sha256/<SHA-256>
```

## 玩家使用

1. 第一次安装时，先在 PCL 里装好 Cleanroom 版本并启动一次。
2. 双击 `NewEarthUpdater.exe`。它会自动找到装了 NewEarth 的游戏目录，找不到时粘贴 `.minecraft` 或版本文件夹的路径，也可以把文件夹拖进窗口，或点“浏览”。
3. 点“更新到 x.x.x”。

程序没有签名，Windows 第一次打开会提示未知发布者，点“更多信息 → 仍要运行”。

- **修复**：重新核对全部模组，换掉损坏或缺少的文件，并把整合包配置恢复成默认。
- **退回**：换回上一次更新前的文件。退回后启动游戏时不再自动装刚才那一版，发布下一版或手动点更新后恢复。
- **启动前自动更新**：窗口里可以复制 PCL 的启动命令，填到“版本设置 → 启动前执行命令”，并勾选“等待命令执行完成”。没有更新时不显示窗口，更新失败时仍可进游戏。

用过旧版 `update.ps1` 的玩家运行一次新程序就行，PCL 里的旧命令会自动转到新程序，旧脚本留在 `update.ps1.old`。

## 更新范围

- 模组：清单里的 JAR 缺失或内容不同就下载。同一模组的其他版本和重复文件移到 `.updater\replaced\`。
  - 按 JAR 里 `@Mod` 声明的模组号认模组，改过文件名也认得出。没有模组号的按入口类或文件内容认。
  - 版本号只用来显示和比较 NewEarth 的新旧，其他模组是否更新看文件内容，改过但没换版本号的 JAR 也会更新。
  - 整合包不再包含的模组，删掉更新器自己装的那份。没有安装记录时按模组号移到备份。
- 配置：`ExtraPlanets.cfg`、`GalaxySpace/dimensions.conf`、`aquaacrobaticsunofficial.cfg`、`futuremc/futuremc.cfg`。只在整合包的配置有新版本时写入，平时不管本地改动。
- 不碰：玩家自己的其他模组、停用的模组、链接、按键、画面设置、存档和其他配置。
- 玩家改过的同名文件，覆盖前先备份到 `.updater\replaced\`。
- 本地的 NewEarth 比线上新时不往回换，只有点“修复”才会换成线上版本。

## 安全处理

- 每个文件核对 SHA-256。清单最多尝试 4 次，文件最多 6 次，从断点继续，偶数次尝试绕过系统代理直连。
- 全部下载并校验后才替换。文件被占用时等待约 10 秒，仍失败就退回原样。中途断电或关闭程序，下次打开先恢复。
- 清单只能写 `mods/` 下的 JAR 和 `config/` 下的配置文本。
- 清单里的更新器版本更高时，程序先换上新的自己，再继续更新模组。
- “浏览”打开的系统窗口在单独的进程里。它崩溃或 15 秒没有反应时会被关掉，更新器提示改用粘贴或拖入。
- 更新器自己的启动、选目录和异常记录在 `%LocalAppData%\NewEarthUpdater\updater.log`。
- 记录在实例的 `.updater\`：`update.log` 是日志，`undo\` 是上一版，`replaced\` 是备份。

命令行参数：`--auto` 供启动器调用。`--headless` 不显示窗口，可配合 `--check`（只列出变化）、`--repair`、`--undo`。`--instance <目录>` 指定实例，`--url <地址>` 指定下载源。

## 编译

```powershell
py -3 tools/build.py --target updater
```

使用 Windows 自带的编译器，输出到 `build/libs/`。改动更新器后把 `client/Program.cs` 里的 `Version` 加大，下次发布会分发给所有玩家。推送后 GitHub 会在 Windows 上编译并检查，程序和窗口截图在那次运行的 Artifacts 里。

本地检查：编译后运行 `py -3 -m unittest discover -s tools/tests -p test_updater.py`。

## 发布

首次准备：

```powershell
py -3 -m pip install oss2
$env:ALIYUN_OSS_AK = "<AccessKeyId>"
$env:ALIYUN_OSS_SK = "<AccessKeySecret>"
```

bucket 设为公共读，RAM 子账号只给 `newearth/` 前缀的读写权限。AK/SK 只放环境变量，不进仓库。

发布源是 `.local/test-instance.txt` 所指的客户端实例，也可用 `--instance <路径>` 指定。先把要发布的 JAR 放进它的 `mods/`，再双击 `publish_one_click.py`，或运行：

```powershell
py -3 tools/updater/publish.py
```

第一次发布会询问正式服地址（主机:端口），保存在 `.local/release-server.txt`。

- 上传前核对两件事：NewEarth 版本已在 `project/NewEarth/RELEASES.md` 标为 Stable；与正式服正在运行的版本一致。正式服关着时可加 `--skip-server-check`
- 更新说明取自 `RELEASES.md`，配置取自仓库的 `config/`
- 更新器版本变大时在本机编译并一起上传，否则沿用线上那份
- 同一哈希只上传一次。大文件按 1 MB 分块，默认 8 条连接同时传（`--jobs` 可改），断线只重传断掉的块。窗口显示进度和速度
- 新文件都能从公开地址读到后，才上传清单并读回校验。中途失败时线上版本不变
- 系统开着代理时上传也会经过代理，窗口会提示。太慢时关掉代理再试
- 同一模组有多个 JAR，或 NewEarth 的文件名与里面的版本号不同时，停止发布并说明原因
- 排除服务端专用 JAR、点开头的文件和目录，以及文件系统链接
- `--dry-run` 只统计和核对。`--local build/checks/updater/out` 只写到本地目录，不核对版本

## 测试服自动更新

推送到 `main` → GitHub 测试并构建 → 更新 Releases 里的 `test` 测试版 → 测试服每分钟检查一次，有新版就停服、替换、启动。构建失败时测试服保持原样。玩家的正式版仍由 `publish_one_click.py` 发布，互不影响。

- 替换 `NewEarth`、`FTBQuests`、`GSLaunchCompat` 三个 JAR，`config/ftbquests/normal/` 整个目录，以及 `config/ExtraPlanets.cfg`、`config/GalaxySpace/dimensions.conf`。其他模组、配置和存档不动
- 不等玩家下线，不备份存档，只用于测试服。在服务器上直接改的任务会被下次更新覆盖，改动要提交到仓库
- 手动停掉的服务器只换文件，不会被启动
- 换下的上一版文件在服务器目录的 `.test-update/previous/`
- 能推送 `main` 的人等于能在测试服上运行代码

首次安装，或 `test_server.py` 有改动时，把它传到服务器再执行（账号需要免密 sudo，服务名为 `minecraft.service`）：

```bash
python3 test_server.py install --server ~/NewEarth-Server
```

查看记录和暂停：

```bash
journalctl -u newearth-test-update -n 50
sudo systemctl disable --now newearth-test-update.timer
```

## 旧版 update.ps1

仍在使用它的玩家可以照常更新模组，但不会更新配置，不会清理整合包不再包含的模组，也不能退回。

- 必须带 UTF-8 BOM，否则 Windows PowerShell 5.1 会按 ANSI 读取，中文字符串报语法错误。
- 模组文件名里有 `[ ]` 和中文，读写文件一律用 .NET API，不要改成 `Move-Item`／`Remove-Item` 的 `-Path`。
