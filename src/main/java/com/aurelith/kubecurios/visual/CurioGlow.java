package com.aurelith.kubecurios.visual;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.curio.CurioEquipment;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

public final class CurioGlow {
    private static final int MAX_TARGETS = 4096;
    private static final int SCAN_DURATION = 25; // A normal onTick callback refreshes every 20 ticks.
    private static final Source DEFAULT = new Source("", null);
    private static final Map<MinecraftServer, Map<UUID, View>> SERVERS = new HashMap<>();

    private CurioGlow() {}

    public record SyncGlowPayload(Identifier dimension, Map<Integer, Integer> colors) implements CustomPacketPayload {
        public static final Type<SyncGlowPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "entity_glow"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Map<Integer, Integer>> COLORS =
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.VAR_INT, ByteBufCodecs.INT, MAX_TARGETS);
        static final StreamCodec<RegistryFriendlyByteBuf, SyncGlowPayload> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, SyncGlowPayload::dimension, COLORS, SyncGlowPayload::colors, SyncGlowPayload::new);

        @Override
        public Type<SyncGlowPayload> type() {
            return TYPE;
        }
    }

    private record Source(String key, @Nullable CurioEquipment.Slot slot) {}
    private record Glow(int color, long expiresAt) {}

    private static final class View {
        final ServerPlayer viewer;
        final ServerLevel level;
        final Map<Entity, LinkedHashMap<Source, Glow>> targets = new HashMap<>();
        Map<Integer, Integer> sent = Map.of();
        boolean dirty;

        View(ServerPlayer viewer) {
            this.viewer = viewer;
            this.level = viewer.level();
        }

        public boolean set(Entity target, Source source, int rgb, int duration) {
            var layers = targets.get(target);
            if (layers == null) {
                if (targets.size() >= MAX_TARGETS) {
                    return false;
                }
                layers = new LinkedHashMap<>();
                targets.put(target, layers);
            }
            int color = 0xFF000000 | rgb;
            var previous = layers.put(source, new Glow(color, duration <= 0 ? Long.MAX_VALUE : level.getGameTime() + duration));
            // Refreshing a layer does not steal priority from another source or mark an unchanged color dirty.
            dirty |= previous == null || previous.color() != color;
            return true;
        }

        void tick() {
            long now = level.getGameTime();
            Map<Source, Boolean> equipped = new HashMap<>();
            boolean removedTarget = targets.entrySet().removeIf(entry -> {
                if (!validTarget(level, entry.getKey())) {
                    return true;
                }
                var layers = entry.getValue();
                dirty |= layers.entrySet().removeIf(layer -> layer.getValue().expiresAt() <= now
                        || !equipped.computeIfAbsent(layer.getKey(), source -> source.slot() == null || source.slot().isCurrent(viewer)));
                return layers.isEmpty();
            });
            dirty |= removedTarget;
            if (dirty) {
                var colors = new HashMap<Integer, Integer>();
                targets.forEach((target, layers) -> colors.put(target.getId(), layers.lastEntry().getValue().color()));
                if (!colors.equals(sent) && send(viewer, colors)) {
                    sent = colors;
                }
                dirty = false;
            }
        }
    }

    public static void register(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener(CurioGlow::registerPayload);
        gameBus.addListener(CurioGlow::onTick);
        gameBus.addListener(CurioGlow::onLogout);
        gameBus.addListener(CurioGlow::onDimensionChange);
        gameBus.addListener(CurioGlow::onRespawn);
        gameBus.addListener(CurioGlow::onStopping);
        gameBus.addListener(CurioGlow::onStopped);
    }

    static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(SyncGlowPayload.TYPE, SyncGlowPayload.CODEC);
    }

    public static boolean set(ServerPlayer viewer, Entity target, int rgb, int duration, @Nullable String sourceKey) {
        return onServer(viewer) && validTarget(viewer.level(), target)
                && viewForWrite(viewer).set(target, scriptSource(sourceKey), rgb, duration);
    }

    public static boolean clear(ServerPlayer viewer, Entity target, @Nullable String sourceKey) {
        var view = currentView(viewer);
        var layers = view == null ? null : view.targets.get(target);
        if (layers == null || layers.remove(scriptSource(sourceKey)) == null) {
            return false;
        }
        if (layers.isEmpty()) {
            view.targets.remove(target);
        }
        view.dirty = true;
        return true;
    }

    public static boolean clearAll(ServerPlayer viewer) {
        var view = currentView(viewer);
        if (view == null || view.targets.isEmpty()) {
            return false;
        }
        view.targets.clear();
        view.dirty = true;
        return true;
    }

    public static int scanHostiles(ServerPlayer viewer, String itemId, CurioEquipment.Slot slot, double radius, int rgb) {
        if (!Double.isFinite(radius) || radius <= 0 || radius > 128) {
            throw new IllegalArgumentException("Glow scan radius must be greater than 0 and at most 128 blocks");
        }
        if (!onServer(viewer) || !slot.isCurrent(viewer)) {
            return 0;
        }
        var level = viewer.level();
        var targets = level.getEntitiesOfClass(LivingEntity.class, viewer.getBoundingBox().inflate(radius),
                entity -> entity instanceof Enemy && entity.isAlive() && entity.distanceToSqr(viewer) <= radius * radius);
        var view = currentView(viewer);
        if (view == null && targets.isEmpty()) {
            return 0;
        }
        if (view == null) {
            view = viewForWrite(viewer);
        }
        var source = new Source(itemId, slot);
        Set<Entity> desired = new HashSet<>(targets);
        var iterator = view.targets.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!desired.contains(entry.getKey()) && entry.getValue().remove(source) != null) {
                view.dirty = true;
                if (entry.getValue().isEmpty()) {
                    iterator.remove();
                }
            }
        }
        int added = 0;
        for (var target : targets) {
            if (view.set(target, source, rgb, SCAN_DURATION)) {
                added++;
            }
        }
        return added;
    }

    static void onTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var views = SERVERS.get(server);
        if (views == null) {
            return;
        }
        views.values().removeIf(view -> {
            if (view.viewer.isRemoved() || !view.viewer.isAlive() || view.viewer.level() != view.level) {
                clearClient(view.viewer, view);
                return true;
            }
            view.tick();
            return view.targets.isEmpty();
        });
        if (views.isEmpty()) {
            SERVERS.remove(server);
        }
    }

    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        clearViewer(event.getEntity());
    }

    static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        clearViewer(event.getEntity());
    }

    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        clearViewer(event.getEntity());
    }

    static void onStopping(ServerStoppingEvent event) {
        var views = SERVERS.remove(event.getServer());
        if (views != null) {
            views.values().forEach(view -> clearClient(view.viewer, view));
        }
    }

    static void onStopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }

    private static void clearViewer(Entity entity) {
        if (entity instanceof ServerPlayer viewer) {
            var server = viewer.level().getServer();
            var views = SERVERS.get(server);
            if (views != null) {
                var view = views.remove(viewer.getUUID());
                if (view != null) {
                    clearClient(viewer, view);
                }
                if (views.isEmpty()) {
                    SERVERS.remove(server);
                }
            }
        }
    }

    private static boolean onServer(ServerPlayer viewer) {
        return viewer != null && viewer.level().getServer().isSameThread();
    }

    private static boolean validTarget(ServerLevel level, @Nullable Entity target) {
        return target instanceof LivingEntity && target.isAlive() && !target.isRemoved() && target.level() == level;
    }

    private static Source scriptSource(@Nullable String key) {
        return key == null || key.isEmpty() ? DEFAULT : new Source(key, null);
    }

    private static @Nullable View currentView(ServerPlayer viewer) {
        if (!onServer(viewer)) {
            return null;
        }
        var views = SERVERS.get(viewer.level().getServer());
        var view = views == null ? null : views.get(viewer.getUUID());
        return view != null && view.viewer == viewer && view.level == viewer.level() ? view : null;
    }

    private static View viewForWrite(ServerPlayer viewer) {
        var views = SERVERS.computeIfAbsent(viewer.level().getServer(), server -> new HashMap<>());
        return views.compute(viewer.getUUID(), (uuid, view) ->
                view != null && view.viewer == viewer && view.level == viewer.level() ? view : new View(viewer));
    }

    private static void clearClient(ServerPlayer viewer, View view) {
        if (!view.sent.isEmpty()) {
            send(viewer, Map.of());
        }
    }

    private static boolean send(ServerPlayer viewer, Map<Integer, Integer> colors) {
        if (viewer.connection == null || !viewer.connection.getConnection().isConnected()
                || !NetworkRegistry.hasChannel(viewer.connection, SyncGlowPayload.TYPE.id())) {
            return false;
        }
        PacketDistributor.sendToPlayer(viewer, new SyncGlowPayload(viewer.level().dimension().identifier(), colors));
        return true;
    }
}
