# 脚本接口与属性运算

[返回首页](Home.md)

## 注册饰品

将脚本放入 `kubejs/startup_scripts/`。这里使用[自定义槽位示例](Slot-Data-and-Whitelist.md#定义和分配新槽位)中的 `ward_ring`。

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:ward_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .attribute('minecraft:max_health', 4, 'add_value')
    .onEquip(ctx => console.info(`装备 ${ctx.itemId()}，槽位 ${ctx.slot()}[${ctx.index()}]`))
    .onUnequip(ctx => console.info(`卸下 ${ctx.itemId()}，槽位 ${ctx.slot()}[${ctx.index()}]`))
    .displayName('守护戒指')
    .texture('minecraft:item/amethyst_shard')
})
```

`event.create` 的第一个参数是新物品 ID，第二个参数选择 `kubecurios:curio` 物品 Builder。饰品默认堆叠数为 1，可以通过普通物品 Builder 的 `.maxStackSize(...)` 修改。改动注册脚本、白名单或回调后需要重启。

| 方法 | 行为 |
|---|---|
| `.slot(slotId)` | 将当前饰品加入指定槽位的白名单。至少声明一个槽位，可以链式声明多个。槽位 ID 使用 `ring` 这样的字符串。 |
| `.distinctBySlot()` | 可选开关（1.4.0 起）：将命名脚本与动态属性从默认「按物品 ID 全局去重」改为「按 `(物品 ID, 槽位类型)` 去重」。同一槽位类型内仍只触发一次，不同槽位类型可各自生效；冷却、佩戴时长、技能轮盘与 HUD 仍按物品 ID 共享。 |
| `.attribute(attributeId, amount, operation)` | 为已声明的槽位（含通用 `curio` 槽位）添加一项装备属性，可以多次调用。 |
| `.onHurtCommand(command, cooldownTicks[, executor][, chancePercent])` | 受攻击并损失生命后按概率执行一条命令。默认执行者为佩戴者，概率为 100%。 |
| `.hostileDetectionRangePercent(percent)` | 调整敌对怪物察觉佩戴者的距离。`-40` 表示把原版察觉距离乘 `0.6`。 |
| `.provokeNeutralMobs(radius)` | 持续激怒半径内可攻击佩戴者的中立生物。`0` 关闭效果。 |
| `.ignoreHostileMob(typeOrTag)` | 让指定类型的敌对生物跳过对佩戴者的主动寻敌。支持实体类型 ID 和 `#` 实体类型标签，可以多次调用。 |
| `.onActiveCommand(command, cooldownTicks)` | 按主动技能键时，以佩戴者为执行者运行一条命令。 |
| `.activeSkillCooldown(cooldownTicks)` | 设置主动技能的冷却 tick 数。只写 `onActivate` 时默认为 `20`。 |
| `.incomingDamagePercent(percent)` | 调整受到的伤害。`-10` 表示减免 10%。 |
| `.outgoingDamagePercent(percent)` | 调整归属于佩戴者的伤害。`15` 表示提高 15%。 |
| `.incomingDamageTypePercent(typeOrTag, percent)` | 只调整匹配指定伤害类型或标签的受伤数值。 |
| `.armor(amount)` / `.armorToughness(amount)` | 按点数增减护甲或护甲韧性。 |
| `.hideAttribute()` | 隐藏自动生成的战斗和 Curios 属性提示。手写提示仍显示。 |
| `.holdTooltip(key, title, ...lines)` | 悬停时按住指定键展开一组说明。可以为同一件物品配置多组。 |
| `.dynamicTooltip(callback)` | 悬停时执行回调，在普通提示后绘制动态内容。 |
| `.holdDynamicTooltip(key, title, callback)` | 折叠时显示按键提示，按住对应键时执行回调。 |
| `.slotGlow(rgb[, mode])` | 为物品格绘制常亮、呼吸或主动技能就绪边光。 |
| `.slotBadge(provider[, rgb])` | 通过客户端回调绘制简短数字或文字角标。 |
| `.slotBar(provider, rgb)` | 通过客户端回调绘制 `0–1` 进度的充能条。 |
| `.hudDisplay()` | 让带主动技能、角标或充能条的饰品在佩戴时显示战斗 HUD 图标。默认关闭。 |
| `.script(id)` | 为饰品绑定一个在启动脚本顶层注册的命名效果。 |
| `.onHit(callback)` | 造成实际生命伤害后运行装备回调，包括有明确射手的投射物。 |
| `.onKill(callback)` | 归属于佩戴者的致死伤害完成死亡结算后运行装备回调。 |
| `.onFatalDamage(callback)` / `.onFatalDamage(cooldownTicks, callback)` | 佩戴者将死亡时运行装备回调，可返回 `CurioEffects.preventDeath(health)`。 |
| `.fatalDamageCooldown(ticks)` | 设置该饰品的免死冷却，适用于 Builder 和命名回调。默认 `6000` tick。 |
| `.fatalDamagePriority(priority)` | 设置该饰品的免死优先级。默认 `0`，整数越大越先尝试。同级按完整物品 ID 的字典序尝试。 |
| `.onEquip(callback)` | 注册服务端功能槽的装备回调。 |
| `.onUnequip(callback)` | 注册服务端功能槽的卸下回调。 |
| `.armorAppearance(part, equipmentAssetId)` | 用原版盔甲层显示饰品外观。部位可选 `head`、`chest`、`legs`、`feet`。 |
| `.itemAppearance(anchor, x, y, z, scale)` | 让 Curios 渲染层将物品模型挂在佩戴者的人形骨骼上。 |
| `.itemAppearance(anchor, modelId, x, y, z, scale)` | 追加一个独立模型挂件。可重复调用，每个挂件各自跟随指定骨骼；`modelId` 指向 `assets/<namespace>/items/` 下的客户端物品定义。 |
| `.curioVfx(callback)` | （1.5.0 起）为饰品声明佩戴期间的数学驱动 VFX、星轨拖尾、PNG 符文或静态 `.glb` 模型，直接绑定人形骨骼并由客户端从 Curios 同步槽位读取（零额外发包）。 |

外观和装备属性互相独立。原版材质、自定义贴图、挂点和显示规则见[饰品佩戴外观](Wearable-Appearance.md)。

## 统一数学驱动高级 VFX（1.5.0 起）

1.5.0 起提供纯 Java、零新增 Mixin、零自定义 GLSL/FBO 且兼容 Iris 光影的统一 VFX 系统，支持世界空间特效、佩戴骨骼特效、贴地地形雷达与穿墙线框。

### 入口与封装

