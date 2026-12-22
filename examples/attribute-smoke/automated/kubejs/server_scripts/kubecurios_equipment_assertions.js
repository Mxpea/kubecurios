const $EquipmentEnchantments = Java.loadClass('net.minecraft.world.item.enchantment.Enchantments')
const $EquipmentRegistries = Java.loadClass('net.minecraft.core.registries.Registries')
const $EquipmentValueOutput = Java.loadClass('net.minecraft.world.level.storage.TagValueOutput')
const $EquipmentValueInput = Java.loadClass('net.minecraft.world.level.storage.TagValueInput')
const $EquipmentProblemReporter = Java.loadClass('net.minecraft.util.ProblemReporter')
const $EquipmentFakePlayerFactory = Java.loadClass('net.neoforged.neoforge.common.util.FakePlayerFactory')
const $EquipmentGameType = Java.loadClass('net.minecraft.world.level.GameType')
const $EquipmentTargeting = Java.loadClass('net.minecraft.world.entity.ai.targeting.TargetingConditions')
const $EquipmentActiveSkill = Java.loadClass('com.aurelith.kubecurios.script.CurioActiveSkill')
const $CurioEquipment = Java.loadClass('com.aurelith.kubecurios.curio.CurioEquipment')
const $EquipmentPlayer = Java.loadClass('net.minecraft.world.entity.player.Player')
const $EquipmentCompoundTag = Java.loadClass('net.minecraft.nbt.CompoundTag')

function saveNeoForgeData(entity) {
  const output = $EquipmentValueOutput.createWithContext($EquipmentProblemReporter.DISCARDING, smoke.level.registryAccess())
  entity.saveWithoutId(output)
  return output.buildResult().getCompoundOrEmpty('NeoForgeData')
}
const $SkillIdentifier = Java.loadClass('net.minecraft.resources.Identifier')
const $AggroMemory = Java.loadClass('net.minecraft.world.entity.ai.memory.MemoryModuleType')
const $AggroHurtByGoal = Java.loadClass('net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal')
const $GlowProfile = Java.loadClass('com.mojang.authlib.GameProfile')
const $GlowUUID = Java.loadClass('java.util.UUID')

function startGlowChecks() {
  const viewer = smoke.skillPlayer
  const target = smoke.entity
  const other = $EquipmentFakePlayerFactory.get(smoke.level, new $GlowProfile($GlowUUID.randomUUID(), 'GlowProbe'))
  const removed = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  smokeCheck(CuriosUtils.setEntityGlow(viewer, target, 0xff0000, 0, 'smoke:first'), 'Could not set permanent glow')
  smokeCheck(CuriosUtils.setEntityGlow(viewer, target, 0x00ff00, 2, 'smoke:second'), 'Could not set temporary glow')
  smokeCheck(CuriosUtils.setEntityGlow(other, target, 0x0000ff, 0), 'Could not set second viewer glow')
  smokeCheck(!CuriosUtils.clearEntityGlow(viewer, target), 'Default source cleared a named source')
  smokeCheck(CuriosUtils.setEntityGlow(viewer, removed, 0xffffff, 0), 'Could not set default glow')
  removed.discard()
  smoke.glowOther = other
  smoke.glowRemoved = removed
}

function checkGlowCleanupAndScan() {
  const viewer = smoke.skillPlayer
  const target = smoke.entity
  smokeCheck(!CuriosUtils.clearEntityGlow(viewer, target, 'smoke:second'), 'Expired source was not removed')
  smokeCheck(!CuriosUtils.clearEntityGlow(viewer, smoke.glowRemoved), 'Removed entity kept its glow')
  smokeCheck(CuriosUtils.clearEntityGlow(viewer, target, 'smoke:first'), 'Expiry erased an unrelated source')
  smokeCheck(!CuriosUtils.clearAllEntityGlow(viewer) && CuriosUtils.clearAllEntityGlow(smoke.glowOther), 'Glow leaked across viewers')

  viewer.setPos(target.getX() + 2, target.getY(), target.getZ())
  smoke.skillStacks.setStackInSlot(0, Item.of('kubecurios_smoke:glow_probe'))
  smoke.skillStacks.setStackInSlot(1, Item.of('minecraft:air'))
  $EquipmentActiveSkill.activate(viewer)
  smokeCheck(viewer.getPersistentData().getIntOr('kc_glow_count', 0) > 0, 'Equipped scan did not find a nearby hostile')
  smoke.skillStacks.setStackInSlot(0, Item.of('minecraft:air'))
}

function checkAggro() {
  const wearer = smoke.entity
  const level = smoke.level
  const data = wearer.getPersistentData()
  smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:aggro_probe'))

  for (const type of [$EntityType.ZOMBIE, $EntityType.ENDERMAN, $EntityType.PIGLIN]) {
    var mob = type.create(level, $EntitySpawnReason.COMMAND)
    var source = mob.damageSources().mobAttack(wearer)
    data.putBoolean('kc_aggro_changed', false)
    scriptedHit(mob, source, 1)
    smokeCheck(data.getBooleanOr('kc_aggro_changed', false), `Script could not set ${type} aggro`)
    smokeCheck(mob.getTarget().getId() === wearer.getId(), `Wrong ${type} target`)

    var retaliation = null
    if (type === $EntityType.ZOMBIE) {
      retaliation = mob.targetSelector.getAvailableGoals().stream()
        .filter(goal => goal.getGoal() instanceof $AggroHurtByGoal).findFirst().orElseThrow()
      retaliation.start()
    } else if (type === $EntityType.ENDERMAN) {
      smokeCheck(mob.getPersistentAngerTarget().matches(wearer) && mob.isAngry(), 'Enderman native anger was not set')
    } else {
      smokeCheck(mob.getBrain().getMemory($AggroMemory.ANGRY_AT).isPresent(), 'Piglin anger memory was not set')
    }

    wearer.addTag('kc_clear_aggro')
    data.putBoolean('kc_aggro_changed', false)
    scriptedHit(mob, source, 1)
    wearer.removeTag('kc_clear_aggro')
    smokeCheck(data.getBooleanOr('kc_aggro_changed', false) && mob.getTarget() === null, `Script could not clear ${type} aggro`)
    if (retaliation !== null) {
      smokeCheck(!retaliation.isRunning() && !retaliation.getGoal().canContinueToUse(), 'Zombie retained its running retaliation target')
    } else if (type === $EntityType.ENDERMAN) {
      smokeCheck(mob.getPersistentAngerTarget() === null && !mob.isAngry(), 'Enderman native anger was not cleared')
    } else {
      smokeCheck(mob.getBrain().getMemory($AggroMemory.ANGRY_AT).isEmpty(), 'Piglin anger memory was not cleared')
    }

    if (type === $EntityType.ZOMBIE) {
      mob.setTarget(smoke.restoredWearer)
      wearer.addTag('kc_clear_aggro')
      scriptedHit(mob, source, 1)
      wearer.removeTag('kc_clear_aggro')
      smokeCheck(mob.getTarget().getId() === smoke.restoredWearer.getId(), 'Clear aggro erased an unrelated target')
      smokeCheck(CuriosUtils.setAggro(mob, wearer) && mob.getTarget().getId() === wearer.getId(), 'Global helper could not set aggro')
      smokeCheck(CuriosUtils.clearAggro(mob, wearer) && mob.getTarget() === null, 'Global helper could not clear aggro')
      smokeCheck(!CuriosUtils.clearAggro(mob, wearer) && !CuriosUtils.setAggro(mob, null), 'Global helper accepted a missing target')
    }
    mob.discard()
  }
  console.info('[KubeCurios aggro] PASS: Goal targeting, native anger, Brain memories and targeted clearing')
}

