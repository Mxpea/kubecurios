// vfx_demo:celestial_halo 主动技能视觉演出（默认按 V 键触发）
CurioScripts.define('vfx_demo:celestial_halo', {
  onActivate(ctx) {
    var player = ctx.entity()
    var vfx = ctx.vfx()

    // 1. 跟随玩家的地面星轨法阵 + 螺旋拖尾 + PNG 符文 + 头顶 .glb 晶体
    vfx.geometry({
      id: 'vfx_demo:celestial_cast',
      duration: 90,
      fadeIn: 6,
      fadeOut: 16,
      yOffset: 0.08,
      follow: true,
      uniforms: { surge: 1.0 },
      layers: [
        {
          type: 'ring',
          radiusExpr: '2.2 + 0.25 * sin(t * 3.5)',
          spinExpr: 't * 1.2',
          widthExpr: '0.075',
          hueExpr: 'fract(t * 0.22)',
          color: 0x55DDFF,
          coreColor: 0xFFFFFF,
          samples: 72,
          emissive: true
        },
        {
          type: 'star',
          points: 8,
          step: 3,
          radiusExpr: '1.95 + 0.1 * sin(t * 5)',
          spinExpr: '-t * 1.6',
          width: 0.045,
          color: 0xFFD97D,
          coreColor: 0xFFFFFF,
          emissive: true
        },
        {
          type: 'orbitTrail',
          count: 6,
          exposure: 1.1,
          samples: 24,
          xExpr: 'cos(t * 3.2 + i * tau / count) * (1.2 + 1.0 * sin(p * pi))',
          yExpr: '0.25 + 2.4 * p + 0.35 * sin(t * 3 + i * tau / count)',
          zExpr: 'sin(t * 3.2 + i * tau / count) * (1.2 + 1.0 * sin(p * pi))',
          widthExpr: '0.065 * (1 - lag * 0.7)',
          alphaExpr: '0.95 * (1 - lag * 0.85)',
          hueExpr: 'fract(0.5 + t * 0.2 + i / count - lag * 0.1)',
          coreColor: 0xFFFFFF,
          emissive: true
        },
        {
          type: 'quad',
          texture: 'vfx_demo:textures/vfx/star_rune.png',
          billboard: 'none',
          offset: [0, 0.02, 0],
          rot: [-90, 0, 0],
          sizeExpr: '4.2 + 0.25 * sin(t * 2)',
          spinExpr: 't * 0.8',
          color: 0x66EEFF,
          alphaExpr: '0.48 * (1 - 0.3 * p)',
          emissive: true
        },
        {
          type: 'glb',
          model: 'vfx_demo:models/vfx/star_crystal.glb',
          offset: [0, 2.9, 0],
          rotYExpr: 't * 140',
          scaleExpr: '0.45 + 0.08 * sin(t * 4)',
          color: 0x88EEFF,
          alphaExpr: '0.92',
          emissive: true
        }
      ]
    })

    // 2. 多环扩散冲击波
    vfx.shockwave({
      radius: 7.5,
      rings: 3,
      duration: 28,
      color: 0x66DDFF,
      coreColor: 0xFFFFFF,
      width: 0.24,
      yOffset: 0.15,
      follow: false
    })

    // 3. 16 格贴合地形的雷达波扫描 + 矿石/箱子/敌对生物穿墙高亮
    vfx.radarScan({
      radius: 16,
      duration: 50,
      bandWidth: 2.2,
      style: 'both',
      fillColor: 0x2288FF,
      fillAlpha: 0.18,
      edgeColor: 0x99FFFF,
      edgeWidth: 0.06,
      wallHeight: 1.2,
      yOffset: 0.1,
      follow: false,
      highlight: {
        blocks: ['#minecraft:diamond_ores', '#minecraft:gold_ores', '#minecraft:iron_ores', 'minecraft:chest'],
        entities: 'hostile',
        color: 0xFFBB33,
        duration: 100,
        throughWalls: true,
        maxBlocks: 24
      }
    })

    // 4. 脚下方块的穿墙高亮线框
    vfx.box(player.blockPosition().below(), {
      color: 0x66FFCC,
      coreColor: 0xFFFFFF,
      lineWidth: 0.045,
      fillColor: 0x33DDAA,
      fillAlpha: 0.18,
      throughWalls: true,
      alphaExpr: '0.65 + 0.35 * sin(t * 8)',
      duration: 80
    })
  }
})