- **全局绑定 `CuriosVfx`**（服务端主线程调用）：
  - `CuriosVfx.geometry(level, anchorOrPos, options)` — 组合多图层参数化几何。
  - `CuriosVfx.box(level, boxOrBlockPos, options)` / `CuriosVfx.blocks(level, posList, options)` — 单个方块/自定义 `AABB` 或批量方块（上限 `256`）的 12 棱线框与可选半透明填充，支持 `throughWalls: true`。
  - `CuriosVfx.terrainField(level, anchorOrPos, options)` — 统一体素暴露表面投影引擎（`mode: 'domain' | 'wave'`，`shape: 'circle' | 'sphere' | 'diamond' | 'box' | 'sector'`，可选 `radiusExpr`、`wallHeight`、`highlight`）。
  - `CuriosVfx.update(level, id, uniformsMap[, lerpSeconds])` / `CuriosVfx.remove(level, id)` — 按 `id` 平滑更新或提前移除特效（`lerpSeconds` 默认 `0.25`，范围 `[0, 60]`）。
  - 便捷预设：`CuriosVfx.magicCircle(...)`、`CuriosVfx.shockwave(...)`、`CuriosVfx.shieldDome(...)`、`CuriosVfx.radarScan(...)`。
- **回调句柄 `ctx.vfx()`**（在饰品服务端回调中调用）：绑定当前 `ctx` 与佩戴者世界；省略锚点时默认锚定 `ctx.entity()`，传入 `viewerOnly: true` 且未指定 `viewer` 时自动绑定 `ctx.entity()`（若非玩家或跨维度则静默返回 `0`，**绝不回退为广播**）。
- **声明式佩戴特效 `CurioBuilder.curioVfx(vfx => { ... })`**：支持 `vfx.geometry(opts)`、`vfx.magicCircle(opts)`、`vfx.trail(opts)`、`vfx.glb(opts)`，可通过 `bone` 绑定 `origin`、`head`、`body`、`left_arm`、`right_arm`、`left_leg`、`right_leg`；最多 `8` 组附件、合计最多 `16` 个图层，客户端零额外发包渲染。

### 支持的 8 种图层类型

所有图层均支持通用样式（`offset`、`rot`、`scaleExpr`/`scale`、`alphaExpr`/`alpha`、`widthExpr`/`width`、`color`、`coreColor`、`hueExpr`/`hue`、`colorMixExpr`/`colorMix`、`emissive`）。大多数数值属性同时接受短名与 `*Expr` 别名。

| 图层 `type` | 关键参数与上限 |
|---|---|
| `ring` | `radiusExpr`/`radius`、`spinExpr`/`spin`、`arcStart`、`arcEnd`、`samples`（`3–128`） |
| `polygon` / `star` | `points`（`3–24`）、`step`（`1..points-1`）、`radiusExpr`、`spinExpr` |
| `curve` | 极坐标 `rExpr`/`r`（沿 `theta`）或三维参数式 `xExpr`/`yExpr`/`zExpr`（沿 `u`）、`closed`、`samples`（`2–256`） |
| `dome` / `sphere` / `wall` | `radiusExpr`、`heightExpr`（用于 `wall`）、`rings`（`2–24`）、`segments`（`3–48`，`rings * segments <= 512`）、`fillAlpha`、`wireframe` |
| `orbitTrail`（别名 `orbit_trail`） | 解析相位滞后星轨：`count`（`1–64`）、`exposure`（`0.05–10.0` 秒）、`samples`（`4–48`，`count * samples <= 1536`）；支持极坐标（`radiusExpr`、`angleExpr`、`tiltX/Y/ZExpr`）或笛卡尔（`xExpr`/`yExpr`/`zExpr`） |
| `trail` | 实时运动历史丝带：`length`（`2–64`）、`minSpeed` |
| `quad` | PNG 贴图图层：`texture`（资源 `Identifier`）、`billboard`（`none`/`full`/`y`）、`sizeExpr`/`size`、`spinExpr`/`spin`；与水平环共面时设 `rot: [-90, 0, 0]` |
| `glb` | 静态 glTF 2.0（`.glb`）模型：`model`（资源 `Identifier`，硬上限 `10,000` 三角面，支持节点变换与内嵌 PNG）；动态旋转用 `rotExpr: [rx, ry, rz]` 或 `rotX/Y/ZExpr`（默认 `0`，不会重复叠加静态 `rot`） |

### `VfxExpr` 数学表达式引擎

- 零 GC 编译为扁平字节码，单条公式长度上限 `256` 字符、AST/指令上限 `128` 节点；非法语法在服务端直接报错拒绝，运行期 `NaN`/`Infinity` 自动归零。
- 运算符：`+` `-` `*` `/` `%` `^`（右结合幂）、一元 `-`、括号。
- 常量：`pi`、`tau`、`e`。
- 函数：`sin`、`cos`、`tan`、`abs`、`sqrt`、`pow`、`min`、`max`、`clamp`、`lerp`、`smoothstep`、`fract`、`floor`、`ceil`、`mod`、`hash(a, b)`、`itemData("key", fallback)`、`uniform("key", fallback)`。
- 变量：
  - 帧级：`t`、`p`（`0–1` 生命周期）、`worldTime`、`count`、`hp`、`maxHp`、`hpRatio`、`speed`、`vy`、`sneaking`、`inAir`、`swing`、`dist`、`camDist`。
  - 顶点/实例级：`u`、`theta`、`lag`、`i`。仅引用帧级变量的表达式会被编译期标记为 `perFrame`，每帧只求值一次。

### 上限、广播与隔离

- 世界活跃 VFX 上限 `256`、持续时长 `1–6000` tick（最长 5 分钟）、单特效最多 `16` 图层、`16` 个 Uniform；地形场半径 `(0, 48]`、单次高亮方块上限 `64`；批量方块线框上限 `256`。
- 未指定 `viewer` 且未开启 `viewerOnly` 时，按距离（`range` 默认且上限 `96.0` 格）与 `ChunkTrackingView` 广播；指定 `viewer` 或 `viewerOnly: true` 时若观察者无效、为空或跨维度则直接返回 `0`，绝不回退广播。
- 客户端在切换维度或登出时清空世界 VFX，在暂停或游戏刻冻结时暂停推进。

### Iris 光影兼容与渲染顺序

- 4 条自定义管线（`vfx_translucent`、`vfx_additive`、`vfx_through_wall`、`vfx_mesh_opaque`）均基于原版 `BEACON_BEAM_SNIPPET` 构造并映射到 Iris 的 `IrisProgram.BEACON_BEAM`（Iris `1.11.4+mc26.1.2` 对应 `ShaderKey.BEACON`）；无 Iris 时原生运行，若 Iris 拒绝注册则自动告警一次并回退原版 `RenderType`。
- `VFX_ADDITIVE` 使用 `(SRC_ALPHA, ONE, ZERO, ONE)` 混合（而非忽视 Alpha 的 `(ONE, ONE)`），保证 `alphaExpr`、淡入淡出和拖尾渐隐正常生效。
- 世界特效与世界内佩戴光环统一延后到 `RenderLevelStageEvent.AfterTranslucentBlocks`（水体/玻璃之后）按「不透明 → 半透明 → 叠加发光 → 穿墙」四桶排序提交，使用精确 `bufferSource.endBatch(rt)`（GUI 预览仍即时绘制）。
- 所有纯 VFX 渲染器在 `IrisCompat.isRenderingShadowPass()` 为 `true` 时直接跳过，避免在地面投下黑影。
- 开启光影包时自动应用衰减系数防止 Bloom 爆白（1.5.0 起外晕缩放 `0.34F`、自发光核缩放 `0.50F`）。

