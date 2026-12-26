package com.aurelith.kubecurios.visual.vfx;

import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Anchor point for world-space VFX: a fixed position or a tracked entity,
 * plus an optional reference point/entity used to compute the {@code dist} expression variable.
 */
public record VfxAnchor(Vec3 position, Optional<TrackedEntity> tracked, Optional<RefPoint> refPoint) {
    public record TrackedEntity(int entityId, UUID uuid, double yOffset, boolean follow) {
        public static final StreamCodec<RegistryFriendlyByteBuf, TrackedEntity> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, TrackedEntity::entityId,
                UUIDUtil.STREAM_CODEC, TrackedEntity::uuid,
                ByteBufCodecs.DOUBLE, TrackedEntity::yOffset,
                ByteBufCodecs.BOOL, TrackedEntity::follow,
                TrackedEntity::new);
    }

    public record RefPoint(Vec3 position, Optional<TrackedEntity> tracked) {
        public static final StreamCodec<RegistryFriendlyByteBuf, RefPoint> CODEC = StreamCodec.composite(
                Vec3.STREAM_CODEC, RefPoint::position,
                ByteBufCodecs.optional(TrackedEntity.CODEC), RefPoint::tracked,
                RefPoint::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, VfxAnchor> CODEC = StreamCodec.composite(
            Vec3.STREAM_CODEC, VfxAnchor::position,
            ByteBufCodecs.optional(TrackedEntity.CODEC), VfxAnchor::tracked,
            ByteBufCodecs.optional(RefPoint.CODEC), VfxAnchor::refPoint,
            VfxAnchor::new);

    public static VfxAnchor fixed(Vec3 pos) {
        return new VfxAnchor(pos, Optional.empty(), Optional.empty());
    }

    public static VfxAnchor entity(Entity entity, double yOffset, boolean follow) {
        return new VfxAnchor(
                entity.position().add(0, yOffset, 0),
                Optional.of(new TrackedEntity(entity.getId(), entity.getUUID(), yOffset, follow)),
                Optional.empty());
    }

    public VfxAnchor withRef(RefPoint ref) {
        return new VfxAnchor(position, tracked, Optional.ofNullable(ref));
    }
}
