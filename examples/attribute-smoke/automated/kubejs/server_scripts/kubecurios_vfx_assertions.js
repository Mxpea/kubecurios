// Automated server-side verification for the unified math-driven VFX system.
var $VfxExpr = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxExpr')
var $VfxEvalCtx = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxExpr$EvalContext')
var $VfxAnchor = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxAnchor')
var $VfxLayerStyle = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$LayerStyle')
var $VfxRing = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Ring')
var $VfxPolygon = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Polygon')
var $VfxCurve = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Curve')
var $VfxDome = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Dome')
var $VfxDomeKind = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$DomeKind')
var $VfxOrbitTrail = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$OrbitTrail')
var $VfxTrail = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Trail')
var $VfxQuad = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Quad')
var $VfxBillboard = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Billboard')
var $VfxGlb = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Glb')
var $VfxGeometry = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$Geometry')
var $VfxBoxOutline = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$BoxOutline')
var $VfxFieldMode = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$FieldMode')
var $VfxFieldShape = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$FieldShape')
var $VfxFieldStyle = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$FieldStyle')
var $VfxEntityFilter = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$EntityFilter')
var $VfxFieldBounds = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$FieldBounds')
var $VfxFieldVisual = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$FieldVisual')
var $VfxHighlight = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$TargetHighlight')
var $VfxTerrainField = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxSpec$TerrainField')
var $VfxSpawnPayload = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxPayloads$SpawnVfxPayload')
var $VfxUpdatePayload = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxPayloads$UpdateVfxUniformsPayload')
var $VfxRemovePayload = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxPayloads$RemoveVfxPayload')
var $VfxPayloads = Java.loadClass('com.aurelith.kubecurios.visual.vfx.VfxPayloads')
var $VfxGlbParser = Java.loadClass('com.aurelith.kubecurios.visual.vfx.GlbParser')
var $VfxAttachmentBuilder = Java.loadClass('com.aurelith.kubecurios.visual.vfx.CurioVfxAttachment$Builder')
var $VfxIdentifier = Java.loadClass('net.minecraft.resources.Identifier')
var $VfxBlockPos = Java.loadClass('net.minecraft.core.BlockPos')
var $VfxVec3 = Java.loadClass('net.minecraft.world.phys.Vec3')
var $VfxAABB = Java.loadClass('net.minecraft.world.phys.AABB')
var $VfxOptional = Java.loadClass('java.util.Optional')
var $VfxList = Java.loadClass('java.util.List')
var $VfxMap = Java.loadClass('java.util.Map')
var $VfxEntityType = Java.loadClass('net.minecraft.world.entity.EntityType')
var $VfxSpawnReason = Java.loadClass('net.minecraft.world.entity.EntitySpawnReason')
var $VfxCuriosCap = Java.loadClass('top.theillusivec4.curios.api.CuriosCapability')

function vfxApprox(actual, expected, eps, label) {
  if (Math.abs(actual - expected) > eps) {
    throw new Error('[VFX] ' + label + ': expected ' + expected + ', got ' + actual)
  }
}

function vfxExpectThrows(fn, label) {
  var threw = false
  try {
    fn()
  } catch (err) {
    threw = true
  }
  if (!threw) {
    throw new Error('[VFX] Expected exception for: ' + label)
  }
}

function buildSyntheticGlb(triCount, translateX) {
  return $VfxGlbParser.buildSyntheticGlbForTest(triCount, translateX)
}