可运行的完整对照样例（含 `.curioVfx(...)` 头部光环、`ctx.vfx()` 主动技能组合、静态 `.glb` 与透明 PNG 符文）见 [VFX 试玩样例](../../examples/vfx-playtest/README.md)。

## 属性 ID 和运算方式

属性须存在于 Minecraft 的内置属性注册表。可填写 `minecraft:max_health`、`minecraft:armor`、`minecraft:attack_damage`、`minecraft:attack_speed` 或 `minecraft:movement_speed` 等 ID，也可填写模组注册的属性 ID。**实体需要拥有该属性实例**才会生效。`amount` 必须是有限数值，`operation` 使用下表中的小写字符串。

| 运算方式 | 运算规则 |
|---|---|
| `add_value` 或 `addition` | 固定加减。例如 `4` 给生命上限加 4。 |
| `add_multiplied_base` | 在固定加减后，以同一个中间值计算各项比例增量，再把这些增量相加。`0.10` 表示该中间值的 10%。 |
| `add_multiplied_total` | 在前两步之后，按每项的 `1 + amount` 依次相乘。`0.10` 表示乘 `1.10`。 |

例如某属性基础值为 20，先固定加 4，再加 10% 的中间值，最后乘 `1.25`，计算过程为 `24 → 26.4 → 33`。最终结果还受该属性自身的取值范围限制。

Curios 负责在功能槽生效时添加属性，失效时移除。两件同款饰品戴在不同格子时，各格的修饰符独立。详见[实测范围](Diagnostics-and-Verification.md#已验证的行为)。

## 穿脱回调

| `ctx` 方法 | 返回值 |
|---|---|
| `ctx.entity()` | 佩戴饰品的实体。 |
| `ctx.slot()` | 槽位 ID。 |
| `ctx.index()` | 槽位内的格子索引，从 `0` 开始。 |
| `ctx.itemId()` | 物品的完整注册 ID。卸下回调返回被卸下的物品。 |

回调跟随 Curios 的功能槽生命周期。玩家重连或槽位重新激活时也可能触发 `onEquip`，槽位停用时也可能触发 `onUnequip`。用 `.attribute(...)` 配置装备属性，让 Curios 处理叠加和移除。

## 内置战斗效果

以下示例使用[自定义槽位示例](Slot-Data-and-Whitelist.md#定义和分配新槽位)中的 `ward_ring` 槽。脚本只需填写命令和数值。

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:guardian_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .onHurtCommand('effect give @s minecraft:resistance 3 0 true', 200)
    .incomingDamagePercent(-10)
    .outgoingDamagePercent(15)
    .incomingDamageTypePercent('#minecraft:is_fire', -25)
    .armor(2)
    .armorToughness(1.5)
    .displayName('守卫戒指')
    .texture('minecraft:item/amethyst_shard')
})
```

### 受伤后执行命令

- `onHurtCommand` 在佩戴者被其他生物攻击、实际掉血且仍存活时触发。无攻击者的环境伤害、完全挡下的攻击和只消耗吸收生命的攻击不会触发。用它给予抗性时，抗性从这次伤害结算后开始生效。
- 每件饰品配置一条命令，可以省略开头的 `/`。第三参数填 `self` 或 `attacker`，默认 `self`。命令在所选实体的维度、位置和朝向执行，`@s` 是该实体。有明确射手的箭矢使用射手作为攻击者。
- 概率使用 `0` 到 `100` 的百分数，支持小数。可直接写 `.onHurtCommand(command, 200, 25)`，以佩戴者身份按 25% 概率触发。指定执行者时，概率放在第四个参数，例如 `.onHurtCommand(command, 200, 'attacker', 25)`。省略概率时默认 100%，`0` 会禁用触发。冷却就绪的每次有效受伤都会判定，判定成功才开始冷却。
- 命令按命令方块权限执行。正整数冷却以服务端 tick 计时，`200` 在 20 TPS 下是 10 秒。同一佩戴者的同款饰品共享冷却，取下重戴不会刷新。

例如，让攻击者获得 2 秒缓慢：

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:retaliation_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .onHurtCommand('effect give @s minecraft:slowness 2 0 true', 200, 'attacker')
})
```

### 带正负号的伤害与护甲

伤害接口使用百分数。`10` 乘 `1.10`，`-10` 乘 `0.90`，`-100` 将该阶段的伤害减至 `0`。`0` 清除对应规则，低于 `-100` 的数值无效。

- **受到的伤害**包括环境伤害。类型规则可以填写单个类型 ID，如 `minecraft:in_fire`，或 `#` 开头的类型标签，如 `#minecraft:is_fire`。全局受伤倍率、匹配的类型倍率与攻击者的增伤倍率相乘。例如全局减免 10% 和火焰减免 25% 叠加，火焰伤害乘 `0.90 × 0.75`，即总减免 32.5%。
- **造成的伤害**按造成伤害的生物归属计算，覆盖近战和有明确射手的箭矢。伤害倍率在护甲与抗性减免后、吸收生命扣减前应用。同一物品 ID 的伤害倍率只结算一次，不同物品的倍率相乘。
- **护甲和护甲韧性**使用点数，交给 Curios 的原生属性系统处理。可与其他属性一样按装备格叠加。要调整攻击伤害属性，可用 `.attribute('minecraft:attack_damage', 0.15, 'add_multiplied_total')`。

这些效果在声明过且启用的功能槽中生效。早期脚本的 `resistanceOnHurt` 和 `damageBonusPercent` 仍可运行，新脚本可用上面的通用接口。

### 自动工具提示

受伤减免和输出提升显示为蓝色，受伤提升和输出降低显示为红色。例如 `.incomingDamagePercent(10)` 显示红色的「受到的伤害提升10%」，`-10` 显示蓝色的「受到的伤害减免10%」。护甲和韧性通过 Curios 的常规属性提示显示。调用 `.hideAttribute()` 会隐藏这些自动属性行，手写的 `.tooltip(...)`、物品描述和实际效果都保留。命令效果的说明可以通过手写提示提供。

### 按键展开工具提示

在饰品 Builder 上用 `.holdTooltip(key, title, ...lines)` 添加说明。`title` 是折叠时显示在「按住 … 查看」后面的文字，后续参数是展开后的正文，每个参数一行。两者都接受字符串和带颜色或翻译的文本组件。

```js
event.create('kubejs:twisted_ring', 'kubecurios:curio')
  .slot('ward_ring')
  .holdTooltip('shift', '详情', '受到攻击时可触发护盾。', '冷却时间为 10 秒。')
  .holdTooltip('ctrl', '消耗', '每次触发消耗 1 点耐久。')
  .holdTooltip('g', '材料', '用紫水晶与铜合成。')
```

- `shift`、`ctrl`、`alt` 的左右键均可。普通按键可写 `g`、`f8` 或完整名 `key.keyboard.g`。可用 `key.mouse.middle`、`key.mouse.4` 等鼠标键。未识别的键会在客户端日志中记录并跳过该组。
- 悬停时按住对应键即可展开，松开即收起。可以同时展开多组。按键采用单键检测，界面的原有快捷键同时有效。
- 普通工具提示照常显示。`.hideAttribute()` 只影响自动属性行，按键分组依然显示。展开内容是说明文字，实际效果仍由对应的 Builder 或命名脚本配置。

