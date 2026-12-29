# NewEarth

Minecraft 1.12.2 的 GC／GS／EP 整合附加模组，提供固定太阳系组合、阶段准入、星图调整、内容裁剪、七／九／十阶制造与终章维度。

## 构建与安装

旧 ForgeGradle 使用 JDK 8 调度，地形核心另需 JDK 25（设置 `NEWEARTH_JAVA_HOME`；Windows 可自动发现 Minecraft 的 java-runtime-epsilon）。仓库根目录执行：

```sh
python3 tools/build.py --target newearth
```

构建入口先从仓库内 GalaxySpace 源码生成开发依赖，再构建 NewEarth；两者共用已有 Gradle Wrapper。版本来自 `gradle.properties`，最终包位于根目录 `build/libs/`。客户端与服务端安装同版本 JAR，并同步根目录 `config/` 中的 EP 与 GS 配置。运行依赖 GC、GS 2.2.0、EP 0.8.0 及其依赖模组；新地形原型使用 Cleanroom + Java 25。

正式游玩阶段的存档兼容规则见[根 README](../../README.md#安装)。

配置属于整合包固定玩法，逐项维护；禁止用原版默认、旧备份或测试实例配置整份覆盖。实例调整需比较差异后合入正式配置。

抽屉取料、Inventory Tweaks、Disenchanter 和 AE2 专项检查不修改实例或存档。`NEWEARTH_RUNTIME_MODS` 指向实际模组目录；AE2 未装入实例时，可另设 `NEWEARTH_AE2_JAR` 指向官方 UEL v0.56.6 JAR。

```powershell
$env:NEWEARTH_RUNTIME_MODS = '<游戏实例>/mods'
.\dependencies\GalaxySpace\gradlew.bat -p project/NewEarth --offline drawerAutoRefillCheck drawerTransferCheck disenchanterCheck ae2Check
```

## 探索车

[制造、回收和驾驶方式](items/README.md#轻型探索车)见物品与制造。构建时从仓库内的 ExtraPlanets 源码编译 `IPowerable` 接口，游戏运行时由 ExtraPlanets 提供该接口。

`src/main/resources/assets/newearth/scout/` 随模组打包。`scout.bin.gz` 包含车型与飞行形态的网格和姿态帧，`pivot.dat` 包含同步的座位轨迹与碰撞范围，调整变形动作时两者需要配套更新。`wreck.bin.gz` 用于渲染土星残骸和可取出的核心。

## 基地与轨道设备

[九种设备的摆放、接线与操作](items/README.md#基地与轨道设备)见物品与制造。构建时从 ExtraPlanets 源码编译辐射读数所需的 `IStatsCapability` 接口，运行时由原模组提供。设备可在现有世界制作和使用。

## 最终能源核心

手持、掉落物和展示框共用双面金属框，背包使用同一边框的正面图。透明星尘按帧绘制，已有核心无需重新制作。显卡不支持所需渲染功能时沿用原物品贴图。

`src/main/resources/assets/newearth/energy_core/` 由构建直接打包。`dust.bin` 存储粒子初始参数，`flow` 和 `light` 两组着色器生成星尘动画。`bezel.bin` 是边框网格，`bezel_ui.bin` 是配套的 512×512 RGBA 图标，修改边框时两者需同步更新。

## 七阶火箭外观

七阶内置[冰蓝星舰](rocket/pack/assets/newearth/models/rocket)，背包、手持和发射台共用同一套模型。原始模型高 30 格，构建时从资源包目录直接取用 OBJ 和 MTL，游戏内等比缩放到 15 格。已安装旧版附加模组的玩家请在「选项 → 资源包」中停用 `Starship-Energy-T7`，以免它覆盖发射台上的尺寸。

### 九阶和十阶火箭外观

[发现号机身](src/main/resources/assets/newearth/models/discovery.obj)改编自史密森尼国家航空航天博物馆的 [Discovery OV-103（A20120325000，CC0）](https://3d.si.edu/object/3d/orbiter-space-shuttle-ov-103-discovery:d8c636ce-4ebc-11ea-b77f-2e728ce88125)。以馆方[外部扫描模型](https://smithsonian-open-access.s3.amazonaws.com/3d/d8c636ce-4ebc-11ea-b77f-2e728ce88125/resources/Orbiter_Space_Shuttle_OV-103_Discovery-150k-4096.glb)为基础简化机身，重制起落架、轮舱门和两套引擎。[九阶涂装](src/main/resources/assets/newearth/textures/items/tier9_rocket.png)配三联等离子喷口，[十阶涂装](src/main/resources/assets/newearth/textures/items/tier10_rocket.png)配黑洞引擎。构建直接打包 OBJ、同名 MTL 和贴图，无需 Blender 或原始扫描文件。

七、九、十阶手持沿用 GC 原版火箭的第一、第三人称姿势。旧存档中的火箭直接显示新外观，无需回收重放。关闭 GC 飞船粒子会隐藏光弧和尾焰。

## 可选的七阶外观资源包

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

## 开发内容

- [双环空间站](station/README.md) 提供独立的生存建站和创造参观模式。生存档从电梯基座和八区工程开始，竣工后可乘梯并运输货物。参观档直接进入已建成的地球站。普通客户端和服务器无需安装。

- [服务端无人暂停](server/README.md)：独立服务端包，空服等待、进服恢复，客户端不安装。
- [物品与制造](items/README.md)：当前功能与未完成事项。
- [制造路线](items/route-manuscript.md)：后续图纸、制造与引擎设计。
- [EP 内容清单](items/ep-content-inventory.md)：物品与设备取舍。
- [终章维度](dimension/README.md)：景观、世界生成与结尾演出。
- [版本说明](RELEASES.md)。
