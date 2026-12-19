const halfHealthFactor = 1.2
let previousContext

function expectDefinitionError(message, define) {
  try {
    define()
  } catch (error) {
    if (String(error).includes(message)) return
    throw error
  }
  throw new Error(`Definition should be rejected: ${message}`)
}

CurioScripts.define('kubecurios_smoke:blood', {
  modifyOutgoingDamage(ctx) {
    const wearer = ctx.entity()
    if (wearer.entityTags().contains('kc_throw')) throw new Error('expected outgoing failure')
    if (wearer.getHealth() >= wearer.getMaxHealth() / 2) return CurioEffects.multiplyDamage(halfHealthFactor)
  },
  modifyIncomingDamage(ctx) {
    if (ctx.attacker() === null && ctx.entity().entityTags().contains('kc_environment')) return CurioEffects.multiplyDamage(0.5)
  },
  equipmentModifiers(ctx) {
    const wearer = ctx.entity()
    if (wearer.entityTags().contains('kc_throw')) throw new Error('expected equipment failure')
    if (wearer.entityTags().contains('kc_invalid')) return [CurioEffects.armor(4), CurioEffects.armor(1)]
    if (wearer.getHealth() < wearer.getMaxHealth() / 2 && ctx.commandSucceeds('execute unless entity @s[tag=exhausted]')) {
      return [CurioEffects.armor(4), CurioEffects.attribute('minecraft:armor_toughness', 0.5, 'addition')]
    }
  },
  onTick(ctx) {
    const wearer = ctx.entity()
    wearer.addTag(`kc_tick_${wearer.tickCount}`)
    const data = wearer.getPersistentData()
    data.putInt('kc_tick_count', data.getIntOr('kc_tick_count', 0) + 1)
  },
  onHurt(ctx) {
    const wearer = ctx.entity()
    if (ctx.attacker() === null || ctx.target().getId() !== wearer.getId() || ctx.damage() <= 0 || !ctx.damageSource()) {
      throw new Error('Incorrect onHurt context')
    }
    wearer.addTag('kc_hurt')
    if (wearer.entityTags().contains('kc_queue')) {
      if (ctx.commandSucceeds('scoreboard players add @s kc_probe 1')) wearer.addTag('kc_queue_accepted')
      if (ctx.commandResult('scoreboard players add @s kc_numeric 1') === null) wearer.addTag('kc_queue_has_no_integer')
      if (ctx.commandSucceeds('execute if entity @s[tag=kc_never]')) wearer.addTag('kc_queued_false_accepted')
      const score = wearer.getServer().getScoreboard().getPlayerScoreInfo(wearer, wearer.getServer().getScoreboard().getObjective('kc_probe'))
      if (score.value() === 0) wearer.addTag('kc_queue_before_zero')
    }
    if (wearer.entityTags().contains('kc_sync')) {
      if (previousContext && !previousContext.commandSucceeds('tag @s add kc_expired')) wearer.addTag('kc_expired_context')
      previousContext = ctx
      if (ctx.commandSucceeds(' /execute if dimension minecraft:overworld if entity @s[tag=kc_sync,distance=..0.01] ')) wearer.addTag('kc_condition_true')
      if (!ctx.commandSucceeds('execute if entity @s[tag=kc_never]')) wearer.addTag('kc_condition_false')
      if (ctx.commandSucceeds('tag @s add kc_side_effect')) wearer.addTag('kc_side_effect_ok')
      if (ctx.commandSucceeds('return 0')) wearer.addTag('kc_return_zero')
      if (ctx.commandResult('return 0') === 0) wearer.addTag('kc_numeric_zero')
      if (ctx.commandResult('scoreboard players get @s kc_numeric') === -7) wearer.addTag('kc_numeric_negative')
      if (ctx.commandResult('execute as @e[tag=kc_numeric_target] run scoreboard players get @s kc_numeric') === null) wearer.addTag('kc_numeric_conflict')
      if (ctx.commandResult('execute as @e[tag=kc_numeric_target] run return 3') === 3) wearer.addTag('kc_numeric_consistent')
      if (ctx.commandResult('kc_unknown_command') === null) wearer.addTag('kc_numeric_invalid')
      if (!ctx.commandSucceeds('kc_unknown_command')) wearer.addTag('kc_invalid_command')
      if (!ctx.commandSucceeds('tag @s add kc_canceled')) wearer.addTag('kc_cancel_seen')
      if (!ctx.commandSucceeds(' / ') && !ctx.commandSucceeds('tag @s add a\ntag @s add b')) wearer.addTag('kc_empty_commands')
    }
  },
  onHit(ctx) {
    const wearer = ctx.entity()
    if (ctx.attacker() && ctx.attacker().getId() === wearer.getId() && ctx.target().entityTags().contains('kc_script_target')) {
      wearer.addTag(ctx.target().isAlive() ? 'kc_hit' : 'kc_kill')
    }
  }
})

