package com.aurelith.kubecurios.script;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.combat.CurioCombatEffects;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.curio.CurioWearTime;
import dev.latvian.mods.rhino.NativeArray;
import dev.latvian.mods.rhino.Undefined;
import dev.latvian.mods.rhino.Wrapper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.jetbrains.annotations.Nullable;

public final class CurioScriptRuntime {
    private static final Map<MinecraftServer, ServerState> SERVERS = new IdentityHashMap<>();

    public sealed interface CombatEvent permits Damage, Death {
        @Nullable LivingEntity attacker();
        LivingEntity target();
        DamageSource source();
    }

    public record Damage(@Nullable LivingEntity attacker, LivingEntity target, DamageSource source, float amount)
            implements CombatEvent {}
    public record Death(@Nullable LivingEntity attacker, LivingEntity target, DamageSource source) implements CombatEvent {}
    private record Diagnostic(String item, String script, CurioScripts.Hook hook) {}
    public record DiagnosticEntry(String level, String item, String script, String hook)
            implements Comparable<DiagnosticEntry> {
        private static final Comparator<DiagnosticEntry> ORDER = Comparator
                .comparing(DiagnosticEntry::level)
                .thenComparing(DiagnosticEntry::item)
                .thenComparing(DiagnosticEntry::script)
                .thenComparing(DiagnosticEntry::hook);

        @Override
        public int compareTo(DiagnosticEntry other) {
            return ORDER.compare(this, other);
        }
    }

    public static List<DiagnosticEntry> diagnostics(MinecraftServer server) {
        var state = SERVERS.get(server);
        if (state == null || (state.logged.isEmpty() && state.exceptions.isEmpty())) {
            return List.of();
        }
        var entries = new ArrayList<DiagnosticEntry>(state.logged.size() + state.exceptions.size());
        for (var entry : state.logged) {
            entries.add(new DiagnosticEntry("warn", entry.item(), entry.script(), entry.hook().scriptName()));
        }
        for (var entry : state.exceptions) {
            entries.add(new DiagnosticEntry("error", entry.item(), entry.script(), entry.hook().scriptName()));
        }
        entries.sort(null);
        return List.copyOf(entries);
    }

    public static int clearDiagnostics(MinecraftServer server) {
        var state = SERVERS.get(server);
        if (state == null) {
            return 0;
        }
        int cleared = state.logged.size() + state.exceptions.size();
        state.logged.clear();
        state.exceptions.clear();
        return cleared;
    }
    private record ActiveCall(LivingEntity entity, CurioEquipment.Key key, CurioScripts.Hook hook) {}
    private record ModifierKey(AttributeInstance instance, Identifier id, CurioEquipment.Key scope) {}

    private static final class ServerState {
        final Set<Diagnostic> logged = new HashSet<>();
        final Set<Diagnostic> exceptions = new HashSet<>();
        final Set<ActiveCall> active = new HashSet<>();
        final Map<LivingEntity, Map<ModifierKey, AttributeModifier>> applied = new IdentityHashMap<>();
        final Map<LivingEntity, Integer> lastActivation = new IdentityHashMap<>();
    }

    public static double multiplyDamage(double multiplier, CurioScripts.Hook hook, LivingEntity wearer, Damage damage,
                                 Map<CurioEquipment.Key, CurioEquipment.Equipped> equipped) {
        for (var entry : new TreeMap<>(equipped).entrySet()) {
            if (!entry.getValue().source().isCurrent(wearer)) {
                continue;
            }
            double factor = invoke(hook, wearer, entry.getKey(), entry.getValue(), damage, result -> {
                if (noResult(result)) {
                    return 1.0;
                }
                if (Wrapper.unwrapped(result) instanceof CurioEffects.DamageMultiplier value) {
                    return value.factor();
                }
                throw new IllegalArgumentException("Expected CurioEffects.multiplyDamage(...) or no result");
            }, 1.0);
            multiplier = CurioCombatEffects.multiply(multiplier, factor);
        }
        return multiplier;
    }

    public static void notifyDamage(CurioScripts.Hook hook, LivingEntity wearer, Damage damage,
                             Map<CurioEquipment.Key, CurioEquipment.Equipped> equipped) {
        new TreeMap<>(equipped).forEach((key, curio) -> {
            if (wearer.isAlive() && curio.source().isCurrent(wearer)) {
                runAction(hook, wearer, key, curio, damage);
            }
        });
    }

