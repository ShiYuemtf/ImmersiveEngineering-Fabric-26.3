# 沉浸工程 · Fabric 26.3

这是 [Immersive Engineering](https://github.com/BluSunrize/ImmersiveEngineering) 的非官方部分移植。当前版本 **1.0.2**，目标环境为 Minecraft **26.3**、Java **25**、Fabric Loader **0.20.1** 和 Fabric API **0.167.0+26.3**。无需 Forge Config API Port。

本仓库包含 Fabric 实现、资源转换工具、构建脚本和测试代码。上游源码与素材、成品 JAR、游戏存档、历史测试快照和依赖缓存不随仓库提供。

**1.0.2 机器动画修复**：校正搅拌轴和压榨活塞；工作时钟随停机暂停，压头、托台和装配台跟随配方进度。传送带红石锁定时显示静止带面。玻璃罩内显示生长中的作物，电弧炉完工时显示浇铸效果。

**1.0.1 修复农夫乐事联动**：支持 Farmer's Delight Refabricated `26.3-3.6.32+refabricated` 的 16 条园艺玻璃罩、粉碎机、发酵机、金属冲压机和压榨机配方。农夫乐事是可选模组。请用本版本源码构建，旧版 1.0.0 工具包不含这项修复。

## 玩法和存档

已实现电网、传送带、流体管道、矿脉及 19 种多方块结构。枪械、载具、部分设备和其他模组的接口尚未完整移植。具体玩法、配置和升级步骤见[移植说明](移植说明.md)。

不支持直接转换 NeoForge 世界。升级旧版 Fabric 世界前，请先备份整个世界和配置，在副本上验证。专用服务器已有自动化测试，但多人长期联机和整合包兼容性仍待验证。

## 本地构建

构建会从上一级目录读取上游的 `EnumMetals.java`、配置、模型、贴图及配方。请使用两个独立的 Git 仓库。在空的 E 盘工作目录中，按以下布局检出：

```powershell
git clone https://github.com/BluSunrize/ImmersiveEngineering.git upstream
git -C upstream checkout --detach 75a27f03e4243544243567e8d5c38d336f4f10f4
git clone https://github.com/ShiYuemtf/ImmersiveEngineering-Fabric-26.3.git upstream/fabric-26.3
Set-Location upstream/fabric-26.3
```

使用 Release 工具包时，执行前两条命令后，把 ZIP 中的 `fabric-26.3` 目录解压到 `upstream` 下，跳过第二个 `git clone`，再执行 `Set-Location`。工具包只包含生产构建所需的移植源码、工具和说明；运行下方开发测试需要完整仓库。

准备 JDK 25（设置 `JAVA_HOME`，或使用默认路径 `C:\Program Files\Java\latest\jdk-25`）、PATH 中的 Python 3.11 和 [Gradle 9.9.3](https://gradle.org/releases/)。将 Gradle 解压到与 `upstream` 同级的 `.tools\gradle-9.9.3`，例如 `E:\IE\.tools\gradle-9.9.3\bin\gradle.bat`。建议工作目录不含空格。依赖缓存 `.gradle-home` 和临时目录 `.tmp` 也会放在该 E 盘工作目录。

```powershell
# 新环境：允许 Gradle 联网获取缺少的依赖
.\gradle-e.ps1 -Online -PackageLocal

# 已有完整缓存时，仅需运行这条离线命令
.\gradle-e.ps1 -PackageLocal
```

校验后的本地安装文件位于 `dist/mods/`，校验值写入 `dist/SHA256SUMS.txt`。

## 测试

```powershell
.\gradle-e.ps1 runServer -PgameTests -Pendurance
```

如需验证农夫乐事联动，在 `build/fd-compat` 下放入自行取得的对应版本 JAR，再分别执行服务端测试和成品客户端测试：

```powershell
.\gradle-e.ps1 runServer -PgameTests '-PfarmersDelight=build/fd-compat/FarmersDelight-26.3-3.6.32.jar'
.\gradle-e.ps1 -PackageLocal
python -B tools/packaged_client.py --farmers-delight build/fd-compat/FarmersDelight-26.3-3.6.32.jar
```

联动测试使用 `build/test-farmers` 和 `build/packaged-farmers`。检查服务端加载、16 条配方投料与产出、中途保存恢复以及客户端配方同步。

成品动画复测：依次执行 `python -B tools/packaged_client.py --animation`，再分别加上 `detail`、`belts`、`angles` 参数。测试模组独立安装到 `build/animation`，写出逐刻画面和 `trace.csv`；各轮共用同一个测试实例，串行运行。

去掉 `-Pendurance` 可运行短测。报告位于 `build/test-server/reports/gametests.xml`。旧档回归和性能对比还需要本机保留的历史快照与旧版成品；请勿在存有这些快照的工作区执行 `clean`。测试结束后重新执行生产构建再打包。

## 来源与署名

上游版本：[BluSunrize/ImmersiveEngineering @ 75a27f0](https://github.com/BluSunrize/ImmersiveEngineering/tree/75a27f03e4243544243567e8d5c38d336f4f10f4)。上游代码与资源的权利归 BluSunrize、malte0811、Damien A.W. Hazard 及其他原作者所有。参见[上游许可](https://github.com/BluSunrize/ImmersiveEngineering/blob/75a27f03e4243544243567e8d5c38d336f4f10f4/LICENSE)和[资源署名](https://github.com/BluSunrize/ImmersiveEngineering/blob/75a27f03e4243544243567e8d5c38d336f4f10f4/README.md#asset-credits)。本项目用于本地开发与测试，未经许可请勿再分发上游源码、资源或含有这些内容的成品。