function startAggroAuraChecks() {
  const wearer = smoke.entity
  const level = smoke.level
  const zombie = $EntityType.ZOMBIE.create(level, $EntitySpawnReason.COMMAND)
  const skeleton = $EntityType.SKELETON.create(level, $EntitySpawnReason.COMMAND)
  const creeper = $EntityType.CREEPER.create(level, $EntitySpawnReason.COMMAND)
  zombie.setPos(wearer.getX() + 3, wearer.getY(), wearer.getZ())
  skeleton.setPos(zombie.getX(), zombie.getY(), zombie.getZ())
  creeper.setPos(zombie.getX(), zombie.getY(), zombie.getZ())
  const discovery = $EquipmentTargeting.forCombat().range(20).ignoreLineOfSight()
  const retaliation = discovery.copy().ignoreInvisibilityTesting()
  smoke.stacks.setStackInSlot(0, Item.of('minecraft:air'))
  smokeCheck(discovery.test(level, zombie, wearer) && discovery.test(level, skeleton, wearer),
    'Targets must be eligible before equipping the aura')
  smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:aggro_aura'))
  smokeCheck(!discovery.test(level, zombie, wearer), 'Ignored zombie could proactively select the wearer')
  smokeCheck(!discovery.test(level, skeleton, wearer), 'Skeleton matched by a tag could proactively select the wearer')
  smokeCheck(discovery.test(level, creeper, wearer), 'Unlisted creeper was suppressed')
  smokeCheck(retaliation.test(level, zombie, wearer), 'Vanilla retaliation was suppressed')
  zombie.setLastHurtByMob(wearer)
  smokeCheck(discovery.test(level, zombie, wearer), 'The wearer should remain a valid revenge target')
  zombie.setLastHurtByMob(null)
  smoke.equipmentInventory.setSlotActive(smokeSlot, 0, false)
  smokeCheck(discovery.test(level, zombie, wearer), 'An inactive aura should not suppress targeting')
  smoke.equipmentInventory.setSlotActive(smokeSlot, 0, true)

  smoke.aggroWolves = [3, 9].map(distance => {
    const wolf = $EntityType.WOLF.create(level, $EntitySpawnReason.COMMAND)
    wolf.setPos(wearer.getX() + distance, wearer.getY(), wearer.getZ())
    wolf.setNoAi(true)
    wolf.setNoGravity(true)
    smokeCheck(level.addFreshEntity(wolf), 'Could not add wolf for the provocation check')
    return wolf
  })
}

function finishAggroAuraChecks() {
  const nearby = smoke.aggroWolves[0]
  const outside = smoke.aggroWolves[1]
  smokeCheck(nearby.isAngry() && nearby.getTarget().getId() === smoke.entity.getId(), 'Neutral wolf did not acquire the wearer in range')
  smokeCheck(!outside.isAngry() && outside.getTarget() === null, 'A wolf outside the radius was provoked')
  console.info('[KubeCurios aggro] PASS: passive targeting exclusions, retaliation and provocation radius')
}

function startPlayerSkillChecks() {
  const player = $EquipmentFakePlayerFactory.getMinecraft(smoke.level)
  const inventory = player.getCapability($CuriosCapability.INVENTORY)
  const handler = inventory.getStacksHandler(smokeSlot).orElseThrow()
  const stacks = handler.getStacks()
  const zombie = smoke.entity
  const cow = $EntityType.COW.create(smoke.level, $EntitySpawnReason.COMMAND)
  // Exercise the vanilla visibility-distance gate independently of fake-player combat eligibility.
  const targeting = $EquipmentTargeting.forNonCombat().range(20).ignoreLineOfSight()
  const shadow = Item.of('kubecurios_smoke:shadow_ring')
  const beacon = Item.of('kubecurios_smoke:beacon_ring')
  player.setPos(zombie.getX() + 16, zombie.getY(), zombie.getZ())
  smokeCheck(targeting.test(smoke.level, zombie, player), `Zombie should see the unequipped player at 16 blocks (distance=${zombie.distanceToSqr(player)}, visibility=${player.getVisibilityPercent(zombie)}, visible=${player.canBeSeenByAnyone()})`)
  stacks.setStackInSlot(0, shadow)
  stacks.setStackInSlot(1, shadow.copy())
  near(player.getVisibilityPercent(zombie), 0.5, 'Same detection item must count once')
  near(player.getVisibilityPercent(cow), 1, 'Passive mobs must retain normal visibility')
  smokeCheck(!targeting.test(smoke.level, zombie, player), 'Zombie should not detect the concealed player at 16 blocks')
  inventory.setSlotActive(smokeSlot, 0, false)
  inventory.setSlotActive(smokeSlot, 1, false)
  near(player.getVisibilityPercent(zombie), 1, 'Disabled slots must not modify detection')
  inventory.setSlotsActive(smokeSlot, true)
  stacks.setStackInSlot(1, beacon)
  near(player.getVisibilityPercent(zombie), 0.75, 'Different detection items should multiply')
  stacks.setStackInSlot(0, Item.of('minecraft:air'))
  player.setPos(zombie.getX() + 25, zombie.getY(), zombie.getZ())
  smokeCheck(targeting.test(smoke.level, zombie, player), 'Positive modifier should make 25 blocks reachable with a 20-block base')

  const data = player.getPersistentData()
  data.putInt('kc_active_calls', 0)
  player.removeTag('kc_active_command')
  stacks.setStackInSlot(0, shadow)
  stacks.setStackInSlot(1, shadow.copy())
  $EquipmentActiveSkill.activate(player)
  $EquipmentActiveSkill.activate(player)
  smokeCheck(data.getIntOr('kc_active_calls', 0) === 1 && shadow.getDamageValue() === 1,
    'Active callback should run once and spend durability only on its source copy')
  smokeCheck(stacks.getStackInSlot(1).getDamageValue() === 0, 'Second active curio copy spent durability')
  smokeCheck(!player.getCooldowns().isOnCooldown(shadow), 'Skill cooldown must not block vanilla item use')
  stacks.setStackInSlot(1, beacon)
  smoke.skillPlayer = player
  smoke.skillInventory = inventory
  smoke.skillStacks = stacks
}

function checkPlayerSkillsDuringCooldown() {
  const player = smoke.skillPlayer
  smoke.skillStacks.setStackInSlot(0, Item.of('minecraft:air'))
  smoke.skillStacks.setStackInSlot(0, Item.of('kubecurios_smoke:shadow_ring'))
  $EquipmentActiveSkill.activate(player)
  smokeCheck(player.getPersistentData().getIntOr('kc_active_calls', 0) === 1, 'Re-equipping bypassed the active cooldown')
  smokeCheck(player.entityTags().contains('kc_active_command'), 'Independent active command did not execute as the wearer')
}

function finishPlayerSkillChecks() {
  const player = smoke.skillPlayer
  player.removeTag('kc_active_command')
  smoke.skillInventory.setSlotsActive(smokeSlot, false)
  $EquipmentActiveSkill.activate(player)
  smokeCheck(player.getPersistentData().getIntOr('kc_active_calls', 0) === 1, 'Inactive skill slot executed a callback')
  smokeCheck(!player.entityTags().contains('kc_active_command'), 'Inactive skill slot executed a command')
  smoke.skillInventory.setSlotsActive(smokeSlot, true)
}

function checkPlayerDurability() {
  const player = $EquipmentFakePlayerFactory.getMinecraft(smoke.level)
  const inventory = player.getCapability($CuriosCapability.INVENTORY)
  inventory.loadDatapacks()
  const stackHandler = inventory.getStacksHandler(smokeSlot).orElseThrow().getStacks()
  player.setGameMode($EquipmentGameType.SURVIVAL)
  smokeCheck(!player.hasInfiniteMaterials(), 'Player probe must be in survival')
  player.addTag('kc_cost_hit')
  try {
    const fresh = Item.of('kubecurios_smoke:charged_ring')
    stackHandler.setStackInSlot(0, fresh)
    const target = smoke.target
    const source = target.damageSources().playerAttack(player)
    target.setHealth(target.getMaxHealth())
    scriptedHit(target, source, 1)
    smokeCheck(stackHandler.getStackInSlot(0).getDamageValue() === 1, 'Survival player nonlethal hit did not spend durability')
    fresh.setDamageValue(127)
    const lethalTarget = $EntityType.SLIME.create(smoke.level, $EntitySpawnReason.COMMAND)
    scriptedHit(lethalTarget, lethalTarget.damageSources().playerAttack(player), 20)
    smokeCheck(stackHandler.getStackInSlot(0).isEmpty(), 'Survival player lethal hit did not break the curio')
  } finally {
    player.removeTag('kc_cost_hit')
    stackHandler.setStackInSlot(0, Item.of('minecraft:air'))
  }
}

