package com.aurelith.kubecurios.combat;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.script.CurioScripts;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Persistent per-wearer cooldowns, mirrored to the owning player on changes. */
public final class CurioFatalCooldown {
    private static final String COOLDOWNS = "kubecurios:fatal_damage_cooldowns";
    private static final int SYNC_TIMEOUT_TICKS = 100;
    private static final Map<UUID, Long> PENDING = new HashMap<>();

    public record Entry(String itemId, int remainingTicks) {
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Entry::itemId, ByteBufCodecs.VAR_INT, Entry::remainingTicks, Entry::new);
    }

    public record Sync(List<Entry> items) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "fatal_cooldowns"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC = Entry.CODEC.apply(ByteBufCodecs.list()).map(Sync::new, Sync::items);
        @Override public Type<Sync> type() { return TYPE; }
    }

    private CurioFatalCooldown() {}

    public static void register(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener(CurioFatalCooldown::registerPayload);
        gameBus.addListener(CurioFatalCooldown::login);
        gameBus.addListener(CurioFatalCooldown::respawn);
        gameBus.addListener(CurioFatalCooldown::logout);
        gameBus.addListener(CurioFatalCooldown::tick);
        gameBus.addListener(CurioFatalCooldown::stop);
    }

    private static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(Sync.TYPE, Sync.CODEC);
    }

    private static CompoundTag storage(LivingEntity entity) {
        var data = entity.getPersistentData();
        return entity instanceof Player ? data.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG) : data;
    }

    public static int remaining(LivingEntity entity, String itemId) {
        if (entity == null || itemId == null || !(entity.level() instanceof ServerLevel level)) return 0;
        var id = Identifier.tryParse(itemId);
        if (id == null) return 0;
        long now = level.getServer().overworld().getGameTime();
        long deadline = storage(entity).getCompoundOrEmpty(COOLDOWNS).getLongOr(id.toString(), 0);
        return deadline <= now ? 0 : (int) Math.min(Integer.MAX_VALUE, deadline - now);
    }

    public static boolean set(LivingEntity entity, String itemId, int ticks) {
        if (ticks < 0) throw new IllegalArgumentException("Fatal damage cooldown must be nonnegative");
        if (entity == null || itemId == null || !(entity.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return false;
        var id = Identifier.tryParse(itemId);
        if (id == null || !(BuiltInRegistries.ITEM.getValue(id) instanceof CurioBuilder.ScriptedCurioItem item)
                || !item.hasHandler(CurioScripts.Hook.FATAL_DAMAGE)) return false;
        itemId = id.toString();
        long now = level.getServer().overworld().getGameTime();
        var data = entity.getPersistentData();
        var storage = storage(entity);
        var deadlines = storage.getCompoundOrEmpty(COOLDOWNS);
        long deadline = ticks == 0 ? 0 : now + ticks;
        long previous = deadlines.getLongOr(itemId, 0);
        if ((deadline == 0 && previous <= now) || deadline == previous) return false;
        if (ticks == 0) deadlines.remove(itemId); else deadlines.putLong(itemId, deadline);
        storage.put(COOLDOWNS, deadlines);
        if (entity instanceof Player) data.put(Player.PERSISTED_NBT_TAG, storage);
        if (entity instanceof ServerPlayer player) markPending(player);
        return true;
    }

    public static int resetAll(LivingEntity entity) {
        if (entity == null || !(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return 0;
        }
        var storage = storage(entity);
        var deadlines = storage.getCompoundOrEmpty(COOLDOWNS);
        if (deadlines.isEmpty()) {
            return 0;
        }
        long now = level.getServer().overworld().getGameTime();
        int cleared = 0;
        for (String itemId : deadlines.keySet()) {
            if (deadlines.getLongOr(itemId, 0) > now) {
                cleared++;
            }
        }
        storage.remove(COOLDOWNS);
        if (entity instanceof Player) {
            entity.getPersistentData().put(Player.PERSISTED_NBT_TAG, storage);
        }
        if (cleared > 0 && entity instanceof ServerPlayer player) {
            markPending(player);
        }
        return cleared;
    }

    private static void markPending(ServerPlayer player) {
        var server = player.level().getServer();
        if (server != null) {
            PENDING.put(player.getUUID(), server.getTickCount() + (long) SYNC_TIMEOUT_TICKS);
        }
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) markPending(player);
    }
    private static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) markPending(player);
    }
    private static void logout(PlayerEvent.PlayerLoggedOutEvent event) { PENDING.remove(event.getEntity().getUUID()); }
    private static void stop(ServerStoppedEvent event) { PENDING.clear(); }

    private static void tick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        var server = event.getServer();
        long nowTick = server.getTickCount();
        var iterator = PENDING.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || player.hasDisconnected()) {
                iterator.remove();
                continue;
            }
            if (player.connection == null || !player.connection.getConnection().isConnected()
                    || !NetworkRegistry.hasChannel(player.connection, Sync.TYPE.id())) {
                if (nowTick >= entry.getValue()) {
                    iterator.remove();
                }
                continue;
            }
            var deadlines = storage(player).getCompoundOrEmpty(COOLDOWNS);
            var entries = new ArrayList<Entry>();
            for (String itemId : deadlines.keySet()) {
                int remaining = remaining(player, itemId);
                if (remaining > 0) entries.add(new Entry(itemId, remaining));
            }
            PacketDistributor.sendToPlayer(player, new Sync(List.copyOf(entries)));
            iterator.remove();
        }
    }
}
