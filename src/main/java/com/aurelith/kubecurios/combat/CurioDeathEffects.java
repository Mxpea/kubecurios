package com.aurelith.kubecurios.combat;

import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.script.CurioScriptRuntime;
import com.aurelith.kubecurios.script.CurioScripts.Hook;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

final class CurioDeathEffects {
    private static final String COOLDOWNS = "kubecurios:fatal_damage_cooldowns";

    private static final Comparator<Map.Entry<String, CurioEquipment.Equipped>> FATAL_DAMAGE_ORDER = Comparator
            .comparingInt((Map.Entry<String, CurioEquipment.Equipped> entry) -> entry.getValue().item().fatalDamagePriority())
            .reversed()
            .thenComparing(Map.Entry::getKey);

    private CurioDeathEffects() {}

    static void register(IEventBus gameBus) {
        gameBus.addListener(EventPriority.LOWEST, CurioDeathEffects::onDeath);
    }

    private static void onDeath(LivingDeathEvent event) {
        preventDeath(event);
        if (!event.isCanceled()) queueKill(event);
    }

    private static void preventDeath(LivingDeathEvent event) {
        var wearer = event.getEntity();
        var source = event.getSource();
        if (!(wearer.level() instanceof ServerLevel level) || !wearer.isDeadOrDying()
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        var equipped = CurioEquipment.snapshot(wearer, item -> item.hasHandler(Hook.FATAL_DAMAGE));
        if (equipped.isEmpty()) return;

        var attacker = source.getEntity() instanceof LivingEntity living ? living : null;
        var death = new CurioScriptRuntime.Death(attacker, wearer, source);
        var data = wearer.getPersistentData();
        var storage = wearer instanceof Player ? data.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG) : data;
        var deadlines = storage.getCompoundOrEmpty(COOLDOWNS);
        long now = level.getServer().overworld().getGameTime();
        var candidates = new ArrayList<>(equipped.entrySet());
        candidates.sort(FATAL_DAMAGE_ORDER);
        for (var entry : candidates) {
            var item = entry.getKey();
            var curio = entry.getValue();
            if (now < deadlines.getLongOr(item, 0) || !curio.source().isCurrent(wearer)) {
                continue;
            }
            var recovery = CurioScriptRuntime.deathProtectionHealth(wearer, item, curio, death);
            if (wearer.isRemoved() || wearer.level() != level) return;
            if (recovery == null || !curio.source().isCurrent(wearer)) continue;

            float health = Math.min(recovery, wearer.getMaxHealth());
            if (!(health > 0)) continue;

            deadlines.putLong(item, now + curio.item().fatalDamageCooldownTicks());
            storage.put(COOLDOWNS, deadlines);
            if (storage != data) {
                data.put(Player.PERSISTED_NBT_TAG, storage);
            }
            wearer.setHealth(health);
            event.setCanceled(true);
            return;
        }
    }

    private static void queueKill(LivingDeathEvent event) {
        var victim = event.getEntity();
        var source = event.getSource();
        if (!(victim.level() instanceof ServerLevel level) || !(source.getEntity() instanceof LivingEntity killer)
                || killer == victim || killer.level() != level) {
            return;
        }
        var equipped = CurioEquipment.snapshot(killer, item -> item.hasHandler(Hook.KILL));
        if (equipped.isEmpty()) return;

        var server = level.getServer();
        var death = new CurioScriptRuntime.Death(killer, victim, source);
        // Queue explicitly so vanilla finishes the death and its drops before invoking script code.
        server.schedule(server.wrapRunnable(() -> {
            if (!event.isCanceled() && killer.level() == level && !killer.isRemoved()) {
                CurioScriptRuntime.notifyKill(killer, death, equipped);
            }
        }));
    }
}
