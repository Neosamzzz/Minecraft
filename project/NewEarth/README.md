# NewEarth

Minecraft 1.12.2 的 GC／GS／EP 整合附加模组，提供固定太阳系组合、阶段准入、星图调整、内容裁剪、七／九／十阶制造、载具与基地设备、太空电梯与共建空间站、终章维度。

## 开发入口

- **正式模组**　[版本说明](RELEASES.md)记录已交付内容。四轮探索车、飞行改装和十种基地设备可在普通世界使用。
- **空间站**　[常规包](station/README.md#构建)包含建站、客货往返、多梯调度和[飞行器升轨与返航](station/README.md#飞行器升轨与返航)。参观档只用于查看成品和窗景。
- **进度约定**　空间站是独立支线。七、九、十阶火箭的制造、起飞、选星和任务进度均不要求建站、乘梯或个人到访记录。新星球首航仍靠火箭。

### 按任务阅读

| 要改什么 | 先读 | 再查 |
| --- | --- | --- |
| 太空电梯、八区、供氧、物流 | [空间站设计与开发边界](station/design.md) | [使用手册](station/README.md) · [工程清单](station/materials.tsv) |
| 驾驶、变形、轨道通勤 | [探索车](#探索车) · [制造与操作](items/README.md#轻型探索车) | [升轨与返航](station/design.md#飞行器升轨与返航) |
| 航线、火箭和演出 | [制造路线](items/route-manuscript.md) · [火箭模型](#火箭模型) | [航行演出](station/design.md#航行动画与投影) · [终章维度](dimension/README.md) · [任务配置](../FTB/quest-config/solar-system/README.md) |
| 设备、材料、物流与兼容 | [物品与制造](items/README.md) | [EP 内容清单](items/ep-content-inventory.md) · [星球资源](../../docs/research/planet-gameplay-guide.md) |
| 构建、地形、服务器 | [构建与安装](#构建与安装) · [主世界生成](#主世界生成) | [无人暂停](server/README.md) · [整合包配置](../../docs/modpack.md) |

[全项目索引](../../docs/README.md)按模块列出其他入口。尚未实现的约定留在对应设计章节。Notion 保留参考图和方案取舍。

## 构建与安装

构建空间站布局需要 Python 3.10 或以上。旧 ForgeGradle 使用 JDK 8 调度，地形核心另需 JDK 25（设置 `NEWEARTH_JAVA_HOME`；Windows 可自动发现 Minecraft 的 java-runtime-epsilon）。仓库根目录执行：

```sh
python3 tools/build.py --target newearth
```

构建入口先从仓库内 GalaxySpace 源码生成开发依赖，再构建 NewEarth；两者共用已有 Gradle Wrapper。版本来自 `gradle.properties`，最终包位于根目录 `build/libs/`。客户端与服务端安装同版本 JAR，并同步根目录 `config/` 中的 EP 与 GS 配置。运行依赖 GC、GS 2.2.0、EP 0.8.0 及其依赖模组；使用 Cleanroom + Java 25。

存档兼容规则见[根 README](../../README.md#安装)，配置维护规则见[固定配置交付约定](../../README.md#固定配置交付约定)。

抽屉取料、Inventory Tweaks、Disenchanter 和 AE2 专项检查不修改实例或存档。`NEWEARTH_RUNTIME_MODS` 指向实际模组目录；AE2 未装入实例时，可另设 `NEWEARTH_AE2_JAR` 指向官方 UEL v0.56.6 JAR。

```powershell
$env:NEWEARTH_RUNTIME_MODS = '<游戏实例>/mods'
.\dependencies\GalaxySpace\gradlew.bat -p project/NewEarth --offline drawerAutoRefillCheck drawerTransferCheck disenchanterCheck ae2Check
```

## 星球地表光影

客户端使用 Actinium 和 Complementary Reimagined r5.9.3 时，登陆后自动按天体调整日照、环境光、天空和能见度。无需切换光影包或编辑参数文件。主世界与特拉尔斯-9 保持各自的原有设置。[空间站窗景](station/README.md#窗景与光影)独立处理。

- 月球、水星和多数岩质卫星使用黑色天空，冰卫星的阴影略偏冷。火星有浅褐尘霾和日落时太阳附近的蓝色散射。金星与土卫六降低直射光，远景随距离渐隐。
- 在适配的卫星上朝北抬头可见母星。太阳系母星的视直径按 [JPL 行星半径](https://ssd.jpl.nasa.gov/planets/phys_par.html)和[卫星轨道半长轴](https://ssd.jpl.nasa.gov/sats/elem/)估算，方位和明暗面固定。土卫六的浓雾中不显示清晰的土星。
- [地表参数](station/SurfaceLight.java)按星图天体名选择，GS 和 EP 的同名天体共用一套。巨行星的可登陆地形和系外天体采用游戏设定。光影不影响环境伤害、方块亮度或太阳能发电。首次进入某类环境时可能需要等待光影编译。

## 探索车

[制造、回收和驾驶方式](items/README.md#轻型探索车)见物品与制造。构建时从仓库内的 ExtraPlanets 源码编译 `IPowerable` 接口，游戏运行时由 ExtraPlanets 提供该接口。

### 座舱与变形

四轮双人车在原车上展开为四座无翼飞行器。前排乘员、方向盘和仪表台一起前移，后排从舱后展开，轮组和悬挂收入短侧舱。保留透视角窗和折叠式三点起落架。两种形态共用方向盘，挡位在屏幕上显示。不要恢复实体按键排、旋钮、侧摇杆或挡杆。

检查[驾驶视角](https://app.notion.com/p/43d19173c10d81d4acccef863e5790bc)时优先看驾驶员前方、转头看副驾和两名乘员坐着变形。仪表读原车状态，转头与陆地转向分开。飞行时按住左 Alt 环顾。

`src/main/resources/assets/newearth/scout/` 随模组打包。`scout.bin.gz` 包含车型与飞行形态的网格和姿态帧，`pivot.dat` 包含同步的座位轨迹与碰撞范围，调整变形动作时两者需要配套更新。`wreck.bin.gz` 用于渲染土星残骸和可取出的核心。

### 重型远征车构想

[六轮方案](https://app.notion.com/p/43d19173c10d81f3be6bf93e4afc44e4)单独面向地面远征。外部车辆实体承载四座驾驶室，后舱允许玩家行走和搭建。设想共用一个内舱维度，按车辆编号分配隔离空间。舱内有人不能收车，区块卸载、收车和跨星球携带均保留舱内建筑与库存。该方案尚未实现，飞行升级只属于轻型车。

## 基地与轨道设备

[十种设备的摆放、接线与操作](items/README.md#基地与轨道设备)见物品与制造。构建时从 ExtraPlanets 源码编译辐射读数所需的 `IStatsCapability` 接口，运行时由原模组提供。设备可在现有世界制作和使用。

## 最终能源核心

手持、掉落物和展示框共用双面金属框，背包使用同一边框的正面图。透明星尘每秒最多重绘 30 次，已有核心无需重新制作。显卡不支持所需渲染功能时沿用原物品贴图。

`src/main/resources/assets/newearth/energy_core/` 由构建直接打包。`dust.bin` 存储粒子初始参数，`flow` 和 `light` 两组着色器生成星尘动画。`bezel.bin` 是边框网格，`bezel_ui.bin` 是配套的 512×512 RGBA 图标，修改边框时两者需同步更新。

## 终章配乐

`src/main/resources/assets/newearth/sounds/music/` 存放字幕曲和探索曲，由构建直接打包，[播放时机](dimension/README.md#配乐)见终章维度。曲子为本项目原创，乐器录音来自 Versilian Studios 的 [VSCO 2 Community Edition](https://github.com/sgossner/VSCO-2-CE)（CC0），其中管风琴由 Ivy Audio 的 Simon Dalzell 录制。

## 火箭模型

### 七阶火箭外观

七阶内置[冰蓝星舰](rocket/pack/assets/newearth/models/rocket)，背包、手持和发射台共用同一套模型。原始模型高 30 格，构建时从资源包目录直接取用 OBJ 和 MTL，游戏内等比缩放到 15 格。已安装旧版附加模组的玩家请在「选项 → 资源包」中停用 `Starship-Energy-T7`，以免它覆盖发射台上的尺寸。

### 九阶和十阶火箭外观

基地设备、装配站和羊毛制造机的方块贴图以 Galacticraft Legacy 的机器贴图为底重绘。原贴图 Copyright (c) 2022 Team Galacticraft，采用 [MIT 许可](../../dependencies/Galacticraft-Legacy/LICENSE)。

[发现号机身](src/main/resources/assets/newearth/models/discovery.obj)改编自史密森尼国家航空航天博物馆的 [Discovery OV-103（A20120325000，CC0）](https://3d.si.edu/object/3d/orbiter-space-shuttle-ov-103-discovery:d8c636ce-4ebc-11ea-b77f-2e728ce88125)。以馆方[外部扫描模型](https://smithsonian-open-access.s3.amazonaws.com/3d/d8c636ce-4ebc-11ea-b77f-2e728ce88125/resources/Orbiter_Space_Shuttle_OV-103_Discovery-150k-4096.glb)为基础简化机身，重制起落架、轮舱门和两套引擎。[九阶涂装](src/main/resources/assets/newearth/textures/items/tier9_rocket.png)配三联等离子喷口，[十阶涂装](src/main/resources/assets/newearth/textures/items/tier10_rocket.png)配黑洞引擎。构建直接打包 OBJ、同名 MTL 和贴图，无需 Blender 或原始扫描文件。

七、九、十阶手持沿用 GC 原版火箭的第一、第三人称姿势。旧存档中的火箭直接显示新外观，无需回收重放。关闭 GC 飞船粒子会隐藏光弧和尾焰。

### 可选的七阶外观资源包

仅在需要自定义七阶世界模型时安装 NewEarth Rocket Models。启用后发射台使用资源包的原始尺寸，背包和手持仍显示内置冰蓝星舰。服务端无需安装这个附加模组。

1. 将 `NewEarth-RocketModels-1.0.0.jar` 放在已有 NewEarth 的客户端 `mods/`，启动游戏。
2. 把 `Starship-Energy-T7.zip` 解压到 `resourcepacks/Starship-Energy-T7/`，确保该目录直接包含 `pack.mcmeta` 和 `assets/`。在「选项 → 资源包」启用它。只查看外观也可直接使用 ZIP，两种形式选一种。
3. 用原来的七阶火箭放上发射台。要切换模型，打开资源包内的 `assets/newearth/models/rocket/`，替换 `tier7.obj` 和同目录的材质文件。OBJ 的 `mtllib` 行须指向实际文件名。回到游戏按 **F3 + T** 重载，停用资源包可恢复原外观。

[未来能量示例](rocket/pack/assets/newearth/models/rocket) 使用静态冰蓝材质。工业重装版 [starship.obj](src/main/resources/assets/newearth/models/starship.obj) 和 [starship.mtl](src/main/resources/assets/newearth/models/starship.mtl) 也可使用，只需把 OBJ 副本改名为 `tier7.obj`，保留 `starship.mtl` 原名。两版均高 30 格、船体直径 5 格、尾翼宽约 9.44 格。

自定义资源包的 OBJ 以底部中心为原点，Y 轴向上，1 单位为 1 格。使用三角面或四边面、正索引、MTL 纯色 `Kd`，无需特定部件名。附加模组不支持贴图材质和自发光。

沿用 NewEarth 的 JDK 8 和 `NEWEARTH_JAVA_HOME` 环境。在仓库根目录执行以下命令，首次需先生成 GalaxySpace 开发依赖。第二条命令验证资源重载并将客户端 JAR 和资源包 ZIP 输出到 `build/libs/`。

```powershell
.\dependencies\GalaxySpace\gradlew.bat -p dependencies/GalaxySpace deobfGSJar
.\dependencies\GalaxySpace\gradlew.bat -p project/NewEarth rocketClient
```

## 主世界生成

主世界由模组接管原版生物群系生成：原点是一座主岛，海面随机散布小岛，并按 800 格网格生成少量大岛；主岛和每座大岛各放置一座村庄，原版村庄只允许落在四周无水的陆地上。参数见 `config/newearth-worldgen.cfg`，关闭后恢复原版生成；已生成区块不重新计算。