### 动态工具提示

把 `.dynamicTooltip(ctx => { ... })` 和 `.holdDynamicTooltip(key, title, ctx => { ... })` 写在启动脚本的饰品注册链上。客户端在本地玩家悬停时调用它们。显示顺序为普通提示、常驻动态提示、按注册顺序排列的折叠区块。折叠区块可以混用 `.holdTooltip(...)` 和 `.holdDynamicTooltip(...)`。回调应只读取状态和排版。单个回调异常时，保留其他区块，同一物品的同一异常在一次联机或单人会话内只记录一次。

| 接口 | 行为 |
|---|---|
| `ctx.line(text)` / `ctx.blank()` | 追加字符串或文本组件，或追加空行。 |
| `ctx.stat(label, value[, color])` | 灰色标签和彩色数值。颜色可填 `gold`、`red`、`aqua` 等，默认白色，非法值回退到白色。 |
| `ctx.bar(label, current, max, segments)` | 绘制绿灰文本进度条和百分比。比例限制在 `0–100%`，无有效上限时显示 `0%`，段数限制在 `1–64`。 |
| `ctx.lines()` | 当前提示的可变 `List<Component>`，可插入或替换已有行。 |
| `ctx.stack()` / `ctx.player()` | 悬停物品栈的副本、当前本地玩家。请将玩家对象用作只读查询。 |
| `ctx.equipped()` | 当前玩家的启用功能格里是否佩戴同一物品 ID（只要佩戴着同款，背包里的同款副本也会看到 `true`）。外观格不参与。 |
| `ctx.slot()` / `ctx.slotIndex()` | （1.4.0 起）仅对当前处于启用功能格的**这一件物品实例**返回槽位 ID 和格子索引；背包中的同款副本、箱子或未佩戴状态下分别返回 `null` 和 `-1`。按槽位分支展示时应直接判断 `ctx.slot() != null`。 |
| `ctx.getInt(key, fallback)` / `ctx.getDouble(key, fallback)` | 从物品的 `minecraft:custom_data` 根读取数值，缺失或类型不符时返回默认值。 |
| `ctx.getString(key, fallback)` / `ctx.getBoolean(key, fallback)` | 从同一组件读取字符串或布尔值，缺失或类型不符时返回默认值。 |
| `ctx.onCooldown()` / `ctx.cooldownTicks()` / `ctx.cooldownSeconds()` | V 键主动技能是否处于冷却、剩余 tick、剩余秒数（可带小数）。就绪或没有同步数据时返回 `false` 或 `0`。 |
| `ctx.onFatalDamageCooldown()` / `ctx.fatalDamageCooldownTicks()` / `ctx.fatalDamageCooldownSeconds()` | 此物品免死冷却状态、剩余 tick、剩余秒数。玩家登录、重生及冷却变化时同步，客户端本地推进计时。 |
| `ctx.cooldownProgress()` | 主动技能的剩余冷却比例，从 `1` 降到 `0`。 |
| `ctx.wearTicks()` / `ctx.wearSeconds()` | 当前玩家佩戴该物品 ID 的累计 tick、累计整秒。同款佩戴去重，卸下暂停，重戴续计。服务器在穿脱、登录和重生时同步起点，佩戴期间客户端按游戏时间更新显示。 |
| `ctx.shift()` / `ctx.ctrl()` / `ctx.alt()` / `ctx.isKeyDown(key)` | 查询当前按键状态，键名沿用 `.holdTooltip(...)`。 |
| `ctx.advanced()` | 原版高级工具提示是否启用（`F3+H`）。 |

