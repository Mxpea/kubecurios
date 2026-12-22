package com.aurelith.kubecurios.script;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.combat.CurioCombatEffects;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.curio.CurioEquipment;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.IntUnaryOperator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

public record CurioActiveSkill(@Nullable String command, int cooldownTicks) {
    public static final String KEY_NAME = "key.kubecurios.activate_curios";
    private static final String COOLDOWNS = "kubecurios:active_skill_cooldowns";
    private static final String DURATIONS = "kubecurios:active_skill_cooldown_durations";
    private static final int TICKS_PER_SECOND = 20;

    private static CompoundTag storage(ServerPlayer player) {
        var data = player.getPersistentData();
        var persisted = data.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        boolean migrated = false;
        if (data.contains(COOLDOWNS)) {
            if (!persisted.contains(COOLDOWNS)) {
                persisted.put(COOLDOWNS, data.getCompoundOrEmpty(COOLDOWNS));
            }
            data.remove(COOLDOWNS);
            migrated = true;
        }
        if (data.contains(DURATIONS)) {
            if (!persisted.contains(DURATIONS)) {
                persisted.put(DURATIONS, data.getCompoundOrEmpty(DURATIONS));
            }
            data.remove(DURATIONS);
            migrated = true;
        }
        if (migrated) {
            data.put(Player.PERSISTED_NBT_TAG, persisted);
        }
        return persisted;
    }

    public static long cooldownDeadline(@Nullable ServerPlayer player, @Nullable String itemId) {
        if (player == null || itemId == null) {
            return 0;
        }
        var id = Identifier.tryParse(itemId);
        return id == null ? 0 : storage(player).getCompoundOrEmpty(COOLDOWNS).getLongOr(id.toString(), 0);
    }

    public static int remainingTicks(@Nullable ServerPlayer player, @Nullable String itemId) {
        if (player == null || itemId == null) {
            return 0;
        }
        var id = Identifier.tryParse(itemId);
        if (id == null) {
            return 0;
        }
        long now = player.level().getServer().overworld().getGameTime();
        return remainingTicks(cooldownDeadline(player, id.toString()), now);
    }

    public static int resetAllCooldowns(ServerPlayer player) {
        if (player == null || !player.level().getServer().isSameThread()) {
            return 0;
        }
        var persisted = storage(player);
        var deadlines = persisted.getCompoundOrEmpty(COOLDOWNS);
        var durations = persisted.getCompoundOrEmpty(DURATIONS);
        if (deadlines.isEmpty() && durations.isEmpty()) {
            return 0;
        }
        long now = player.level().getServer().overworld().getGameTime();
        int cleared = 0;
        for (String itemId : deadlines.keySet()) {
            if (remainingTicks(deadlines.getLongOr(itemId, 0), now) > 0) {
                cleared++;
            }
        }
        persisted.remove(COOLDOWNS);
        persisted.remove(DURATIONS);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        if (cleared > 0) {
            syncCooldowns(player);
        }
        return cleared;
    }

    static void startCooldown(ServerPlayer player, String itemId, long now, int ticks) {
        writeCooldown(player, itemId, now + ticks, ticks);
    }

    private static void writeCooldown(ServerPlayer player, String itemId, long deadline, int duration) {
        var persisted = storage(player);
        var deadlines = persisted.getCompoundOrEmpty(COOLDOWNS);
        var durations = persisted.getCompoundOrEmpty(DURATIONS);
        if (duration > 0) {
            deadlines.putLong(itemId, deadline);
            durations.putInt(itemId, duration);
        } else {
            deadlines.remove(itemId);
            durations.remove(itemId);
        }
        persisted.put(COOLDOWNS, deadlines);
        persisted.put(DURATIONS, durations);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }

    public static boolean resetCooldown(@Nullable ServerPlayer player, @Nullable String itemId) {
        return resetCooldown(player, itemId, true);
    }