CurioScripts.define('kubecurios_smoke:observer', {
  equipmentModifiers(ctx) {
    if (ctx.entity().entityTags().contains('kc_observe')) return CurioEffects.armor(2)
  },
  modifyOutgoingDamage(ctx) {
    if (ctx.entity().entityTags().contains('kc_observe') && ctx.damage() > 0) return CurioEffects.multiplyDamage(1.1)
  }
})

const $ChargedCapability = Java.loadClass('top.theillusivec4.curios.api.CuriosCapability')
function recordCharged(ctx) {
  const wearer = ctx.entity()
  const data = wearer.getPersistentData()
  data.putLong('kc_equipped_ticks', ctx.equippedTicks())
  data.putInt('kc_other_count', ctx.countOtherEquipped('#kubecurios_test:charged_set'))
  if (ctx.countOtherEquipped('#kubecurios_test:empty') !== 0) throw new Error('Empty tag was not empty')
  data.putInt('kc_remaining', ctx.remainingDurability() ?? -1)
  data.putInt('kc_max', ctx.maxDurability() ?? -1)
  data.putDouble('kc_percent', ctx.remainingDurabilityPercent() ?? -1)
  data.putInt('kc_unbreaking', ctx.enchantmentLevel('minecraft:unbreaking'))
  if (wearer.entityTags().contains('kc_bad_enchant')) {
    try {
      ctx.enchantmentLevel('minecraft:nonexistent')
      throw new Error('Unknown enchantment ID was accepted')
    } catch (error) {
      var enchantError = String(error)
      if (!enchantError.includes('minecraft:nonexistent') || !enchantError.includes(ctx.itemId())) {
        throw new Error(`Unexpected enchantment error: ${enchantError}`)
      }
      wearer.addTag('kc_bad_enchant_caught')
    }
  }
}

CurioScripts.define('kubecurios_smoke:charged', {
  equipmentModifiers(ctx) {
    return CurioEffects.armor(3)
  },
  onTick(ctx) {
    recordCharged(ctx)
    const wearer = ctx.entity()
    const data = wearer.getPersistentData()
    data.putInt('kc_cost_ticks', data.getIntOr('kc_cost_ticks', 0) + 1)
    if (wearer.entityTags().contains('kc_periodic_cost')) return CurioEffects.damageDurability(1)
  },
  onHit(ctx) {
    recordCharged(ctx)
    const wearer = ctx.entity()
    if (wearer.entityTags().contains('kc_replace')) {
      const inventory = wearer.getCapability($ChargedCapability.INVENTORY)
      inventory.getStacksHandler('kubecurios_smoke_ring').orElseThrow().getStacks()
        .setStackInSlot(0, Item.of('kubecurios_smoke:charged_ring'))
    }
    if (wearer.entityTags().contains('kc_cost_hit')) return CurioEffects.damageDurability(1)
  },
  onHurt(ctx) {
    recordCharged(ctx)
    if (ctx.entity().entityTags().contains('kc_cost_hurt')) return CurioEffects.damageDurability(20)
  }
})

CurioScripts.define('kubecurios_smoke:aggro', {
  onHit(ctx) {
    const wearer = ctx.entity()
    const changed = wearer.entityTags().contains('kc_clear_aggro')
      ? ctx.clearAggro(ctx.target(), wearer)
      : ctx.setAggro(ctx.target(), wearer)
    wearer.getPersistentData().putBoolean('kc_aggro_changed', changed)
  }
})

CurioScripts.define('kubecurios_smoke:activate', {
  onActivate(ctx) {
    if (ctx.itemId() !== 'kubecurios_smoke:shadow_ring') throw new Error('Wrong active skill item')
    const data = ctx.entity().getPersistentData()
    data.putInt('kc_active_calls', data.getIntOr('kc_active_calls', 0) + 1)
    return CurioEffects.damageDurability(1)
  }
})

