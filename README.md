# Minecraft 1.12.2 · 整合包 1.0

航天玩法整合包，开发项目集中在 `project/`。

| 项目 | 功能 |
| --- | --- |
| [GSLC](project/GSLC/README.md) | 发射控制兼容、遥感、地图与时钟 |
| [FTB](project/FTB/README.md) | 公共团队与任务书 |
| [NewEarth](project/NewEarth/README.md) | 太阳系、系外制造、载具、基地设备、终章、太空电梯与共建空间站 |
| [Saplanting](project/Saplanting/README.md) | 落苗生根 1.12.2 服务端兼容修复 |

[分级文档索引](docs/README.md) · [整合包玩法 Wiki](docs/modpack-gameplay.md) · [NewEarth 开发入口](project/NewEarth/README.md#开发入口)

## TODO

- [ ] [整合包全部模组的性能排查与优化（#58）](https://github.com/Neosamzzz/Minecraft/issues/58)。

## 快速开始

需要 **64 位 JDK 8**（含 `java` 和 `javac`）、**Python 3.8+** 和 **Git**。FTB 使用项目内的 Gradle Wrapper，GSLC 与 NewEarth 使用共用 GalaxySpace Wrapper，无需安装全局 Gradle 或 Maven。

构建 NewEarth（包括 `--target all`）还需 **Python 3.10+** 生成空间站布局，以及 **JDK 25** 编译包内地形核心，通过 `NEWEARTH_JAVA_HOME` 指定；Windows 会自动查找 Minecraft 的 `java-runtime-epsilon`。游戏运行与 OTG 组合包安装要求见 [NewEarth 终章维度](project/NewEarth/dimension/README.md#安装与使用)。

```sh
git clone https://github.com/Neosamzzz/Minecraft.git
cd Minecraft
```

选择对应系统设置 `JAVA_HOME` 并构建；示例 JDK 路径请替换为实际安装目录。

<details open>
<summary>Windows · PowerShell</summary>

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk1.8.0_8u202_x64'
py -3 tools/build.py --target all
```

</details>

<details>
<summary>macOS / Linux</summary>

```sh
export JAVA_HOME=/path/to/jdk8
python3 tools/build.py --target all
```

</details>

`JAVA_HOME` 应指向 JDK 根目录。脚本优先使用该目录中的 Java 工具；未设置时从 `PATH` 查找，并检查版本是否为 Java 8。

> [!NOTE]
> 首次构建需要联网下载工具、依赖并处理 Minecraft 开发类库。已安装的游戏实例与这套开发缓存分开管理；缓存默认位于用户目录的 `.gradle/`，后续构建会复用。

成功后，按命令打印的 `Built:` 路径取包。版本号分别来自 `project/GSLC/version.txt`、`project/FTB/gradle.properties` 和 `project/NewEarth/gradle.properties`：

```text
build/libs/
├── GSLaunchCompat-<version>.jar
├── FTBQuests-<mod_version>.jar
└── NewEarth-<mod_version>.jar
```

## 构建目标

以下命令均在仓库根目录执行。macOS / Linux 将 `py -3` 替换为 `python3`。

| 命令 | 作用 |
| --- | --- |
| `py -3 tools/build.py` | 默认构建 GSLC，保持原有用法 |
| `py -3 tools/build.py --target gslc` | 只构建 GSLC |
| `py -3 tools/build.py --target ftbquests` | 只构建 FTB Quests |
| `py -3 tools/build.py --target newearth` | 只构建 NewEarth，并运行自带检查 |
| `py -3 tools/build.py --target newearth-server` | 构建独立的服务端无人暂停补丁并运行专项检查，客户端不安装 |
| `py -3 tools/build.py --target saplanting` | 构建落苗生根服务端修复 |
| `py -3 tools/build.py --target updater` | 在 Windows 上编译玩家更新器，不需要 JDK |
| `py -3 tools/build.py --target all` | 依次构建 GSLC、FTB Quests、NewEarth，任一目标失败就停止 |
| `py -3 tools/build.py --help` | 查看完整参数 |

工具与依赖已完整缓存后，可以为任意目标添加 `--offline`：

```powershell
py -3 tools/build.py --target all --offline
```

推送到 `main` 后，GitHub 自动测试、构建三个模组并更新测试服，见[测试服自动更新](tools/updater/README.md#测试服自动更新)。只改 `.md` 时不触发。

## 安装

**当前为 1.0 正式游玩阶段。后续更新先评估当前存档、玩家物品、设备库存、任务进度和已生成区块的影响，再决定兼容处理与升级方式，不默认重建存档。**

最终包取自 `build/libs/`。退出游戏或停服后替换相应模组；FTB 和 NewEarth 的客户端、服务端使用同版本。NewEarth 同时分发根目录 `config/` 的固定配置。更新已有实例前保留原 JAR、配置与存档，避免覆盖游玩进度。

正式游戏内测试使用本机 PCL 的 Cleanroom 实例，路径写在 `.local/test-instance.txt`，不进入仓库。客户端 JAR 替换该实例 `mods/` 中的同名文件。

FTB 任务定义由 `project/FTB/quest-config/solar-system/normal/` 分发到实例 `config/ftbquests/normal/`；合入已有任务书前核对章节索引和 ID。

## 固定配置交付约定

`config/` 属于整合包固定玩法，与模组一起交付。后续逐项修改，禁止原版默认、历史备份或测试实例配置整份覆盖正式配置。实例调整比较差异后合入仓库。

## 目录

[目录与构建产物](docs/project-layout.md)列出各模块、固定配置、本机环境和输出路径。

构建工具检查用 `python3 -m unittest discover -s tools/tests`，GSLC 路径检查用 `python3 -m unittest discover -s project/GSLC/tests`。

## 许可

本仓库的原创部分采用 [MIT](LICENSE) 许可。`dependencies/`、FTB Quests 源码、附带的 JAR 及其他第三方内容沿用各自的许可。
