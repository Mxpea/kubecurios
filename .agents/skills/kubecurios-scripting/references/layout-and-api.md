# 工程布局与 API 核对

## 核对来源

1. 以实际目标实例的 Minecraft、加载器与模组版本为准。仓库内读 `gradle.properties`、`build.gradle` 和 `docs/wiki/`；仓库外向用户取得版本表和实际 JAR，不能把本仓库的基线当作自动兼容承诺。
2. 在 [KubeJS Wiki](https://kubejs.com/wiki) 查[目录与生命周期](https://kubejs.com/wiki/folder-structure)、[物品注册](https://kubejs.com/wiki/tutorials/item-registry)或[配方](https://kubejs.com/wiki/tutorials/recipes)；在 [KubeCurios Wiki](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Home.md) 查脚本 API、槽位、外观及诊断子页。在线 `master` 可能先于发行包，同分支 [raw 首页](https://raw.githubusercontent.com/Mxpea/kubecurios/master/docs/wiki/Home.md)及对应 raw 子页可作为网页回退。记录实际查阅的子页、适用版本或提交、访问失败及替代证据；不能只记 HTTP 成功。
3. 核对 KubeCurios 的 `CurioBuilder`、`CurioScripts`、`CurioScriptRuntime`、`CurioScriptContext` 和对应实现；对普通 KubeJS Builder、配方或资源生成查目标 JAR（例如 `jar tf`、`javap -classpath <jar> <class>`）或该版本源码。查注册项、原始资源 JSON、模组元数据；方法存在不代表支持某个脚本参数、所有实体或指定生命周期。文档和实际版本冲突时以可核实的目标实现为准，解释差异；还不确定就停在该事项，不做猜测。

## 交付结构

```text
kjs/
  kubejs/
    startup_scripts/
      <project>.js                       # 物品注册，按大类分段
      <project>_<item-or-effect>.js       # 一个文件定义一个命名效果
    server_scripts/
      <project>_recipes.js                # 需要时：ServerEvents.recipes
    client_scripts/                      # 仅确需客户端事件时
    assets/<namespace>/                  # 贴图、模型、装备资源、语言文件
    data/<namespace>/                    # 仅确需并验证能从此加载的服务端数据
  datapacks/                             # 可选，独立于 kubejs/
    <project>_curios/
      pack.mcmeta
      data/<namespace>/curios/slots/<slot>.json
      data/<namespace>/curios/entities/<assignment>.json  # 可选的独立实体分配
  test.md
```

- `<project>` 用确认后的合法命名空间；物品、效果、配方和资源用明确的 `namespace:path`。大类用注册文件的小节组织，不因此强制制造新槽位或创造栏。修改现有项目时保持用户已经使用的物品 ID，迁移 ID 需单独确认；避免全局变量、重复物品／效果 ID 和跨项目污染。
- 将 `kjs/kubejs/` 合并到目标实例的 `kubejs/`，联机同步启动脚本和客户端所需资源；将 `kjs/datapacks/` 下每个包目录装入目标世界的 `datapacks/`，保证 `pack.mcmeta` 直接在包目录里。专用服通常为 `<level-name>/datapacks/`，单人世界为 `saves/<世界>/datapacks/`。有同名文件先确认合并方式，勿覆盖原配置。不要把整个 `kjs/` 当成一个数据包，也不要把测试存档或模组 JAR 打入脚本交付。
- 注册集中在 `StartupEvents.registry('item', ...)`。命名效果定义必须在 `startup_scripts` 文件**顶层**，不是注册事件内部、`server_scripts` 或 `client_scripts`。物理文件名只用于维护，`.script(...)` 按完整 ID 查找，不按文件路径解析，也不需要人为加 `00`/`zz` 排序；同一物品只绑定一个效果，多个物品可以引用同一效果。无自定义命名效果时不造空定义。

### 最小配对示例（Minecraft 26.1.2）

`kubejs/startup_scripts/moonforge.js`：

```js
StartupEvents.registry('item', event => {
  // 戒指
  event.create('moonforge:ward_ring', 'kubecurios:curio')
    .slot('moonforge_ring')
    .displayName('守望戒指')
    .texture('moonforge:item/ward_ring')
    .maxDamage(64)
    .script('moonforge:ward_ring')
})
```

`kubejs/startup_scripts/moonforge_ward_ring.js`：

```js
CurioScripts.define('moonforge:ward_ring', {
  onTick(ctx) {
    return CurioEffects.damageDurability(1)
  }
})
```

示例需要 `kubejs/assets/moonforge/textures/item/ward_ring.png`，以及已定义、分配到目标实体且启用 `kubecurios:whitelist` 的 `moonforge_ring`。它是每 20 个实体 tick 请求扣 1 点耐久的写法，不是按攻击扣损。

## 主动技能、察觉与仇恨（1.2.1）

- **主动技能**在 `.script('<project>:<effect>')` 对应的 `CurioScripts.define(...)` 中写 `onActivate(ctx)`。玩家按默认 **V** 键，服务端检查已启用的功能格。同款物品每次按键最多激活一次，不同物品独立结算。`.activeSkillCooldown(200)` 是 200 tick，只有 `onActivate` 且省略设置时为 20 tick。若同时配置 `.onActiveCommand(command, ticks)`，命令先执行，两者共用冷却，使用最后一次设置的冷却值。
- **调整主动技能冷却（1.3.5 起）**：`ctx.setActiveSkillCooldownPercent(50)` 设置剩余为本次总时长的一半，`ctx.setActiveSkillCooldownSeconds(2.5)` 设置剩余 2.5 秒。也可调用 `CuriosUtils` 的同名方法，前两项为玩家和物品 ID。`0` 清除，服务端会同步遮罩。
- **冷却显示**复用原版遮罩，同款物品在 Curios 槽位和普通物品栏共享进度。摘戴不清除技能冷却，1.4.0 起冷却也会跨死亡重生保留，重连同步剩余时间。原版右键使用冷却独立结算。用真实客户端确认遮罩和进度，步骤见[联机验证](playtest.md#测什么怎么测)。
- **察觉距离**用 `.hostileDetectionRangePercent(-40)` 将敌对怪物察觉佩戴玩家所用的原版可见度乘以 `0.6`。正值增大，保留潜行、隐身等原版修正。同款只算一次，不同物品的倍率相乘。测试使用基于原版可见度判定的怪物。
- **持续仇恨**用 `.provokeNeutralMobs(12)` 激怒实际距离内可攻击佩戴者的原版 `NeutralMob`。半径为 `0–128` 格，`0` 关闭，每 10 个佩戴者 tick 扫描一次。多件取最大半径，跳过驯服和已有其他攻击目标的生物。离开范围或卸下后停止施加，已有怒气由原版 AI 处理。用 `.ignoreHostileMob('minecraft:zombie')` 或 `.ignoreHostileMob('#minecraft:skeletons')` 过滤指定类型的主动寻敌，可重复配置。过滤覆盖使用原版可见度战斗判定的敌对 AI，已有仇恨、反击及显式设定的目标仍可生效。这些被动效果读取启用的功能格。
- **一次性改目标**用 `CuriosUtils.setAggro(mob, target)`、`CuriosUtils.clearAggro(mob, target)`，或者在有效命名回调中用 `ctx` 的同名方法。传入生物和目标实体，在服务端主线程、同一维度调用。成功设置或清除匹配的目标或怒气时返回 `true`。清除后仍可重新寻敌。

[KubeCurios 脚本 API](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Scripting-API.md)

## 单玩家生物描边（1.2.3 起）

- 持续高亮附近敌怪时，在命名效果 `onTick(ctx)` 中调用 `ctx.glowNearbyHostiles(16, 0xff0000)`。范围是实际距离；只对服务端玩家佩戴者生效。卸下、破碎或停用来源格时自动清除，无须全局 tick 轮询或另写卸下回调。
- 给指定目标设色时，使用服务端的 `CuriosUtils.setEntityGlow(viewer, target, rgb, ticks[, sourceKey])`。传入单一 `ServerPlayer`、同维度存活目标和 `0xRRGGBB`；`ticks <= 0` 不按时间到期。不同效果应分配独立来源键。用 `clearEntityGlow(viewer, target, sourceKey)` 清自己的来源，不用 `clearAllEntityGlow(viewer)` 清除其他饰品的效果。不要用原版发光药水或实体发光标记代替私有显示。
- 详见 [脚本 API 的示例与边界](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Scripting-API.md#单玩家生物描边)。是否只有目标玩家看到颜色必须以两名真实客户端的对照为准。

## 动态工具提示

- 核对目标 JAR 是否包含 `.dynamicTooltip(callback)` 和 `.holdDynamicTooltip(key, title, callback)`。在启动脚本的物品 Builder 注册回调。常驻区块先显示，折叠区块沿用 `holdTooltip` 的键名和提示。纯文字区块可继续用 `.holdTooltip(...)`。
- 回调在客户端悬停期间持续运行，仅做展示。用 `line`、`blank`、`stat`、`bar` 排版，用 `getInt`、`getDouble`、`getString`、`getBoolean` 从 `custom_data` 读取带默认值的数值。可查 `stack`、`player`、`equipped`、`slot`、`slotIndex`（`slot()`/`slotIndex()` 自 1.4.0 起提供）、`lines`，以及 `shift`、`ctrl`、`alt`、`advanced` 和 `isKeyDown`。`stack()` 提供副本，`player()` 用于查询；`ctx.equipped()` 判断玩家是否已佩戴此类饰品，而 `ctx.slot()` / `ctx.slotIndex()` 仅对当前处于激活功能格的这件物品实例返回槽位（背包中的同款副本 `ctx.slot()` 为 `null`、`ctx.slotIndex()` 为 `-1`），按槽位分支展示时应直接判断 `ctx.slot() != null`。
- `onCooldown`、`cooldownTicks`、`cooldownSeconds`、`cooldownProgress` 读取主动技能冷却，比例为剩余比例。`wearTicks` 和 `wearSeconds` 是当前玩家对同款物品的累计佩戴时间。完整签名、单位和可运行样例见[动态工具提示](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Scripting-API.md#动态工具提示)。

## 光束和物品格视觉效果（1.3.0 起）

- 视觉演出在服务端效果回调里调用 `ctx.spawnBeam(start, end, rgb, radius, ticks[, options])`（`Vec3`）或 `ctx.spawnEntityBeam(from, to, rgb, radius, ticks[, options])`，非装备事件用 `CuriosUtils`。默认传播给附近追踪玩家，私有演出显式传 `{ viewer: serverPlayer }`。需要一端跟随时，用坐标版 `startEntity` 或 `endEntity`。一次触发只生成一次演出，不要每 tick 重发同一条持续光束。
- 物品格上用 `.slotGlow(rgb[, mode])`（`solid`／`pulse`／`ready`）、`.slotBadge(ctx => value[, rgb])` 和 `.slotBar(ctx => ratio, rgb)`。优先用上下文的 `get*`、`slot()`、`slotIndex()`（1.4.0 起）、装备与主动冷却查询（同样地，`ctx.equipped()` 判断是否已佩戴此类饰品，`ctx.slot()` / `ctx.slotIndex()` 仅对当前处于激活功能格的物品实例返回槽位，背包同款副本为 `null` / `-1`，按槽位分支展示时应直接判断 `ctx.slot() != null`）；客户端绘制回调不负责修改状态。完整签名与试用脚本见[光束和物品格视觉效果](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Scripting-API.md#光束和物品格视觉效果)。

## 高级数学 VFX 与佩戴特效（1.5.0 起）

- 统一入口：服务端用全局 `CuriosVfx`（`geometry` / `magicCircle` / `shockwave` / `shieldDome` / `box` / `blocks` / `terrainField` / `radarScan` / `update` / `remove`）或饰品回调句柄 `ctx.vfx()`（默认锚定佩戴者，`viewerOnly: true` 严格私有且绝不回退广播）；佩戴期零同步发包特效用 `CurioBuilder.curioVfx(vfx => ...)`（`geometry` / `magicCircle` / `trail` / `glb`，`bone` 支持 `origin` / `head` / `body` / `left_arm` / `right_arm` / `left_leg` / `right_leg`）。
- 8 种图层：`ring`、`polygon`/`star`、`curve`、`dome`/`sphere`/`wall`、`orbitTrail`（相位滞后星轨）、`trail`（历史运动丝带）、`quad`（PNG 贴图，水平共面设 `rot: [-90, 0, 0]`）、`glb`（静态 `.glb`，硬上限 `10,000` 三角面；动态旋转用 `rotExpr: [rx, ry, rz]` 或 `rotX/Y/ZExpr`，默认 `0` 不重复叠加 `rot`）。
- 数学公式 `VfxExpr`：零 GC 字节码，`<= 256` 字符 / `<= 128` 节点，支持 `sin/cos/tan/abs/sqrt/pow/min/max/clamp/lerp/smoothstep/fract/floor/ceil/mod/hash/itemData/uniform`、`pi/tau/e` 与帧级/顶点级变量；避免在连续拖尾的 `yExpr` 中直接用 `fract(...)` 以免产生竖直跳变线。
- 硬上限与光影兼容：活跃世界 VFX `<= 256`、`duration <= 6000` tick、`layers <= 16`、`uniforms <= 16`、`blocks <= 256`、地形场半径 `<= 48`、广播范围 `<= 96` 格；管线注册至 Iris `BEACON_BEAM`、跳过阴影 pass、在 `AfterTranslucentBlocks` 水体后四桶提交，光影包开启时自动应用 `0.34F` 外晕 / `0.50F` 核心缩放。完整 API 见[统一数学驱动高级 VFX](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Scripting-API.md#统一数学驱动高级-vfx150-起)。

## 外观资产格式

- **盔甲式 `.armorAppearance(part, equipmentAssetId)`** 使用原版盔甲几何和 UV。交付 `equipment/<id>.json` 和 `textures/entity/equipment/<layer>/<id>.png`，按目标部位和实体提供 JSON 引用的层。参数传装备资源 ID。复用现有装备资源时确认其 ID 即可。
- **挂件式 `.itemAppearance(...)`** 通过 Curios 渲染层使用饰品的普通物品模型，以 `fixed` 显示上下文挂到人形骨骼。自定义立体挂件可交付 Blockbench 导出的 **Java Block/Item JSON** 和 PNG，放进 `models/item/` 与 `textures/`。核对 `items/<id>.json` 到模型、贴图的引用，包括 KubeJS 生成的物品定义。需要背包图标和佩戴模型分别显示时，可由物品定义按 `display_context` 为 `fixed` 选模型，同时检查物品展示框等使用相同上下文的场景。
- `.bbmodel`、`.blend`、GeckoLib `.geo.json` 均不能直接交给 `.armorAppearance` 或 `.itemAppearance`。静态 **`.glb`**（glTF 2.0，硬上限 `10,000` 三角面、无骨骼动画/蒙皮）自 1.5.0 起已可交给 `.curioVfx(...)` / `CuriosVfx` 的 `glb` 图层（放在 `kubejs/assets/<namespace>/models/vfx/`），但仍不能直接用于 `.armorAppearance` 或 `.itemAppearance`。OBJ 需经 NeoForge 的物品模型加载器及物品定义引用，佩戴效果目前未实测，按当前目标版本验证后再承诺。
- **同一饰品的多个挂件**：确认目标构建提供六参数 `.itemAppearance(anchor, modelId, x, y, z, scale)` 后，每个模型各写一条。`modelId` 指向自己的 `items/<path>.json`，不需要注册对应物品。模型只覆盖佩戴画面，不用为此改背包物品定义。五参数接口仍只保留最后一次声明的本体挂件，并可与显式模型并用。交付前分别核对每个挂点、模型 ID、缩放、偏移以及 `fixed` 变换。
- 文件放在 `kubejs/assets/<namespace>/`，贴图引用核对大小写，`.texture('moonforge:item/ward_ring')` 省略扩展名。两种佩戴外观仅影响人形第三人称显示。Builder 和命名效果改动需重启，单改客户端资源可重载资源。

[KubeCurios 佩戴外观 Wiki](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Wearable-Appearance.md)

## 容易出错的边界

- **槽位**：`.slot(...)` 为新饰品加入白名单，`CuriosWhitelist.allow(slot, itemId)` 只给已有物品装备资格。1.4.0 起 `.attribute(...)` 在多个已声明槽位与通用 `curio` 槽位上均可正常生效。槽位定义、实体分配和验证器是三个不同条件。26.1.2 不用 `ServerEvents.tags` 创建新标签来绑定槽位；按 `examples/attribute-smoke/datapack/pack.mcmeta` 复核数据包格式（基线 `min_format: 101`、`max_format: [101, 1]`），按 Wiki 选 `curios/slots` 与 `curios/entities` 配置。扩展已有槽时按需保留 `curios:tag`，不随意 `replace: true`。其他用途的标签（如套装判断）可用已有或实际加载的数据包标签，注意基线使用 `data/<namespace>/tags/item/`。
- **脚本时机**：Java 的 `ICurioItem.curioTick(...)` 不是公开的 `CurioScripts.define` 回调；普通 `ServerEvents.tick` 也不是饰品回调。基线中 `onTick` 每 20 个实体 tick、`equipmentModifiers` 每 5 个实体 tick；`onHit` 只在归属于佩戴者的攻击使另一生物实际失去生命后触发，含致命命中和有归属的投射物。周期扣损在 `onTick` 返回 `CurioEffects.damageDurability(...)`，命中扣损才写 `onHit`；读累计时间或 `.maxDamage(...)` 不会自动扣损。功能格、来源格、创造模式、耐久附魔和只扣吸收生命都要考虑。
- **击杀和免死（1.3.5 起）**：在 `CurioScripts.define(...)` 中提供 `onKill(ctx)`、`onFatalDamage(ctx)`，或使用 Builder 的 `.onHit(...)`、`.onKill(...)`、`.onFatalDamage([cooldownTicks,] callback)`。同一回调两处都定义时以 Builder 为准。击杀回调在死亡和掉落结算后运行，可用 `ctx.resetActiveSkillCooldown()` 重置来源饰品的主动技能。免死回调在原版图腾判定后运行，返回 `CurioEffects.preventDeath(health)` 才取消死亡并开始独立冷却。命名回调用 `.fatalDamageCooldown(ticks)` 配置，默认 6000 tick。1.4.0 起 `onFatalDamage` 主回调的槽位写操作（`consumeCurio`、`replaceCurio`、`setInt`/`setDouble`/`setString`/`setBoolean`）均为只读并返回 `false`，免死时的饰品消耗、替换或自定义数据写入必须放在 `CurioEffects.preventDeath(health, after => ...)` 的 `after` 回调中。该 `after` 回调在生命恢复、死亡事件取消且冷却写入后执行，上下文可写。`ctx.setFatalDamageCooldown(ticks)` / `ctx.resetFatalDamageCooldown()` 修改当前饰品的免死冷却，`onFatalDamage` 内的修改在成功后生效。动态 Tooltip 可用 `ctx.onFatalDamageCooldown()`、`ctx.fatalDamageCooldownTicks()`、`ctx.fatalDamageCooldownSeconds()`。`after` 回调可返回 `CurioEffects.damageDurability(amount)` 消耗来源饰品耐久，必须使用传入的 `after`，不要捕获已过期的外层 `ctx`，否则操作会静默返回 `false`。`CuriosUtils.fatalDamageCooldownRemaining(entity, itemId)`、`CuriosUtils.setFatalDamageCooldown(entity, itemId, ticks)` 和 `CuriosUtils.resetFatalDamageCooldown(entity, itemId)` 可读取、设置、清除指定饰品的免死冷却，设置仅对拥有免死回调的饰品生效。`ctx.gameTime()` 返回主世界游戏时间。1.3.6 起可用 `.fatalDamagePriority(priority)` 设置免死优先级，默认 0，整数越大越先尝试，同级按完整物品 ID 的字典序尝试。
- **累计时长**：`ctx.equippedTicks()` 按佩戴者和物品 ID 累计，不是该次佩戴的秒表。最后一件卸下、停用或破碎后暂停；重戴同款续算，多件不重计，离线不计。需「本次佩戴时长」或「每枚物品独立计时」时先明确需求，不把累计 API 当成这两种语义。
- **槽位信息与受控槽位操作（1.4.0 起）**：服务端回调可通过 `ctx.slot()` / `ctx.slotIndex()` 读取来源槽位，通过 `ctx.getInt/Double/String/Boolean` 与 `ctx.setInt/Double/String/Boolean` 读写来源栈的 `minecraft:custom_data`，通过 `ctx.consumeCurio()` / `ctx.replaceCurio(itemIdOrStack)` 消耗或替换来源饰品（自动立即清理已失去来源的动态属性）。写操作在 `equipmentModifiers`（`modifiers`）与 `onFatalDamage` 主回调中均为只读并返回 `false`（上下文过期或来源格变更时同样返回 `false`）；免死时的饰品消耗、替换或自定义数据写入必须放在 `CurioEffects.preventDeath(health, after => ...)` 的 `after` 回调中。脱离回调时使用 `CuriosUtils.findEquipped(entity, itemId)`、`getSlotItem(entity, slot, index)`、`clearSlot(entity, slot, index)` 和 `replaceSlot(entity, slot, index, itemIdOrStack)`。需要多槽位饰品在不同槽位类型各自生效时，在 Builder 上显式调用 `.distinctBySlot()`（默认关闭，仍按物品 ID 去重；开启后同槽位类型内去重、跨槽位类型独立生效，冷却/佩戴时长/技能轮盘/HUD 仍按物品 ID 共享）。
- **OP 调试命令（`/kubecurios`）**：仅限 `Permissions.COMMANDS_GAMEMASTER`（无 `/kc` 短别名），提供 `inspect [target]`、`cooldown reset|active|fatal`、`weartime get|set|add`、`validate`、`fatalorder`、`diagnostics list|clear` 与 `glow clear [player]`，并支持按条件过滤的已注册饰品 ID 补全。详见 [排错与验证中的 OP 调试命令](https://github.com/Mxpea/kubecurios/blob/master/docs/wiki/Diagnostics-and-Verification.md#op-调试命令)。
- **Rhino 与单位**：完整物品 ID 用 `ctx.itemId()` 或 `CuriosUtils.itemId(stack)`，不要用 `stack.id`。基线属性示例为 `minecraft:max_health`、`add_value`；内置伤害百分数 `15`、脚本倍率 `1.15`、属性乘数增量 `0.15` 不可混用。命令的执行者、位置、概率、冷却与返回值依 API 核对；`commandResult` 可返回 `0` 或负数，用 `!== null` 判定有值。不要为改固定数值引入重复的全局 tick 轮询。
- **配方**：普通配方放在 `server_scripts` 的 `ServerEvents.recipes` 中，或使用用户确认的已支持数据包格式。实际检查输入、输出、标签、配方序列化器及机器条件；模组制定的 `event.custom(...)` JSON 从该版模组的示例／实际配方核对，不把其他 MC 版本的 `result`、数量、组件字段机械移植。列出定义物品、标签、机器或序列化器的模组及其传递前置，测试使用真实依赖，不拿替身物品或原版工作台代替依赖配方。缺必需依赖或找不到准确 ID 就说明阻塞。

### 免死优先级的推荐区间

- `30` 用于低代价的格挡。
- `10` 用于无代价或轻代价的复活。
- `0` 为未显式配置时的默认值。
- `-10` 用于高代价的保命。
- `-30` 用于延迟死亡的最终兜底。

这些区间供脚本作者协调饰品顺序，整数值由项目自行决定。服务器启动日志 `Fatal damage priority order` 列出全部已注册免死饰品及其最终排序。