function startEquipmentChecks() {
  smoke.equipmentStep = 0
  smoke.equipmentAt = smoke.entity.tickCount
  smoke.equipmentInventory = smoke.entity.getCapability($CuriosCapability.INVENTORY)
  smoke.extra = smoke.equipmentInventory.getStacksHandler('kubecurios_probe_extra').orElseThrow()
  smoke.wearerData = smoke.entity.getPersistentData()
  smoke.enchanted = Item.of('kubecurios_smoke:charged_ring')
  smoke.enchanted.setDamageValue(96)
  const lookup = smoke.level.registryAccess().lookupOrThrow($EquipmentRegistries.ENCHANTMENT)
  smoke.enchanted.enchant(lookup.getOrThrow($EquipmentEnchantments.UNBREAKING), 3)
  smoke.wearRing = Item.of('kubecurios_smoke:charged_ring')
  smoke.stacks.setStackInSlot(0, smoke.wearRing)
  smoke.firstEquipAt = smoke.entity.tickCount
  smoke.stacks.setStackInSlot(1, Item.of('minecraft:air'))
  smoke.extra.getStacks().setStackInSlot(0, smoke.enchanted)
  smoke.stacks.setStackInSlot(1, Item.of('minecraft:amethyst_shard'))
  smoke.target.setHealth(40)
  scriptedHit(smoke.target, smoke.outgoing, 1)
  smokeCheck(smoke.wearerData.getLongOr('kc_equipped_ticks', -1) === 0, 'First observed equip time should be zero')
  smokeCheck(smoke.wearerData.getIntOr('kc_other_count', -1) === 2, 'Count other cells, including a vanilla item')
  smokeCheck(smoke.wearerData.getIntOr('kc_remaining', -1) === 32, 'The first slot was not selected')
  smokeCheck(smoke.wearerData.getIntOr('kc_max', -1) === 128, 'Wrong max durability')
  near(smoke.wearerData.getDoubleOr('kc_percent', -1), 25, 'Wrong remaining durability percentage')
  smokeCheck(smoke.wearerData.getIntOr('kc_unbreaking', -1) === 3, 'Applied enchantment level was not read')
  smokeCheck(smoke.enchanted.getDamageValue() === 96 && smoke.wearRing.getDamageValue() === 0, 'No return value should not spend durability')
}

const rpgHunter = 'kubecurios_smoke:rpg_hunter'
const rpgWard = 'kubecurios_smoke:rpg_ward'

function startRpgCombatChecks() {
  const player = smoke.skillPlayer
  const data = player.getPersistentData()
  data.putInt('kc_rpg_hits', 0)
  data.putInt('kc_rpg_kills', 0)
  smoke.skillStacks.setStackInSlot(0, Item.of(rpgHunter))
  smoke.skillStacks.setStackInSlot(1, Item.of(rpgHunter))
  $EquipmentActiveSkill.activate(player)
  smokeCheck(CuriosUtils.activeSkillCooldownDeadline(player, rpgHunter) > 0, 'RPG skill did not start a cooldown')

  const target = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  scriptedHit(target, target.damageSources().playerAttack(player), 1)
  smokeCheck(data.getIntOr('kc_rpg_hits', 0) === 1 && !player.entityTags().contains('kc_rpg_named_hit'),
    'Inline hit should run once and override the named hit callback')
  smokeCheck(data.getIntOr('kc_rpg_kills', 0) === 0, 'Nonlethal hit triggered a kill')
  const arrow = $EntityType.ARROW.create(smoke.level, $EntitySpawnReason.COMMAND)
  arrow.setOwner(player)
  scriptedHit(target, target.damageSources().arrow(arrow, player), 100)
  smokeCheck(!target.isAlive() && data.getIntOr('kc_rpg_hits', 0) === 2, 'Lethal projectile did not trigger onHit')
  smokeCheck(data.getIntOr('kc_rpg_kills', 0) === 0, 'Kill callback ran before vanilla returned from damage')
}

function checkRpgDeathProtection() {
  const player = smoke.skillPlayer
  smokeCheck(player.getPersistentData().getIntOr('kc_rpg_kills', 0) === 1, 'Projectile kill did not count exactly once')
  smokeCheck(player.entityTags().contains('kc_rpg_reset') && CuriosUtils.activeSkillCooldownDeadline(player, rpgHunter) === 0,
    'Kill did not reset the source skill cooldown')
  smokeCheck(!CuriosUtils.resetActiveSkillCooldown(player, rpgHunter), 'Reset reported a change for a ready skill')
  $EquipmentActiveSkill.activate(player)
  smokeCheck(CuriosUtils.activeSkillCooldownDeadline(player, rpgHunter) > 0, 'Skill remained unavailable after a reset')

  const target = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  const stacks = target.getCapability($CuriosCapability.INVENTORY).getStacksHandler(smokeSlot).orElseThrow().getStacks()
  stacks.setStackInSlot(0, Item.of(rpgWard))
  stacks.setStackInSlot(1, Item.of(rpgWard))
  const hand = Java.loadClass('net.minecraft.world.InteractionHand').MAIN_HAND
  target.setItemInHand(hand, Item.of('minecraft:totem_of_undying'))
  const source = target.damageSources().playerAttack(player)
  const data = target.getPersistentData()
  scriptedHit(target, source, 100)
  smokeCheck(target.isAlive() && target.getItemInHand(hand).isEmpty() && data.getIntOr('kc_rpg_saves', 0) === 0,
    'Native totem should take priority and keep the ring ready')
  target.setAbsorptionAmount(0)
  scriptedHit(target, source, 100)
  near(target.getHealth(), 4, 'Inline fatal callback recovered health')
  smokeCheck(data.getIntOr('kc_rpg_saves', 0) === 1, 'Two copies should not cause two saves')
  stacks.setStackInSlot(0, Item.of(rpgWard))
  stacks.setStackInSlot(1, Item.of('kubecurios_smoke:rpg_reserve'))
  scriptedHit(target, source, 100)
  near(target.getHealth(), 3, 'Named fallback fatal callback used its own cooldown')
  smokeCheck(data.getIntOr('kc_rpg_saves', 0) === 1, 'Replacing a copy bypassed the fatal cooldown')
  scriptedHit(target, source, 100)
  smokeCheck(!target.isAlive(), 'Two cooling fatal callbacks prevented death')

  const deathEvent = Java.loadClass('net.neoforged.neoforge.event.entity.living.LivingDeathEvent')
  const lowest = Java.loadClass('net.neoforged.bus.api.EventPriority').LOWEST
  const canceled = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  $SmokeNeoForge.EVENT_BUS['addListener(net.neoforged.bus.api.EventPriority,java.lang.Class,java.util.function.Consumer)'](lowest, deathEvent, event => {
    if (event.getEntity().equals(canceled)) {
      canceled.setHealth(5)
      event.setCanceled(true)
    }
  })
  scriptedHit(canceled, canceled.damageSources().playerAttack(player), 100)
  near(canceled.getHealth(), 5, 'Later death listener canceled the death')

  const bypass = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  const bypassStacks = bypass.getCapability($CuriosCapability.INVENTORY).getStacksHandler(smokeSlot).orElseThrow().getStacks()
  bypassStacks.setStackInSlot(0, Item.of(rpgWard))
  scriptedHit(bypass, bypass.damageSources().genericKill(), 100)
  smokeCheck(!bypass.isAlive() && bypass.getPersistentData().getIntOr('kc_rpg_saves', 0) === 0, 'Bypass damage was prevented')
}

function checkFatalDamageOrder(first, second, skip, expectedHealth, description) {
  const target = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  const stacks = target.getCapability($CuriosCapability.INVENTORY).getStacksHandler(smokeSlot).orElseThrow().getStacks()
  stacks.setStackInSlot(0, Item.of(`kubecurios_smoke:${first}`))
  stacks.setStackInSlot(1, Item.of(`kubecurios_smoke:${second}`))
  if (skip) target.addTag('kc_skip_priority')
  scriptedHit(target, target.damageSources().fall(), 100)
  near(target.getHealth(), expectedHealth, description)
}

