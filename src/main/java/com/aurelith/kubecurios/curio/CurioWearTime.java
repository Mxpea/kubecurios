package com.aurelith.kubecurios.curio;

import com.aurelith.kubecurios.KubeCurios;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

public final class CurioWearTime {
    public record DisplayTime(String itemId, long baseTotalTicks, long activeStartGameTime) {
        static final StreamCodec<RegistryFriendlyByteBuf, DisplayTime> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, DisplayTime::itemId,
                ByteBufCodecs.VAR_LONG, DisplayTime::baseTotalTicks,
                ByteBufCodecs.VAR_LONG, DisplayTime::activeStartGameTime,
                DisplayTime::new);

        public long ticksAt(long gameTime) {
            long elapsed = activeStartGameTime < 0 ? 0 : Math.max(0, gameTime - activeStartGameTime);
            return baseTotalTicks + Math.min(elapsed, Long.MAX_VALUE - baseTotalTicks);
        }
    }

    public record Sync(List<DisplayTime> items) implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "wear_time"));
        static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC =
                DisplayTime.CODEC.apply(ByteBufCodecs.list()).map(Sync::new, Sync::items);

        @Override
        public Type<Sync> type() {
            return TYPE;
        }
    }

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, KubeCurios.MODID);
    private static final Supplier<AttachmentType<CurioWearTime>> TIME = ATTACHMENTS.register("wear_time", () ->
            AttachmentType.builder(CurioWearTime::new).serialize(new IAttachmentSerializer<CurioWearTime>() {
                @Override
                public CurioWearTime read(IAttachmentHolder holder, ValueInput input) {
                    var time = new CurioWearTime();
                    for (String item : input.keySet()) {
                        long total = input.getLongOr(item, 0);
                        if (total > 0 && Identifier.tryParse(item) != null) {
                            time.items.put(item, new Counter(total));
                        }
                    }
                    return time;
                }

                @Override
                public boolean write(CurioWearTime time, ValueOutput output) {
                    time.items.forEach((item, counter) -> output.putLong(item, counter.total));
                    return !time.items.isEmpty();
                }
            }).copyOnDeath().build());

    private static final class Counter {
        long total;
        // Deduplicate multiple slots for this item without persisting a session clock.
        long lastTick = Long.MIN_VALUE;

        Counter(long total) {
            this.total = total;
        }
    }

    private final Map<String, Counter> items = new HashMap<>();
    private final Set<String> observed = new HashSet<>();
    private long observedTick = Long.MIN_VALUE;
    private Set<String> syncedActive = Set.of();
    private boolean fullSyncPending;

    public static void register(IEventBus modBus, IEventBus gameBus) {
        ATTACHMENTS.register(modBus);
        modBus.addListener(CurioWearTime::registerPayload);
        gameBus.addListener(CurioWearTime::onLogin);
        gameBus.addListener(CurioWearTime::onRespawn);
        gameBus.addListener(CurioWearTime::onDimensionChange);
        gameBus.addListener(CurioWearTime::onServerTick);
    }

    static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(Sync.TYPE, Sync.CODEC);
    }

    static void tick(LivingEntity wearer, String item, long tick) {
        var time = wearer.getData(TIME);
        var counter = time.items.computeIfAbsent(item, ignored -> new Counter(0));
        if (counter.lastTick != tick) {
            counter.lastTick = tick;
            if (counter.total < Long.MAX_VALUE) {
                counter.total++;
            }
            if (wearer instanceof ServerPlayer) {
                if (time.observedTick != tick) {
                    time.observedTick = tick;
                    time.observed.clear();
                }
                time.observed.add(item);
            }
        }
    }

    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            player.getData(TIME).fullSyncPending = true;
        }
    }

    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            player.getData(TIME).fullSyncPending = true;
        }
    }

    static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var time = player.getExistingDataOrNull(TIME);
            if (time != null) {
                time.fullSyncPending = true;
            }
        }
    }

    static void onServerTick(ServerTickEvent.Post event) {
        var server = event.getServer();
        for (var player : server.getPlayerList().getPlayers()) {
            var time = player.getExistingDataOrNull(TIME);
            if (time != null) {
                time.syncIfChanged(player, server.getTickCount(), player.level().getGameTime());
            }
        }
    }

    // Compare after all Curios slots tick. Multiple copies of one item still represent one timer.
    private Set<String> activeItems(long tick) {
        if (observedTick != tick || observed.isEmpty()) {
            return Set.of();
        }
        var active = new HashSet<String>(observed.size());
        for (String item : observed) {
            if (items.containsKey(item)) {
                active.add(item);
            }
        }
        return active;
    }

    private @Nullable Sync nextSync(long tick, long gameTime) {
        Set<String> active = activeItems(tick);
        if (!fullSyncPending && syncedActive.equals(active)) {
            return null;
        }
        var entries = new ArrayList<DisplayTime>(items.size());
        items.forEach((item, counter) -> entries.add(new DisplayTime(item, counter.total, active.contains(item) ? gameTime : -1L)));
        syncedActive = Set.copyOf(active);
        fullSyncPending = false;
        return new Sync(List.copyOf(entries));
    }

    public static @Nullable Sync pollSync(@Nullable ServerPlayer player, long tick, long gameTime) {
        var time = player == null ? null : player.getExistingDataOrNull(TIME);
        return time == null ? null : time.nextSync(tick, gameTime);
    }

    private void syncIfChanged(ServerPlayer player, long tick, long gameTime) {
        Set<String> active = activeItems(tick);
        if (!fullSyncPending && syncedActive.equals(active)) {
            return;
        }
        if (player.connection != null && player.connection.getConnection().isConnected()
                && NetworkRegistry.hasChannel(player.connection, Sync.TYPE.id())) {
            var sync = nextSync(tick, gameTime);
            if (sync != null) {
                PacketDistributor.sendToPlayer(player, sync);
            }
        }
    }

    public static long get(LivingEntity wearer, String item) {
        var time = wearer.getExistingDataOrNull(TIME);
        var counter = time == null ? null : time.items.get(item);
        return counter == null ? 0 : counter.total;
    }

    public static boolean set(LivingEntity entity, String itemId, long ticks) {
        if (ticks < 0) {
            throw new IllegalArgumentException("Wear time ticks must be nonnegative");
        }
        if (entity == null || itemId == null || !(entity.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) {
            return false;
        }
        var id = Identifier.tryParse(itemId);
        if (id == null) {
            return false;
        }
        String key = id.toString();
        if (ticks == 0) {
            var time = entity.getExistingDataOrNull(TIME);
            if (time == null) {
                return false;
            }
            time.observed.remove(key);
            var removed = time.items.remove(key);
            if (removed == null) {
                return false;
            }
            if (entity instanceof ServerPlayer) {
                time.fullSyncPending = true;
            }
            return removed.total != 0;
        }
        var time = entity.getData(TIME);
        var counter = time.items.get(key);
        if (counter != null && counter.total == ticks) {
            return false;
        }
        if (counter == null) {
            time.items.put(key, new Counter(ticks));
        } else {
            counter.total = ticks;
        }
        if (entity instanceof ServerPlayer) {
            time.fullSyncPending = true;
        }
        return true;
    }

    public static long add(LivingEntity entity, String itemId, long delta) {
        if (entity == null || itemId == null) {
            return 0;
        }
        var id = Identifier.tryParse(itemId);
        if (id == null) {
            return 0;
        }
        String key = id.toString();
        long current = get(entity, key);
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return current;
        }
        long next;
        if (delta >= 0) {
            next = delta > Long.MAX_VALUE - current ? Long.MAX_VALUE : current + delta;
        } else {
            next = current + delta < 0 ? 0 : current + delta;
        }
        set(entity, key, next);
        return next;
    }
}
