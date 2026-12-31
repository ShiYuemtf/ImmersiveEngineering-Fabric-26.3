# 沉浸工程 · Fabric 26.3

这是 [Immersive Engineering](https://github.com/BluSunrize/ImmersiveEngineering) 的非官方部分移植。当前版本 **1.0.0**，目标环境为 Minecraft **26.3**、Java **25**、Fabric Loader **0.20.1** 和 Fabric API **0.167.0+26.3**。无需 Forge Config API Port。

本仓库包含 Fabric 实现、资源转换工具、构建脚本和测试代码。上游源码与素材、成品 JAR、游戏存档、历史测试快照和依赖缓存不随仓库提供。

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

`gradle-e.ps1` 使用本机 JDK 25（默认 `C:\Program Files\Java\latest\jdk-25`）和 PATH 中的 Python 3.11。脚本从 `upstream` 的同级目录读取 `.tools\gradle-9.9.3` 和 `.gradle-home`，并把临时文件放在 E 盘。脚本默认离线运行，新环境需要预先准备 Gradle、Loom、Minecraft 26.3 和 Fabric 依赖缓存，具体版本见 [gradle.properties](gradle.properties)。

```powershell
.\gradle-e.ps1 build classpathFile
python -B tools/package_local.py
```

校验后的本地安装文件位于 `dist/mods/`，校验值写入 `dist/SHA256SUMS.txt`。

## 测试

```powershell
.\gradle-e.ps1 runServer -PgameTests -Pendurance
```

去掉 `-Pendurance` 可运行短测。报告位于 `build/test-server/reports/gametests.xml`。旧档回归和性能对比还需要本机保留的历史快照与旧版成品；请勿在存有这些快照的工作区执行 `clean`。测试结束后重新执行生产构建再打包。

## 来源与署名

上游版本：[BluSunrize/ImmersiveEngineering @ 75a27f0](https://github.com/BluSunrize/ImmersiveEngineering/tree/75a27f03e4243544243567e8d5c38d336f4f10f4)。上游代码与资源的权利归 BluSunrize、malte0811、Damien A.W. Hazard 及其他原作者所有。参见[上游许可](https://github.com/BluSunrize/ImmersiveEngineering/blob/75a27f03e4243544243567e8d5c38d336f4f10f4/LICENSE)和[资源署名](https://github.com/BluSunrize/ImmersiveEngineering/blob/75a27f03e4243544243567e8d5c38d336f4f10f4/README.md#asset-credits)。本项目用于本地开发与测试，未经许可请勿再分发上游源码、资源或含有这些内容的成品。