    public static void notifyKill(LivingEntity wearer, Death death, Map<CurioEquipment.Key, CurioEquipment.Equipped> equipped) {
        new TreeMap<>(equipped).forEach((key, curio) -> {
            if (wearer.isAlive() && curio.source().isCurrent(wearer)) {
                runAction(CurioScripts.Hook.KILL, wearer, key, curio, death);
            }
        });
    }

    public record FatalResolution(CurioEffects.DeathProtection protection, @Nullable Integer cooldownTicks) {}

    public static @Nullable FatalResolution deathProtectionHealth(LivingEntity wearer, CurioEquipment.Key key,
                                                        CurioEquipment.Equipped curio, Death death) {
        return invoke(CurioScripts.Hook.FATAL_DAMAGE, wearer, key, curio, death, result -> {
            if (noResult(result)) return null;
            if (result instanceof FatalResolution resolution) {
                return resolution;
            }
            throw new IllegalArgumentException("Expected CurioEffects.preventDeath(...) or no result");
        }, null);
    }

    static boolean beginActivation(ServerPlayer player) {
        var server = player.level().getServer();
        var state = SERVERS.computeIfAbsent(server, ignored -> new ServerState());
        int tick = server.getTickCount();
        Integer previous = state.lastActivation.put(player, tick);
        return previous == null || previous != tick;
    }

    static void runAction(CurioScripts.Hook hook, LivingEntity wearer, CurioEquipment.Key key,
                                  CurioEquipment.Equipped curio, @Nullable CombatEvent damage) {
        invoke(hook, wearer, key, curio, damage, result -> {
            applyDurabilityCost(wearer, key, curio, result);
            return null;
        }, null);
    }

    private static void applyDurabilityCost(LivingEntity wearer, CurioEquipment.Key key, CurioEquipment.Equipped curio, Object result) {
        if (Wrapper.unwrapped(result) instanceof CurioEffects.DurabilityCost cost && curio.source().isCurrent(wearer)) {
            curio.source().damage(wearer, cost.amount());
            if (curio.source().stack().isEmpty()) {
                cleanupRemovedModifiers(wearer, key);
            }
        }
    }

    public static void cleanupRemovedModifiers(LivingEntity wearer, CurioEquipment.Key scopeKey) {
        if (!(wearer.level() instanceof ServerLevel level)) {
            return;
        }
        if (CurioEquipment.snapshot(wearer).containsKey(scopeKey)) {
            return;
        }
        var state = SERVERS.get(level.getServer());
        var applied = state == null ? null : state.applied.get(wearer);
        if (applied != null) {
            applied.keySet().removeIf(key -> {
                if (!key.scope.equals(scopeKey)) {
                    return false;
                }
                key.instance.removeModifier(key.id);
                return true;
            });
            if (applied.isEmpty()) {
                state.applied.remove(wearer);
            }
        }
    }

    public static void register(IEventBus gameBus) {
        gameBus.addListener(CurioScriptRuntime::onTick);
        gameBus.addListener(CurioScriptRuntime::onLeave);
        gameBus.addListener(CurioScriptRuntime::onStop);
    }

