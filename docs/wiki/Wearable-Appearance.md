# 饰品佩戴外观

[返回首页](Home.md)

KubeCurios 提供两种佩戴外观：**盔甲式外观**复用 Minecraft 的盔甲层，**挂件式外观**通过 Curios 15 的 `ICurioRenderer` 把饰品的物品模型挂在人形骨骼上。两种外观可独立使用，也能用于同一件饰品。它们只改变画面，不占用原版盔甲格、不提供护甲，也不改变耐久结算。

## 盔甲式外观

在 `kubejs/startup_scripts/` 注册饰品时调用 `.armorAppearance(part, equipmentAssetId)`。例如，戴上戒指后显示金头盔和锁链靴：

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:armored_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .armorAppearance('head', 'minecraft:gold')
    .armorAppearance('feet', 'minecraft:chainmail')
    .displayName('覆甲戒指')
    .texture('minecraft:item/gold_ingot')
})
```

`ward_ring` 需要先在 [Curios 数据包](Slot-Data-and-Whitelist.md#定义和分配新槽位)中定义。`part` 是渲染部位，不是 Curios 槽位名，有 `head`、`chest`、`legs`、`feet` 四种。第二个参数是**装备资源 ID**，例如 `minecraft:gold`、`minecraft:diamond` 或 `minecraft:netherite`，不是 `minecraft:golden_helmet` 这样的物品 ID，也不是 PNG 路径。不同部位可重复声明，同一部位以最后一次声明为准。

只有带原版 `HumanoidArmorLayer` 的渲染器会显示这种外观，例如玩家和僵尸；实体还必须拥有允许装备这件饰品的 Curios 槽位。若对应部位已有正在渲染的原版盔甲，优先显示原版盔甲。多个饰品争同一部位时，外观栏优先，其次按 Curios 槽位 ID 和格子索引排序；同一部位只显示一件。

### 自定义盔甲资源

`.armorAppearance('chest', 'kubejs:onyx')` 对应客户端资源 `assets/kubejs/equipment/onyx.json`。例如：

```json
{
  "layers": {
    "humanoid": [{ "texture": "kubejs:onyx" }],
    "humanoid_leggings": [{ "texture": "kubejs:onyx" }],
    "humanoid_baby": [{ "texture": "kubejs:onyx" }]
  }
}
```

贴图路径分别是 `assets/kubejs/textures/entity/equipment/humanoid/onyx.png`、`assets/kubejs/textures/entity/equipment/humanoid_leggings/onyx.png` 和 `assets/kubejs/textures/entity/equipment/humanoid_baby/onyx.png`。按原版盔甲 UV 绘制，只需提供目标佩戴者与部位会用到的层。普通成人头、胸、脚使用 `humanoid`，成人腿部使用 `humanoid_leggings`；幼体通常使用 `humanoid_baby`。资源可放普通客户端资源包或 `kubejs/assets/` 对应的命名空间目录。

## 挂件式外观

`.itemAppearance(anchor, x, y, z, scale)` 在 Curios 的饰品渲染层绘制注册物品的模型。下面的红石吊坠使用原版红石图样，随胸部一起移动：

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:ruby_pendant', 'kubecurios:curio')
    .slot('ward_ring')
    .displayName('红石吊坠')
    .texture('minecraft:item/redstone')
    .itemAppearance('body', 0, 5, -3.5, 0.4)
})
```

| 参数 | 含义 |
| --- | --- |
| `anchor` | `head`、`body`、`left_arm`、`right_arm`、`left_leg`、`right_leg`。左右以佩戴者自身为准。 |
| `x, y, z` | 相对所选骨骼原点的偏移，以模型像素计，`16` 等于一格。人形模型坐标的 `+Y` 朝下、`-Z` 朝前。 |
| `scale` | 正数缩放，例如 `0.4`。物品模型自己的 `fixed` 显示变换也会生效。 |

五参数写法复用饰品自身的模型和贴图，重复调用仍以最后一次为准。想让一件饰品同时显示多个模型，使用下面的六参数写法。

### 多模型独立挂点

KubeCurios 1.3.1 起，`.itemAppearance(anchor, modelId, x, y, z, scale)` 每次追加一个挂件。每个挂件独立指定模型、骨骼、偏移和缩放，也可以在同一骨骼上挂多个模型。与五参数写法混用时，还会同时显示五参数设置的那一个本体挂件。

