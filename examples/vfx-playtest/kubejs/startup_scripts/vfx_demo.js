// vfx_demo 物品注册：按大类组织
StartupEvents.registry('item', event => {
  // 头饰
  event.create('vfx_demo:celestial_halo', 'kubecurios:curio')
    .slot('vfx_demo_halo')
    .displayName('星轨圣环')
    .texture('minecraft:item/nether_star')
    .script('vfx_demo:celestial_halo')
    .activeSkillCooldown(100)
    .hudDisplay()
    .slotGlow(0x66DDFF, 'ready')
    .holdTooltip(
      'shift',
      '圣环与技能说明',
      '佩戴后在头后上方生成偏离头部、面向头部倾斜且绕自身中心自转的数学星环、符文贴图与 .glb 晶体。',
      '按 V 键释放星轨法阵、冲击波、16 格穿墙地形雷达扫描与脚下方框标记（冷却 5 秒）。'
    )
    .curioVfx(vfx => {
      // 光环整体相对 Curios head 骨骼偏移到头后上方，再经 Axis.XP(180) 翻转后 +Y 朝上
      // 所有图层共享中心 offset: [0, 0.74, -0.40] 与倾角 rot: [-38, 0, 0]（朝向头部倾斜且绕自身中心旋转，完全离头不穿模）
      vfx.geometry({
        bone: 'head',
        layers: [
          {
            type: 'curve',
            offset: [0, 0.74, -0.40],
            rot: [-38, 0, 0],
            rExpr: '0.48 + 0.045 * sin(6 * theta + t * 4) + 0.015 * sin(t * 2)',
            closed: true,
            samples: 96,
            widthExpr: '0.024 + 0.008 * sin(6 * theta - t * 3)',
            hueExpr: 'fract(theta / tau + t * 0.12)',
            color: 0x66CCFF,
            coreColor: 0xFFFFFF,
            emissive: true
          },
          {
            type: 'star',
            offset: [0, 0.74, -0.40],
            rot: [-38, 0, 0],
            points: 6,
            step: 2,
            radiusExpr: '0.38 + 0.015 * sin(t * 3)',
            spinExpr: '-t * 1.4',
            width: 0.018,
            color: 0xFFD97D,
            coreColor: 0xFFF8DD,
            emissive: true
          },
          {
            type: 'ring',
            offset: [0, 0.74, -0.40],
            rot: [-38, 0, 0],
            radiusExpr: '0.43',
            spinExpr: 't * 1.0',
            width: 0.020,
            color: 0x55DDFF,
            coreColor: 0xFFFFFF,
            samples: 64,
            emissive: true
          },
          {
            type: 'orbitTrail',
            offset: [0, 0.74, -0.40],
            rot: [-38, 0, 0],
            count: 3,
            exposure: 0.85,
            samples: 24,
            radiusExpr: '0.54 + 0.04 * sin(t * 3 + i * 2)',
            angleExpr: 't * 2.6 + i * tau / count',
            tiltXExpr: '0.26 * sin(t + i)',
            tiltZExpr: '0.26 * cos(t + i)',
            widthExpr: '0.026 * (1 - lag * 0.7)',
            alphaExpr: '0.95 * (1 - lag * 0.85)',
            hueExpr: 'fract(0.55 + 0.18 * sin(t * 0.6 + i) - lag * 0.12)',
            coreColor: 0xFFFFFF,
            emissive: true
          },
          {
            // quad 默认位于 XY 平面，相对 XZ 圆环再绕 X 轴旋转 -90°（-38 - 90 = -128）使其与光环完全共面
            type: 'quad',
            texture: 'vfx_demo:textures/vfx/star_rune.png',
            billboard: 'none',
            offset: [0, 0.74, -0.40],
            rot: [-128, 0, 0],
            sizeExpr: '0.82 + 0.04 * sin(t * 2.5)',
            spinExpr: 't * 0.85',
            color: 0x88EEFF,
            alphaExpr: '0.55 + 0.15 * sin(t * 2)',
            emissive: true
          }
        ]
      })

      // 中心悬浮自转的 .glb 八面体水晶
      vfx.glb({
        bone: 'head',
        model: 'vfx_demo:models/vfx/star_crystal.glb',
        offset: [0, 0.74, -0.40],
        rot: [-38, 0, 0],
        rotYExpr: 't * 110',
        scaleExpr: '0.16 + 0.02 * sin(t * 3)',
        color: 0x99EEFF,
        alphaExpr: '0.88',
        emissive: true
      })
    })
})
