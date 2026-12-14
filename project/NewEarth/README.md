# NewEarth

Minecraft 1.12.2 的 GC／GS／EP 整合附加模组，提供固定太阳系组合、阶段准入、星图调整、内容裁剪、七／九／十阶制造与终章维度。

## 构建与安装

旧 ForgeGradle 使用 JDK 8 调度，地形核心另需 JDK 25（设置 `NEWEARTH_JAVA_HOME`；Windows 可自动发现 Minecraft 的 java-runtime-epsilon）。仓库根目录执行：

```sh
python3 tools/build.py --target newearth
```

构建入口先从仓库内 GalaxySpace 源码生成开发依赖，再构建 NewEarth；两者共用已有 Gradle Wrapper。版本来自 `gradle.properties`，最终包位于根目录 `build/libs/`。客户端与服务端安装同版本 JAR，并同步根目录 `config/` 中的 EP 与 GS 配置。运行依赖 GC、GS 2.2.0、EP 0.8.0 及其依赖模组；新地形原型使用 Cleanroom + Java 25。

正式游玩阶段的存档兼容规则见[根 README](../../README.md#安装)。

星舰飞船模型 [starship.obj](src/main/resources/assets/newearth/models/starship.obj) 与材质 [starship.mtl](src/main/resources/assets/newearth/models/starship.mtl) 随模组打包，供 Forge OBJ 加载器使用，尚未绑定游戏实体。模型仅包含飞船，以底部中心为原点，Y 轴向上，1 单位为 1 格。船体直径 5 格，高 30 格，含尾翼宽约 9.44 格。

船身在距底部 21 格处分色，上段为陶瓷白，主体为三段银灰装甲。骨架、窗框、底舱和发动机用石墨黑，装甲锁扣与翼面框架用铜金。舷窗、指示灯和喷口深处用冰蓝材质，无自发光效果。

船尾发动机分为两组，外圈 3 台真空型为 `RaptorVacuum`，中心 3 台海平面型为 `RaptorSeaLevel`。

配置属于整合包固定玩法，逐项维护；禁止用原版默认、旧备份或测试实例配置整份覆盖。实例调整需比较差异后合入正式配置。

抽屉取料、Inventory Tweaks、Disenchanter 和 AE2 专项检查不修改实例或存档。`NEWEARTH_RUNTIME_MODS` 指向实际模组目录；AE2 未装入实例时，可另设 `NEWEARTH_AE2_JAR` 指向官方 UEL v0.56.6 JAR。

```powershell
$env:NEWEARTH_RUNTIME_MODS = '<游戏实例>/mods'
.\dependencies\GalaxySpace\gradlew.bat -p project/NewEarth --offline drawerAutoRefillCheck drawerTransferCheck disenchanterCheck ae2Check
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
