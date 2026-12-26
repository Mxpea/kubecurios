package com.aurelith.kubecurios.visual.vfx;

import com.aurelith.kubecurios.KubeCurios;
import io.netty.buffer.Unpooled;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Network payloads for KubeCurios world-space VFX.
 * Registered as optional playToClient payloads so vanilla/unmodded clients stay compatible.
 */
public final class VfxPayloads {
    public static final int MAX_UNIFORMS = 16;
    public static final int MAX_ID_LENGTH = 96;
    public static final int MAX_KEY_LENGTH = 64;

    private VfxPayloads() {}

    public static final StreamCodec<RegistryFriendlyByteBuf, Map<String, Double>> UNIFORMS_CODEC = new StreamCodec<>() {
        @Override
        public Map<String, Double> decode(RegistryFriendlyByteBuf buf) {
            int size = buf.readVarInt();
            if (size < 0 || size > MAX_UNIFORMS) {
                throw new IllegalArgumentException("Invalid VFX uniform map size: " + size);
            }
            var map = new LinkedHashMap<String, Double>(size);
            for (int i = 0; i < size; i++) {
                String k = buf.readUtf(MAX_KEY_LENGTH);
                double v = buf.readDouble();
                map.put(k, Double.isFinite(v) ? v : 0.0);
            }
            return map;
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, Map<String, Double> value) {
            if (value.size() > MAX_UNIFORMS) {
                throw new IllegalArgumentException("VFX uniform map exceeds max size " + MAX_UNIFORMS);
            }
            buf.writeVarInt(value.size());
            for (var entry : value.entrySet()) {
                buf.writeUtf(entry.getKey(), MAX_KEY_LENGTH);
                double v = entry.getValue();
                buf.writeDouble(Double.isFinite(v) ? v : 0.0);
            }
        }
    };

    public record SpawnVfxPayload(
            Identifier dimension,
            Optional<String> id,
            VfxAnchor anchor,
            int durationTicks,
            int fadeInTicks,
            int fadeOutTicks,
            Map<String, Double> initialUniforms,
            VfxSpec spec
    ) implements CustomPacketPayload {
        public SpawnVfxPayload {
            initialUniforms = Map.copyOf(initialUniforms);
        }

        public static final Type<SpawnVfxPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "vfx_spawn"));

        public static final StreamCodec<RegistryFriendlyByteBuf, SpawnVfxPayload> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, SpawnVfxPayload::dimension,
                ByteBufCodecs.optional(ByteBufCodecs.stringUtf8(MAX_ID_LENGTH)), SpawnVfxPayload::id,
                VfxAnchor.CODEC, SpawnVfxPayload::anchor,
                ByteBufCodecs.VAR_INT, SpawnVfxPayload::durationTicks,
                ByteBufCodecs.VAR_INT, SpawnVfxPayload::fadeInTicks,
                ByteBufCodecs.VAR_INT, SpawnVfxPayload::fadeOutTicks,
                UNIFORMS_CODEC, SpawnVfxPayload::initialUniforms,
                VfxSpec.CODEC, SpawnVfxPayload::spec,
                SpawnVfxPayload::new);

        @Override
        public Type<SpawnVfxPayload> type() {
            return TYPE;
        }

        public boolean isValid() {
            return durationTicks > 0 && durationTicks <= CurioVfx.MAX_DURATION_TICKS
                    && fadeInTicks >= 0 && fadeOutTicks >= 0
                    && (long) fadeInTicks + fadeOutTicks <= durationTicks
                    && initialUniforms.size() <= MAX_UNIFORMS
                    && id.map(s -> !s.isEmpty() && s.length() <= MAX_ID_LENGTH).orElse(true)
                    && spec != null && spec.isValid();
        }
    }

    public record UpdateVfxUniformsPayload(
            Identifier dimension,
            String id,
            Map<String, Double> uniforms,
            float lerpSeconds
    ) implements CustomPacketPayload {
        public UpdateVfxUniformsPayload {
            uniforms = Map.copyOf(uniforms);
        }

        public static final Type<UpdateVfxUniformsPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "vfx_uniforms"));

        public static final StreamCodec<RegistryFriendlyByteBuf, UpdateVfxUniformsPayload> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, UpdateVfxUniformsPayload::dimension,
                ByteBufCodecs.stringUtf8(MAX_ID_LENGTH), UpdateVfxUniformsPayload::id,
                UNIFORMS_CODEC, UpdateVfxUniformsPayload::uniforms,
                ByteBufCodecs.FLOAT, UpdateVfxUniformsPayload::lerpSeconds,
                UpdateVfxUniformsPayload::new);

        @Override
        public Type<UpdateVfxUniformsPayload> type() {
            return TYPE;
        }
    }

    public record RemoveVfxPayload(Identifier dimension, String id) implements CustomPacketPayload {
        public static final Type<RemoveVfxPayload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "vfx_remove"));

        public static final StreamCodec<RegistryFriendlyByteBuf, RemoveVfxPayload> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, RemoveVfxPayload::dimension,
                ByteBufCodecs.stringUtf8(MAX_ID_LENGTH), RemoveVfxPayload::id,
                RemoveVfxPayload::new);

        @Override
        public Type<RemoveVfxPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(SpawnVfxPayload.TYPE, SpawnVfxPayload.CODEC);
        registrar.playToClient(UpdateVfxUniformsPayload.TYPE, UpdateVfxUniformsPayload.CODEC);
        registrar.playToClient(RemoveVfxPayload.TYPE, RemoveVfxPayload.CODEC);
    }

    /** Encodes and decodes a payload through a fresh RegistryFriendlyByteBuf (for smoke tests). */
    public static <T extends CustomPacketPayload> T roundTrip(
            RegistryAccess registryAccess, StreamCodec<RegistryFriendlyByteBuf, T> codec, T payload) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registryAccess);
        try {
            codec.encode(buf, payload);
            T decoded = codec.decode(buf);
            if (buf.readableBytes() != 0) {
                throw new IllegalStateException("StreamCodec left " + buf.readableBytes()
                        + " unread bytes for " + payload.type().id());
            }
            return decoded;
        } finally {
            buf.release();
        }
    }
}
