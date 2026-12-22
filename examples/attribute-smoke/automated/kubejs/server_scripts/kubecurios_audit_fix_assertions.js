// Formal server-side regression assertions for audit bug fixes (Bugs 1-6, 9-11).
const $AuditFixEntityType = Java.loadClass('net.minecraft.world.entity.EntityType')
const $AuditFixSpawnReason = Java.loadClass('net.minecraft.world.entity.EntitySpawnReason')
const $AuditFixCuriosCap = Java.loadClass('top.theillusivec4.curios.api.CuriosCapability')
const $AuditFixCuriosSlotTypes = Java.loadClass('top.theillusivec4.curios.api.CuriosSlotTypes')
const $AuditFixAttributes = Java.loadClass('net.minecraft.world.entity.ai.attributes.Attributes')
const $AuditFixTooltipCtx = Java.loadClass('net.minecraft.world.item.Item$TooltipContext')
const $AuditFixTooltipFlag = Java.loadClass('net.minecraft.world.item.TooltipFlag')
const $AuditFixCurioTooltipCtx = Java.loadClass('com.aurelith.kubecurios.visual.CurioTooltipContext')
const $AuditFixCurioTooltipState = Java.loadClass('com.aurelith.kubecurios.visual.CurioTooltipContext$State')
const $AuditFixActiveSkill = Java.loadClass('com.aurelith.kubecurios.script.CurioActiveSkill')
const $AuditFixWhitelist = Java.loadClass('com.aurelith.kubecurios.curio.CurioSlotWhitelist')
const $AuditFixWearTime = Java.loadClass('com.aurelith.kubecurios.curio.CurioWearTime')
const $AuditFixSlotContext = Java.loadClass('top.theillusivec4.curios.api.SlotContext')
const $AuditFixFakePlayerFactory = Java.loadClass('net.neoforged.neoforge.common.util.FakePlayerFactory')
const $AuditFixGameProfile = Java.loadClass('com.mojang.authlib.GameProfile')
const $AuditFixUUID = Java.loadClass('java.util.UUID')
const $AuditFixTranslatable = Java.loadClass('net.minecraft.network.chat.contents.TranslatableContents')
const $AuditFixList = Java.loadClass('java.util.List')
const $AuditFixArrayList = Java.loadClass('java.util.ArrayList')

let auditFixState = null

function makeAuditFixZombie(level, x, zPos) {
  let z = $AuditFixEntityType.ZOMBIE.create(level, $AuditFixSpawnReason.COMMAND)
  z.setNoAi(true)
  z.setNoGravity(true)
  z.setPersistenceRequired()
  z.setPos(x, 100.0, zPos)
  smokeCheck(level.addFreshEntity(z), 'Could not add audit fix probe zombie')
  return z
}

