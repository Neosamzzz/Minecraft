# 整合包依赖与配置

下表以更新器分发给玩家的模组为准。NewEarth 和 FTB Quests 是仓库当前构建的版本，NewEarth 的玩家版本见[版本说明](../project/NewEarth/RELEASES.md)中标记 Stable 的最新一节。终章的依赖和安装方式见[终章维度](../project/NewEarth/dimension/README.md#安装与使用)。

## 模组清单

| 模组 | 文件 | 说明 |
| --- | --- | --- |
| Cleanroom | 0.6.13-alpha | 加载器，兼容 Forge 1.12.2 模组，需要 Java 25 |
| Galacticraft | `[星系] Galacticraft-1.12.2-4.0.6.jar` | GC 本体 |
| GalaxySpace | `GalaxySpace-1.12.2-2.2.0-flight-fix.jar` | 已改的 flight-fix 包，非上游原版 |
| ExtraPlanets | `ExtraPlanets-1.12.2-0.8.0.jar` | 星球、资源与设备 |
| AsmodeusCore | `AsmodeusCore-1.12.2-1.0.5.jar` | GS 运行依赖；EP 同时使用 GC 与 MJRLegendsLib |
| Galacticraft Compatibility | `[星系兼容] galacticraftcompatibility-1.1.2.jar` | |
| MJRLegendsLib | `MJRLegendsLib-1.12.2-1.2.1.jar` | |
| MixinBooter | `!mixinbooter-10.7.jar` | Mixin 加载依赖 |
| GSLaunchCompat | `GSLaunchCompat-1.4.10.jar` | 遥感、地图与发射控制补丁 |
| FTB Quests | `FTBQuests-1202.9.12.jar` | 公共团队与任务书 |
| FTB Library | `FTBLib-5.4.7.2.jar` | |
| Item Filters | `ItemFilters-1.0.4.2.jar` | |
| NewEarth | `NewEarth-4.1.5.jar` | 当前仓库构建版本，包含太阳系整合、制造、太空电梯与共建空间站、基地与轨道设备、探索车与飞行背包、终章与可选 AE2 整合 |
| AE2 Unofficial Extended Life | `ae2-uel-v0.56.6.jar` | 仓储，配置和用法见 [AE2 仓储](../project/NewEarth/items/README.md#ae2-仓储) |
| Saplanting | `saplanting-forge-1.12.2-0.2.jar` | 服务端改用 `saplanting-forge-1.12.2-0.2-serverfix.jar`，见[落苗生根服务端修复](../project/Saplanting/README.md) |
| FTB Ultimine | `ftb-ultimine-1202.3.5.jar` | 连锁挖掘，客户端与服务端安装 |
| XRay | `XRay-Mod-v58-Modded-1.12.2-java25-fix.jar` | 矿物透视，仅客户端 |
| Litematica | [Forge 1.12.2 · 0.0.0-dev.20191217.195055](https://modrinth.com/mod/litematica/version/puzJfE7s) | 建筑投影，仅客户端，[源码](https://github.com/maruohon/litematica/tree/073fd1ff62d2d05ac07d01ad7f846606546dd839) |
| MaLiLib | [Forge 1.12.2 · 0.10.0-dev.23](https://modrinth.com/mod/malilib/version/dDzb9CtH) | Litematica 前置，仅客户端，[源码](https://github.com/maruohon/malilib/tree/82fae82205e6deae1f8aceb7c459a1287c2b30aa) |
| NewEarth 投影汉化 | `NewEarth-Schematic-ZhCN-1.0.0.jar` | 为上述两个版本补充简体中文，仅客户端，由更新器分发 |
| Infinity with Mending | `infwithmend-1.12.2-1.0.0.jar` | 允许弓的无限与经验修补共存，客户端与服务端安装 |

Litematica 和 MaLiLib 均以原版 JAR 分发，采用 LGPL-3.0。许可证文本和对应版本源码见上表的源码链接。

### 投影汉化

游戏语言选为简体中文后，按 `M` 打开 Litematica，选「加载蓝图」。勾选「创建投影」后加载蓝图，点「材料清单」可查看所需方块。汉化覆盖两款模组的语言文件，少量直接写在旧版代码里的英文仍会保留。

汉化源文件位于 [schematic-lang](../project/NewEarth/schematic-lang)。Litematica 译文基于上游 ShamreLtuim、Fallen_Breath、chino_desu 的简体中文贡献，按 LGPL-3.0 分发。[上游简体中文提交](https://github.com/maruohon/litematica/commit/a55cca771e2d3125532c0f3e633df7ddf35f032a)

在仓库根目录运行以下构建命令，将生成的 JAR 放进发布源的 `mods/` 即可随更新器分发。

```powershell
.\dependencies\GalaxySpace\gradlew.bat -p project/NewEarth --offline schematicLangJar
```

### 高版本移植内容

客户端和服务端都安装下列三个文件，更新器会一起分发。

| 模组 | 固定版本与用途 |
| --- | --- |
| Aqua Acrobatics Unofficial | [1.17.1](https://www.curseforge.com/minecraft/mc-mods/aqua-acrobatics-unofficial-forge/files/9329485)，游泳和爬行，含 Galacticraft 玩家身高兼容 |
| Future MC | [0.2.21](https://www.curseforge.com/minecraft/mc-mods/future-mc/files/6162819)，三叉戟及其附魔、营火、灯笼、桶等内容 |
| Forgelin-Continuous | [2.4.20.0](https://modrinth.com/mod/forgelin-continuous/version/2.4.20.0)，Future MC 的 Kotlin 运行库 |

两端同步 `aquaacrobaticsunofficial.cfg` 和 `futuremc/futuremc.cfg`。保留水体渲染和水下回气，关闭下界合金与远古残骸生成。Future MC 关闭下界合金后仍会尝试读取两条下界合金块配方，启动日志会记录相应的配方错误。Future MC 启动时会把原版活板门配方的产量清零，NewEarth 会恢复为 2 个。Future MC 0.2.21 的 Forge 联机列表显示内部版本 `0.2.6`，更新时以发布文件为准。

## 配置入口

`config/` 下与本项目相关的项：

| 路径 | 作用 |
| --- | --- |
| `Galacticraft/` | GC 本体开关 |
| `GalaxySpace/` | GS 天体、地形（World Engine）、矿物生成开关 |
| `ExtraPlanets.cfg` | EP 天体开关 |
| `AsmodeusCore/` | 气压、辐射等环境机制 |
| `galacticraftcompatibility.cfg` | 兼容层 |
| `ftbquests-shared-team.cfg` | 公共团队启用开关和指定既有团队 ID，修改后重启 |
| `ftbquests/normal/` | 默认任务定义；游戏规则或 PackMode 可改变模式目录，进度另存在 Library 团队数据中 |
| `newearth-dimension.cfg` | 终章维度配置，默认维度 ID 为 1020 |
| `newearth-worldgen.cfg` | 主世界孤岛布局开关与尺寸 |
| `AppliedEnergistics2/AppliedEnergistics2.cfg` | 功能裁剪、无频道与关闭放置预览；启动时按项合入，不覆盖其他设置 |

固定太阳系组合由 `ExtraPlanets.cfg` 与 `GalaxySpace/dimensions.conf` 共同定义；NewEarth 启动时校验，不自动重写。OTG 预设覆盖和客户端光影参数随 `NewEarth-BiomeBundle-<版本>.zip` 分发。

## 服务器存档备份

备份频率、保留份数和恢复步骤见[存档管理](../project/NewEarth/server/README.md#存档管理)。