ServerEvents.loaded(event => {
  try {
    var server = event.server
    var level = server.overworld()

    // -----------------------------------------------------------------------
    // 1. VfxExpr evaluation, precedence, hooks, classification & safety
    // -----------------------------------------------------------------------
    var ctx = new $VfxEvalCtx()
    ctx.t = 1.5
    ctx.u = 0.25
    ctx.theta = Math.PI * 0.5
    ctx.lag = 0.4
    ctx.i = 2
    ctx.count = 6
    ctx.itemData = (k, fb) => k === 'charges' ? 5.0 : fb
    ctx.uniform = (k, fb) => k === 'power' ? 3.5 : fb

    vfxApprox($VfxExpr.compile('2 + 3 * 4').eval(ctx), 14.0, 1e-6, 'precedence')
    vfxApprox($VfxExpr.compile('2 ^ 3 ^ 2').eval(ctx), 512.0, 1e-6, 'right-assoc pow')
    vfxApprox($VfxExpr.compile('-2 ^ 2').eval(ctx), -4.0, 1e-6, 'unary minus vs pow')
    vfxApprox($VfxExpr.compile('2 ^ -3').eval(ctx), 0.125, 1e-6, 'negative exponent')
    vfxApprox($VfxExpr.compile('sin(pi / 2)').eval(ctx), 1.0, 1e-6, 'sin(pi/2)')
    vfxApprox($VfxExpr.compile('cos(0)').eval(ctx), 1.0, 1e-6, 'cos(0)')
    vfxApprox($VfxExpr.compile('clamp(5, 0, 2)').eval(ctx), 2.0, 1e-6, 'clamp')
    vfxApprox($VfxExpr.compile('lerp(10, 20, 0.25)').eval(ctx), 12.5, 1e-6, 'lerp')
    vfxApprox($VfxExpr.compile('smoothstep(0, 1, 0.5)').eval(ctx), 0.5, 1e-6, 'smoothstep')
    vfxApprox($VfxExpr.compile('fract(2.75)').eval(ctx), 0.75, 1e-6, 'fract')
    vfxApprox($VfxExpr.compile('floor(2.75)').eval(ctx), 2.0, 1e-6, 'floor')
    vfxApprox($VfxExpr.compile('ceil(2.25)').eval(ctx), 3.0, 1e-6, 'ceil')
    vfxApprox($VfxExpr.compile('mod(-1, 4)').eval(ctx), 3.0, 1e-6, 'mod')
    var h = $VfxExpr.compile('hash(1, 2)').eval(ctx)
    smokeCheck(h >= 0.0 && h < 1.0, 'hash(1, 2) must be in [0, 1), got ' + h)
    vfxApprox($VfxExpr.compile('itemData("charges", 1)').eval(ctx), 5.0, 1e-6, 'itemData hit')
    vfxApprox($VfxExpr.compile('itemData("missing", 7)').eval(ctx), 7.0, 1e-6, 'itemData fallback')
    vfxApprox($VfxExpr.compile('uniform("power", 1)').eval(ctx), 3.5, 1e-6, 'uniform hit')
    vfxApprox($VfxExpr.compile('uniform("missing", 9)').eval(ctx), 9.0, 1e-6, 'uniform fallback')
    vfxApprox($VfxExpr.compile('1 / 0').eval(ctx), 0.0, 1e-6, 'div by zero guard')
    vfxApprox($VfxExpr.compile('sqrt(-9)').eval(ctx), 0.0, 1e-6, 'sqrt negative guard')

    smokeCheck($VfxExpr.compile('sin(t) + uniform("power", 1)').isPerFrame() === true, 'perFrame expr misclassified')
    smokeCheck($VfxExpr.compile('sin(t + u)').isPerFrame() === false, 'u expr should not be perFrame')
    smokeCheck($VfxExpr.compile('cos(theta)').isPerFrame() === false, 'theta expr should not be perFrame')
    smokeCheck($VfxExpr.compile('1 - lag').isPerFrame() === false, 'lag expr should not be perFrame')
    smokeCheck($VfxExpr.compile('i * 2').isPerFrame() === false, 'i expr should not be perFrame')

    vfxExpectThrows(() => $VfxExpr.compile(''), 'empty expr')
    vfxExpectThrows(() => $VfxExpr.compile('1 + * 2'), 'malformed expr')
    vfxExpectThrows(() => $VfxExpr.compile('nope(1)'), 'unknown function')
    var longSrc = '1'
    for (var l = 0; l < 140; l++) longSrc += '+1'
    vfxExpectThrows(() => $VfxExpr.compile(longSrc), 'expr > 256 chars')

    // -----------------------------------------------------------------------
    // 2. StreamCodec round-trip for ALL payloads & ALL 8 geometry layers
    // -----------------------------------------------------------------------
    var reg = server.registryAccess()
    var dimId = $VfxIdentifier.parse('minecraft:overworld')
    var anchor = $VfxAnchor.fixed(new $VfxVec3(1.5, 64.0, -2.5))
    var style = $VfxLayerStyle.DEFAULT
    var layers = $VfxList.of(
      new $VfxRing(style, $VfxExpr.compile('1.5 + 0.2 * sin(t)'), $VfxExpr.compile('t'), 0.0, 6.28, 32),
      new $VfxPolygon(style, 6, 2, $VfxExpr.ofConstant(2.0), $VfxExpr.compile('-t')),
      new $VfxCurve(style, true, $VfxExpr.compile('1 + 0.3 * sin(5 * theta)'), $VfxExpr.ZERO, $VfxExpr.ZERO, true, 48),
      new $VfxDome(style, $VfxDomeKind.DOME, $VfxExpr.ofConstant(2.5), $VfxExpr.ofConstant(2.0), 6, 12, 0.2, true),
      new $VfxOrbitTrail(style, 3, 1.0, 16, false, $VfxExpr.ofConstant(1.5), $VfxExpr.compile('t + i'), $VfxExpr.ZERO, $VfxExpr.ZERO, $VfxExpr.ZERO),
      new $VfxTrail(style, 20, 0.02),
      new $VfxQuad(style, $VfxIdentifier.parse('kubecurios:vfx/white'), $VfxBillboard.FULL, $VfxExpr.ofConstant(1.2), $VfxExpr.compile('t')),
      new $VfxGlb(style, $VfxIdentifier.parse('kubecurios_smoke:models/vfx/crystal.glb'), $VfxExpr.ZERO, $VfxExpr.compile('t * 45'), $VfxExpr.ZERO)
    )
    var geomPacket = new $VfxSpawnPayload(dimId, $VfxOptional.of('geom_test'), anchor, 80, 5, 10,
      $VfxMap.of('power', 2.5), new $VfxGeometry(layers))
    smokeCheck(geomPacket.isValid(), 'geomPacket should be valid')
    var dec1 = $VfxPayloads.roundTrip(reg, $VfxSpawnPayload.CODEC, geomPacket)
    smokeCheck(dec1.id().get() === 'geom_test' && dec1.spec().layers().size() === 8, 'Geometry round-trip mismatch')

    var boxPacket = new $VfxSpawnPayload(dimId, $VfxOptional.of('box_test'), anchor, 60, 0, 5, $VfxMap.of(),
      new $VfxBoxOutline($VfxList.of(new $VfxBlockPos(1, 64, 2)), $VfxOptional.of(new $VfxAABB(0, 60, 0, 3, 63, 3)),
        0xFFAA00, 0xFFFFFF, 0.04, 0xFFAA00, 0.15, true, $VfxExpr.ofConstant(1.0)))
    var dec2 = $VfxPayloads.roundTrip(reg, $VfxSpawnPayload.CODEC, boxPacket)
    smokeCheck(dec2.spec().throughWalls() === true && dec2.spec().blocks().size() === 1, 'BoxOutline round-trip mismatch')

    var fieldSpec = new $VfxTerrainField(
      new $VfxFieldBounds($VfxFieldMode.WAVE, $VfxFieldShape.SECTOR, 16.0, $VfxExpr.compile('12 + 2 * sin(theta)'), 45.0, 90.0),
      new $VfxFieldVisual($VfxFieldStyle.BOTH, 0x33AAFF, 0.2, 0xFFFFFF, 0.06, 2.0, 1.5, $VfxExpr.ONE),
      $VfxOptional.of(new $VfxHighlight($VfxList.of('minecraft:diamond_ore'), $VfxEntityFilter.HOSTILE, 0xFF5533, 60, true, 16)))
    var fieldPacket = new $VfxSpawnPayload(dimId, $VfxOptional.of('field_test'), anchor, 60, 4, 8, $VfxMap.of(), fieldSpec)
    var dec3 = $VfxPayloads.roundTrip(reg, $VfxSpawnPayload.CODEC, fieldPacket)
    smokeCheck(dec3.spec().highlight().isPresent() && dec3.spec().bounds().maxRadius() === 16.0, 'TerrainField round-trip mismatch')

    var updPacket = new $VfxUpdatePayload(dimId, 'geom_test', $VfxMap.of('power', 5.0), 0.5)
    var dec4 = $VfxPayloads.roundTrip(reg, $VfxUpdatePayload.CODEC, updPacket)
    smokeCheck(dec4.id() === 'geom_test' && Number(dec4.uniforms().get('power')) === 5.0, 'UpdateVfxUniforms round-trip mismatch')

    var remPacket = new $VfxRemovePayload(dimId, 'geom_test')
    var dec5 = $VfxPayloads.roundTrip(reg, $VfxRemovePayload.CODEC, remPacket)
    smokeCheck(dec5.id() === 'geom_test', 'RemoveVfx round-trip mismatch')

    // -----------------------------------------------------------------------
    // 3. Server-side CurioVfx guards & KubeJS binding CuriosVfx
    // -----------------------------------------------------------------------
    var origin = new $VfxVec3(0, 64, 0)
    // No client connected on dedicated smoke server, so valid calls safely return 0.
    smokeCheck(CuriosVfx.magicCircle(level, origin, { radius: 2.0, duration: 40 }) === 0, 'magicCircle should return 0 with no players')
    smokeCheck(CuriosVfx.shockwave(level, origin, { radius: 4.0, duration: 20 }) === 0, 'shockwave should return 0 with no players')
    smokeCheck(CuriosVfx.shieldDome(level, origin, { radius: 2.0, duration: 40 }) === 0, 'shieldDome should return 0 with no players')
    smokeCheck(CuriosVfx.radarScan(level, origin, { radius: 12.0, duration: 40 }) === 0, 'radarScan should return 0 with no players')
    smokeCheck(CuriosVfx.box(level, new $VfxBlockPos(0, 64, 0), { throughWalls: true, duration: 20 }) === 0, 'box should return 0')
    smokeCheck(CuriosVfx.update(level, 'geom_test', { power: 4.0 }, 0.3) === 0, 'update should return 0')
    smokeCheck(CuriosVfx.remove(level, 'geom_test') === 0, 'remove should return 0')
    // Private viewer guard: missing/null viewer must return 0 and never broadcast.
    smokeCheck(CuriosVfx.geometry(level, origin, { viewer: null, type: 'ring' }) === 0, 'viewer:null must return 0')
    smokeCheck(CuriosVfx.geometry(level, origin, { viewerOnly: true, type: 'ring' }) === 0, 'viewerOnly without viewer must return 0')

    // Cap & validation rejections
    vfxExpectThrows(() => CuriosVfx.geometry(level, origin, { duration: 0, type: 'ring' }), 'duration 0')
    vfxExpectThrows(() => CuriosVfx.geometry(level, origin, { duration: 6001, type: 'ring' }), 'duration > 6000')
    vfxExpectThrows(() => CuriosVfx.geometry(level, origin, { duration: 10, fadeIn: 8, fadeOut: 5, type: 'ring' }), 'fades > duration')
    vfxExpectThrows(() => CuriosVfx.terrainField(level, origin, { radius: 49.0 }), 'terrainField radius > 48')
    vfxExpectThrows(() => CuriosVfx.terrainField(level, origin, { radius: 0.0 }), 'terrainField radius 0')
    vfxExpectThrows(() => CuriosVfx.geometry(level, origin, { type: 'orbitTrail', count: 64, samples: 48 }), 'orbitTrail total > 1536')

    var tooManyBlocks = []
    for (var b = 0; b < 257; b++) tooManyBlocks.push(new $VfxBlockPos(b, 64, 0))
    vfxExpectThrows(() => CuriosVfx.blocks(level, tooManyBlocks, { duration: 20 }), 'blocks > 256')

    // *Expr option aliases (orbitTrail & glb rotExpr)
    smokeCheck(CuriosVfx.geometry(level, origin, {
      type: 'orbitTrail',
      count: 4,
      samples: 16,
      radiusExpr: '1.5 + 0.2 * sin(t)',
      angleExpr: 't * 2 + i * tau / count',
      widthExpr: '0.08 * (1 - lag)',
      alphaExpr: '1 - lag',
      hueExpr: 'fract(t * 0.2 + i / count)'
    }) === 0, 'orbitTrail *Expr aliases should succeed')
    smokeCheck(CuriosVfx.geometry(level, origin, {
      type: 'glb',
      model: 'kubecurios_smoke:models/vfx/crystal.glb',
      rotExpr: [0, 't * 90', 0],
      scaleExpr: '1 + 0.1 * sin(t)'
    }) === 0, 'glb rotExpr alias should succeed')

    // magicCircle *Expr aliases (radiusExpr, spinExpr, alphaExpr, hueExpr, spinSpeed, spin formula)
    smokeCheck(CuriosVfx.magicCircle(level, origin, {
      radiusExpr: '2 + 0.5 * sin(t)',
      spinExpr: 't * 3',
      alphaExpr: '0.75',
      hueExpr: '0.4',
      duration: 40
    }) === 0, 'magicCircle *Expr aliases should succeed')
    smokeCheck(CuriosVfx.magicCircle(level, origin, { spinSpeed: 0.75, duration: 40 }) === 0, 'magicCircle spinSpeed should succeed')
    smokeCheck(CuriosVfx.magicCircle(level, origin, { spin: 't * 2', duration: 40 }) === 0, 'magicCircle string spin should succeed')
    var mcAtt = new $VfxAttachmentBuilder().magicCircle({
      radiusExpr: '2 + 0.5 * sin(t)',
      spinExpr: 't * 3',
      alphaExpr: '0.75',
      hueExpr: '0.4'
    }).build()
    var mcLayers = mcAtt.get(0).layers()
    smokeCheck(mcLayers.size() === 3, 'magicCircle should produce 3 layers')
    var mcCtx = new $VfxEvalCtx()
    mcCtx.t = Math.PI * 0.5
    var mcExpectedR = 2.0 + 0.5 * Math.sin(mcCtx.t)
    vfxApprox(mcLayers.get(0).radius().eval(mcCtx), mcExpectedR, 1e-6, 'magicCircle outer radiusExpr')
    vfxApprox(mcLayers.get(1).radius().eval(mcCtx), mcExpectedR * 0.88, 1e-6, 'magicCircle mid radiusExpr')
    vfxApprox(mcLayers.get(2).radius().eval(mcCtx), mcExpectedR * 0.52, 1e-6, 'magicCircle inner radiusExpr')
    vfxApprox(mcLayers.get(0).spin().eval(mcCtx), mcCtx.t * 3.0, 1e-6, 'magicCircle outer spinExpr')
    vfxApprox(mcLayers.get(1).spin().eval(mcCtx), -mcCtx.t * 3.0 * 1.4, 1e-6, 'magicCircle inner spinExpr')
    vfxApprox(mcLayers.get(0).style().alpha().eval(mcCtx), 0.75, 1e-6, 'magicCircle alphaExpr')
    vfxApprox(mcLayers.get(0).style().hue().eval(mcCtx), 0.4, 1e-6, 'magicCircle hueExpr')

    // End-to-end ctx.vfx() check via onHit on a zombie wearing kubecurios_smoke:vfx_halo
    var vfxAttacker = $VfxEntityType.ZOMBIE.create(level, $VfxSpawnReason.COMMAND)
    var vfxTarget = $VfxEntityType.ZOMBIE.create(level, $VfxSpawnReason.COMMAND)
    vfxAttacker.setNoAi(true); vfxAttacker.setNoGravity(true); vfxAttacker.setPos(20.5, 100.0, 20.5)
    vfxTarget.setNoAi(true); vfxTarget.setNoGravity(true); vfxTarget.setPos(21.5, 100.0, 20.5)
    level.addFreshEntity(vfxAttacker)
    level.addFreshEntity(vfxTarget)
    try {
      var vfxRingInv = vfxAttacker.getCapability($VfxCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks()
      smokeCheck(vfxRingInv.insertItem(0, Item.of('kubecurios_smoke:vfx_halo'), false).isEmpty(),
        'Could not equip vfx_halo on probe zombie')
      vfxTarget.hurtServer(level, level.damageSources().mobAttack(vfxAttacker), 1.0)
      smokeCheck(vfxAttacker.entityTags().contains('vfx_ctx_handle_ok'), 'ctx.vfx() onHit callback did not fire or returned nonzero')
    } finally {
      vfxAttacker.discard()
      vfxTarget.discard()
    }

    // Check curioVfx item actually stored its 3 attachments on the registered item.
    var vfxItem = Item.of('kubecurios_smoke:vfx_halo').getItem()
    smokeCheck(vfxItem.curioVfxAttachments().size() === 3, 'Expected 3 curioVfx attachments on vfx_halo')

    // -----------------------------------------------------------------------
    // 4. Pure-Java GlbParser tests (valid 1-tri, invalid magic, >10k tri cap)
    // -----------------------------------------------------------------------
    var parsed = $VfxGlbParser.parse(buildSyntheticGlb(1, 2.5))
    smokeCheck(parsed.triangleCount() === 1, 'GlbParser expected 1 triangle')
    smokeCheck(parsed.primitives().size() === 1, 'GlbParser expected 1 primitive')
    var prim = parsed.primitives().get(0)
    vfxApprox(prim.positions()[0], 2.5, 1e-5, 'GLB node translation X')
    vfxApprox(prim.positions()[3], 3.5, 1e-5, 'GLB vertex 1 X')
    vfxApprox(prim.normals()[2], 1.0, 1e-5, 'GLB normal Z')
    vfxApprox(prim.uvs()[2], 1.0, 1e-5, 'GLB UV1 U')
    smokeCheck(prim.indices().length === 3 && prim.indices()[2] === 2, 'GLB indices mismatch')

    var badMagic = buildSyntheticGlb(1, 0.0)
    badMagic[0] = 0x00
    vfxExpectThrows(() => $VfxGlbParser.parse(badMagic), 'invalid GLB magic')
    vfxExpectThrows(() => $VfxGlbParser.parse(buildSyntheticGlb(10001, 0.0)), 'GLB > 10000 triangles')

    var hierarchyParsed = $VfxGlbParser.parse($VfxGlbParser.buildSyntheticHierarchyGlbNoScenesForTest(2.0, 1.5))
    smokeCheck(hierarchyParsed.triangleCount() === 1, 'GLB hierarchy without scenes duplicated triangles: ' + hierarchyParsed.triangleCount())
    smokeCheck(hierarchyParsed.primitives().size() === 1, 'GLB hierarchy without scenes duplicated primitives: ' + hierarchyParsed.primitives().size())
    vfxApprox(hierarchyParsed.primitives().get(0).positions()[0], 3.5, 1e-5, 'GLB hierarchy without scenes combined translation X')

    console.info('[KubeCurios vfx] PASS: VfxExpr, StreamCodec round-trip, CurioVfx guards, GlbParser and curioVfx attachment')
  } catch (err) {
    console.error('[KubeCurios smoke] FAIL: vfx assertions failed: ' + err)
    throw err
  }
})
