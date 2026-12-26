# KubeCurios VFX 试玩对照样例

这是独立的手动测试与脚本对照样例（适用于 KubeCurios `1.5.0` 及以上版本），不属于模组 JAR。相关接口与渲染说明见[统一数学驱动高级 VFX](../../docs/wiki/Scripting-API.md#统一数学驱动高级-vfx150-起)与[佩戴数学特效与 3D 挂件](../../docs/wiki/Wearable-Appearance.md#佩戴数学特效与-3d-挂件150-起)。

## 目录内容

| 路径 | 用途 |
| --- | --- |
| `kubejs/startup_scripts/vfx_demo.js` | 注册 `vfx_demo:celestial_halo`（「星轨圣环」），演示 `.curioVfx(...)` 绑定 `head` 骨骼的偏离头后上方、倾斜且绕自身中心自转的组合光环（`curve`、`star`、`ring`、`orbitTrail`、共面 `quad` PNG 符文与自转静态 `.glb` 八面体晶体）。 |
| `kubejs/startup_scripts/vfx_demo_celestial_halo.js` | 定义 `vfx_demo:celestial_halo` 的 `onActivate(ctx)` 主动技能演出，演示 `ctx.vfx()` 调用 `geometry`（地面法阵、连续螺旋 `orbitTrail`、共面 PNG 与头顶 `.glb`）、`shockwave`、16 格贴地 `radarScan`（含矿石/箱子/敌对生物穿墙 `highlight`）及脚下穿墙 `box` 线框。 |
| `kubejs/assets/vfx_demo/` | 客户端资源：`models/vfx/star_crystal.glb`（8 面八面体静态 `.glb`）、`textures/vfx/star_rune.png`（64×64 RGBA 透明底符文贴图）和 `lang/zh_cn.json`（槽位显示名「圣环」）。 |
| `datapack/` | 定义 `vfx_demo_halo` 槽位（`kubecurios:whitelist` 验证器，分配给 `minecraft:player`，格式兼容 MC `26.1.2`）。 |

## 安装方式

1. **脚本与客户端资源**：将 `examples/vfx-playtest/kubejs/` 合并复制到实例的 `kubejs/`（联机时服务端与客户端同步 `startup_scripts/`，客户端需包含 `assets/vfx_demo/`）。
2. **槽位数据包**：将 `examples/vfx-playtest/datapack/` 整个目录复制到测试世界的 `datapacks/`（可命名为 `vfx_demo_curios`，确保 `pack.mcmeta` 直接位于该目录下；单人世界在 `saves/<世界名>/datapacks/`，专用服在 `<level-name>/datapacks/`）。
3. **重启**：因包含物品注册、命名效果与数据包，安装或修改脚本后需完整重启游戏或服务端（仅替换 PNG 或 `.glb` 时客户端 `F3+T` 可重载）。

## 操作与预期

- 执行 `/give @s vfx_demo:celestial_halo` 获取「星轨圣环」。
- 打开 Curios 界面，将其放入 **圣环（`vfx_demo_halo`）** 功能槽。
- 按 `F5` 切至第三人称，确认头后上方显示倾斜、离头且绕自身中心旋转的数学星环、六芒星、3 条相位滞后拖尾、共面 PNG 符文与中心 `.glb` 八面体晶体（面对水面时不会被水体覆盖）。
- 按默认 **V** 键触发主动技能（冷却 5 秒），观察脚下星轨法阵、连续螺旋拖尾、头顶自转 `.glb` 晶体、3 环冲击波、16 格贴地雷达波（带矿石/箱子/敌对生物穿墙高亮）及脚下青色穿墙方块线框。
- 悬停饰品并按住 **Shift** 可查看说明；左上角战斗 HUD、物品格就绪边光与 5 秒原版冷却遮罩同步显示。
