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

## 七阶火箭外观

可选客户端模组 NewEarth Rocket Models 只替换世界里的七阶火箭外观，保留背包和手持模型、碰撞箱、座位、尾焰位置及飞行逻辑。服务端无需安装。

1. 将 `NewEarth-RocketModels-1.0.0.jar` 放在已有 NewEarth 的客户端 `mods/`，启动游戏。
2. 把 `Starship-Energy-T7.zip` 解压到 `resourcepacks/Starship-Energy-T7/`，确保该目录直接包含 `pack.mcmeta` 和 `assets/`。在「选项 → 资源包」启用它。只查看外观也可直接使用 ZIP，两种形式选一种。
3. 用原来的七阶火箭放上发射台。要切换模型，打开资源包内的 `assets/newearth/models/rocket/`，替换 `tier7.obj` 和同目录的材质文件。OBJ 的 `mtllib` 行须指向实际文件名。回到游戏按 **F3 + T** 重载，停用资源包可恢复原外观。

[未来能量示例](rocket/pack/assets/newearth/models/rocket) 使用静态冰蓝材质。工业重装版 [starship.obj](src/main/resources/assets/newearth/models/starship.obj) 和 [starship.mtl](src/main/resources/assets/newearth/models/starship.mtl) 也可使用，只需把 OBJ 副本改名为 `tier7.obj`，保留 `starship.mtl` 原名。两版均高 30 格、船体直径 5 格、尾翼宽约 9.44 格。

模型以底部中心为原点，Y 轴向上，1 单位为 1 格。使用三角面或四边面、正索引、MTL 纯色 `Kd`，无需特定部件名。贴图材质和自发光不在支持范围内。

沿用 NewEarth 的 JDK 8 和 `NEWEARTH_JAVA_HOME` 环境。在仓库根目录执行以下命令，首次需先生成 GalaxySpace 开发依赖。第二条命令验证资源重载并将客户端 JAR 和资源包 ZIP 输出到 `build/libs/`。

```powershell
.\dependencies\GalaxySpace\gradlew.bat -p dependencies/GalaxySpace deobfGSJar
.\dependencies\GalaxySpace\gradlew.bat -p project/NewEarth rocketClient
```

## 主世界生成

主世界由模组接管原版生物群系生成：原点是一座主岛，海面随机散布小岛，并按 800 格网格生成少量大岛；主岛和每座大岛各放置一座村庄，原版村庄只允许落在四周无水的陆地上。参数见 `config/newearth-worldgen.cfg`，关闭后恢复原版生成；已生成区块不重新计算。

## 开发内容

- [服务端无人暂停](server/README.md)：独立服务端包，空服等待、进服恢复，客户端不安装。
- [物品与制造](items/README.md)：当前功能与未完成事项。
- [制造路线](items/route-manuscript.md)：后续图纸、制造与引擎设计。
- [EP 内容清单](items/ep-content-inventory.md)：物品与设备取舍。
- [终章维度](dimension/README.md)：景观、世界生成与结尾演出。
- [版本说明](RELEASES.md)。