ServerEvents.loaded(event => {
  try {
    let level = event.server.overworld()
    auditFixState = { tick: 0, entities: [] }

    // --- Bug 2: universal 'curio' slot <-> kubecurios:whitelist bidirectional match ---
    let universalStack = Item.of('kubecurios_smoke:audit_universal')
    let universalSlots = $AuditFixCuriosSlotTypes.getItemSlotTypes(universalStack, false)
    smokeCheck(universalSlots.containsKey('kubecurios_smoke_ring')
      && universalSlots.containsKey('kubecurios_probe_extra'),
      'Universal .slot("curio") item was not accepted by kubecurios:whitelist slots')
    let wardSlots = $AuditFixCuriosSlotTypes.getItemSlotTypes(Item.of('kubecurios_smoke:ward_ring'), false)
    smokeCheck(wardSlots.containsKey('curio'),
      'Named-slot curio was not accepted by universal curio slot')
    smokeCheck(!$AuditFixCuriosSlotTypes.getItemSlotTypes(Item.of('minecraft:stone'), false).containsKey('kubecurios_smoke_ring'),
      'Whitelist accepted minecraft:stone after universal curio fix')
    let diagnostics = $AuditFixWhitelist.collectDiagnostics()
    for (let i = 0; i < diagnostics.size(); i++) {
      var diag = diagnostics.get(i)
      smokeCheck(!(diag.warning() && diag.message().includes("slot 'curio'")),
        `Unexpected warning for universal curio slot: ${diag.message()}`)
    }

    let z2 = makeAuditFixZombie(level, 4.5, 8.5)
    auditFixState.entities.push(z2)
    let ring2 = z2.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks()
    smokeCheck(ring2.insertItem(0, universalStack.copy(), false).isEmpty(),
      'Universal .slot("curio") item could not be inserted into kubecurios_smoke_ring')
    smokeCheck(CuriosUtils.isEquipped(z2, 'kubecurios_smoke_ring'),
      'Universal item in kubecurios_smoke_ring was not reported as equipped')

    // --- Bug 9: null guards on MyCuriosUtils & CurioActiveSkill ---
    smokeCheck(CuriosUtils.isEquipped(z2, null) === false, 'isEquipped(z, null) should return false')
    smokeCheck(CuriosUtils.isEquipped(null, 'kubecurios_smoke_ring') === false, 'isEquipped(null, slot) should return false')
    smokeCheck(CuriosUtils.findEquipped(null, 'kubecurios_smoke:ward_ring').isEmpty(), 'findEquipped(null, id) should return empty list')
    smokeCheck(CuriosUtils.findEquipped(z2, null).isEmpty(), 'findEquipped(z, null) should return empty list')
    smokeCheck(CuriosUtils.getSlotItem(null, 'kubecurios_smoke_ring', 0).isEmpty(), 'getSlotItem(null, ...) should return empty stack')
    smokeCheck(CuriosUtils.getSlotItem(z2, null, 0).isEmpty(), 'getSlotItem(z, null, 0) should return empty stack')
    smokeCheck(CuriosUtils.clearSlot(null, 'kubecurios_smoke_ring', 0) === false, 'clearSlot(null, ...) should return false')
    smokeCheck(CuriosUtils.clearSlot(z2, null, 0) === false, 'clearSlot(z, null, 0) should return false')
    smokeCheck(CuriosUtils.replaceSlot(null, 'kubecurios_smoke_ring', 0, 'minecraft:amethyst_shard') === false, 'replaceSlot(null, ...) should return false')
    smokeCheck(CuriosUtils.replaceSlot(z2, null, 0, 'minecraft:amethyst_shard') === false, 'replaceSlot(z, null, ...) should return false')
    smokeCheck(CuriosUtils.itemId(null) === null, 'itemId(null) should return null')
    smokeCheck(CuriosUtils.activeSkillCooldownDeadline(null, 'kubecurios_smoke:shadow_ring') === 0, 'activeSkillCooldownDeadline(null, id) should return 0')
    smokeCheck(CuriosUtils.setActiveSkillCooldownPercent(null, 'kubecurios_smoke:shadow_ring', 50) === false, 'setActiveSkillCooldownPercent(null, ...) should return false')
    smokeCheck(CuriosUtils.setActiveSkillCooldownSeconds(null, 'kubecurios_smoke:shadow_ring', 5) === false, 'setActiveSkillCooldownSeconds(null, ...) should return false')
    smokeCheck(CuriosUtils.resetActiveSkillCooldown(null, 'kubecurios_smoke:shadow_ring') === false, 'resetActiveSkillCooldown(null, ...) should return false')
    smokeCheck($AuditFixActiveSkill.cooldownDeadline(null, 'kubecurios_smoke:shadow_ring') === 0, 'CurioActiveSkill.cooldownDeadline(null, id) should return 0')

    // --- Bug 10: CurioTooltipContext.line(null) safety ---
    let tipLines = new $AuditFixArrayList()
    let tipState = new $AuditFixCurioTooltipState(universalStack, null, false, 0, 0, 0, false, name => false)
    let tipCtx = new $AuditFixCurioTooltipCtx(tipState, tipLines)
    tipCtx['line(net.minecraft.network.chat.Component)'](null)
    tipCtx['line(java.lang.String)'](null)
    tipCtx.line('audit-ok')
    let actualLines = tipCtx.lines()
    smokeCheck($AuditFixList.copyOf(actualLines).size() === 1 && actualLines.get(0).getString() === 'audit-ok',
      `CurioTooltipContext.line(null) corrupted lines: ${actualLines}`)

    // --- Bug 11: provokeRadius tooltip strips trailing .0 ---
    let auraTips = Item.of('kubecurios_smoke:aggro_aura').getTooltipLines($AuditFixTooltipCtx.EMPTY, null, $AuditFixTooltipFlag.NORMAL)
    let provokeLine = ''
    for (let i = 0; i < auraTips.size(); i++) {
      var contents = auraTips.get(i).getContents()
      if (contents instanceof $AuditFixTranslatable && contents.getKey() === 'kubecurios.tooltip.aggro.provoke') {
        provokeLine = auraTips.get(i).getString()
        break
      }
    }
    smokeCheck(provokeLine.includes('6') && !provokeLine.includes('6.0'),
      `provokeRadius tooltip should format 6 without .0, got: "${provokeLine}"`)

    // --- Setup Bug 1: inline onHit wear time ---
    let z1 = makeAuditFixZombie(level, 6.5, 8.5)
    let p1 = $AuditFixEntityType.PIG.create(level, $AuditFixSpawnReason.COMMAND)
    p1.setNoAi(true); p1.setNoGravity(true); p1.setPos(7.5, 100.0, 8.5); level.addFreshEntity(p1)
    z1.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks()
      .setStackInSlot(0, Item.of('kubecurios_smoke:audit_inline_hit'))
    auditFixState.z1 = z1; auditFixState.p1 = p1
    auditFixState.entities.push(z1, p1)

    // --- Setup Bug 3: modifier ID collision ---
    let z3 = makeAuditFixZombie(level, 8.5, 8.5)
    let inv3 = z3.getCapability($AuditFixCuriosCap.INVENTORY)
    auditFixState.z3BaseArmor = z3.getAttributeValue($AuditFixAttributes.ARMOR)
    inv3.getCurios().get('kubecurios_probe_extra').getStacks()
      .setStackInSlot(0, Item.of('kubecurios_smoke:audit_col/kubecurios_smoke_ring'))
    inv3.getCurios().get('kubecurios_smoke_ring').getStacks()
      .setStackInSlot(0, Item.of('kubecurios_smoke:audit_col'))
    auditFixState.z3 = z3
    auditFixState.entities.push(z3)

    // --- Setup Bug 4: dead attacker must not trigger onHit or onKill ---
    let z4 = makeAuditFixZombie(level, 10.5, 8.5)
    let p4 = $AuditFixEntityType.PIG.create(level, $AuditFixSpawnReason.COMMAND)
    p4.setNoAi(true); p4.setNoGravity(true); p4.setPos(11.5, 100.0, 8.5); level.addFreshEntity(p4)
    z4.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks()
      .setStackInSlot(0, Item.of('kubecurios_smoke:audit_dead_hit'))
    z4.setHealth(0)
    let arrow4 = $AuditFixEntityType.ARROW.create(level, $AuditFixSpawnReason.COMMAND)
    p4.hurtServer(level, p4.damageSources().arrow(arrow4, z4), 100)
    smokeCheck(!z4.entityTags().contains('audit_dead_hit_ran'),
      'Dead attacker triggered onHit')
    auditFixState.z4 = z4
    auditFixState.entities.push(z4, p4)

    // --- Setup Bug 5: mid-loop equipmentModifiers unequip ---
    let z5 = makeAuditFixZombie(level, 6.5, 11.5)
    auditFixState.z5BaseArmor = z5.getAttributeValue($AuditFixAttributes.ARMOR)
    let stacks5 = z5.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks()
    stacks5.setStackInSlot(0, Item.of('kubecurios_smoke:audit_mod_a'))
    stacks5.setStackInSlot(1, Item.of('kubecurios_smoke:audit_mod_z'))
    auditFixState.z5 = z5
    auditFixState.entities.push(z5)

    // --- Setup Bug 6: onEquip/onUnequip must not fire on non-declared slot ---
    let z6 = makeAuditFixZombie(level, 8.5, 11.5)
    let extra6 = z6.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_probe_extra').getStacks()
    extra6.setStackInSlot(0, Item.of('kubecurios_smoke:audit_wrong_slot'))
    auditFixState.z6 = z6
    auditFixState.extra6 = extra6
    auditFixState.entities.push(z6)
  } catch (err) {
    stopSmoke(event.server, err)
  }
})

