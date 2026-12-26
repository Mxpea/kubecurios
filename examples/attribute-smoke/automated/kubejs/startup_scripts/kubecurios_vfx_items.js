// Startup fixture & assertions for declarative curioVfx attachments.
StartupEvents.registry('item', event => {
  var vfxCurio = event.create('kubecurios_smoke:vfx_halo', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .onHit(ctx => {
      var res = ctx.vfx().magicCircle({ viewerOnly: true, radius: 1.5, duration: 20 })
      if (res === 0) {
        ctx.entity().addTag('vfx_ctx_handle_ok')
      }
    })
    .curioVfx(vfx => {
      vfx.magicCircle({
        bone: 'head',
        radius: 0.65,
        color: 0x66CCFF,
        offset: [0, -0.55, 0],
        spin: 1.2,
        points: 6,
        step: 2
      })
      vfx.trail({
        bone: 'body',
        length: 16,
        minSpeed: 0.02,
        color: 0xFFAA44,
        width: '0.08 * (1 - lag)'
      })
      vfx.glb({
        bone: 'right_arm',
        model: 'kubecurios_smoke:models/vfx/crystal.glb',
        scale: 0.4,
        rotY: 't * 90'
      })
    })

  // Assert invalid bone name is rejected.
  var badBoneRejected = false
  try {
    vfxCurio.curioVfx(vfx => {
      vfx.geometry({ bone: 'tail', type: 'ring', radius: 1.0 })
    })
  } catch (err) {
    badBoneRejected = String(err).includes('bone anchor')
  }
  if (!badBoneRejected) {
    throw new Error('curioVfx accepted invalid bone anchor')
  }

  // Assert layer cap (>16 total layers) is rejected.
  var layerCapRejected = false
  try {
    var probe = event.create('kubecurios_smoke:vfx_cap_probe', 'kubecurios:curio')
      .slot('kubecurios_smoke_ring')
    var tooMany = []
    for (var i = 0; i < 17; i++) {
      tooMany.push({ type: 'ring', radius: 1.0 + i * 0.1 })
    }
    probe.curioVfx(vfx => {
      vfx.geometry({ layers: tooMany })
    })
  } catch (err) {
    layerCapRejected = String(err).includes('layers')
  }
  if (!layerCapRejected) {
    throw new Error('curioVfx accepted >16 layers')
  }

  console.info('[KubeCurios vfx startup] PASS: curioVfx attachments registered and capped')
})
