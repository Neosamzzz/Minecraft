# 客户端 mods 更新器

以指定本地客户端 `mods/` 下的 JAR 为发布源，玩家在 PCL 启动前自动同步。地形文件、配置、存档和按键随整合包交付或由玩家本地管理。

## 结构

```
tools/updater/
├── publish_one_click.py   双击发布
├── publish.py             发布命令和参数
├── update.ps1             客户端同步
├── test_server.py         测试服打包、更新和安装
└── README.md
```

OSS 上的布局：

```
newearth/manifest.json
newearth/files/sha256/<SHA-256>
```

## 发布

首次准备：

```powershell
py -3 -m pip install oss2
$env:ALIYUN_OSS_AK = "<AccessKeyId>"
$env:ALIYUN_OSS_SK = "<AccessKeySecret>"
```

bucket 设为公共读，RAM 子账号只给 `newearth/` 前缀的读写权限。AK/SK 只放环境变量，不进仓库。

双击 `publish_one_click.py` 可直接发布，窗口会保留结果。脚本先读取当前进程的 OSS 凭据，再查 Windows 用户和系统环境变量。上传完成后会从公开地址读回清单校验。

也可在终端发布：

```powershell
py -3 tools/updater/publish.py
```

- 默认读取 `.local/test-instance.txt` 所指的实例。可用 `--instance <路径>` 显式指定
- 同一哈希的文件共享下载对象，上传完成后再发布本地实例生成的新清单
- 同一模组有多个 JAR 时停止发布并列出文件，只留一个后再发布
- 仅发布 `.jar` 文件，排除服务端专用 JAR、点开头的文件和目录，以及文件系统链接
- 客户端可读取原有按文件名分发的清单，下一次发布统一采用 SHA-256 路径

本地验证（不上传）：

```powershell
py -3 tools/updater/publish.py --local build/checks/updater/out
```

## 客户端

把 `update.ps1` 放到实例目录：

```
versions\1.12.2-NewEarth-Cleanroom\.updater\update.ps1
```

PCL 版本设置 → 启动前执行命令，填：

```
powershell -NoProfile -ExecutionPolicy Bypass -File "C:\...\versions\1.12.2-NewEarth-Cleanroom\.updater\update.ps1"
```

并勾选“等待命令执行完成”。这个命令每台机器只需要配置一次。

## 行为

每次启动对清单中的本地文件计算 SHA-256，只处理有变化的 JAR：

- JAR 在发布清单里且本地缺失或哈希不同 → 下载到 `.updater\cache\`
- JAR 在清单的 `removed` 列表里，且本地文件确由更新器安装 → 删除。玩家自己装的同名模组保留。首次运行还没有安装记录，先移到 `.updater\replaced\`
- 清单外的 JAR 若内容与清单内的文件相同，或带有清单内某个模组的入口类，视为重复或其他版本 → 移到 `.updater\replaced\`，不直接删除
- 玩家自己的其他模组、停用的模组和链接都不动。与整合包文件同名的，覆盖前先备份到 `.updater\replaced\`
- 整合包要写入的位置若是链接或文件夹，则停止更新，不改动任何模组
- 跳过旧清单里的非 JAR 条目
- 清单最多尝试 4 次，每个 JAR 最多 6 次，从断点继续。偶数次尝试绕过系统代理直连
- 全部下载并校验后才替换。下载失败时继续使用原来的模组，已下载的内容留到下次启动接着用
- 替换时旧 JAR 先移到 `.updater\rollback\`。文件被占用会等待重试，仍失败就退回原样。中途断电或关闭窗口，下次启动会先恢复
- 日志：`.updater\update.log`

`removed` 记录历史发布过、当前发布源已移除的 JAR 路径。JAR 重新加入发布源后会从删除清单移出。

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

## 注意

- `update.ps1` 必须带 UTF-8 BOM，否则 Windows PowerShell 5.1 会按 ANSI 读取，中文字符串报语法错误。修改后重新保存时保留 BOM。
- 模组文件名里有 `[ ]` 和中文。脚本内部读写文件一律用 .NET API（`File.Copy`、`Directory.CreateDirectory`），不要改成 `Move-Item`／`Remove-Item` 的 `-Path`：PowerShell 会把方括号当通配符，直接报「无法找到指定的文件」。