```js
StartupEvents.registry('item', event => {
  event.create('kubejs:multi_mount_ring', 'kubecurios:curio')
    .slot('ward_ring')
    .displayName('多挂点戒指')
    .texture('minecraft:item/redstone')
    .itemAppearance('head', 'minecraft:amethyst_shard', 0, -10, 0, 0.35)
    .itemAppearance('body', 'minecraft:redstone', 0, 5, -3.5, 0.4)
    .itemAppearance('right_arm', 'minecraft:iron_ingot', -3, 4, 0, 0.35)
})
```

`modelId` 是**客户端物品定义 ID**，不是几何模型路径或额外注册的物品。比如 `kubejs:wearables/arm_guard` 对应 `kubejs/assets/kubejs/items/wearables/arm_guard.json`，可引用导出的 `kubejs/assets/kubejs/models/item/arm_guard.json`：

```json
{
  "model": {
    "type": "minecraft:model",
    "model": "kubejs:item/arm_guard"
  }
}
```

各模型可通过 `display.fixed` 独立微调朝向。指定模型只在佩戴渲染时使用，不改变背包、手持或展示框里的饰品本体外观。多个挂件位置重叠时，分别调整偏移。这里的骨骼是佩戴者的原版人形部位，不会加载模型文件自带的骨骼动画。

## 佩戴数学特效与 3D 挂件（1.5.0 起）

除原版盔甲层与物品模型挂件外，1.5.0 起还可在饰品 Builder 上使用 `.curioVfx(vfx => { ... })` 将数学公式驱动的几何光环、相位滞后星轨拖尾、PNG 符文、历史运动丝带与静态 `.glb` 外部 3D 模型直接绑定到人形骨骼（`origin` / `head` / `body` / `left_arm` / `right_arm` / `left_leg` / `right_leg`）。

- **零额外同步发包**：客户端直接从 Curios 已同步的装备槽读取声明式特效，遵循 `slot.visible()`、`slot.cosmetic()` 与功能槽启用状态。
- **骨骼坐标系**：经过 `180°` X 轴翻转后，`offset` 为米制单位（`+Y` 朝上、`-Z` 朝后），例如头顶略偏后的光环可用 `offset: [0, 0.74, -0.40]`。
- **共面 PNG 图层**：`quad` 默认朝向与 XOY 平面垂直关系一致；需要与水平光环共面时设置 `rot: [-90, 0, 0]`。
- **静态 `.glb` 模型**：放入 `kubejs/assets/<namespace>/models/vfx/`，单模型硬上限 `10,000` 三角面，支持节点层级与内嵌 PNG 贴图；不包含骨骼动画/蒙皮。注意 `.glb` 仅支持 `.curioVfx(...)` 与 `CuriosVfx`，仍不能交给 `.armorAppearance` 或 `.itemAppearance`。
- **水体排序与光影兼容**：世界内佩戴特效延后至 `RenderLevelStageEvent.AfterTranslucentBlocks` 统一按不透明 → 半透明 → 叠加发光 → 穿墙四桶提交（GUI 预览仍即时绘制），并自动跳过 Iris 阴影 Pass；启用光影包时自动降低外晕与自发光核亮度以防 Bloom 过曝。

完整参数与表达式语法见[统一数学驱动高级 VFX](Scripting-API.md#统一数学驱动高级-vfx150-起)。

## 显示规则和排错

- 两种外观都支持 Curios 外观栏。外观栏里的物品优先用于显示，不提供功能属性；关闭功能格的显示或停用功能格后，该格的功能物品不会渲染。
- 这两个接口面向第三人称的人形渲染，不添加第一人称手臂渲染。挂件式外观要求佩戴者拥有 `HumanoidModel`；非人形、自定义骨骼和脚本自绘回调不在这两个接口的范围内。
- 联机时，观察者客户端也需要相同的 KubeCurios、启动脚本和相应资源。Builder 声明改动需要重启；只改装备资源 JSON 或贴图时，重载客户端资源即可。
- 没显示时，先按 `F5` 切第三人称，检查功能格的显示开关、对应外观格和原版盔甲。盔甲式外观再检查装备资源与贴图路径；挂件式外观可先增大缩放并把 `z` 调得更负，排除模型被身体遮住。

实际样例见[饰品试玩](../../examples/curio-playtest/README.md#佩戴外观)与[VFX 试玩样例](../../examples/vfx-playtest/README.md)。挂件注册方式参考 [Prunoideae/KubeJS-Curios](https://github.com/Prunoideae/KubeJS-Curios)，渲染实现使用 26.1.2 的 `SubmitNodeCollector`，不沿用旧版渲染回调签名。