function checkFatalDamageCallback() {
  const target = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  const stacks = target.getCapability($CuriosCapability.INVENTORY).getStacksHandler(smokeSlot).orElseThrow().getStacks()
  stacks.setStackInSlot(0, Item.of('kubecurios_smoke:rpg_post_effect'))
  scriptedHit(target, target.damageSources().fall(), 100)
  near(target.getHealth(), 6, 'Post callback recovery')
  smokeCheck(target.entityTags().contains('kc_post_protection'), 'Post protection callback did not run')
  scriptedHit(target, target.damageSources().fall(), 100)
  near(target.getHealth(), 6, 'Post callback reset the fatal cooldown')
  const durable = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  const durableStacks = durable.getCapability($CuriosCapability.INVENTORY).getStacksHandler(smokeSlot).orElseThrow().getStacks()
  durableStacks.setStackInSlot(0, Item.of('kubecurios_smoke:rpg_fatal_durability'))
  scriptedHit(durable, durable.damageSources().fall(), 100)
  near(durable.getHealth(), 6, 'Durable curio prevented death')
  smokeCheck(durableStacks.getStackInSlot(0).getDamageValue() === 1, 'Post-success callback did not spend source durability')
  const normalItem = 'kubecurios_smoke:appearance_probe'
  smokeCheck(!CuriosUtils.setFatalDamageCooldown(target, normalItem, 40), 'Ordinary curio accepted a fatal cooldown')
  smokeCheck(CuriosUtils.fatalDamageCooldownRemaining(target, normalItem) === 0, 'Ordinary curio stored a fatal cooldown')
  smokeCheck(!target.getPersistentData().getCompoundOrEmpty('kubecurios:fatal_damage_cooldowns').contains(normalItem),
    'Ordinary curio wrote an invalid cooldown key')
  smokeCheck(!CuriosUtils.setFatalDamageCooldown(target, 'minecraft:stone', 40), 'Vanilla item accepted a fatal cooldown')
  smokeCheck(!CuriosUtils.setFatalDamageCooldown(target, 'invalid id', 40), 'Invalid ID accepted a fatal cooldown')
  smokeCheck(CuriosUtils.fatalDamageCooldownRemaining(target, null) === 0, 'Null ID must read as no cooldown')
  smokeCheck(CuriosUtils.setFatalDamageCooldown(target, 'kubecurios_smoke:rpg_post_effect', 20), 'Global setter rejected a fatal curio')
  smokeCheck(CuriosUtils.fatalDamageCooldownRemaining(target, 'kubecurios_smoke:rpg_post_effect') === 20, 'Global setter wrote wrong cooldown')
  smokeCheck(CuriosUtils.resetFatalDamageCooldown(target, 'kubecurios_smoke:rpg_post_effect'), 'Global reset failed')
  smokeCheck(CuriosUtils.fatalDamageCooldownRemaining(target, 'kubecurios_smoke:rpg_post_effect') === 0, 'Global reset left a cooldown')
  console.info('[KubeCurios fatal callback] PASS: post-success callback, game time and cooldown reset')
}

function checkFatalDamagePriority() {
  checkFatalDamageOrder('rpg_reserve', 'rpg_z_priority', false, 7, 'Positive priority wins over earlier ID')
  checkFatalDamageOrder('rpg_a_priority', 'rpg_ward', false, 4, 'Default priority wins over negative priority')
  checkFatalDamageOrder('rpg_ward', 'rpg_reserve', false, 3, 'Equal priorities use ascending ID, independent of slot order')
  checkFatalDamageOrder('rpg_z_priority', 'rpg_reserve', true, 3, 'Declined high priority save falls through')
  const target = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
  const stacks = target.getCapability($CuriosCapability.INVENTORY).getStacksHandler(smokeSlot).orElseThrow().getStacks()
  stacks.setStackInSlot(0, Item.of('kubecurios_smoke:rpg_z_priority'))
  stacks.setStackInSlot(1, Item.of('kubecurios_smoke:rpg_reserve'))
  target.addTag('kc_skip_priority')
  scriptedHit(target, target.damageSources().fall(), 100)
  near(target.getHealth(), 3, 'Declined callback allowed fallback')
  target.removeTag('kc_skip_priority')
  scriptedHit(target, target.damageSources().fall(), 100)
  near(target.getHealth(), 7, 'Declined callback did not persist its cooldown override')
}

function checkCooldownEditing() {
  const player = smoke.skillPlayer
  const deadline = () => CuriosUtils.activeSkillCooldownDeadline(player, rpgHunter)
  smokeCheck(deadline() === 0, 'Kill should leave the skill ready before testing edits')
  smokeCheck(CuriosUtils.setActiveSkillCooldownSeconds(player, rpgHunter, 2.5), 'Seconds failed to start a cooldown')
  const nfData = saveNeoForgeData(player)
  const persisted = nfData.getCompoundOrEmpty($EquipmentPlayer.PERSISTED_NBT_TAG)
  smokeCheck(persisted.getCompoundOrEmpty('kubecurios:active_skill_cooldowns').contains(rpgHunter),
    `Active skill cooldown was not stored in PlayerPersisted (data=${nfData}, persisted=${persisted})`)
  smokeCheck(!nfData.contains('kubecurios:active_skill_cooldowns'),
    'Active skill cooldown leaked to top-level persistentData')
  const now = deadline() - 50
  smokeCheck(!CuriosUtils.setActiveSkillCooldownPercent(player, rpgHunter, 50), 'Unchanged percent should not report a change')
  smokeCheck(CuriosUtils.setActiveSkillCooldownSeconds(player, rpgHunter, 12) && deadline() === now + 240,
    'Seconds failed to extend the total duration')
  smokeCheck(CuriosUtils.setActiveSkillCooldownPercent(player, rpgHunter, 50) && deadline() === now + 120,
    'Percentage did not use the extended duration')
  smokeCheck(CuriosUtils.setActiveSkillCooldownPercent(player, rpgHunter, 25) && deadline() === now + 60,
    'Repeated percentage edits did not use the same total duration')
  smokeCheck(CuriosUtils.setActiveSkillCooldownPercent(player, rpgHunter, 0) && deadline() === 0,
    'Zero percent should clear the cooldown')
  const legacyKey = 'kubecurios_smoke:shadow_ring'
  const legacyDeadline = now + 100
  const migratedPlayer = $EquipmentFakePlayerFactory.get(smoke.level, new $GlowProfile($GlowUUID.randomUUID(), 'LegacyCooldownProbe'))
  const saveOut = $EquipmentValueOutput.createWithContext($EquipmentProblemReporter.DISCARDING, smoke.level.registryAccess())
  migratedPlayer.saveWithoutId(saveOut)
  const savedTag = saveOut.buildResult()
  const savedNfData = savedTag.getCompoundOrEmpty('NeoForgeData')
  const legacyMap = new $EquipmentCompoundTag()
  legacyMap.putLong(legacyKey, legacyDeadline)
  savedNfData.put('kubecurios:active_skill_cooldowns', legacyMap)
  savedTag.put('NeoForgeData', savedNfData)
  const loadIn = $EquipmentValueInput['create(net.minecraft.util.ProblemReporter,net.minecraft.core.HolderLookup$Provider,net.minecraft.nbt.CompoundTag)'](
    $EquipmentProblemReporter.DISCARDING, smoke.level.registryAccess(), savedTag)
  migratedPlayer.load(loadIn)
  smokeCheck(CuriosUtils.activeSkillCooldownDeadline(migratedPlayer, legacyKey) === legacyDeadline,
    'Legacy top-level cooldown was not migrated on read')
  const afterMigration = saveNeoForgeData(migratedPlayer)
  smokeCheck(!afterMigration.contains('kubecurios:active_skill_cooldowns'),
    'Legacy top-level cooldown was not removed after migration')
  smokeCheck(afterMigration.getCompoundOrEmpty($EquipmentPlayer.PERSISTED_NBT_TAG)
    .getCompoundOrEmpty('kubecurios:active_skill_cooldowns').getLongOr(legacyKey, 0) === legacyDeadline,
    'Migrated cooldown was not persisted under PlayerPersisted')
  smokeCheck(CuriosUtils.resetActiveSkillCooldown(migratedPlayer, legacyKey)
    && CuriosUtils.activeSkillCooldownDeadline(migratedPlayer, legacyKey) === 0,
    'Migrated legacy cooldown could not be cleared')
  const shadowStack = Item.of('kubecurios_smoke:shadow_ring')
  smokeCheck(shadowStack.getItem().activeSkill() !== null, 'Deferred script activeSkill was not resolved')
  const shadowLines = shadowStack.getTooltipLines($TooltipContext.EMPTY, null, $TooltipFlag.NORMAL)
  let hasActiveTooltip = false
  for (let i = 0; i < shadowLines.size(); i++) {
    var shadowContents = shadowLines.get(i).getContents()
    if (shadowContents instanceof $TranslatableContents && shadowContents.getKey() === 'kubecurios.tooltip.active_skill') {
      hasActiveTooltip = true
      break
    }
  }
  smokeCheck(hasActiveTooltip, 'Deferred script active skill tooltip was missing')
  player.addTag('kc_cooldown_edit')
  $EquipmentActiveSkill.activate(player)
  smokeCheck(player.entityTags().contains('kc_cooldown_context') && deadline() === now + 50,
    'Callback methods did not set 2.5 seconds of remaining cooldown')
  smokeCheck(CuriosUtils.setActiveSkillCooldownPercent(player, rpgHunter, 50) && deadline() === now + 80,
    'Percentage did not use the total duration overridden by onActivate')
  smokeCheck(!CuriosUtils.setActiveSkillCooldownSeconds(player, 'minecraft:stone', 1), 'A non-skill item accepted a cooldown')
  smokeCheck(CuriosUtils.setActiveSkillCooldownSeconds(player, rpgHunter, 0) && deadline() === 0,
    'Zero seconds should clear the cooldown')
  player.removeTag('kc_cooldown_edit')
}

