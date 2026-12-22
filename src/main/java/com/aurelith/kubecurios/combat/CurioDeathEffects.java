package com.aurelith.kubecurios.combat;

import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.script.CurioScriptRuntime;
import com.aurelith.kubecurios.script.CurioScripts.Hook;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

public final class CurioDeathEffects {
    private static final Comparator<Map.Entry<CurioEquipment.Key, CurioEquipment.Equipped>> FATAL_DAMAGE_ORDER = Comparator
            .comparingInt((Map.Entry<CurioEquipment.Key, CurioEquipment.Equipped> entry) -> entry.getValue().item().fatalDamagePriority())
            .reversed()
            .thenComparing(Map.Entry::getKey);

    private CurioDeathEffects() {}

    public static List<CurioBuilder.ScriptedCurioItem> fatalDamageOrder() {
        var order = new ArrayList<CurioBuilder.ScriptedCurioItem>();
        for (var item : BuiltInRegistries.ITEM) {
            if (item instanceof CurioBuilder.ScriptedCurioItem curio && curio.hasHandler(Hook.FATAL_DAMAGE)) {
                order.add(curio);
            }
        }
        order.sort(Comparator.comparingInt(CurioBuilder.ScriptedCurioItem::fatalDamagePriority).reversed()
                .thenComparing(item -> BuiltInRegistries.ITEM.getKey(item).toString()));
        return List.copyOf(order);
    }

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

        var candidates = new ArrayList<>(equipped.entrySet());
        candidates.sort(FATAL_DAMAGE_ORDER);
        for (var entry : candidates) {
            var key = entry.getKey();
            var item = key.itemId();
            var curio = entry.getValue();
            if (CurioFatalCooldown.remaining(wearer, item) > 0 || !curio.source().isCurrent(wearer)) {
                continue;
            }
            var recovery = CurioScriptRuntime.deathProtectionHealth(wearer, key, curio, death);
            if (wearer.isRemoved() || wearer.level() != level) return;
            if (recovery == null || !curio.source().isCurrent(wearer)) continue;

            float health = Math.min(recovery.protection().health(), wearer.getMaxHealth());
            if (!(health > 0)) continue;

            int cooldown = recovery.cooldownTicks() == null ? curio.item().fatalDamageCooldownTicks() : recovery.cooldownTicks();
            CurioFatalCooldown.set(wearer, item, cooldown);
            wearer.setHealth(health);
            event.setCanceled(true);
            CurioScriptRuntime.notifyDeathProtection(wearer, key, curio, death, recovery.protection());
            return;
        }
    }

    private static void queueKill(LivingDeathEvent event) {
        var victim = event.getEntity();
        var source = event.getSource();
        if (!(victim.level() instanceof ServerLevel level) || !(source.getEntity() instanceof LivingEntity killer)
                || killer == victim || killer.level() != level || !killer.isAlive()) {
            return;
        }
        var equipped = CurioEquipment.snapshot(killer, item -> item.hasHandler(Hook.KILL));
        if (equipped.isEmpty()) return;

        var server = level.getServer();
        var death = new CurioScriptRuntime.Death(killer, victim, source);
        // Queue explicitly so vanilla finishes the death and its drops before invoking script code.
        server.schedule(server.wrapRunnable(() -> {
            if (!event.isCanceled() && killer.level() == level && killer.isAlive()) {
                CurioScriptRuntime.notifyKill(killer, death, equipped);
            }
        }));
    }
}
