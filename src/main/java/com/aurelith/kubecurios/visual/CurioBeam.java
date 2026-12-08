package com.aurelith.kubecurios.visual;

import com.aurelith.kubecurios.KubeCurios;
import dev.latvian.mods.rhino.Wrapper;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

public final class CurioBeam {
    static final double MAX_LENGTH = 256;
    private static final double RANGE = 64;
    private static final int MAX_DURATION = 1200;

    private CurioBeam() {}

    public record Tracked(int entityId, UUID uuid, double yOffset) {
        static final StreamCodec<RegistryFriendlyByteBuf, Tracked> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Tracked::entityId, UUIDUtil.STREAM_CODEC, Tracked::uuid,
                ByteBufCodecs.DOUBLE, Tracked::yOffset, Tracked::new);
    }

    public record Endpoint(Vec3 position, Optional<Tracked> tracked) {
        static final StreamCodec<RegistryFriendlyByteBuf, Endpoint> CODEC = StreamCodec.composite(
                Vec3.STREAM_CODEC, Endpoint::position, ByteBufCodecs.optional(Tracked.CODEC), Endpoint::tracked, Endpoint::new);
    }

    public record Style(int color, int coreColor, float radius, int durationTicks, int fadeInTicks, int fadeOutTicks) {
        static final StreamCodec<RegistryFriendlyByteBuf, Style> CODEC = StreamCodec.composite(
                ByteBufCodecs.INT, Style::color, ByteBufCodecs.INT, Style::coreColor,
                ByteBufCodecs.FLOAT, Style::radius, ByteBufCodecs.VAR_INT, Style::durationTicks,
                ByteBufCodecs.VAR_INT, Style::fadeInTicks, ByteBufCodecs.VAR_INT, Style::fadeOutTicks, Style::new);

        public boolean isValid() {
            return Float.isFinite(radius) && radius > 0 && radius <= 4 && durationTicks > 0 && durationTicks <= MAX_DURATION
                    && fadeInTicks >= 0 && fadeOutTicks >= 0
                    && (long) fadeInTicks + fadeOutTicks <= durationTicks;
        }
    }

    public record SpawnBeamPayload(Identifier dimension, Endpoint start, Endpoint end, Style style) implements CustomPacketPayload {
        public static final Type<SpawnBeamPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "beam"));
        static final StreamCodec<RegistryFriendlyByteBuf, SpawnBeamPayload> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, SpawnBeamPayload::dimension, Endpoint.CODEC, SpawnBeamPayload::start,
                Endpoint.CODEC, SpawnBeamPayload::end, Style.CODEC, SpawnBeamPayload::style, SpawnBeamPayload::new);

        @Override
        public Type<SpawnBeamPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayload(RegisterPayloadHandlersEvent event) {
        event.registrar("1").optional().playToClient(SpawnBeamPayload.TYPE, SpawnBeamPayload.CODEC);
    }

    public static int spawnEntities(Entity from, Entity to, int color, float radius, int ticks, @Nullable Map<String, ?> options) {
        if (from == null || to == null || !(from.level() instanceof ServerLevel level) || to.level() != level) {
            return 0;
        }
        return spawn(level, null, null, from, to, color, radius, ticks, options);
    }

    public static int spawn(ServerLevel level, Vec3 start, Vec3 end, int color, float radius, int ticks, @Nullable Map<String, ?> options) {
        return spawn(level, start, end, null, null, color, radius, ticks, options);
    }

    private static int spawn(ServerLevel level, @Nullable Vec3 start, @Nullable Vec3 end, @Nullable Entity from, @Nullable Entity to,
                             int color, float radius, int ticks, @Nullable Map<String, ?> options) {
        if (level == null || !level.getServer().isSameThread()) {
            return 0;
        }
        var opts = options == null ? Map.<String, Object>of() : options;
        var viewer = option(opts, "viewer", ServerPlayer.class);
        // A malformed or unavailable private recipient must never turn a private request into a broadcast.
        if (opts.containsKey("viewer") && (viewer == null || viewer.level() != level)) {
            return 0;
        }
        var source = from != null ? from : option(opts, "startEntity", Entity.class);
        var target = to != null ? to : option(opts, "endEntity", Entity.class);
        var a = endpoint(level, start, source, offset(opts, "startYOffset", source));
        var b = endpoint(level, end, target, offset(opts, "endYOffset", target));
        if (a == null || b == null || !validLength(a.position(), b.position())) {
            return 0;
        }
        int fadeIn = integer(opts, "fadeInTicks", Math.min(3, ticks / 4));
        int fadeOut = integer(opts, "fadeOutTicks", Math.min(6, ticks / 3));
        var style = new Style(color, integer(opts, "coreColor", 0xFFFFFF), radius, ticks, fadeIn, fadeOut);
        if (!style.isValid()) {
            throw new IllegalArgumentException("Beam requires radius (0, 4], duration 1–1200, and nonnegative fades totaling at most duration");
        }
        var packet = new SpawnBeamPayload(level.dimension().identifier(), a, b, style);
        if (viewer != null) {
            return send(viewer, packet) ? 1 : 0;
        }

        int recipients = 0;
        for (var player : level.players()) {
            Vec3 closest = closestPoint(a.position(), b.position(), player.position());
            if (closest.distanceToSqr(player.position()) <= RANGE * RANGE
                    && player.getChunkTrackingView().contains(ChunkPos.containing(BlockPos.containing(closest)))
                    && send(player, packet)) {
                recipients++;
            }
        }
        return recipients;
    }

    public static boolean validLength(Vec3 start, Vec3 end) {
        double distance = start.distanceToSqr(end);
        return distance > 1.0e-8 && distance <= MAX_LENGTH * MAX_LENGTH;
    }

    private static Vec3 closestPoint(Vec3 start, Vec3 end, Vec3 position) {
        var axis = end.subtract(start);
        return start.add(axis.scale(Math.clamp(position.subtract(start).dot(axis) / axis.lengthSqr(), 0, 1)));
    }

    private static @Nullable Endpoint endpoint(ServerLevel level, @Nullable Vec3 point, @Nullable Entity tracked, double offset) {
        if (tracked != null) {
            if (!tracked.isAlive() || tracked.level() != level) {
                return null;
            }
            return new Endpoint(tracked.position().add(0, offset, 0), Optional.of(new Tracked(tracked.getId(), tracked.getUUID(), offset)));
        }
        return point == null ? null : new Endpoint(point, Optional.empty());
    }

    private static double offset(Map<String, ?> options, String key, @Nullable Entity entity) {
        var value = option(options, key, Number.class);
        double offset = value == null ? (entity == null ? 0 : entity.getBbHeight() * 0.5) : value.doubleValue();
        if (!Double.isFinite(offset) || Math.abs(offset) > MAX_LENGTH) {
            throw new IllegalArgumentException("Beam " + key + " must be finite and within ±256 blocks");
        }
        return offset;
    }

    private static int integer(Map<String, ?> options, String key, int fallback) {
        var number = option(options, key, Number.class);
        if (number == null) return fallback;
        double value = number.doubleValue();
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE || value != Math.rint(value)) {
            throw new IllegalArgumentException("Beam " + key + " must be an integer");
        }
        return (int) value;
    }

    private static <T> @Nullable T option(Map<String, ?> options, String key, Class<T> type) {
        Object value = Wrapper.unwrapped(options.get(key));
        if (value == null) return null;
        if (!type.isInstance(value)) {
            throw new IllegalArgumentException("Invalid beam option: " + key);
        }
        return type.cast(value);
    }

    private static boolean send(ServerPlayer player, SpawnBeamPayload packet) {
        if (player.connection == null || !player.connection.getConnection().isConnected()
                || !NetworkRegistry.hasChannel(player.connection, SpawnBeamPayload.TYPE.id())) {
            return false;
        }
        PacketDistributor.sendToPlayer(player, packet);
        return true;
    }
}