function continueEquipmentChecks() {
  const wearer = smoke.entity
  if (wearer.tickCount < smoke.equipmentAt) return false
  const data = smoke.wearerData
  const extra = smoke.extra.getStacks()
  const air = Item.of('minecraft:air')
  const target = smoke.target
  switch (smoke.equipmentStep++) {
    case 0:
      // A seeded native control measures the expected Unbreaking cost for the same stack.
      const control = smoke.enchanted.copy()
      smoke.level.getRandom().setSeed(8)
      control.hurtAndBreak(20, smoke.level, wearer, item => {})
      smokeCheck(control.getDamageValue() < 116, 'Unbreaking control did not reduce damage')
      smoke.level.getRandom().setSeed(8)
      wearer.addTag('kc_cost_hurt')
      scriptedHit(wearer, smoke.incoming, 1)
      wearer.removeTag('kc_cost_hurt')
      smokeCheck(smoke.enchanted.getDamageValue() === control.getDamageValue(), 'Script cost did not follow native Unbreaking')
      smokeCheck(smoke.wearRing.getDamageValue() === 0, 'Second copy must not take durability cost')
      smoke.equipTime = data.getLongOr('kc_equipped_ticks', -1)
      smokeCheck(smoke.equipTime === wearer.tickCount - smoke.firstEquipAt, 'Two copies must add exactly one tick per wearer tick')
      smoke.equipmentInventory.setSlotActive(smokeSlot, 1, false)
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(data.getIntOr('kc_other_count', -1) === 1, 'Disabled cell must be excluded')
      smoke.equipmentInventory.setSlotActive(smokeSlot, 1, true)
      smoke.stacks.setStackInSlot(1, air)
      smoke.scriptSlot.getCosmeticStacks().setStackInSlot(1, Item.of('minecraft:amethyst_shard'))
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(data.getIntOr('kc_other_count', -1) === 1, 'Cosmetic cell must be excluded')
      extra.setStackInSlot(0, air)
      break
    case 1:
      wearer.addTag('kc_cost_hit')
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(data.getLongOr('kc_equipped_ticks', -1) === wearer.tickCount - smoke.firstEquipAt, 'Removing one copy interrupted the clock')
      smokeCheck(data.getIntOr('kc_unbreaking', -1) === 0 && smoke.wearRing.getDamageValue() === 1, 'Source did not move to the remaining unenchanted copy')
      wearer.addTag('kc_replace')
      scriptedHit(target, smoke.outgoing, 1)
      wearer.removeTag('kc_replace')
      wearer.removeTag('kc_cost_hit')
      smokeCheck(smoke.stacks.getStackInSlot(0).getDamageValue() === 0 && smoke.wearRing.getDamageValue() === 1, 'Replacement stack was charged')
      smoke.equipTime = data.getLongOr('kc_equipped_ticks', -1)
      smoke.stacks.setStackInSlot(0, air)
      smoke.equipmentAt = wearer.tickCount + 2
      return false
    case 2:
      smoke.wearRing = Item.of('kubecurios_smoke:charged_ring')
      smoke.stacks.setStackInSlot(0, smoke.wearRing)
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(data.getLongOr('kc_equipped_ticks', -1) === smoke.equipTime, 'Unequipped ticks were counted or the total was reset')
      smoke.equipmentInventory.setSlotActive(smokeSlot, 0, false)
      smoke.equipmentAt = wearer.tickCount + 10
      return false
    case 3:
      smoke.equipmentInventory.setSlotActive(smokeSlot, 0, true)
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(data.getLongOr('kc_equipped_ticks', -1) === smoke.equipTime, 'Disabled ticks were counted or the total was reset')
      smoke.reactivatedAt = wearer.tickCount
      smoke.costCalls = data.getIntOr('kc_cost_ticks', 0)
      wearer.addTag('kc_periodic_cost')
      smoke.equipmentAt = wearer.tickCount + 40
      return false
    case 4:
      wearer.removeTag('kc_periodic_cost')
      const calls = data.getIntOr('kc_cost_ticks', 0) - smoke.costCalls
      smokeCheck(calls === 2 && smoke.wearRing.getDamageValue() === calls, 'Periodic hook did not charge once per 20 entity ticks')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 3, 'Charged ring effect was not applied')
      smoke.wearRing.setDamageValue(127)
      wearer.addTag('kc_cost_hit')
      scriptedHit(target, smoke.outgoing, 1)
      const brokenAt = data.getLongOr('kc_equipped_ticks', -1)
      smokeCheck(brokenAt === smoke.equipTime + wearer.tickCount - smoke.reactivatedAt, 'Reactivated ticks did not resume the counter')
      smoke.equipTime = brokenAt
      wearer.removeTag('kc_cost_hit')
      smokeCheck(smoke.stacks.getStackInSlot(0).isEmpty(), 'Broken curio remained in the source cell')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor, 'Broken curio left its temporary armor behind')
      smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:undamageable_ring'))
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(!smoke.stacks.getStackInSlot(0).isEmpty(), 'Durability cost consumed an undamageable curio')
      for (const key of ['kc_remaining', 'kc_max', 'kc_percent']) {
        smokeCheck(data.getDoubleOr(key, 0) === -1, `Non-durable reading ${key} must be null`)
      }
      smokeCheck(data.getLongOr('kc_equipped_ticks', -1) === 0, 'Different item IDs must not share totals')
      smoke.equipmentAt = wearer.tickCount + 10
      return false
    case 5:
      smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:charged_ring'))
      scriptedHit(target, smoke.outgoing, 1)
      smokeCheck(data.getLongOr('kc_equipped_ticks', -1) === smoke.equipTime, 'Breaking and replacing the last copy lost the total or counted the gap')
      // Save while equipped, then load the saved entity after game time has advanced.
      const output = $EquipmentValueOutput.createWithContext($EquipmentProblemReporter.DISCARDING, smoke.level.registryAccess())
      wearer.saveWithoutId(output)
      output.discard('UUID')
      smoke.savedWearer = output.buildResult()
      smoke.equipmentAt = wearer.tickCount + 10
      return false
    case 6:
      const input = $EquipmentValueInput['create(net.minecraft.util.ProblemReporter,net.minecraft.core.HolderLookup$Provider,net.minecraft.nbt.CompoundTag)'](
        $EquipmentProblemReporter.DISCARDING, smoke.level.registryAccess(), smoke.savedWearer)
      const restored = $EntityType.ZOMBIE.create(smoke.level, $EntitySpawnReason.COMMAND)
      restored.load(input)
      smokeCheck(CuriosUtils.isEquipped(restored, smokeSlot), 'Restored wearer lost the equipped ring')
      const restoredData = restored.getPersistentData()
      restoredData.putLong('kc_equipped_ticks', -1)
      scriptedHit(target, target.damageSources().mobAttack(restored), 1)
      smokeCheck(restoredData.getLongOr('kc_equipped_ticks', -1) === smoke.equipTime, 'Save/load must preserve only ticks earned before the save')
      smokeCheck(smoke.level.addFreshEntity(restored), 'Could not add the restored wearer')
      smoke.restoredWearer = restored
      smoke.restoredAt = restored.tickCount
      smoke.equipmentAt = wearer.tickCount + 10
      return false
    case 7:
      const loadedWearer = smoke.restoredWearer
      scriptedHit(target, target.damageSources().mobAttack(loadedWearer), 1)
      smokeCheck(loadedWearer.getPersistentData().getLongOr('kc_equipped_ticks', -1) === smoke.equipTime + loadedWearer.tickCount - smoke.restoredAt,
        'Restored wearer did not resume counting exactly once per equipped tick')
      checkPlayerDurability()
      startPlayerSkillChecks()
      break
    case 8:
      checkPlayerSkillsDuringCooldown()
      smoke.equipmentAt = wearer.tickCount + 20
      return false
    case 9:
      finishPlayerSkillChecks()
      break
    case 10:
      $EquipmentActiveSkill.activate(smoke.skillPlayer)
      smokeCheck(smoke.skillPlayer.getPersistentData().getIntOr('kc_active_calls', 0) === 2
        && smoke.skillPlayer.entityTags().contains('kc_active_command'), 'Active skills did not recover after cooldown')
      checkAggro()
      startAggroAuraChecks()
      startGlowChecks()
      smoke.equipmentAt = wearer.tickCount + 15
      return false
    case 11:
      finishAggroAuraChecks()
      checkGlowCleanupAndScan()
      break
    case 12:
      smokeCheck(!CuriosUtils.clearAllEntityGlow(smoke.skillPlayer), 'Unequipped scan source kept its glow')
      console.info('[KubeCurios glow] PASS: viewer isolation, source expiry, removed targets and unequip cleanup')
      console.info('[KubeCurios skill] PASS: hostile detection, active skill sources and cooldowns')
      console.info('[KubeCurios equipment] PASS: source slots, tags, cumulative equipped time and save/load, durability and enchantment')
      const beam = Item.of('kubecurios_smoke:beam_probe')
      smokeCheck(beam.getItem().showsOnHud(), 'Opted-in active curio must appear on HUD')
      smokeCheck(!Item.of('kubecurios_smoke:shadow_ring').getItem().showsOnHud(), 'HUD must default to opt-out')
      smokeCheck(!Item.of('kubecurios_smoke:appearance_probe').getItem().showsOnHud(), 'HUD must require a skill, badge or bar')
      smoke.skillStacks.setStackInSlot(0, beam)
      $EquipmentActiveSkill.activate(smoke.skillPlayer)
      smokeCheck(smoke.skillPlayer.getPersistentData().getBooleanOr('kc_beam_ran', false), 'Beam script/options did not run')
      const Vec3 = Java.loadClass('net.minecraft.world.phys.Vec3')
      smokeCheck(CuriosUtils.spawnBeam(smoke.level, Vec3.ZERO, Vec3.ZERO, 0xffffff, 0.15, 20) === 0, 'Degenerate beam was accepted')
      smokeCheck(CuriosUtils.spawnBeam(smoke.level, Vec3.ZERO, new Vec3(0, 4, 0), 0xffffff, -1, 20, { viewer: null }) === 0,
        'A missing private recipient must not fall back to broadcast')
      console.info('[KubeCurios visuals] PASS: slot DSL, beam script options and invalid endpoints')
      break
    case 13:
      smoke.skillPlayer.removeTag('kc_active_command')
      smoke.skillStacks.setStackInSlot(0, Item.of('kubecurios_smoke:shadow_ring'))
      smoke.skillStacks.setStackInSlot(1, Item.of('kubecurios_smoke:beacon_ring'))
      $EquipmentActiveSkill.activateSelected(smoke.skillPlayer, $SkillIdentifier.parse('kubecurios_smoke:shadow_ring'))
      smokeCheck(smoke.skillPlayer.getPersistentData().getIntOr('kc_active_calls', 0) === 3, 'Selected skill did not activate')
      smokeCheck(!smoke.skillPlayer.entityTags().contains('kc_active_command'), 'Single selection also activated another equipped item')
      break
    case 14:
      $EquipmentActiveSkill.activateSelected(smoke.skillPlayer, $SkillIdentifier.parse('kubecurios_smoke:shadow_ring'))
      smokeCheck(smoke.skillPlayer.getPersistentData().getIntOr('kc_active_calls', 0) === 3, 'Single selection bypassed its cooldown')
      smokeCheck(!smoke.skillPlayer.entityTags().contains('kc_active_command'), 'Cooling selection fell back to all skills')
      smoke.skillStacks.setStackInSlot(0, Item.of('minecraft:air'))
      break
    case 15:
      $EquipmentActiveSkill.activateSelected(smoke.skillPlayer, $SkillIdentifier.parse('kubecurios_smoke:shadow_ring'))
      smokeCheck(!smoke.skillPlayer.entityTags().contains('kc_active_command'), 'Unequipped selection fell back to all skills')
      break
    case 16:
      $EquipmentActiveSkill.activate(smoke.skillPlayer)
      smokeCheck(smoke.skillPlayer.entityTags().contains('kc_active_command'), 'All selection no longer activates equipped skills')
      console.info('[KubeCurios skill wheel] PASS: single skill, cooldown, stale choice and all skills')
      break
    case 17:
      startRpgCombatChecks()
      break
    case 18:
      checkRpgDeathProtection()
      checkFatalDamagePriority()
      checkFatalDamageCallback()
      console.info('[KubeCurios fatal damage priority] PASS: signed priorities, ID ties and fallback')
      break
    case 19:
      smokeCheck(smoke.skillPlayer.getPersistentData().getIntOr('kc_rpg_kills', 0) === 2,
        'Prevented deaths granted kill credit or a real kill was missed')
      console.info('[KubeCurios RPG combat] PASS: hit, kill attribution, cooldown reset and fatal damage protection')
      checkCooldownEditing()
      console.info('[KubeCurios cooldown editing] PASS: remaining seconds, percentage and activation overrides')
      smoke.stacks.setStackInSlot(0, air)
      smoke.stacks.setStackInSlot(1, air)
      extra.setStackInSlot(0, air)
      smokeCheck(smoke.stacks.insertItem(0, Item.of('kubecurios_smoke:multi_slot_ring'), false).isEmpty(),
        'Multi-slot ring was rejected by smoke ring slot')
      break
    case 20:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 4, 'Multi-slot ring armor in first slot')
      smoke.stacks.setStackInSlot(0, air)
      smokeCheck(extra.insertItem(0, Item.of('kubecurios_smoke:multi_slot_ring'), false).isEmpty(),
        'Multi-slot ring was rejected by probe extra slot')
      break
    case 21:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 4, 'Multi-slot ring armor in second slot')
      extra.setStackInSlot(0, air)
      const curioStacks = smoke.equipmentInventory.getStacksHandler('curio').orElseThrow().getStacks()
      smokeCheck(curioStacks.insertItem(0, Item.of('kubecurios_smoke:combat_ring'), false).isEmpty(),
        'Combat ring was rejected by universal curio slot')
      break
    case 22:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Combat ring armor in universal curio slot')
      near(hit(target, smoke.outgoing), 4.6, 'Combat ring outgoing bonus in universal curio slot')
      smokeCheck($CurioEquipment.hasActiveItem(wearer, Item.of('kubecurios_smoke:combat_ring').getItem()),
        'Universal curio slot item was not reported as active')
      smoke.equipmentInventory.getStacksHandler('curio').orElseThrow().getStacks().setStackInSlot(0, air)
      smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:charged_ring'))
      wearer.addTag('kc_bad_enchant')
      scriptedHit(target, smoke.outgoing, 1)
      wearer.removeTag('kc_bad_enchant')
      smokeCheck(wearer.entityTags().contains('kc_bad_enchant_caught'),
        'Invalid enchantment ID error did not contain expected context')
      smoke.stacks.setStackInSlot(0, air)
      console.info('[KubeCurios bugfixes] PASS: curio slot, multi-slot attributes, respawn cooldown persistence, deferred script and enchantment error')
      smokeCheck(smoke.stacks.insertItem(1, Item.of('kubecurios_smoke:slot_ops_ring'), false).isEmpty(),
        'Slot ops ring was rejected')
      break
    case 23:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Slot ops initial dynamic armor')
      wearer.addTag('kc_slot_data')
      scriptedHit(target, smoke.outgoing, 1)
      wearer.removeTag('kc_slot_data')
      smokeCheck(wearer.entityTags().contains('kc_slot_data_ok'), 'Custom data read/write check failed')
      smokeCheck(data.getStringOr('kc_slot_id', '') === smokeSlot && data.getIntOr('kc_slot_index', -1) === 1,
        `Unexpected slot context: ${data.getStringOr('kc_slot_id', '')}[${data.getIntOr('kc_slot_index', -1)}]`)
      break
    case 24:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 5, 'Custom data bonus did not update dynamic armor')
      wearer.addTag('kc_consume_curio')
      scriptedHit(target, smoke.outgoing, 1)
      wearer.removeTag('kc_consume_curio')
      smokeCheck(wearer.entityTags().contains('kc_consume_ok'), 'consumeCurio check failed')
      smokeCheck(smoke.stacks.getStackInSlot(1).isEmpty(), 'consumeCurio did not clear the source slot')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor, 'consumeCurio did not immediately remove dynamic armor')

      smoke.stacks.setStackInSlot(1, Item.of('kubecurios_smoke:slot_ops_ring'))
      break
    case 25:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Slot ops armor did not return before replaceCurio(id)')
      wearer.addTag('kc_replace_id')
      scriptedHit(target, smoke.outgoing, 1)
      wearer.removeTag('kc_replace_id')
      smokeCheck(wearer.entityTags().contains('kc_replace_id_ok'), 'replaceCurio(itemId) check failed')
      smokeCheck(CuriosUtils.itemId(smoke.stacks.getStackInSlot(1)) === 'kubecurios_smoke:ward_ring',
        'replaceCurio(itemId) placed wrong item')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor, 'replaceCurio(itemId) did not immediately remove dynamic armor')

      smoke.stacks.setStackInSlot(1, Item.of('kubecurios_smoke:slot_ops_ring'))
      break
    case 26:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Slot ops armor did not return before replaceCurio(stack)')
      wearer.addTag('kc_replace_stack')
      scriptedHit(target, smoke.outgoing, 1)
      wearer.removeTag('kc_replace_stack')
      smokeCheck(wearer.entityTags().contains('kc_replace_stack_ok'), 'replaceCurio(stack) check failed')
      smokeCheck(CuriosUtils.itemId(smoke.stacks.getStackInSlot(1)) === 'minecraft:amethyst_shard',
        'replaceCurio(stack) placed wrong item')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor, 'replaceCurio(stack) did not immediately remove dynamic armor')

      var liveSlotOps = Item.of('kubecurios_smoke:slot_ops_ring')
      smoke.stacks.setStackInSlot(1, air)
      extra.setStackInSlot(0, liveSlotOps)
      var foundLive = $CurioEquipment.findActiveStack(wearer, liveSlotOps)
      smokeCheck(foundLive !== null && foundLive.id() === 'kubecurios_probe_extra' && foundLive.index() === 0,
        'findActiveStack did not locate the live equipped stack')
      smokeCheck($CurioEquipment.findActiveStack(wearer, liveSlotOps.copy()) === null,
        'findActiveStack must match by instance identity, not item type')
      var equippedList = CuriosUtils.findEquipped(wearer, 'kubecurios_smoke:slot_ops_ring')
      smokeCheck(equippedList.size() === 1 && equippedList.get(0).slot() === 'kubecurios_probe_extra' && equippedList.get(0).index() === 0,
        'CuriosUtils.findEquipped returned unexpected result')
      var slotCopy = CuriosUtils.getSlotItem(wearer, 'kubecurios_probe_extra', 0)
      slotCopy.setCount(0)
      smokeCheck(!extra.getStackInSlot(0).isEmpty(), 'CuriosUtils.getSlotItem did not return a defensive copy')
      smoke.equipmentInventory.setSlotActive('kubecurios_probe_extra', 0, false)
      smokeCheck(CuriosUtils.getSlotItem(wearer, 'kubecurios_probe_extra', 0).isEmpty(),
        'Inactive slot must return empty from getSlotItem')
      smokeCheck(!CuriosUtils.replaceSlot(wearer, 'kubecurios_probe_extra', 0, 'minecraft:amethyst_shard'),
        'replaceSlot must reject inactive slots')
      smoke.equipmentInventory.setSlotActive('kubecurios_probe_extra', 0, true)
      smokeCheck(!CuriosUtils.replaceSlot(wearer, 'kubecurios_probe_extra', 0, 'kubecurios_smoke:does_not_exist'),
        'replaceSlot must reject invalid item ID')
      break
    case 27:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Slot ops armor before CuriosUtils.replaceSlot')
      smokeCheck(CuriosUtils.replaceSlot(wearer, 'kubecurios_probe_extra', 0, 'kubecurios_smoke:ward_ring'),
        'CuriosUtils.replaceSlot(itemId) failed')
      smokeCheck(CuriosUtils.itemId(extra.getStackInSlot(0)) === 'kubecurios_smoke:ward_ring',
        'CuriosUtils.replaceSlot(itemId) placed wrong item')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor,
        'CuriosUtils.replaceSlot did not immediately remove dynamic armor')
      smokeCheck(CuriosUtils.replaceSlot(wearer, 'kubecurios_probe_extra', 0, Item.of('minecraft:amethyst_shard')),
        'CuriosUtils.replaceSlot(stack) failed')
      smokeCheck(CuriosUtils.itemId(extra.getStackInSlot(0)) === 'minecraft:amethyst_shard',
        'CuriosUtils.replaceSlot(stack) placed wrong item')
      smokeCheck(CuriosUtils.clearSlot(wearer, 'kubecurios_probe_extra', 0) && extra.getStackInSlot(0).isEmpty(),
        'CuriosUtils.clearSlot failed to clear occupied slot')
      smokeCheck(!CuriosUtils.clearSlot(wearer, 'kubecurios_probe_extra', 0),
        'CuriosUtils.clearSlot must return false on an empty slot')

      smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:distinct_ring'))
      smoke.stacks.setStackInSlot(1, Item.of('kubecurios_smoke:distinct_ring'))
      extra.setStackInSlot(0, Item.of('kubecurios_smoke:distinct_ring'))
      break
    case 28:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 8,
        'distinctBySlot should deduplicate same slot (+3) and stack across distinct slots (+5)')
      near(hit(target, smoke.outgoing), 5.28,
        'distinctBySlot outgoing damage should multiply once per slot type (4 * 1.1 * 1.2)')
      smokeCheck(wearer.entityTags().contains('kc_distinct_kubecurios_smoke_ring')
        && wearer.entityTags().contains('kc_distinct_kubecurios_probe_extra')
        && data.getIntOr('kc_distinct_hits', 0) === 2,
        'distinctBySlot onHit did not run once per slot type')
      smokeCheck(CuriosUtils.clearSlot(wearer, 'kubecurios_probe_extra', 0),
        'CuriosUtils.clearSlot failed on distinct_ring extra slot')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 3,
        'Clearing extra slot should remove only the extra slot modifier')
      smoke.stacks.setStackInSlot(0, air)
      smoke.stacks.setStackInSlot(1, air)
      extra.setStackInSlot(0, air)
      console.info('[KubeCurios slot ops] PASS: slot info, custom data, consume/replace cleanup, CuriosUtils slot ops, findActiveStack and distinctBySlot')
      smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:slot_ops_ring'))
      break
    case 29:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Slot ops armor before fatal consume')
      wearer.removeTag('kc_fatal_readonly_ok')
      wearer.removeTag('kc_fatal_consume_ok')
      wearer.addTag('kc_fatal_consume')
      wearer.setHealth(20)
      scriptedHit(wearer, wearer.damageSources().fall(), 100)
      wearer.removeTag('kc_fatal_consume')
      smokeCheck(wearer.isAlive(), 'onFatalDamage consume did not save wearer')
      near(wearer.getHealth(), 6, 'onFatalDamage consume recovery health')
      smokeCheck(wearer.entityTags().contains('kc_fatal_readonly_ok') && wearer.entityTags().contains('kc_fatal_consume_ok'),
        'Fatal consume callbacks did not complete')
      smokeCheck(smoke.stacks.getStackInSlot(0).isEmpty(), 'after.consumeCurio did not clear the source slot')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor,
        'after.consumeCurio did not immediately remove dynamic armor')
      smokeCheck(CuriosUtils.resetFatalDamageCooldown(wearer, 'kubecurios_smoke:slot_ops_ring'),
        'Could not reset fatal cooldown after consume')
      smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:slot_ops_ring'))
      break
    case 30:
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor + 2, 'Slot ops armor before fatal replace')
      wearer.removeTag('kc_fatal_readonly_ok')
      wearer.removeTag('kc_fatal_replace_ok')
      wearer.addTag('kc_fatal_replace')
      wearer.setHealth(20)
      scriptedHit(wearer, wearer.damageSources().fall(), 100)
      wearer.removeTag('kc_fatal_replace')
      smokeCheck(wearer.isAlive(), 'onFatalDamage replace did not save wearer')
      near(wearer.getHealth(), 6, 'onFatalDamage replace recovery health')
      smokeCheck(wearer.entityTags().contains('kc_fatal_readonly_ok') && wearer.entityTags().contains('kc_fatal_replace_ok'),
        'Fatal replace callbacks did not complete')
      smokeCheck(CuriosUtils.itemId(smoke.stacks.getStackInSlot(0)) === 'kubecurios_smoke:ward_ring',
        'after.replaceCurio placed wrong item')
      near(wearer.getAttributeValue($Attributes.ARMOR), smoke.baseArmor,
        'after.replaceCurio did not immediately remove dynamic armor')
      smoke.stacks.setStackInSlot(0, air)
      CuriosUtils.resetFatalDamageCooldown(wearer, 'kubecurios_smoke:slot_ops_ring')
      console.info('[KubeCurios fatal slot ops] PASS: read-only onFatalDamage and post-protection consume/replace cleanup')
      checkDebugCommands(wearer.getServer())
      return true
  }
  smoke.equipmentAt = wearer.tickCount + 5
  return false
}