    static void onTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity wearer) || !(wearer.level() instanceof ServerLevel level)) {
            return;
        }
        if (!wearer.isAlive()) {
            clear(level.getServer(), wearer);
            return;
        }
        if (wearer.tickCount % 5 != 0) {
            return;
        }
        var state = SERVERS.get(level.getServer());
        if (!CurioScripts.hasPeriodicHandlers()
                && (state == null || !state.applied.containsKey(wearer))) {
            return;
        }
        var equipped = new TreeMap<>(CurioEquipment.snapshot(wearer));
        var desired = new HashMap<ModifierKey, AttributeModifier>();
        boolean slotChangedMidLoop = false;
        for (var entry : equipped.entrySet()) {
            if (!wearer.isAlive()) {
                break;
            }
            if (!entry.getValue().source().isCurrent(wearer)) {
                slotChangedMidLoop = true;
                continue;
            }
            desired.putAll(invoke(CurioScripts.Hook.MODIFIERS, wearer, entry.getKey(), entry.getValue(), null,
                    result -> readModifiers(wearer, entry.getKey(), result), Map.of()));
        }
        if (wearer.level() != level || wearer.isRemoved() || !wearer.isAlive()) {
            clear(level.getServer(), wearer);
            return;
        }
        if (!desired.isEmpty() && (slotChangedMidLoop
                || equipped.values().stream().anyMatch(curio -> !curio.source().isCurrent(wearer)))) {
            var current = CurioEquipment.snapshot(wearer);
            desired.keySet().removeIf(key -> !current.containsKey(key.scope()));
        }
        update(level.getServer(), wearer, desired);
        if (wearer.tickCount % 20 == 0) {
            equipped.forEach((key, curio) -> {
                if (wearer.isAlive() && curio.source().isCurrent(wearer)) {
                    runAction(CurioScripts.Hook.TICK, wearer, key, curio, null);
                }
            });
        }
    }

    static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof LivingEntity wearer) {
            clear(level.getServer(), wearer);
        }
    }

    static void onStop(ServerStoppedEvent event) {
        var state = SERVERS.remove(event.getServer());
        if (state != null) {
            state.applied.values().forEach(CurioScriptRuntime::removeModifiers);
        }
    }

    private static <T> T invoke(CurioScripts.Hook hook, LivingEntity wearer, CurioEquipment.Key scopeKey,
                                CurioEquipment.Equipped curio, @Nullable CombatEvent event,
                                Function<Object, T> readResult, T fallback) {
        if (!(wearer.level() instanceof ServerLevel level)) {
            return fallback;
        }
        String item = scopeKey.itemId();
        var handler = curio.item().inlineHandler(hook);
        var script = curio.script();
        String label = "builder";
        if (handler == null) {
            if (script == null) return fallback;
            handler = script.handlers().get(hook);
            if (handler == null) return fallback;
            label = script.id().toString();
        }
        var state = SERVERS.computeIfAbsent(level.getServer(), ignored -> new ServerState());
        var key = new ActiveCall(wearer, scopeKey, hook);
        if (!state.active.add(key)) {
            return fallback;
        }
        var diagnostic = new Diagnostic(item, label, hook);
        Consumer<String> report = reason -> {
            if (state.logged.add(diagnostic)) {
                KubeCurios.LOGGER.warn("Curio '{}' script '{}' callback {}: {}", item, diagnostic.script(), hook.name, reason);
            }
        };
        long ticks = CurioWearTime.get(wearer, item);
        CurioScriptContext context = switch (event) {
            case null -> new CurioScriptContext(wearer, scopeKey, curio.source(), ticks, report);
            case Damage damage -> new CurioScriptContext.Combat(wearer, scopeKey, curio.source(), ticks, report, damage);
            case Death death -> new CurioScriptContext.CombatSource(wearer, scopeKey, curio.source(), ticks, report, death);
        };
        if (hook == CurioScripts.Hook.MODIFIERS || hook == CurioScripts.Hook.FATAL_DAMAGE) {
            context.markReadOnlySlot();
        }
        if (hook == CurioScripts.Hook.ACTIVATE) {
            context.markActivation();
        }
        if (hook == CurioScripts.Hook.FATAL_DAMAGE) context.markFatalDamage();
        try {
            Object result = handler.invoke(context);
            if (hook == CurioScripts.Hook.FATAL_DAMAGE && Wrapper.unwrapped(result) instanceof CurioEffects.DeathProtection protection) {
                result = new FatalResolution(protection, context.pendingFatalCooldown());
            }
            return readResult.apply(result);
        } catch (Exception exception) {
            if (state.exceptions.add(diagnostic)) {
                KubeCurios.LOGGER.error("Curio '{}' script '{}' callback {} failed", item, diagnostic.script(), hook.name, exception);
            }
            return fallback;
        } finally {
            context.expire();
            state.active.remove(key);
        }
    }

    public static void notifyDeathProtection(LivingEntity wearer, CurioEquipment.Key scopeKey, CurioEquipment.Equipped curio,
                                             Death death, CurioEffects.DeathProtection protection) {
        if (protection.onSuccess() == null || !(wearer.level() instanceof ServerLevel level)) return;
        String item = scopeKey.itemId();
        var state = SERVERS.computeIfAbsent(level.getServer(), ignored -> new ServerState());
        var key = new ActiveCall(wearer, scopeKey, CurioScripts.Hook.FATAL_DAMAGE);
        if (!state.active.add(key)) return;
        var diagnostic = new Diagnostic(item, "preventDeath.onSuccess", CurioScripts.Hook.FATAL_DAMAGE);
        Consumer<String> report = reason -> {
            if (state.logged.add(diagnostic)) KubeCurios.LOGGER.warn("Curio '{}' post-protection callback: {}", item, reason);
        };
        var context = new CurioScriptContext.CombatSource(wearer, scopeKey, curio.source(), CurioWearTime.get(wearer, item), report, death);
        try {
            applyDurabilityCost(wearer, scopeKey, curio, protection.onSuccess().apply(context));
        } catch (Exception exception) {
            if (state.exceptions.add(diagnostic)) KubeCurios.LOGGER.error("Curio '{}' post-protection callback failed", item, exception);
        } finally {
            context.expire();
            state.active.remove(key);
        }
    }

    private static boolean noResult(Object result) {
        return result == null || Undefined.isUndefined(result);
    }

    private record AttributeKey(Identifier id, AttributeModifier.Operation operation) {}

    private static Map<ModifierKey, AttributeModifier> readModifiers(LivingEntity wearer, CurioEquipment.Key scope, Object result) {
        var modifiers = new HashMap<ModifierKey, AttributeModifier>();
        if (noResult(result)) {
            return modifiers;
        }
        var seen = new HashSet<AttributeKey>();
        var itemId = Identifier.parse(scope.itemId());
        if (result instanceof NativeArray array) {
            for (long i = 0; i < array.getLength(); i++) {
                readModifier(wearer, itemId, scope, array.get(Math.toIntExact(i)), seen, modifiers);
            }
        } else {
            readModifier(wearer, itemId, scope, result, seen, modifiers);
        }
        return modifiers;
    }

    private static void readModifier(LivingEntity wearer, Identifier item, CurioEquipment.Key scope, Object result,
                                     Set<AttributeKey> seen, Map<ModifierKey, AttributeModifier> modifiers) {
        if (!(Wrapper.unwrapped(result) instanceof CurioEffects.Attribute attribute)) {
            throw new IllegalArgumentException("Expected a CurioEffects attribute declaration");
        }
        if (!seen.add(new AttributeKey(attribute.id(), attribute.operation()))) {
            throw new IllegalArgumentException("Duplicate attribute and operation: " + attribute.id() + " / " + attribute.operation());
        }
        var holder = BuiltInRegistries.ATTRIBUTE.get(attribute.id()).orElseThrow(
                () -> new IllegalArgumentException("Unknown attribute " + attribute.id()));
        var instance = wearer.getAttribute(holder);
        if (instance != null) {
            String encodedItemPath = encodePathSegment(item.getPath());
            String modifierPath = scope.slotScope() == null
                    ? "script/shared/" + item.getNamespace() + "/" + encodedItemPath + "/"
                            + attribute.operation().getSerializedName()
                    : "script/distinct/" + item.getNamespace() + "/" + encodedItemPath + "/"
                            + encodePathSegment(scope.slotScope()) + "/" + attribute.operation().getSerializedName();
            var id = Identifier.fromNamespaceAndPath(KubeCurios.MODID, modifierPath);
            modifiers.put(new ModifierKey(instance, id, scope), new AttributeModifier(id, attribute.amount(), attribute.operation()));
        }
    }

    private static String encodePathSegment(String value) {
        return value.replace("_", "__").replace("/", "_s");
    }

    private static void update(MinecraftServer server, LivingEntity wearer, Map<ModifierKey, AttributeModifier> desired) {
        var state = SERVERS.get(server);
        var previous = state == null ? null : state.applied.get(wearer);
        if (previous != null) {
            previous.keySet().stream().filter(key -> !desired.containsKey(key)).forEach(key -> key.instance.removeModifier(key.id));
        }
        for (var entry : desired.entrySet()) {
            var key = entry.getKey();
            if (!entry.getValue().equals(key.instance.getModifier(key.id))) {
                key.instance.addOrUpdateTransientModifier(entry.getValue());
            }
        }
        if (desired.isEmpty()) {
            if (state != null) {
                state.applied.remove(wearer);
            }
        } else {
            SERVERS.computeIfAbsent(server, ignored -> new ServerState()).applied.put(wearer, desired);
        }
    }

    private static void clear(MinecraftServer server, LivingEntity wearer) {
        var state = SERVERS.get(server);
        if (state != null) {
            state.lastActivation.remove(wearer);
            var removed = state.applied.remove(wearer);
            if (removed != null) {
                removeModifiers(removed);
            }
        }
    }

    private static void removeModifiers(Map<ModifierKey, AttributeModifier> modifiers) {
        modifiers.keySet().forEach(key -> key.instance.removeModifier(key.id));
    }
}