    static boolean resetCooldown(@Nullable ServerPlayer player, @Nullable String itemId, boolean sync) {
        return setRemaining(player, itemId, duration -> 0, sync);
    }

    public static boolean setCooldownPercent(@Nullable ServerPlayer player, @Nullable String itemId, double percent, boolean sync) {
        if (player == null || itemId == null) {
            return false;
        }
        if (!Double.isFinite(percent) || percent < 0 || percent > 100) {
            throw new IllegalArgumentException("Active skill cooldown percentage must be between 0 and 100");
        }
        return setRemaining(player, itemId,
                duration -> percent == 0 ? 0 : Math.max(1, (int) Math.round(duration * percent / 100)), sync);
    }

    public static boolean setCooldownSeconds(@Nullable ServerPlayer player, @Nullable String itemId, double seconds, boolean sync) {
        if (player == null || itemId == null) {
            return false;
        }
        double ticks = seconds * TICKS_PER_SECOND;
        if (!Double.isFinite(ticks) || ticks < 0 || ticks > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Active skill cooldown seconds must convert to 0–2147483647 ticks");
        }
        return setRemaining(player, itemId, duration -> (int) Math.ceil(ticks), sync);
    }

    private static boolean setRemaining(@Nullable ServerPlayer player, @Nullable String itemId, IntUnaryOperator requested, boolean sync) {
        if (player == null || itemId == null) return false;
        var server = player.level().getServer();
        if (!server.isSameThread()) return false;
        var id = Identifier.tryParse(itemId);
        if (id == null || !(BuiltInRegistries.ITEM.getValue(id) instanceof CurioBuilder.ScriptedCurioItem item)) return false;
        var skill = item.activeSkill();
        if (skill == null) return false;

        String key = id.toString();
        var persisted = storage(player);
        long now = server.overworld().getGameTime();
        int previous = remainingTicks(persisted.getCompoundOrEmpty(COOLDOWNS).getLongOr(key, 0), now);
        int duration = skill.cooldownDuration(persisted.getCompoundOrEmpty(DURATIONS), key, previous);
        int remaining = requested.applyAsInt(duration);
        if (remaining == previous) return false;

        writeCooldown(player, key, now + remaining, remaining == 0 ? 0 : Math.max(duration, remaining));
        if (sync) syncCooldowns(player);
        return true;
    }

    private int cooldownDuration(CompoundTag durations, String itemId, int remaining) {
        return remaining == 0 ? cooldownTicks : Math.max(remaining, durations.getIntOr(itemId, cooldownTicks));
    }

    private static int remainingTicks(long deadline, long now) {
        return deadline <= now ? 0 : (int) Math.min(deadline - now, Integer.MAX_VALUE);
    }

    public enum Activate implements CustomPacketPayload {
        INSTANCE;