function expectCommandError(dispatcher, source, command, expectedText) {
  try {
    dispatcher.execute(command, source)
  } catch (error) {
    var errMsg = String(error)
    if (errMsg.includes(expectedText)) return
    throw new Error(`Unexpected error for '${command}': ${errMsg}`)
  }
  throw new Error(`Command should have failed: ${command}`)
}

function checkDebugCommands(server) {
  const $PermissionSet = Java.loadClass('net.minecraft.server.permissions.PermissionSet')
  const $WearTime = Java.loadClass('com.aurelith.kubecurios.curio.CurioWearTime')
  const dispatcher = server.getCommands().getDispatcher()
  const op = server.createCommandSourceStack().withSuppressedOutput()
  const nonOp = server.createCommandSourceStack().withPermission($PermissionSet.NO_PERMISSIONS).withSuppressedOutput()
  const selector = '@e[tag=kc_script_wearer,limit=1]'
  const wearer = smoke.entity
  const player = smoke.skillPlayer

  smokeCheck(dispatcher.getRoot().getChild('kc') === null, 'Must not register /kc alias')
  expectCommandError(dispatcher, nonOp, 'kubecurios fatalorder', 'Unknown')

  smoke.stacks.setStackInSlot(0, Item.of('kubecurios_smoke:rpg_ward'))
  smokeCheck(dispatcher.execute(`kubecurios inspect ${selector}`, op) === 1,
    'inspect should report 1 active curio')

  // Fatal cooldown via command and non-fatal rejection
  smokeCheck(dispatcher.execute(`kubecurios cooldown fatal ${selector} kubecurios_smoke:rpg_ward 2.5`, op) === 1,
    'cooldown fatal should return 1 on change')
  smokeCheck(CuriosUtils.fatalDamageCooldownRemaining(wearer, 'kubecurios_smoke:rpg_ward') === 50,
    'cooldown fatal did not set 50 ticks')
  smokeCheck(dispatcher.execute(`kubecurios cooldown fatal ${selector} kubecurios_smoke:rpg_ward 2.5`, op) === 0,
    'cooldown fatal should return 0 when unchanged')
  expectCommandError(dispatcher, op,
    `kubecurios cooldown fatal ${selector} kubecurios_smoke:appearance_probe 2.5`,
    'no onFatalDamage')

  // Active cooldown helpers & command node presence (FakePlayer is not in PlayerList)
  smokeCheck(dispatcher.getRoot().getChild('kubecurios').getChild('cooldown').getChild('active') !== null,
    'cooldown active command node missing')
  smokeCheck($EquipmentActiveSkill.setCooldownSeconds(player, 'kubecurios_smoke:shadow_ring', 2.5, true),
    'CurioActiveSkill.setCooldownSeconds failed on smoke player')
  smokeCheck($EquipmentActiveSkill.remainingTicks(player, 'kubecurios_smoke:shadow_ring') === 50,
    'CurioActiveSkill.remainingTicks did not return 50')
  smokeCheck($EquipmentActiveSkill.resetAllCooldowns(player) === 1
    && $EquipmentActiveSkill.remainingTicks(player, 'kubecurios_smoke:shadow_ring') === 0,
    'CurioActiveSkill.resetAllCooldowns did not clear active cooldown')
  if (server.getPlayerList().getPlayerByName(player.getName().getString()) !== null) {
    smokeCheck(dispatcher.execute(`kubecurios cooldown active ${player.getName().getString()} kubecurios_smoke:shadow_ring 2.5`, op) === 1,
      'cooldown active command failed on listed player')
    smokeCheck(dispatcher.execute(`kubecurios cooldown active ${player.getName().getString()} kubecurios_smoke:shadow_ring 0`, op) === 1,
      'cooldown active clear failed on listed player')
  }

  // Reset all cooldowns on wearer
  smokeCheck(dispatcher.execute(`kubecurios cooldown reset ${selector}`, op) === 1,
    'cooldown reset should clear 1 active fatal cooldown')
  smokeCheck(CuriosUtils.fatalDamageCooldownRemaining(wearer, 'kubecurios_smoke:rpg_ward') === 0,
    'cooldown reset left fatal cooldown remaining')
  smokeCheck(dispatcher.execute(`kubecurios cooldown reset ${selector}`, op) === 0,
    'cooldown reset should return 0 when no cooldowns remain')

  // Wear time set/add/get and clamping (clear prior equipment-test ticks first)
  $WearTime.set(wearer, 'kubecurios_smoke:charged_ring', 0)
  smokeCheck(dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 100`, op) === 1,
    'weartime set 100 failed')
  smokeCheck(dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 100`, op) === 0,
    'weartime set 100 should return 0 when unchanged')
  smokeCheck(dispatcher.execute(`kubecurios weartime add ${selector} kubecurios_smoke:charged_ring 25`, op) === 125,
    'weartime add 25 returned wrong total')
  smokeCheck(dispatcher.execute(`kubecurios weartime get ${selector} kubecurios_smoke:charged_ring`, op) === 125,
    'weartime get returned wrong total')
  smokeCheck(dispatcher.execute(`kubecurios weartime add ${selector} kubecurios_smoke:charged_ring -999`, op) === 0
    && $WearTime.get(wearer, 'kubecurios_smoke:charged_ring') === 0,
    'weartime add negative did not clamp to 0')
  smokeCheck(dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 50`, op) === 1
    && dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 0`, op) === 1
    && $WearTime.get(wearer, 'kubecurios_smoke:charged_ring') === 0,
    'weartime set 0 did not clear key')
  smokeCheck(dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 9223372036854775802`, op) === 1,
    'weartime set near Long.MAX_VALUE failed')
  smokeCheck(dispatcher.execute(`kubecurios weartime add ${selector} kubecurios_smoke:charged_ring 100`, op) === 2147483647,
    'weartime add overflow did not clamp return value to Integer.MAX_VALUE')
  smokeCheck(dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 9223372036854775807`, op) === 0,
    'weartime add overflow did not clamp stored value to Long.MAX_VALUE')
  smokeCheck(dispatcher.execute(`kubecurios weartime set ${selector} kubecurios_smoke:charged_ring 9223372036854775806`, op) === 1,
    'weartime set Long.MAX_VALUE - 1 should report a change')
  $WearTime.set(wearer, 'kubecurios_smoke:charged_ring', 0)
  expectCommandError(dispatcher, op,
    `kubecurios weartime get ${selector} minecraft:stone`,
    'not a registered KubeCurios curio')

  // Validate & fatalorder
  smokeCheck(dispatcher.execute('kubecurios validate', op) >= 4,
    'validate should report fixture warnings')
  smokeCheck(dispatcher.execute('kubecurios fatalorder', op) >= 7,
    'fatalorder should list all fatal-damage smoke curios')

  // Diagnostics list/clear
  const diagCount = dispatcher.execute('kubecurios diagnostics list', op)
  smokeCheck(diagCount >= 1, 'diagnostics list should contain earlier kc_throw diagnostics')
  smokeCheck(dispatcher.execute('kubecurios diagnostics clear', op) === diagCount,
    'diagnostics clear count did not match diagnostics list')
  smokeCheck(dispatcher.execute('kubecurios diagnostics list', op) === 0,
    'diagnostics list should be empty after clear')

  // Glow clear via entity-bound source
  const playerOp = op.withEntity(player)
  smokeCheck(CuriosUtils.setEntityGlow(player, wearer, 0xff0000, 20), 'Could not set glow before command test')
  smokeCheck(dispatcher.execute('kubecurios glow clear', playerOp) === 1, 'glow clear should return 1')
  smokeCheck(dispatcher.execute('kubecurios glow clear', playerOp) === 0, 'glow clear should return 0 when empty')

  smoke.stacks.setStackInSlot(0, Item.of('minecraft:air'))
  console.info('[KubeCurios debug commands] PASS: inspect, cooldown active/fatal/reset, weartime, validate, fatalorder, diagnostics, glow clear and permissions')
}
