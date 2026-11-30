# 版本兼容与联调

按任务选读对应小节。以下案例来自 Minecraft 26.1.2、NeoForge 26.1.2.130、KubeJS 26.1.2-8.0.8、Rhino 2101.2.8-build.91、KubeCurios 1.2.2 和 Curios 15.0.0。KubeCurios 在当前工作区时，优先读源码和 Wiki，并用 `gradle.properties` 核对版本。其他版本的行为以目标实例为准。

## Rhino、注册与运行期回调

- 可直接用实例 `mods/` 下的 Rhino JAR 编译脚本。使用目标游戏对应的 Java 版本，从技能目录运行以下命令。此工具接受一个或多个 JS 路径，适用于不启动游戏的语法检查。

  ```powershell
  java --class-path $rhinoJar .\scripts\RhinoSyntaxCheck.java $changedScripts
  ```

- Node.js 可以作为补充检查。创造栏回调中的 `[...someArray, otherItem]` 曾通过 Node 检查却在目标 Rhino 解析失败。用显式数组列出条目。`StartupEvents.registry('creative_mode_tab', ...)` 的 `.icon(() => itemId)` 和 `.content(() => [firstItemId, secondItemId])` 都是延迟求值。注册文件出现语法错误时，依赖其顶层变量的其他文件也可能报 `ReferenceError`，先修第一条语法错误。
- 运行期异常用贴近游戏的模拟输入覆盖真实分支。事件脚本可放在同一 Rhino scope 中模拟注册，再触发回调。多文件共享全局作用域，Java 类别名和辅助变量可放进 IIFE 或事件回调内部。循环须测两个以上元素。该版本 Rhino 曾在同一循环体内重复声明 `const` 时报错，或反复读取第一次的值。遇到时把相关局部变量移到循环外，再在循环内赋值。
- KubeJS 暴露的名字可能与 `javap` 显示的原生 Minecraft 方法不同。该实例使用 `entity.level` 读取世界，`DamageSource.getImmediate()` 读取直接来源，归属攻击者优先从 `ctx.attacker()` 读取。跨维度、重连仍要延续的世界刻度可用 `player.level.getServer().overworld().getLevelData().getGameTime()`，该值是存档累计的游戏刻数。
- 实体引用参与 Java 重载选择时，优先用已验证的简单签名。同一个世界内比较实体身份可对比 `getId()`，计算距离可用 `distanceToSqr(x, y, z)`。当需求是过滤计分板同队时，可比较非空 `getTeamId()`，两者都无队伍时仍应继续判断。模组宠物与其他同盟关系需另核对规则。验证时包含无队伍、同队和边界距离的实体。
- `modify*Damage` 回调在伤害结算前修改倍率，`onHit` 在实际掉血后处理，`onHurt` 还要求受害者存活。若要调整死亡掉落，在 `EntityEvents.drops` 读取本次伤害来源与实际功能装备，或在结算前记录这次攻击的状态。`onHit` 执行时死亡掉落事件已发生。实现按最高阶生效的升级饰品时，用多个启用的功能格确认倍率只执行一次，同时检查低阶、停用格和外观格。
- `.activeSkillCooldown(...)` 经按键主动技能入口启动。致命伤害被动救命等需求可用合适的 NeoForge 事件完成判定，使用 `player.addItemCooldown(itemId, ticks)` 显示原版遮罩，并在登录或重生时按已保存的截止 tick 恢复剩余时间。服务端触发门槛与客户端遮罩分别验证。事件名、同步时机和保存行为需要以目标版本复核。
- 折叠提示在 KubeCurios 1.2.2 用 `.holdTooltip('shift', title, line1, line2)`。用 `.tooltip(...)` 保留短文案，把效果数字放进展开内容。`title` 和每行可用 `Component.literal(...).withColor(...)`，用 `append(Component.literal(...).withColor(...))` 区分类别标签与正文。验证 Shift 按下、松开以及 Curios 界面中的显示。

- NeoForge 的 `neoforge:creative_flight` 属性可用于装备授予的自由飞行。由饰品属性修饰符管理，和创造模式或其他模组的飞行来源一起测试。需要单独验证死亡重生、切维度和卸下后的权限与状态。
- 用户指定只用视觉反馈的保命效果时，把近身粒子放在本次保命成功的分支中。第一人称测试要覆盖视线高度和镜头附近，第三人称再查看外圈冲击波。

## 模型、贴图与局部更新