        public static final Type<Activate> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "activate_curios"));

        @Override
        public Type<Activate> type() {
            return TYPE;
        }
    }

    public record ActivateSelected(Identifier item) implements CustomPacketPayload {
        public static final Type<ActivateSelected> TYPE = new Type<>(
                Identifier.fromNamespaceAndPath(KubeCurios.MODID, "activate_selected_curio"));
        static final StreamCodec<RegistryFriendlyByteBuf, ActivateSelected> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, ActivateSelected::item, ActivateSelected::new);

        @Override
        public Type<ActivateSelected> type() {
            return TYPE;
        }
    }

    public record Cooldown(Identifier item, int remainingTicks, int durationTicks) {
        static final StreamCodec<RegistryFriendlyByteBuf, Cooldown> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, Cooldown::item,
                ByteBufCodecs.VAR_INT, Cooldown::remainingTicks,
                ByteBufCodecs.VAR_INT, Cooldown::durationTicks,
                Cooldown::new);
    }

    public record CooldownSync(List<Cooldown> cooldowns) implements CustomPacketPayload {
        public static final Type<CooldownSync> TYPE = new Type<>(
                Identifier.fromNamespaceAndPath(KubeCurios.MODID, "active_cooldowns"));
        static final StreamCodec<RegistryFriendlyByteBuf, CooldownSync> CODEC =
                Cooldown.CODEC.apply(ByteBufCodecs.list()).map(CooldownSync::new, CooldownSync::cooldowns);

        @Override
        public Type<CooldownSync> type() {
            return TYPE;
        }
    }

    public static void register(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener(CurioActiveSkill::registerPayload);
        gameBus.addListener(CurioActiveSkill::onLogin);
        gameBus.addListener(CurioActiveSkill::onRespawn);
    }

    static void registerPayload(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Activate.TYPE, StreamCodec.unit(Activate.INSTANCE), (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                activate(player);
            }
        });
        registrar.playToServer(ActivateSelected.TYPE, ActivateSelected.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                activateSelected(player, payload.item());
            }
        });
        registrar.playToClient(CooldownSync.TYPE, CooldownSync.CODEC);
    }

    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncCooldowns(player);
        }
    }

    static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncCooldowns(player);
        }
    }

    private static void syncCooldowns(ServerPlayer player) {
        if (player.connection == null || !player.connection.getConnection().isConnected()
                || !NetworkRegistry.hasChannel(player.connection, CooldownSync.TYPE.id())) {
            return;
        }
        var persisted = storage(player);
        var deadlines = persisted.getCompoundOrEmpty(COOLDOWNS);
        var durations = persisted.getCompoundOrEmpty(DURATIONS);
        long now = player.level().getServer().overworld().getGameTime();
        var cooldowns = new ArrayList<Cooldown>();
        for (String itemId : deadlines.keySet()) {
            int remaining = remainingTicks(deadlines.getLongOr(itemId, 0), now);
            if (remaining == 0) {
                continue;
            }
            var id = Identifier.tryParse(itemId);
            if (id != null && BuiltInRegistries.ITEM.getValue(id) instanceof CurioBuilder.ScriptedCurioItem item) {
                var skill = item.activeSkill();
                if (skill != null) {
                    cooldowns.add(new Cooldown(id, remaining, skill.cooldownDuration(durations, itemId, remaining)));
                }
            }
        }
        PacketDistributor.sendToPlayer(player, new CooldownSync(cooldowns));
    }

    public static void activate(@Nullable ServerPlayer player) {
        if (player != null) {
            activate(player, null);
        }
    }

    public static void activateSelected(@Nullable ServerPlayer player, @Nullable Identifier item) {
        if (player != null && item != null) {
            activate(player, item.toString());
        }
    }

    private static void activate(ServerPlayer player, @Nullable String selected) {
        var level = player.level();
        var server = level.getServer();
        if (!server.isSameThread() || !canActivate(player) || !CurioScriptRuntime.beginActivation(player)) {
            return;
        }
        var equipped = CurioEquipment.snapshotByItem(player, item -> item.activeSkill() != null);
        long now = server.overworld().getGameTime();
        boolean started = false;
        for (var entry : new TreeMap<>(equipped).entrySet()) {
            if (selected != null && !selected.equals(entry.getKey())) {
                continue;
            }
            if (!canActivate(player) || player.level() != level) {
                break;
            }
            var curio = entry.getValue();
            var skill = curio.item().activeSkill();
            if (skill == null || !curio.source().isCurrent(player)) {
                continue;
            }
            String item = entry.getKey();
            if (now < cooldownDeadline(player, item)) {
                continue;
            }
            startCooldown(player, item, now, skill.cooldownTicks);
            started = true;
            if (skill.command != null) {
                CurioCombatEffects.runCommand(player, skill.command);
            }
            if (canActivate(player) && player.level() == level && curio.source().isCurrent(player)) {
                CurioScriptRuntime.runAction(CurioScripts.Hook.ACTIVATE, player,
                        new CurioEquipment.Key(item, curio.slotScope()), curio, null);
            }
        }
        if (started) {
            syncCooldowns(player);
        }
    }

    private static boolean canActivate(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.hasDisconnected();
    }
}
