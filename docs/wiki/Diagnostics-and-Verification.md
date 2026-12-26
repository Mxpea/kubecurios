# 排错、测试与重连兼容

[返回首页](Home.md)

## 物品放不进槽位

先确认物品能通过 `/give` 获取，再看服务端 `logs/latest.log`。KubeCurios 在服务器启动且 Curios 槽位数据已加载后检查白名单。

| 启动日志 | 检查方法 |
|---|---|
| `whitelist item ... is not registered` | 核对完整物品 ID 和注册脚本是否加载。 |
| `slot ... is not defined` | 核对数据包是否启用，以及 `curios/slots/` 下的文件名是否与脚本槽位 ID 一致。 |
| `does not reference validator` | 在槽位的 `validators` 中加入 `kubecurios:whitelist`。 |
| `is not assigned to any entity` | 在槽位文件或实体分配文件中给目标实体分配该槽位。 |
| `assigned to other entities only` | 这条信息表示只有非玩家实体拥有该槽位。要给玩家使用，需将槽位分配给 `minecraft:player`。 |
| `starts with zero slots for players` | 玩家初始格数为 0。检查槽位 `size` 和整合包的槽位配置。 |

物品能装备但属性没有变化时，确认放的是功能格、装备者拥有该属性实例，并核对[属性 ID 和运算名](Scripting-API.md#属性-id-和运算方式)。

## 已验证的行为

- 专用服回归验证了敌对怪物的察觉距离判断、同款去重、不同饰品倍率相乘，以及停用格不参与结算。主动技能回归从服务端执行入口检查了命令与脚本回调、来源格扣损、重复请求和重戴后的冷却。客户端按键与联机发包仍待游戏内验证。
- 仇恨回归验证了僵尸攻击目标、末影人怒气与猪灵 Brain 记忆的设置和清除，也验证了清除时保留其他目标。佩戴效果测试覆盖按僵尸 ID 与骷髅标签排除主动寻敌、未匹配的苦力怕仍可寻敌、保留反击判定、停用格，以及半径内外的狼是否取得仇恨目标。
- 自定义描边的专用服回归验证了两名观察者的状态隔离、来源独立过期、已移除目标的清理，以及饰品扫描与卸下后的清理。这个回归不包含真实客户端绘制。联机验收应让两名玩家观察同一目标：只给一名玩家设色，再为两名玩家设置不同颜色，最后对照清除、切维度以及原版发光颜色恢复。
- 当前专用开发服自动回归用测试实体验证了生命上限固定加法 `20 → 24 → 28 → 24 → 20`、两个格子的装备与卸下回调、槽位查询、已有紫水晶碎片进入白名单及白名单外石头被拒绝。测试也核对了未知物品、未知槽位、缺少验证器和未分配实体的日志。
- 战斗回归验证了命令能以佩戴者或攻击者为执行者及定位基准，冷却期间取下重戴无法重触发。数值检查覆盖正负受伤与输出倍率、火焰标签和摔落伤害类型、护甲与韧性。提示检查覆盖红蓝颜色、`hideAttribute()` 和手写物品描述保留。
- 脚本效果回归覆盖半血增伤、条件护甲、每 5/20 tick 回调、命令真假与真实嵌套队列。客户端重连也通过验收，两枚同款戒指的原生护甲与临时护甲在重连前后都稳定为 `2 + 4`。
- 装备脚本回归覆盖命令整数（零、负数、多结果冲突和排队）、标签计数、同款来源格切换、累计佩戴时间、耐久消耗与破碎清理。累计时间测试核对双戴只计一次、卸下或停用以及破碎后的空档不计时、实体存档读回后继续累计。耐久附魔用固定随机种子比对原版减耗。此前的联机验收确认了原版跳跃和拾取统计的增量，以及重连后耐久仍为 `32/128`。
- 此前用开发客户端手动验收了真实玩家的穿脱，并确认断开后重新连接同一台服务器时，两枚戒指和 28 点生命上限均保留。
- 客户端外观验收确认：守卫戒指显示金头盔，血誓戒指显示胸前挂件；戴上真正的钻石头盔后只显示钻石头盔和挂件，卸下两枚戒指后对应外观消失。专用服回归确认外观配置未给实际物品添加原版 `EQUIPPABLE` 组件。
- `add_multiplied_base`、`add_multiplied_total` 和生命上限以外的属性已通过同一个 Curios 属性接口接入，当前回归没有逐项断言这些数值。
- 1.4.0 专用开发服自动回归（`runAttributeSmoke`）还验证了：多槽位静态属性与通用 `curio` 槽位生效、主动技能冷却跨死亡重生保留与旧顶层 NBT 键迁移、启动脚本延迟解析 `.script(...)` 与主动技能、未知附魔 ID 异常上下文、`CurioScriptContext` 的 `slot()`/`slotIndex()` 与 `custom_data` 读写、`consumeCurio()`/`replaceCurio(...)` 与 `CuriosUtils` 槽位查询/清空/替换及动态属性立即清理、`equipmentModifiers` 与 `onFatalDamage` 主回调的槽位只读保护、`preventDeath(..., after => ...)` 中的消耗/替换与动态属性清理，以及 `.distinctBySlot()` 按槽位类型去重。客户端 GUI 中的 `slot()`/`slotIndex()` 显示及带修饰键的技能轮盘按键不冲突仍需真实客户端手动复核。
- 1.5.0 专用开发服自动回归（`runAttributeSmoke`）新增了统一数学驱动高级 VFX 系统校验：`VfxExpr` 运算优先级/函数/变量分类/安全上限与 `NaN` 保护、`VfxPayloads` 全类型（含 8 种几何层、`BoxOutline`、`TerrainField`、`UpdateVfxUniformsPayload`、`RemoveVfxPayload`）`StreamCodec` 往返编解码、`CurioVfx` 服务端边界与 `viewerOnly` 隔离检查，以及纯 Java `GlbParser` 最小合法 `.glb` 解析与异常拒绝。真实客户端配合 Sodium `0.9.2+mc26.1.2`、Iris `1.11.4+mc26.1.2` 与 `ComplementaryReimagined_r5.10.1.zip` 实测确认：4 条自定义管线均匹配 Iris `BEACON`（`IrisProgram.BEACON_BEAM`）；头部光环位置/倾角/自转/水面后排序正常；主动技能彩虹外环、八角星、共面 PNG 符文、静态 `.glb` 八面体、连续螺旋拖尾、贴地雷达波幕、穿墙青色线框与无黑影均符合预期。`1.5.0` 上调光影亮度系数（外晕 `0.24F → 0.34F`、核 `0.34F → 0.50F`）尚未在客户端复测；双客户端联机可见性亦待实测。
- **已知上游 Iris 兼容问题（非 KubeCurios 缺陷）**：在夜间存在蜘蛛/末影人/幻翼等发光眼睛生物且启用 `ComplementaryReimagined_r5.10.1.zip` 时，Iris `1.11.4+mc26.1.2` 会在 `LevelRenderer.java:707` 抛出 `IllegalStateException: Missing sampler Sampler1`（原版 `RenderTypes.EYES` 使用含 `UV1` 的 `DefaultVertexFormat.ENTITY` 但未调用 `.useOverlay()`，而 Iris `ExtendedShader` 检测到 `UV1` 会强制要求 `Sampler1`）。KubeCurios 已在自身 4 条 VFX 管线的 `RenderSetup` 中防御性加上 `.useOverlay().useLightmap()` 并改为精确 `bufferSource.endBatch(rt)` 提交，不再受自身批次影响；若整合包遇到夜间崩溃，需等待 Iris 上游修复或暂时规避对应生物/光影组合。

源码工作区可运行 `runAttributeSmoke` 重现自动验证。任务会在 `build/attribute-smoke/run` 中运行专用开发服并在测试结束后停服。构建命令见 [README](../../README.md#编译和自动验证)。

## OP 调试命令

所有内置调试命令统一挂在 `/kubecurios` 根命令下（不注册 `/kc` 等短别名），仅对拥有 `Permissions.COMMANDS_GAMEMASTER`（OP）权限的命令源开放。支持按条件过滤的已注册饰品 ID Tab 补全。

| 命令 | 权限/输出 | 说明与返回值 |
|---|---|---|
| `/kubecurios inspect [target]` | 只读 | 检查目标（默认执行者，`LivingEntity`）当前已生效的 KubeCurios 饰品，按物品 ID 升序输出槽位（`slotId#index`）、命名脚本 ID、主动/免死剩余冷却与优先级、累计佩戴时间。返回生效饰品数量。 |
| `/kubecurios cooldown reset [target]` | 修改 | 清空目标的全部免死冷却（若目标为玩家，同时清空并统一同步全部主动技能冷却），并清理 NBT 中已过期的残留键。返回实际处于冷却中被清除的条目总数。 |
| `/kubecurios cooldown active <player> <item> <seconds>` | 修改 | 设置或清除（`0`）玩家指定主动技能饰品的剩余冷却（秒数向上取整为 tick，并同步客户端）。有变更返回 `1`，未变更返回 `0`。 |
| `/kubecurios cooldown fatal <target> <item> <seconds>` | 修改 | 设置或清除（`0`）目标指定免死饰品的剩余冷却（秒数向上取整为 tick）。有变更返回 `1`，未变更返回 `0`。 |
| `/kubecurios weartime get <target> <item>` | 只读 | 查询目标指定已注册饰品的累计佩戴 tick 与秒数。返回钳制到 `Integer.MAX_VALUE` 的 tick 数。 |
| `/kubecurios weartime set <target> <item> <ticks>` | 修改 | 设置累计佩戴时长（`ticks >= 0`；为 `0` 时移除持久化键，玩家会触发客户端 Tooltip 同步）。有变更返回 `1`，未变更返回 `0`。 |
| `/kubecurios weartime add <target> <item> <ticks>` | 修改 | 增减累计佩戴时长（支持正负整数，结果安全钳制在 `[0, Long.MAX_VALUE]`，玩家有变更时同步客户端）。返回钳制到 `Integer.MAX_VALUE` 的更新后 tick 数。 |
| `/kubecurios validate` | 只读 | 复用启动期白名单校验逻辑并将 `[WARN]` / `[INFO]` 诊断回显到聊天栏（无告警时提示通过）。返回告警条数。 |
| `/kubecurios fatalorder` | 只读 | 按优先级降序（同级按物品 ID 升序）列出全部已注册免死饰品的物品 ID、优先级与默认冷却。返回总数。 |
| `/kubecurios diagnostics list` | 只读 | 按稳定顺序回显当前服务端去重记录的脚本告警（`warn`）与异常（`error`）条目。返回条数。 |
| `/kubecurios diagnostics clear` | 修改 | 清空当前服务端的脚本诊断去重集合，便于无需重启复测脚本报错。返回清除的总条数。 |
| `/kubecurios glow clear [player]` | 修改 | 清除玩家（默认执行者）的全部自定义单玩家生物描边。有清除返回 `1`，无活跃描边返回 `0`。 |

## 重连后当前血量变为 20

玩家断开后重新连接同一台仍在运行的服务器时，Minecraft 会重新加载玩家数据。当前血量先被当时的上限裁剪，Curios 稍后才重新应用饰品的临时属性。在对照测试里，移除 KubeCurios 后，用带 Curios 原生加成的紫水晶碎片仍能复现这个加载顺序。保存时为 `28/28`，加载时为 `20/20`，Curios 应用属性后变为 `20/28`。

在专用服加入 **Max Health Fix 1.2** 可以恢复退出前的当前血量。以下是只在测试服务器安装修复模组时的真实客户端重连结果。

| 退出前 | 重连后稳定值 | 装备状态 |
|---|---|---|
| 满血 `28/28` | `28/28` | 两枚戒指保留 |
| 受伤 `23/28` | `23/28` | 两枚戒指保留 |

登录事件仍可能短暂读到 `20/20`，随后几 tick 内恢复。这项修复可以作为整合包的可选依赖。 [Max Health Fix](https://modrinth.com/mod/MaxHealthFix)