- 核对完整资源链。物品注册 ID 对应 `assets/<namespace>/items/<物品路径>.json`，该定义再选择 `models/` 中的模型和 `textures/` 中的贴图。KubeCurios 的挂件渲染走 `ItemDisplayContext.FIXED`。使用 `minecraft:select` 与 `minecraft:display_context` 时，可为 `fixed` 选择肩挂模型，为 `fallback` 保留背包图标。展示框也使用 `fixed`，有相关需求时需一并检查。26.1.2 的物品初始化会写入默认模型 ID，优先把选择器放到物品注册 ID 对应的资源路径，核对最终生效的物品定义。
- `.bbmodel` 是 Blockbench 工程。若源文件为 Bedrock 骨骼模型，且已确认使用 Curios 的静态挂件，可按源模型的默认姿势烘焙为 NeoForge OBJ，提取内嵌贴图并保留 UV。烘焙结果随目标骨骼移动。若需要原有骨骼动画，应先确认能加载该动画的渲染方案。
- 对 26.1.2 的 NeoForge OBJ，读取已有 OBJ、MTL、模型 JSON 和实际 PNG，闭合材质引用。可在 MTL 写 `map_Kd #skin`，并在模型 JSON 的 `textures.skin` 指向 `namespace:item/<texture>`。资源日志中的 `Missing texture references` 可用来定位槽名或路径。核对纹理和几何引用后，进入客户端确认朝向与遮挡。
- 用户要求模型变小时，比较同一单位下的新旧几何包围盒，并在导出中沿用同一坐标比例。每次各自归一化到单位尺寸会抵消原始缩放。挂点偏移按佩戴者自身左右解释，`+Y` 向下。肩部使用 `right_arm` 时，要区分固定模型的旋转、模型自身中心和相对右臂的偏移。
- 局部更新时同步实例与交付目录中的改动文件。贴图或模型资源改动通常用 `F3+T`，调整 `.itemAppearance(...)`、创造栏等 Builder 声明需要完整重启。保留已确认的物品 ID、资源引用以及功能。报告离线图像检查与客户端观测两种证据。

## Thaumaturge 与 KubeThaum

适用于该实例的 Thaumaturge 1.1.0 和 KubeThaum 1.3.1。先核对目标模组安装版本、真实配方 JSON 和支持的 Builder 方法。参阅 [KubeThaum 配方文档](https://github.com/BMProjects-Development/KubeThaum/blob/main/docs/recipes-en.md)和[研究文档](https://github.com/BMProjects-Development/KubeThaum/blob/main/docs/guide-en.md)。

- 坩埚 `crucible(result, catalyst, aspects)` 使用一个催化剂及全限定源质 ID。奥术工作台的 `crystals` 仅接受六种基础源质，复合源质可用于坩埚及注魔的 `aspects`。注魔的顺序是 `infusion(result, centralItem, pedestalItems, aspects)`，多件相同外围物料写成多项，再链式设置 `.instability(n)`、`.id(...)`、`.research(...)`。不稳定度的设计值参考实际整合包内同类配方。
- `ThaumaturgeEvents.research(...)` 放在 `server_scripts/`，`ClientEvents.lang(...)` 放在 `client_scripts/`。`stage.recipe(recipeId)` 展示配方，配方链上的 `.research(researchId)` 管解锁。核对两个 ID、父节点、语言键和实际进度标记。`stage.obtain(...)` 完成时会消耗材料，`stage.craft(...)` 可使用原生记录或背包匹配。阶段要求可以引用前一阶配方的产物，检查是否形成循环依赖。扫描源质和到访末地属于进度标记，可查模组自带研究及进度逻辑。
- 需要接入原有符文护盾注魔时，可向已存在的 `thaumaturge:runic_shieldable` **物品标签**添加饰品。验证实际注魔以及强化后的饰品行为。这个标签独立于 Curios 槽位白名单配置。
- Thaumaturge 1.1.0 把非 `thaumaturge` 命名空间的研究分页放在魔导书右侧。左右整栏的截图和 `Research loaded` 日志有助于区分找错侧栏与未加载。分页可见条件与首个节点的研究要求分别验证。
- 自定义分页先 `.style(...)`，再 `.background('namespace:textures/gui/...png')`、`.overlay(...)` 覆盖继承贴图。PNG 放在 `kubejs/assets/<namespace>/textures/gui/`。底图用不透明 PNG，视差叠层用带透明度的 PNG。1024 × 1024 底图和 512 × 512 叠层是该版内置注魔分页的参考尺寸。沿用用户的平铺图时可在离线拼接预览中检查接缝，再在游戏里拖动、缩放观察。
- `/kubethaum check` 读取磁盘上当前的服务端脚本并检查研究定义，`/reload` 加载配方和标签，退出重进存档或重启专用服应用研究与分类配置，`F3+T` 刷新客户端语言和贴图。只替换原路径下的现有 PNG 时，直接重载资源。检查命令通过后，仍可分别验证分页显示和真实配方解锁、制作。
- 若饰品明确要净化扭曲，Thaumaturge 1.1.0 的 `WarpHelper.getWarp(player)` 返回三种扭曲池，`PERMANENT`、`NORMAL`、`TEMPORARY` 的最低值均为 0。可在生效装备的服务端回调逐项将非零值设为 0，变更后调用 `player.syncData(TTAttachments.WARP.get())`。只在用户指定的装备与时机生效，留意卸下后能否继续累计，并分别检查客户端读数和服务端值。