将下面的试用脚本放入 `kubejs/startup_scripts/`，在已配置 [`ward_ring` 功能槽](Slot-Data-and-Whitelist.md#定义和分配新槽位)的世界重启后，用 `/give @s kubejs:status_ring` 获取。佩戴后按 **V** 触发五秒冷却，再悬停查看冷却。按住 **Shift** 查看累计佩戴时长。

```js
StartupEvents.registry('item', event => {
  const DataComponents = Java.loadClass('net.minecraft.core.component.DataComponents')
  const CustomData = Java.loadClass('net.minecraft.world.item.component.CustomData')
  const CompoundTag = Java.loadClass('net.minecraft.nbt.CompoundTag')
  const data = new CompoundTag()
  data.putInt('charge', 6)
  data.putInt('max_charge', 10)
  data.putString('rune', '琥珀')

  event.create('kubejs:status_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .displayName('琥珀戒指')
    .texture('minecraft:item/amethyst_shard')
    .component(DataComponents.CUSTOM_DATA, CustomData.of(data))
    .onActiveCommand('effect give @s minecraft:resistance 2 0 true', 100)
    .dynamicTooltip(ctx => {
      ctx.stat('符文', ctx.getString('rune', '无'), 'gold')
      ctx.bar('充能', ctx.getInt('charge', 0), ctx.getInt('max_charge', 10), 10)
      ctx.stat('主动技能', ctx.onCooldown() ? `${ctx.cooldownSeconds().toFixed(1)} 秒` : '就绪',
        ctx.onCooldown() ? 'red' : 'aqua')
    })
    .holdDynamicTooltip('shift', '佩戴记录', ctx => {
      ctx.stat('状态', ctx.equipped() ? '已佩戴' : '未佩戴', 'aqua')
      ctx.stat('累计时长', `${ctx.wearSeconds()} 秒`, 'gold')
    })
})
```

## 光束和物品格视觉效果

KubeCurios 1.3.0 起提供下列接口。它们只显示画面，不造成伤害，不改变装备、冷却或原版发光效果。

### 3D 光束

在**服务端主线程**的事件或饰品回调中调用：

- `CuriosUtils.spawnBeam(level, start, end, rgb, radius, ticks[, options])`：`level` 是 `ServerLevel`，两个坐标是 `Vec3`。饰品回调也可用 `ctx.spawnBeam(start, end, rgb, radius, ticks[, options])`，默认使用佩戴者世界。
- `CuriosUtils.spawnEntityBeam(from, to, rgb, radius, ticks[, options])` 或 `ctx.spawnEntityBeam(...)`：两端跟随同一维度内的实体，默认连接它们身体中点。客户端用插值更新位置，找不到实体时保留最后已知位置（若从未追踪，则用发包时的坐标）。
- 默认发送给离线段最近点 64 格以内、且追踪该处区块的玩家。`options.viewer` 可指定一名同维度服务端玩家，指定后不广播。两种方法均返回收到发包请求的兼容客户端数量。光束只发一次启动消息；首包之后由客户端更新，切维度或登出清除。若后续实体相距超过 256 格，暂不绘制。

| `options` 字段 | 含义 |
|---|---|
| `coreColor` | 内核 RGB，默认 `0xffffff`。主参数 `rgb` 是外层光晕 RGB。 |
| `fadeInTicks` / `fadeOutTicks` | 非负整数，合计不超过持续时间。默认分别取 `min(3, floor(ticks/4))`、`min(6, floor(ticks/3))`。填 `0` 关闭对应淡入或淡出。 |
| `startYOffset` / `endYOffset` | 跟踪端点的垂直偏移，以格为单位，从实体脚底计算。不影响纯坐标端点。 |
| `startEntity` / `endEntity` | 用于坐标版，指定其中一端或两端改为跟踪实体；相应坐标被该实体位置取代。 |
| `viewer` | 仅发送给这一名 `ServerPlayer`。同维度但未追踪端点的客户端仍可使用发包时的位置。 |

`radius` 为 `(0, 4]` 格，持续时间为 `1–1200` tick，初始端点必须在 256 格内且不重合。光束使用原版信标贴图和渲染类型，通过 NeoForge 的几何提交事件进入原版渲染阶段。不使用附加着色器或离屏缓冲；具体光影包的视觉表现需实测。

### 物品格装饰

- `.slotGlow(rgb[, mode])`：默认 `pulse`（呼吸边光）；`solid` 常亮；`ready` 只在饰品具有主动技能且冷却结束时呼吸闪亮。`ready` 本身不代表物品已佩戴或能立刻发动。
- `.slotBadge(ctx => value[, rgb])`：绘制顶角的简短文字、数字或文本组件；默认白色，`null`、空文本或数值 `0` 隐藏。长内容会截短。
- `.slotBar(ctx => progress, rgb)`：绘制槽底进度条；负值、`NaN` 或空值隐藏，`0–1` 表示充能比例，大于 `1` 按 `1` 绘制。原版耐久条出现时会将自定义条上移。装饰由 NeoForge 物品装饰器绘制，不替代原版冷却遮罩。

两种 provider 接收 `CurioSlotContext`。与动态 Tooltip 一样，可用 `stack()`（副本）、`player()`（只读查询）、`equipped()`、`slot()`、`slotIndex()`（1.4.0 起）、`onCooldown()`、`cooldownProgress()`、`cooldownTicks()`，以及 `getInt/getDouble/getString/getBoolean(key, fallback)`。注意 `ctx.equipped()` 判断玩家是否已佩戴此类饰品，而 `ctx.slot()` / `ctx.slotIndex()` 仅对当前处于激活功能格的这件物品实例返回槽位（背包中的同款副本 `ctx.slot()` 为 `null`、`ctx.slotIndex()` 为 `-1`）；按槽位分支展示时应直接判断 `ctx.slot() != null`。`clientTick()` 为当前会话的本地客户端 tick 计数。回调可在每帧运行，只适合快速读取和展示；不要在回调中扣资源或执行命令。只有使用 NeoForge 物品装饰器的界面才显示这些效果。

### 战斗 HUD

从 1.3.2 起，可在物品注册链上追加 `.hudDisplay()`。当前佩戴在启用功能格中的饰品如果配置了主动技能、`.slotBadge(...)` 或 `.slotBar(...)`，就会显示在 HUD 中。同款只显示一枚，并沿用物品格的冷却遮罩和装饰。显示使用客户端已有的装备和冷却数据。

客户端配置文件 `config/kubecurios-client.toml` 默认将 HUD 放在左上角。`corner` 可选 `TOP_LEFT`、`TOP_RIGHT`、`BOTTOM_LEFT` 或 `BOTTOM_RIGHT`。将 `enabled` 改成 `false` 可以隐藏全部 HUD 图标。

```toml
[battleHud]
enabled = true
corner = "TOP_LEFT"
```

### 示例：光束戒指

把下面脚本放在 `kubejs/startup_scripts/`，在已经配置 [`ward_ring` 功能槽](Slot-Data-and-Whitelist.md#定义和分配新槽位)的世界重启并用 `/give @s kubejs:beam_ring` 获取。戴上后按 **V**，会产生只有佩戴者可见的光束。物品格的蓝色角标和充能条会继续显示；就绪边光在技能冷却期间隐藏，冷却结束后恢复。示例的能量值仅演示读取，不会因施放而消耗。

```js
CurioScripts.define('kubejs:beam_flash', {
  onActivate(ctx) {
    const player = ctx.entity()
    const Vec3 = Java.loadClass('net.minecraft.world.phys.Vec3')
    const start = new Vec3(player.getX(), player.getY() + 1, player.getZ())
    const end = start.add(3, 5, 0)
    ctx.spawnBeam(start, end, 0x40c0ff, 0.24, 30, {
      viewer: player, startEntity: player, startYOffset: 1,
      coreColor: 0xffffff, fadeInTicks: 3, fadeOutTicks: 8
    })
  }
})

StartupEvents.registry('item', event => {
  event.create('kubejs:beam_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .displayName('引光戒指')
    .texture('minecraft:item/amethyst_shard')
    .script('kubejs:beam_flash')
    .activeSkillCooldown(100)
    .hudDisplay()
    .slotGlow(0x40c0ff, 'ready')
    .slotBadge(ctx => ctx.getInt('energy', 3), 0x80deff)
    .slotBar(ctx => ctx.getInt('energy', 3) / 4, 0x40c0ff)
})
```

## 敌对怪物察觉距离

`.hostileDetectionRangePercent(-40)` 会把敌对怪物用于发现佩戴玩家的原版可见度乘 `0.6`。正数增加，`0` 清除该物品的设置。下蹲、隐身和怪物头颅等原版修正继续生效。同一玩家佩戴多件同款只算一次，不同物品的倍率相乘。外观格和停用格不参与结算。

生效范围是使用原版可见度来判断距离的敌对怪物。一般的原版目标检查保留两格的距离下限，所以 `-100` 仍可能在近处被发现。视线、AI 候选搜索范围、已锁定目标和自定义寻敌逻辑仍由怪物决定。

## 生物仇恨

在注册饰品时可以叠加下面的佩戴效果。示例需要已定义并分配的 `ward_ring` 槽位。

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:provocation_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .provokeNeutralMobs(12)

  event.create('kubejs:truce_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .ignoreHostileMob('minecraft:zombie')
    .ignoreHostileMob('#minecraft:skeletons')
})
```

- `provokeNeutralMobs` 接受 `0–128` 格的半径。每 10 个佩戴者 tick 扫描一次，以实体间的实际距离判断。多个启用功能格提供该效果时取最大半径。已驯服的生物和正在攻击其他目标的生物会被跳过。走出范围或卸下饰品会停止施加激怒，已有怒气和攻击目标由原版 AI 继续处理。
- `ignoreHostileMob` 合并所有启用功能格的类型与标签规则。排除作用于沿用原版可见度战斗判定的主动寻敌。已有攻击目标、怒气、受击反击和脚本显式设置的仇恨仍可生效。使用独立寻敌逻辑的 AI 可能继续主动选中佩戴者。
- 两种效果均生成工具提示，可用 `.hideAttribute()` 隐藏。

需要在事件中一次性修改指定生物时，可在服务端脚本调用全局 `CuriosUtils.setAggro(mob, target)` 和 `CuriosUtils.clearAggro(mob, target)`。在命名效果回调中也能调用 `ctx.setAggro(mob, target)` 和 `ctx.clearAggro(mob, target)`。例如，在 `onHurt(ctx)` 里调用 `ctx.clearAggro(ctx.attacker(), ctx.entity())`，尝试清掉攻击者对佩戴者的仇恨。

`mob` 是要修改的生物，`target` 是目标实体。调用须在服务端主线程，且两者处于同一维度。`setAggro` 在目标设置成功时返回 `true`。`clearAggro` 在清除至少一项匹配的目标或怒气状态时返回 `true`，对其他实体的仇恨会保留。清除后，生物仍可通过正常寻敌重新选中该目标。向回调方法传入空目标、在回调结束后调用或跨维度调用都会返回 `false`。

## 单玩家生物描边

KubeCurios 1.2.3 支持仅让指定玩家看见某个生物的彩色描边。它不设置原版发光标记、药水或队伍；若目标本来就在发光，仅指定观察者的描边颜色会被覆盖，清除后恢复原版颜色。目标必须是同维度的存活生物（包含其他玩家）；要给自己描边，需显式把自己指定为目标。观察者必须已经在客户端追踪该实体，描边不会为其额外加载区块或实体。

在服务端事件或饰品的服务端回调中使用：

| 接口 | 行为 |
|---|---|
| `CuriosUtils.setEntityGlow(viewer, target, rgbColor, durationTicks[, sourceKey])` | 给一名玩家设置指定生物的描边。颜色传 `0xRRGGBB`，例如红色 `0xff0000`；`durationTicks <= 0` 不自动按时间到期。设置成功返回 `true`。 |
| `CuriosUtils.clearEntityGlow(viewer, target[, sourceKey])` | 清除同一观察者、同一目标和同一来源的描边。未传 `sourceKey` 只清默认来源。实际删除返回 `true`。 |
| `CuriosUtils.clearAllEntityGlow(viewer)` | 清除该观察者的全部自定义描边，包括其他来源和饰品扫描。持续扫描的脚本可在下一次扫描时重新注册。实际删除返回 `true`。 |
| `ctx.glowNearbyHostiles(radius, rgbColor)` | 在当前饰品回调里，按实际距离扫描佩戴者周围的原版 `Enemy` 类型，返回成功标记的目标数量。半径大于 `0`、至多 `128` 格。只支持服务端玩家佩戴者。 |

多个脚本给同一个目标描边时，用不同的 `sourceKey`（建议写成 `项目名:效果名`）。新建的来源优先显示；刷新已有来源不会改变顺序。最上层到期或被清除后会显示上一层。每位观察者最多记录 4096 个目标。切维度、登出或停服会清空，目标死亡、移除或换维度也会清除。

### 示例：16 格敌对生物探测戒指

将下列测试示例放进 `kubejs/startup_scripts/`，重启游戏和服务端。示例使用已定义并分配给玩家的 [`ward_ring` 槽](Slot-Data-and-Whitelist.md#定义和分配新槽位)。用 `/give @s kubejs:scout_ring` 获取，戴入功能格即可。高亮仅佩戴者可见，不要求视线通畅。

```js
CurioScripts.define('kubejs:scout_glow', {
  onTick(ctx) {
    ctx.glowNearbyHostiles(16, 0xff0000)
  }
})

StartupEvents.registry('item', event => {
  event.create('kubejs:scout_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .displayName('侦察戒指')
    .texture('minecraft:item/amethyst_shard')
    .script('kubejs:scout_glow')
})
```

`onTick` 每 20 个实体 tick 扫描一次；离开范围的目标在下一次扫描时清除。卸下、破碎或停用来源格时自动清除，不影响其他来源。没有继续刷新时，扫描标记在 25 tick 后到期。独立于饰品的 `CuriosUtils` 标记由调用方管理，不会因为卸下饰品而消失。

## 主动技能

进入游戏后按 **V** 激活饰品技能。可在「选项 → 控制 → 按键绑定 → KubeCurios」修改按键。每次按下会检查所有启用的功能格，同款物品只激活一次，不同物品各自结算冷却。

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:veil_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .hostileDetectionRangePercent(-40)
    .onActiveCommand('effect give @s minecraft:invisibility 5 0 true', 200)
})
```

`onActiveCommand` 在服务端以佩戴者为执行者、在其当前位置运行。使用命名效果时，可在 `CurioScripts.define` 中写 `onActivate(ctx)`，并用 `.activeSkillCooldown(200)` 设置冷却。同一件饰品同时声明命令与回调时，两者共用一次冷却，先运行命令。冷却从开始激活时计时，摘下重戴不会刷新；从 1.4.0 起，主动技能冷却也会跨死亡重生保留。活着且处于非旁观模式的玩家可以激活技能。

从 1.3.2 起，可在 `onActivate(ctx)` 中用 `ctx.setActiveSkillCooldown(ticks)` 覆盖本次激活的冷却，传入正整数 tick。成功时返回 `true`，冷却在回调结束后同步。`CuriosUtils.activeSkillCooldownDeadline(player, itemId)` 可在服务端读取该物品的冷却截止 tick，使用主世界的游戏时间。没有已记录的冷却时返回 `0`。已到期的记录仍可读取，判断是否在冷却时应与当前主世界游戏时间比较。

从 1.3.5 起，`ctx.resetActiveSkillCooldown()` 可重置当前回调来源饰品的主动技能冷却。服务端脚本也可以用 `CuriosUtils.resetActiveSkillCooldown(player, itemId)` 指定物品 ID。成功清除尚未结束的冷却时返回 `true`。客户端遮罩和 HUD 会立即同步，在 `onActivate` 中则随本次激活统一同步。回调版本要求佩戴者为玩家，且来源格仍启用并持有原物品栈。

主动技能冷却会在 Curios 槽位和普通物品栏中使用原版遮罩显示，同款饰品共享进度，重连后同步剩余时间。遮罩只用于显示主动技能，右键物品使用仍由原版自己的冷却判定。

也可以设置主动技能的剩余冷却。回调内使用 `ctx` 操作来源饰品，通用服务端脚本使用 `CuriosUtils` 指定玩家和物品 ID。

| 来源饰品 | 指定饰品 | 参数含义 |
|---|---|---|
| `ctx.setActiveSkillCooldownPercent(percent)` | `CuriosUtils.setActiveSkillCooldownPercent(player, itemId, percent)` | 当前总时长的剩余百分比。`50` 表示还剩一半，输入范围为 `0–100`。 |
| `ctx.setActiveSkillCooldownSeconds(seconds)` | `CuriosUtils.setActiveSkillCooldownSeconds(player, itemId, seconds)` | 直接设置剩余秒数，可用小数，向上换算为游戏 tick。若剩余值超过当前总时长，总时长也会扩展。 |

`0` 立即清除冷却。向就绪技能设置正值会开始计时，此时百分比以注册时的冷却时长为基准。`onActivate` 中用 `ctx.setActiveSkillCooldown(ticks)` 会覆盖本次冷却的总时长。只有实际改变剩余时间时，新方法才返回 `true` 并同步遮罩、HUD 和动态提示。激活回调内的修改随本次激活统一发包。

### 主动技能轮盘

关闭界面后，按住 **左 Alt** 打开快捷栏上方的半轮盘。滚轮在「全部饰品」和已佩戴的主动技能之间循环，每次显示选中项及其附近的几个选项。选中项在细弧顶部放大并亮起菱形框，名称显示在弧下。配置了 `slotGlow` 的饰品沿用其颜色，其余饰品使用按物品 ID 分配的主题色。同款饰品只列一次，冷却中的饰品也可选择。可以在 Minecraft 的按键设置里重新绑定「选择饰品主动技能」。

松开选择键后，按 **V** 发动已选技能。「全部饰品」为进入游戏时的默认选项，会依次发动所有就绪技能。单选时，服务端仍检查当前装备和冷却。若所选饰品卸下、停用或仍在冷却，本次请求不会发动其他饰品。选择保留到改选或退出世界。轮盘由客户端和服务端共同支持，旧服务端仍可使用原有的全部激活键。

察觉距离和主动技能的提示会随物品显示。`.hideAttribute()` 可隐藏这些自动提示，手写说明会保留。

## 命名脚本效果

在 `kubejs/startup_scripts/` 的文件顶层注册效果，物品 Builder 用 `.script(id)` 引用它。ID 使用完整的 `namespace:path`。定义与物品注册可以分开写，启动文件排序不影响绑定。每种物品可绑定一个效果，不同物品可以共用同一份定义。重启后应用脚本改动。

```js
const halfHealthBonus = 1.2

CurioScripts.define('mypack:blood_oath', {
  modifyOutgoingDamage(ctx) {
    const wearer = ctx.entity()
    if (wearer.getHealth() >= wearer.getMaxHealth() / 2) {
      return CurioEffects.multiplyDamage(halfHealthBonus)
    }
  },
  equipmentModifiers(ctx) {
    const wearer = ctx.entity()
    if (wearer.getHealth() < wearer.getMaxHealth() / 2 &&
        ctx.commandSucceeds('execute unless entity @s[tag=exhausted]')) {
      return CurioEffects.armor(4)
    }
  }
})

StartupEvents.registry('item', event => {
  event.create('blood_ring', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .script('mypack:blood_oath')
})
```

各回调均可选，在服务端对启用的功能格执行。一次事件或刷新中，同款物品只调用一次。

| 回调 | 时机与返回值 |
|---|---|
| `modifyOutgoingDamage` | 伤害结算前查询归属攻击者的饰品。返回 `CurioEffects.multiplyDamage(factor)` 或空值。 |
| `modifyIncomingDamage` | 伤害结算前查询受害者的饰品。支持环境伤害，返回值与输出回调相同。 |
| `onHurt` | 佩戴者被另一生物攻击、损失生命且存活后调用。 |
| `onHit` | 归属于佩戴者的攻击使其他生物损失生命后调用，包括有明确射手的投射物及致命命中。 |
| `onKill` | 致死伤害有明确的生物归属时，在死亡和掉落结算完后调用。保命成功、死亡被取消、无明确归属的环境伤害或自杀均跳过。 |
| `onFatalDamage` | 佩戴者的生命降到零且原版图腾没有救下它时调用。返回 `CurioEffects.preventDeath(health)` 恢复指定点数的生命并取消死亡，空值表示跳过。 |
| `equipmentModifiers` | 每 5 个实体 tick 刷新。返回 `CurioEffects.armor(amount)`、`CurioEffects.attribute(id, amount, operation)`、声明数组或空值。空值清除该脚本的临时属性。 |
| `onTick` | 每 20 个实体 tick 调用，可用于定期效果。 |
| `onActivate` | 玩家按主动技能键且饰品冷却就绪时执行。可返回 `CurioEffects.damageDurability(...)` 请求扣耐久。 |

`ctx.entity()` 和 `ctx.itemId()` 分别返回佩戴者和完整物品 ID。战斗回调还可以调用 `ctx.attacker()`、`ctx.target()` 和 `ctx.damageSource()`。无生物归属时 `ctx.attacker()` 为 `null`。伤害修改回调的 `ctx.damage()` 读取本次事件进入结算阶段时的数值，`onHit` 和 `onHurt` 的 `ctx.damage()` 读取实际生命伤害。脚本倍率在内置倍率之后相乘。

`ctx.commandSucceeds(command)` 以佩戴者的身份和位置静默提交一条命令，只能在当前回调内调用。命令即时执行时按成功状态返回，显式 `return 0` 也可以成功。解析失败、被拒绝或即时失败会返回 `false`。如果命令已入队，方法立即返回 `true`，后续结果按原版队列处理。读取刚排队命令的副作用需要等外层命令执行完毕。

临时属性使用稳定的修饰符 ID。切换条件、卸下饰品或停用槽位后，最迟在下一次 5-tick 刷新移除对应贡献。回调异常会按物品和回调限频记录，失效的 `equipmentModifiers` 会清理它此前添加的属性。动态属性的说明可以写进手工工具提示。

### 命中、击杀与濒死保命

`onHit`、`onKill`、`onFatalDamage` 既能写进 `CurioScripts.define(...)`，也能直接链在物品 Builder 上。同一回调同时配置时，Builder 上的定义优先。其它命名回调仍会正常运行。`onKill` 支持有明确射手的投射物，回调开始时来源物品必须仍在原来的启用功能格。

`CurioEffects.preventDeath(health)` 接收有限且为正的生命点数，最终值受最大生命上限限制。原版手持图腾优先，能绕过无敌的伤害沿用原版规则。同一佩戴者的同款饰品共用一个免死冷却，成功保命才开始计时。该冷却独立保存，摘下重戴或玩家重生后会继续计时。从 1.3.6 起，多个饰品同时就绪时，先按 `.fatalDamagePriority(priority)` 从高到低尝试。同级按完整物品 ID 的字典序尝试。默认优先级为 `0`，正数比默认优先，负数排在默认之后。回调跳过时继续尝试下一件，第一件成功保命后停止。需要额外的药水效果或演出时可在回调内编写。

```js
StartupEvents.registry('item', event => {
  event.create('bloodguard_ring', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .onActiveCommand('effect give @s minecraft:strength 5 0 true', 200)
    .onHit(ctx => ctx.entity().heal(ctx.damage() * 0.15))
    .onKill(ctx => ctx.resetActiveSkillCooldown())
    .fatalDamagePriority(10)
    .onFatalDamage(1200, ctx => CurioEffects.preventDeath(6))
})
```

从 1.4.0 起，`onFatalDamage` 主回调的槽位写操作（`consumeCurio`、`replaceCurio`、`setInt`/`setDouble`/`setString`/`setBoolean`）均为只读并返回 `false`，以避免在免死校验前变更来源格导致免死失效。免死时的饰品消耗、替换或自定义数据写入必须放在 `CurioEffects.preventDeath(health, after => ...)` 的 `after` 回调中。免死成功后的效果作为第二个参数传入，只有生命恢复、死亡事件取消后才调用，且冷却在回调前生效；`after` 上下文可写，并可继续操作冷却、执行命令，或返回 `CurioEffects.damageDurability(amount)` 对仍在原启用功能格的来源饰品结算耐久。回调内必须使用传入的 `after`，外层 `ctx` 此时已经过期，相关操作会静默返回 `false`。

```js
.onFatalDamage(1200, ctx => {
  ctx.setFatalDamageCooldown(600)
  return CurioEffects.preventDeath(6, after => {
    after.commandSucceeds('effect give @s minecraft:regeneration 5 1 true')
  })
})
```

服务端脚本还可使用 `CuriosUtils.fatalDamageCooldownRemaining(entity, itemId)` 读取剩余 tick，使用 `CuriosUtils.setFatalDamageCooldown(entity, itemId, ticks)` 设置，或使用 `CuriosUtils.resetFatalDamageCooldown(entity, itemId)` 清除。设置接口仅接受注册了免死回调的 KubeCurios 饰品 ID，非法或不支持的物品返回 `false`。

`ctx.setFatalDamageCooldown(ticks)` 设置来源饰品的免死剩余时间，`ctx.resetFatalDamageCooldown()` 清除，`0` 也表示清除。在 `onFatalDamage` 内设置的时间只在该次免死成功后生效。其他有效回调里会立即修改，同款物品共享该佩戴者的冷却，跨重生保存。`ctx.gameTime()` 返回服务端主世界游戏 tick，可用于自定义持久时间。首次脚本回调异常会在服务端日志中以 ERROR 输出完整异常栈，同一物品、脚本和回调会去重，直至服务器停止。

### 命令整数与装备状态

需要命令数值时用 `ctx.commandResult(command)`。它和 `commandSucceeds` 共用执行流程，每次调用只提交一次。成功的即时整数原样保留，包括 `0` 和负数；执行失败、仍在队列中或多个成功结果不同都返回 `null`。用 `value !== null` 检查是否取得数值。

| 接口 | 行为 |
|---|---|
| `ctx.entity()` / `ctx.itemId()` | 分别返回佩戴者和完整物品 ID。 |
| `ctx.slot()` / `ctx.slotIndex()` | （1.4.0 起）返回当前回调来源饰品所在的槽位 ID 和格子索引。 |
| `ctx.getInt/Double/String/Boolean(key, fallback)` | （1.4.0 起）从来源饰品的 `minecraft:custom_data` 根读取数据，缺失或类型不符时返回默认值。 |
| `ctx.setInt/Double/String/Boolean(key, value)` | （1.4.0 起）向来源饰品的 `minecraft:custom_data` 根写入数据（`setString(key, null)` 移除该键）。在 `equipmentModifiers` 与 `onFatalDamage` 主回调、上下文过期或来源格已变化时均为只读并静默返回 `false`；免死时的写入须放在 `CurioEffects.preventDeath(health, after => ...)` 的 `after` 回调中。 |
| `ctx.consumeCurio()` | （1.4.0 起）将来源槽位置空并立即清理已失去装备来源的动态属性修饰符。在 `equipmentModifiers` 与 `onFatalDamage` 主回调中为只读并返回 `false`；免死消耗须放在 `preventDeath` 的 `after` 回调中。成功返回 `true`。 |
| `ctx.replaceCurio(itemId)` / `ctx.replaceCurio(itemStack)` | （1.4.0 起）用指定物品 ID 或非空物品栈副本替换来源槽位物品，并立即清理原饰品的动态属性修饰符。在 `equipmentModifiers` 与 `onFatalDamage` 主回调中为只读并返回 `false`；免死替换须放在 `preventDeath` 的 `after` 回调中。成功返回 `true`。 |
| `ctx.countOtherEquipped('#mypack:blood_set')` | 数出匹配标签的启用功能格，排除本次回调的来源格。同款另一件和其他模组饰品也可计入。 |
| `ctx.equippedTicks()` | 当前佩戴者对该物品 ID 的累计佩戴 tick。同款多件每 tick 只计一次；最后一件卸下、停用或破碎后暂停，再戴同款续算。累计值随存档保留，离线时间不计入。 |
| `ctx.remainingDurability()` / `ctx.maxDurability()` | 读取来源物品栈的剩余耐久和上限。无耐久时返回 `null`。 |
| `ctx.remainingDurabilityPercent()` | 返回 `0–100` 的数值，可含小数；无耐久时返回 `null`。 |
| `ctx.enchantmentLevel('minecraft:unbreaking')` | 读取来源栈中实际写入的已注册附魔等级，未附上时为 `0`。 |

同款饰品选用槽位 ID 和格索引最靠前的启用功能格作为来源。玩家统计直接使用 KubeJS，例如 `ctx.entity().stats.getJumps()` 或 `ctx.entity().stats.getItemsPickedUp('minecraft:amethyst_shard')`，调用前确认佩戴者是服务端玩家。

`.maxDamage(128)` 可让饰品拥有耐久。`onTick`、`onHit`、`onHurt`、`onKill` 和 `onActivate` 可以返回 `CurioEffects.damageDurability(1)`，在回调结束后请求原版耐久结算。消耗只作用于仍在来源格、且仍启用的原物品栈，附魔减耗和破碎按原版规则处理。附魔允许列表、附魔台和铁砧的适配仍待实现。

**有耐久不等于自动扣耐久。** 要每 20 个实体 tick 请求扣 1 点，在 `onTick` 返回 `CurioEffects.damageDurability(1)`；想在造成实际生命伤害时扣损，就在 `onHit` 返回。只读 `ctx.equippedTicks()` 或 `ctx.remainingDurability()` 不会扣损。创造模式按原版规则免扣耐久。

## 白名单与查询

| 接口 | 行为 |
|---|---|
| `CuriosWhitelist.allow(slotId, itemId)` | 在启动脚本中把已有物品加入槽位白名单。第二参数使用完整物品 ID。 |
| `CuriosUtils.isEquipped(entity, slotId)` | 指定槽位只要有一个启用的功能格装备着物品，就返回 `true`。空槽、缺少该槽位或仅外观格有物品时返回 `false`。 |
| `CuriosUtils.findEquipped(entity, itemId)` | （1.4.0 起）查找实体所有启用功能格中匹配该物品 ID 的记录列表，按槽位 ID 和索引升序返回；每项提供 `slot()`、`index()`、`itemId()` 和 `stack()`（副本）。 |
| `CuriosUtils.getSlotItem(entity, slotId, index)` | （1.4.0 起）读取指定启用功能格的物品副本；槽位无效、停用或为空时返回空栈。 |
| `CuriosUtils.clearSlot(entity, slotId, index)` | （1.4.0 起）服务端主线程清空指定启用功能格，并在失去装备来源时立即清理原饰品的动态属性修饰符。成功返回 `true`。 |
| `CuriosUtils.replaceSlot(entity, slotId, index, itemIdOrStack)` | （1.4.0 起）服务端主线程替换指定启用功能格（接受物品 ID 字符串或非空 `ItemStack`），并在失去装备来源时立即清理原饰品的动态属性修饰符。成功返回 `true`。 |
| `CuriosUtils.itemId(stack)` | 从 Java 物品注册表读取完整 ID。空栈或未注册物品返回 `null`。 |
| `CuriosUtils.setAggro(mob, target)` / `CuriosUtils.clearAggro(mob, target)` | 对指定生物一次性设置或清除目标仇恨。见[生物仇恨](#生物仇恨)。 |

`slotId` 可以直接传入字符串，`CurioSlot` 类型转换已由插件处理。脚本需要读取物品 ID 时，优先用 `ctx.itemId()` 或 `CuriosUtils.itemId(stack)`，避免 Rhino 中的 `stack.id` 取值差异。