CurioScripts.define('kubecurios_smoke:glow', {
  onActivate(ctx) {
    const count = ctx.glowNearbyHostiles(16, 0xff0000)
    ctx.entity().getPersistentData().putInt('kc_glow_count', count)
  }
})

CurioScripts.define('kubecurios_smoke:beam', {
  onActivate(ctx) {
    const wearer = ctx.entity()
    const Vec3 = Java.loadClass('net.minecraft.world.phys.Vec3')
    const from = new Vec3(wearer.getX(), wearer.getY(), wearer.getZ())
    const to = from.add(0, 4, 0)
    if (ctx.spawnBeam(from, to, 0x40c0ff, 0.15, 20, { viewer: wearer, startEntity: wearer, fadeInTicks: 2 }) !== 0) {
      throw new Error('An unconnected fake player received a private beam')
    }
    if (ctx.spawnEntityBeam(wearer, wearer, 0x40c0ff, 0.15, 20, { viewer: wearer, endYOffset: 3 }) !== 0) {
      throw new Error('An unconnected fake player received a tracking beam')
    }
    wearer.getPersistentData().putBoolean('kc_beam_ran', true)
  }
})

expectDefinitionError('Duplicate Curio script definition', () => CurioScripts.define('kubecurios_smoke:blood', { onTick() {} }))
expectDefinitionError('namespace:path', () => CurioScripts.define('unqualified', { onTick() {} }))
expectDefinitionError('Unknown Curio script callback', () => CurioScripts.define('kubecurios_smoke:bad', { nope() {} }))
expectDefinitionError('must be a function', () => CurioScripts.define('kubecurios_smoke:bad', { onHit: true }))
expectDefinitionError('at least one callback', () => CurioScripts.define('kubecurios_smoke:bad', {}))
console.info('[KubeCurios script] PASS: invalid definitions rejected')

CurioScripts.define('kubecurios_smoke:rpg_hunter', {
  onActivate(ctx) {
    const player = ctx.entity()
    if (!player.entityTags().contains('kc_cooldown_edit')) return
    if (ctx.setActiveSkillCooldown(160) && ctx.setActiveSkillCooldownPercent(50) && ctx.setActiveSkillCooldownSeconds(2.5)) {
      player.addTag('kc_cooldown_context')
    }
  },
  onHit(ctx) {
    ctx.entity().addTag('kc_rpg_named_hit')
  },
  onKill(ctx) {
    if (ctx.target().isAlive() || !ctx.attacker().equals(ctx.entity())) throw new Error('Wrong kill context')
    const data = ctx.entity().getPersistentData()
    data.putInt('kc_rpg_kills', data.getIntOr('kc_rpg_kills', 0) + 1)
    if (ctx.resetActiveSkillCooldown()) ctx.entity().addTag('kc_rpg_reset')
  }
})

CurioScripts.define('kubecurios_smoke:rpg_reserve', {
  onFatalDamage(ctx) {
    return CurioEffects.preventDeath(3)
  }
})