ServerEvents.tick(event => {
  if (!auditFixState) return
  try {
    auditFixState.tick++
    let level = event.server.overworld()

    if (auditFixState.tick === 3 && auditFixState.z4) {
      let z4 = auditFixState.z4
      smokeCheck(!z4.entityTags().contains('audit_dead_kill_ran'),
        'Dead killer triggered delayed onKill')
    }

    if (auditFixState.tick === 10 && auditFixState.z1) {
      // Bug 1
      let z1 = auditFixState.z1
      let p1 = auditFixState.p1
      p1.invulnerableTime = 0
      p1.hurtServer(level, p1.damageSources().mobAttack(z1), 2)
      let ticks = z1.getPersistentData().getLongOr('audit_inline_equipped_ticks', -1)
      smokeCheck(z1.entityTags().contains('audit_inline_hit_ran') && ticks >= 5,
        `Inline onHit curio did not track wear time (ran=${z1.entityTags().contains('audit_inline_hit_ran')}, ticks=${ticks})`)

      // Bug 3 (both equipped)
      let z3 = auditFixState.z3
      auditFixState.z3ArmorBoth = z3.getAttributeValue($AuditFixAttributes.ARMOR) - auditFixState.z3BaseArmor
      smokeCheck(Math.abs(auditFixState.z3ArmorBoth - 15) < 0.001,
        `Modifier ID collision: expected +15 armor with both equipped, got ${auditFixState.z3ArmorBoth}`)
      z3.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_probe_extra').getStacks()
        .setStackInSlot(0, Item.of('minecraft:air'))

      // Bug 5
      let z5 = auditFixState.z5
      let slot1After = z5.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks().getStackInSlot(1)
      let z5Delta = z5.getAttributeValue($AuditFixAttributes.ARMOR) - auditFixState.z5BaseArmor
      smokeCheck(slot1After.isEmpty() && !z5.entityTags().contains('audit_mod_victim_ran_after_unequip')
        && Math.abs(z5Delta - 2) < 0.001,
        `Mid-loop unequip failed (slot1Empty=${slot1After.isEmpty()}, victimRan=${z5.entityTags().contains('audit_mod_victim_ran_after_unequip')}, armorDelta=${z5Delta})`)

      // Bug 6: unequip from undeclared slot, then equip into declared slot
      let z6 = auditFixState.z6
      auditFixState.extra6.setStackInSlot(0, Item.of('minecraft:air'))
      z6.getCapability($AuditFixCuriosCap.INVENTORY).getCurios().get('kubecurios_smoke_ring').getStacks()
        .setStackInSlot(0, Item.of('kubecurios_smoke:audit_wrong_slot'))

      // Review fix 1: CurioWearTime.set(..., 0) after same-tick tick must not leave stale syncedActive
      let wearPlayer = $AuditFixFakePlayerFactory.get(level, new $AuditFixGameProfile($AuditFixUUID.randomUUID(), 'WearSyncProbe'))
      let chargedStack = Item.of('kubecurios_smoke:charged_ring')
      let slotCtx = new $AuditFixSlotContext('kubecurios_smoke_ring', wearPlayer, 0, false, true)
      let t0 = event.server.getTickCount()
      let g0 = level.getLevelData().getGameTime()
      chargedStack.getItem().curioTick(slotCtx, chargedStack)
      smokeCheck($AuditFixWearTime.get(wearPlayer, 'kubecurios_smoke:charged_ring') === 1,
        'WearSyncProbe initial curioTick did not record 1 tick')
      let sync1 = $AuditFixWearTime.pollSync(wearPlayer, t0, g0)
      smokeCheck(sync1 !== null && sync1.items().size() === 1
        && sync1.items().get(0).baseTotalTicks() === 1
        && sync1.items().get(0).activeStartGameTime() === g0,
        'WearSyncProbe initial pollSync did not emit active entry')
      smokeCheck($AuditFixWearTime.set(wearPlayer, 'kubecurios_smoke:charged_ring', 0),
        'WearSyncProbe same-tick set(..., 0) should return true')
      let syncZero = $AuditFixWearTime.pollSync(wearPlayer, t0, g0)
      smokeCheck(syncZero !== null && syncZero.items().isEmpty(),
        'WearSyncProbe set(..., 0) pollSync did not emit empty clear packet')
      // Also cover tick -> set(..., 0) -> pollSync without an intermediate pollSync
      let wearPlayer2 = $AuditFixFakePlayerFactory.get(level, new $AuditFixGameProfile($AuditFixUUID.randomUUID(), 'WearSyncProbe2'))
      let slotCtx2 = new $AuditFixSlotContext('kubecurios_smoke_ring', wearPlayer2, 0, false, true)
      chargedStack.getItem().curioTick(slotCtx2, chargedStack)
      smokeCheck($AuditFixWearTime.set(wearPlayer2, 'kubecurios_smoke:charged_ring', 0),
        'WearSyncProbe2 same-tick set(..., 0) should return true')
      let syncZero2 = $AuditFixWearTime.pollSync(wearPlayer2, t0, g0)
      smokeCheck(syncZero2 !== null && syncZero2.items().isEmpty(),
        'WearSyncProbe2 pollSync after tick+reset did not emit empty clear packet')
      auditFixState.wearPlayer = wearPlayer
      auditFixState.wearPlayer2 = wearPlayer2
      auditFixState.wearStack = chargedStack
      auditFixState.wearSlotCtx = slotCtx
      auditFixState.wearSlotCtx2 = slotCtx2
    }

    if (auditFixState.tick === 11 && auditFixState.wearPlayer) {
      let t1 = event.server.getTickCount()
      let g1 = level.getLevelData().getGameTime()
      auditFixState.wearStack.getItem().curioTick(auditFixState.wearSlotCtx, auditFixState.wearStack)
      smokeCheck($AuditFixWearTime.get(auditFixState.wearPlayer, 'kubecurios_smoke:charged_ring') === 1,
        'WearSyncProbe next-tick curioTick did not resume counting')
      let syncResume = $AuditFixWearTime.pollSync(auditFixState.wearPlayer, t1, g1)
      smokeCheck(syncResume !== null && syncResume.items().size() === 1
        && syncResume.items().get(0).baseTotalTicks() === 1
        && syncResume.items().get(0).activeStartGameTime() === g1,
        'WearSyncProbe next-tick pollSync was swallowed by stale syncedActive')
      smokeCheck($AuditFixWearTime.pollSync(auditFixState.wearPlayer, t1, g1) === null,
        'WearSyncProbe redundant pollSync in same tick should return null')

      auditFixState.wearStack.getItem().curioTick(auditFixState.wearSlotCtx2, auditFixState.wearStack)
      let syncResume2 = $AuditFixWearTime.pollSync(auditFixState.wearPlayer2, t1, g1)
      smokeCheck(syncResume2 !== null && syncResume2.items().size() === 1
        && syncResume2.items().get(0).baseTotalTicks() === 1
        && syncResume2.items().get(0).activeStartGameTime() === g1,
        'WearSyncProbe2 next-tick pollSync was swallowed by stale syncedActive')
    }

    if (auditFixState.tick === 16 && auditFixState.z3) {
      // Bug 3 (after unequipping one)
      let z3After = auditFixState.z3
      let armorAfterUnequip = z3After.getAttributeValue($AuditFixAttributes.ARMOR) - auditFixState.z3BaseArmor
      smokeCheck(Math.abs(armorAfterUnequip - 5) < 0.001,
        `Modifier ID collision after unequip: expected +5 armor, got ${armorAfterUnequip}`)

      // Bug 6
      let z6 = auditFixState.z6
      smokeCheck(!z6.entityTags().contains('audit_equip_kubecurios_probe_extra')
        && !z6.entityTags().contains('audit_unequip_kubecurios_probe_extra'),
        `onEquip/onUnequip fired on undeclared slot: tags=${z6.entityTags()}`)
      smokeCheck(z6.entityTags().contains('audit_equip_kubecurios_smoke_ring'),
        `onEquip did not fire on declared slot: tags=${z6.entityTags()}`)

      auditFixState.entities.forEach(e => { if (!e.isRemoved()) e.discard() })
      auditFixState = null
      console.info('[KubeCurios audit fixes] PASS: inline wear time, universal whitelist, modifier IDs, dead combat guards, mid-loop unequip, slot-checked equip callbacks, null guards, tooltip line(null), provoke radius format and wear time zero-reset resync')
    }
  } catch (err) {
    stopSmoke(event.server, err)
  }
})
