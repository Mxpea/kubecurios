// Formal startup fixtures and assertions for audit bug fixes.
CurioScripts.define('kubecurios_smoke:audit_col_a', {
  equipmentModifiers(ctx) {
    return CurioEffects.armor(10)
  }
})

CurioScripts.define('kubecurios_smoke:audit_col_b', {
  equipmentModifiers(ctx) {
    return CurioEffects.armor(5)
  }
})

CurioScripts.define('kubecurios_smoke:audit_mod_killer', {
  equipmentModifiers(ctx) {
    CuriosUtils.clearSlot(ctx.entity(), 'kubecurios_smoke_ring', 1)
    return CurioEffects.armor(2)
  }
})

CurioScripts.define('kubecurios_smoke:audit_mod_victim', {
  equipmentModifiers(ctx) {
    ctx.entity().addTag('audit_mod_victim_ran_after_unequip')
    return CurioEffects.armor(3)
  }
})

StartupEvents.registry('item', event => {
  // Bug 1: inline onHit without .script() or .dynamicTooltip() must still track wear time
  event.create('kubecurios_smoke:audit_inline_hit', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .onHit(ctx => {
      ctx.entity().getPersistentData().putLong('audit_inline_equipped_ticks', ctx.equippedTicks())
      ctx.entity().addTag('audit_inline_hit_ran')
    })

  // Bug 2: universal 'curio' slot item must be accepted by kubecurios:whitelist slots
  event.create('kubecurios_smoke:audit_universal', 'kubecurios:curio')
    .slot('curio')

  // Bug 3: modifier ID collision between path containing '/' and distinctBySlot()
  event.create('kubecurios_smoke:audit_col/kubecurios_smoke_ring', 'kubecurios:curio')
    .slot('kubecurios_probe_extra')
    .script('kubecurios_smoke:audit_col_a')

  event.create('kubecurios_smoke:audit_col', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .distinctBySlot()
    .script('kubecurios_smoke:audit_col_b')

  // Bug 4: dead attacker must not trigger onHit or delayed onKill
  event.create('kubecurios_smoke:audit_dead_hit', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .onHit(ctx => {
      ctx.entity().addTag('audit_dead_hit_ran')
      if (!ctx.entity().isAlive()) {
        ctx.entity().addTag('audit_dead_hit_while_dead')
      }
    })
    .onKill(ctx => {
      ctx.entity().addTag('audit_dead_kill_ran')
      if (!ctx.entity().isAlive()) {
        ctx.entity().addTag('audit_dead_kill_while_dead')
      }
    })

  // Bug 5: mid-loop equipmentModifiers unequip must prevent unequipped curio from running
  event.create('kubecurios_smoke:audit_mod_a', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .script('kubecurios_smoke:audit_mod_killer')

  event.create('kubecurios_smoke:audit_mod_z', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .script('kubecurios_smoke:audit_mod_victim')

  // Bug 6: onEquip/onUnequip must only fire for declared slots
  event.create('kubecurios_smoke:audit_wrong_slot', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')
    .onEquip(ctx => {
      ctx.entity().addTag(`audit_equip_${ctx.slot()}`)
    })
    .onUnequip(ctx => {
      ctx.entity().addTag(`audit_unequip_${ctx.slot()}`)
    })

  // Bug 12: holdTooltip and holdDynamicTooltip must reject null title at startup
  const nullTitleProbe = event.create('kubecurios_smoke:audit_null_title', 'kubecurios:curio')
    .slot('kubecurios_smoke_ring')

  let rejectedStatic = false
  try {
    nullTitleProbe.holdTooltip('shift', null, 'detail line')
  } catch (error) {
    if (!String(error).includes('non-null title')) {
      throw new Error(`Unexpected holdTooltip(null) error: ${error}`)
    }
    rejectedStatic = true
  }
  if (!rejectedStatic) {
    throw new Error('holdTooltip accepted a null title at startup')
  }

  let rejectedDynamic = false
  try {
    nullTitleProbe.holdDynamicTooltip('shift', null, ctx => {})
  } catch (error) {
    if (!String(error).includes('non-null title')) {
      throw new Error(`Unexpected holdDynamicTooltip(null) error: ${error}`)
    }
    rejectedDynamic = true
  }
  if (!rejectedDynamic) {
    throw new Error('holdDynamicTooltip accepted a null title at startup')
  }

  console.info('[KubeCurios audit startup] PASS: holdTooltip and holdDynamicTooltip reject null title')
})