let lastSlotOpsContext = null
CurioScripts.define('kubecurios_smoke:slot_ops', {
  equipmentModifiers(ctx) {
    if (ctx.setInt('blocked', 1) || ctx.consumeCurio() || ctx.replaceCurio('minecraft:amethyst_shard')) {
      throw new Error('equipmentModifiers must not mutate the source slot')
    }
    return CurioEffects.armor(2 + ctx.getInt('bonus', 0))
  },
  onHit(ctx) {
    const wearer = ctx.entity()
    const data = wearer.getPersistentData()
    if (lastSlotOpsContext !== null && (lastSlotOpsContext.setInt('expired', 1) || lastSlotOpsContext.consumeCurio() || lastSlotOpsContext.replaceCurio('minecraft:amethyst_shard'))) {
      throw new Error('Expired context mutated the slot')
    }
    lastSlotOpsContext = ctx
    data.putString('kc_slot_id', ctx.slot())
    data.putInt('kc_slot_index', ctx.slotIndex())
    if (wearer.entityTags().contains('kc_slot_data')) {
      if (!ctx.setInt('bonus', 3) || ctx.getInt('bonus', 0) !== 3) throw new Error('setInt/getInt failed')
      if (!ctx.setDouble('ratio', 1.5) || ctx.getDouble('ratio', 0) !== 1.5) throw new Error('setDouble/getDouble failed')
      if (!ctx.setString('mode', 'alpha') || ctx.getString('mode', '') !== 'alpha') throw new Error('setString/getString failed')
      if (!ctx.setBoolean('armed', true) || !ctx.getBoolean('armed', false)) throw new Error('setBoolean/getBoolean failed')
      if (!ctx.setString('mode', null) || ctx.getString('mode', 'cleared') !== 'cleared') throw new Error('setString(null) failed')
      if (ctx.setDouble('bad', NaN) || ctx.setInt('', 1)) throw new Error('Invalid custom data write was accepted')
      wearer.addTag('kc_slot_data_ok')
    }
    if (wearer.entityTags().contains('kc_consume_curio')) {
      if (!ctx.consumeCurio()) throw new Error('consumeCurio failed')
      if (ctx.consumeCurio() || ctx.setInt('after', 1)) throw new Error('Post-consume mutation was accepted')
      wearer.addTag('kc_consume_ok')
    }
    if (wearer.entityTags().contains('kc_replace_id')) {
      if (ctx.replaceCurio('kubecurios_smoke:does_not_exist') || ctx.replaceCurio('minecraft:air')) {
        throw new Error('Invalid replaceCurio item ID was accepted')
      }
      if (!ctx.replaceCurio('kubecurios_smoke:ward_ring')) throw new Error('replaceCurio(itemId) failed')
      if (ctx.setInt('after', 1)) throw new Error('Post-replace mutation was accepted')
      wearer.addTag('kc_replace_id_ok')
    }
    if (wearer.entityTags().contains('kc_replace_stack')) {
      if (ctx.replaceCurio(Item.of('minecraft:air'))) throw new Error('Empty replaceCurio stack was accepted')
      if (!ctx.replaceCurio(Item.of('minecraft:amethyst_shard'))) throw new Error('replaceCurio(stack) failed')
      wearer.addTag('kc_replace_stack_ok')
    }
  },
  onFatalDamage(ctx) {
    const wearer = ctx.entity()
    if (ctx.setInt('blocked_fatal', 1) || ctx.setDouble('blocked_fatal_d', 1.5)
      || ctx.setString('blocked_fatal_s', 'no') || ctx.setBoolean('blocked_fatal_b', true)
      || ctx.consumeCurio() || ctx.replaceCurio('minecraft:amethyst_shard')) {
      throw new Error('onFatalDamage must not mutate the source slot')
    }
    wearer.addTag('kc_fatal_readonly_ok')
    if (wearer.entityTags().contains('kc_fatal_consume')) {
      return CurioEffects.preventDeath(6, after => {
        if (after.getInt('blocked_fatal', 0) !== 0 || after.getDouble('blocked_fatal_d', 0) !== 0
          || after.getString('blocked_fatal_s', '') !== '' || after.getBoolean('blocked_fatal_b', false)) {
          throw new Error('Read-only onFatalDamage wrote custom_data')
        }
        if (!after.setInt('fatal_saved', 1) || after.getInt('fatal_saved', 0) !== 1) {
          throw new Error('after.setInt failed')
        }
        if (!after.consumeCurio()) {
          throw new Error('after.consumeCurio failed')
        }
        if (after.consumeCurio() || after.setInt('after_consume', 1)) {
          throw new Error('Post-consume mutation in after callback was accepted')
        }
        wearer.addTag('kc_fatal_consume_ok')
      })
    }
    if (wearer.entityTags().contains('kc_fatal_replace')) {
      return CurioEffects.preventDeath(6, after => {
        if (!after.replaceCurio('kubecurios_smoke:ward_ring')) {
          throw new Error('after.replaceCurio failed')
        }
        if (after.setInt('after_replace', 1)) {
          throw new Error('Post-replace mutation in after callback was accepted')
        }
        wearer.addTag('kc_fatal_replace_ok')
      })
    }
  }
})

CurioScripts.define('kubecurios_smoke:distinct', {
  equipmentModifiers(ctx) {
    return CurioEffects.armor(ctx.slot() === 'kubecurios_smoke_ring' ? 3 : 5)
  },
  modifyOutgoingDamage(ctx) {
    return CurioEffects.multiplyDamage(ctx.slot() === 'kubecurios_smoke_ring' ? 1.1 : 1.2)
  },
  onHit(ctx) {
    const wearer = ctx.entity()
    wearer.addTag(`kc_distinct_${ctx.slot()}`)
    const data = wearer.getPersistentData()
    data.putInt('kc_distinct_hits', data.getIntOr('kc_distinct_hits', 0) + 1)
  }
})
