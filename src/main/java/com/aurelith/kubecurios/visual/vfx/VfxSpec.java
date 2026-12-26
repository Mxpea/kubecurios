package com.aurelith.kubecurios.visual.vfx;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Sealed specification for all unified KubeCurios VFX payloads.
 */
public sealed interface VfxSpec permits VfxSpec.Geometry, VfxSpec.BoxOutline, VfxSpec.TerrainField {
    int MAX_LAYERS = 16;
    int MAX_BLOCKS = 256;
    int MAX_RING_SAMPLES = 128;
    int MAX_CURVE_SAMPLES = 256;
    int MAX_POLYGON_POINTS = 24;
    int MAX_DOME_RINGS = 24;
    int MAX_DOME_SEGMENTS = 48;
    int MAX_DOME_BUDGET = 512;
    int MAX_ORBIT_COUNT = 64;
    int MAX_ORBIT_SAMPLES = 48;
    int MAX_ORBIT_TOTAL = 1536;
    int MAX_TRAIL_LENGTH = 64;
    float MAX_TERRAIN_RADIUS = 48.0F;
    int MAX_HIGHLIGHT_BLOCKS = 64;

    StreamCodec<RegistryFriendlyByteBuf, VfxSpec> CODEC = new StreamCodec<>() {
        @Override
        public VfxSpec decode(RegistryFriendlyByteBuf buf) {
            int kind = buf.readVarInt();
            return switch (kind) {
                case 0 -> Geometry.CODEC.decode(buf);
                case 1 -> BoxOutline.CODEC.decode(buf);
                case 2 -> TerrainField.CODEC.decode(buf);
                default -> throw new IllegalArgumentException("Unknown VfxSpec kind: " + kind);
            };
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, VfxSpec value) {
            switch (value) {
                case Geometry g -> {
                    buf.writeVarInt(0);
                    Geometry.CODEC.encode(buf, g);
                }
                case BoxOutline b -> {
                    buf.writeVarInt(1);
                    BoxOutline.CODEC.encode(buf, b);
                }
                case TerrainField t -> {
                    buf.writeVarInt(2);
                    TerrainField.CODEC.encode(buf, t);
                }
            }
        }
    };

    boolean isValid();

    static StreamCodec<RegistryFriendlyByteBuf, AABB> AABB_CODEC() {
        return new StreamCodec<>() {
            @Override
            public AABB decode(RegistryFriendlyByteBuf buf) {
                return new AABB(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble());
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, AABB value) {
                buf.writeDouble(value.minX);
                buf.writeDouble(value.minY);
                buf.writeDouble(value.minZ);
                buf.writeDouble(value.maxX);
                buf.writeDouble(value.maxY);
                buf.writeDouble(value.maxZ);
            }
        };
    }

    static <E extends Enum<E>> StreamCodec<RegistryFriendlyByteBuf, E> enumCodec(Class<E> type) {
        E[] constants = type.getEnumConstants();
        return new StreamCodec<>() {
            @Override
            public E decode(RegistryFriendlyByteBuf buf) {
                int idx = buf.readVarInt();
                if (idx < 0 || idx >= constants.length) {
                    throw new IllegalArgumentException("Invalid enum ordinal " + idx + " for " + type.getSimpleName());
                }
                return constants[idx];
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, E value) {
                buf.writeVarInt(value.ordinal());
            }
        };
    }

    record LayerStyle(
            Vec3 offset,
            Vec3 rot,
            VfxExpr scale,
            VfxExpr alpha,
            VfxExpr width,
            int color,
            int coreColor,
            VfxExpr hue,
            VfxExpr colorMix,
            boolean emissive
    ) {
        public static final LayerStyle DEFAULT = new LayerStyle(
                Vec3.ZERO, Vec3.ZERO, VfxExpr.ONE, VfxExpr.ONE, VfxExpr.ofConstant(0.08),
                0x66CCFF, 0xFFFFFF, VfxExpr.ofConstant(-1.0), VfxExpr.ZERO, true);

        public static final StreamCodec<RegistryFriendlyByteBuf, LayerStyle> CODEC = StreamCodec.composite(
                Vec3.STREAM_CODEC, LayerStyle::offset,
                Vec3.STREAM_CODEC, LayerStyle::rot,
                VfxExpr.STREAM_CODEC, LayerStyle::scale,
                VfxExpr.STREAM_CODEC, LayerStyle::alpha,
                VfxExpr.STREAM_CODEC, LayerStyle::width,
                ByteBufCodecs.INT, LayerStyle::color,
                ByteBufCodecs.INT, LayerStyle::coreColor,
                VfxExpr.STREAM_CODEC, LayerStyle::hue,
                VfxExpr.STREAM_CODEC, LayerStyle::colorMix,
                ByteBufCodecs.BOOL, LayerStyle::emissive,
                LayerStyle::new);

        public boolean isValid() {
            return isFiniteVec(offset) && isFiniteVec(rot);
        }
    }

    enum DomeKind { DOME, SPHERE, WALL }
    enum Billboard { NONE, FULL, Y }

    sealed interface GeometryLayer permits Ring, Polygon, Curve, Dome, OrbitTrail, Trail, Quad, Glb {
        LayerStyle style();
        boolean isValid();

        StreamCodec<RegistryFriendlyByteBuf, GeometryLayer> CODEC = new StreamCodec<>() {
            @Override
            public GeometryLayer decode(RegistryFriendlyByteBuf buf) {
                int kind = buf.readVarInt();
                return switch (kind) {
                    case 0 -> Ring.CODEC.decode(buf);
                    case 1 -> Polygon.CODEC.decode(buf);
                    case 2 -> Curve.CODEC.decode(buf);
                    case 3 -> Dome.CODEC.decode(buf);
                    case 4 -> OrbitTrail.CODEC.decode(buf);
                    case 5 -> Trail.CODEC.decode(buf);
                    case 6 -> Quad.CODEC.decode(buf);
                    case 7 -> Glb.CODEC.decode(buf);
                    default -> throw new IllegalArgumentException("Unknown GeometryLayer kind: " + kind);
                };
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, GeometryLayer value) {
                switch (value) {
                    case Ring r -> {
                        buf.writeVarInt(0);
                        Ring.CODEC.encode(buf, r);
                    }
                    case Polygon p -> {
                        buf.writeVarInt(1);
                        Polygon.CODEC.encode(buf, p);
                    }
                    case Curve c -> {
                        buf.writeVarInt(2);
                        Curve.CODEC.encode(buf, c);
                    }
                    case Dome d -> {
                        buf.writeVarInt(3);
                        Dome.CODEC.encode(buf, d);
                    }
                    case OrbitTrail o -> {
                        buf.writeVarInt(4);
                        OrbitTrail.CODEC.encode(buf, o);
                    }
                    case Trail t -> {
                        buf.writeVarInt(5);
                        Trail.CODEC.encode(buf, t);
                    }
                    case Quad q -> {
                        buf.writeVarInt(6);
                        Quad.CODEC.encode(buf, q);
                    }
                    case Glb g -> {
                        buf.writeVarInt(7);
                        Glb.CODEC.encode(buf, g);
                    }
                }
            }
        };
    }

    record Ring(LayerStyle style, VfxExpr radius, VfxExpr spin, float arcStart, float arcEnd, int samples)
            implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Ring> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Ring::style,
                VfxExpr.STREAM_CODEC, Ring::radius,
                VfxExpr.STREAM_CODEC, Ring::spin,
                ByteBufCodecs.FLOAT, Ring::arcStart,
                ByteBufCodecs.FLOAT, Ring::arcEnd,
                ByteBufCodecs.VAR_INT, Ring::samples,
                Ring::new);

        @Override
        public boolean isValid() {
            return style.isValid() && Float.isFinite(arcStart) && Float.isFinite(arcEnd)
                    && samples >= 3 && samples <= MAX_RING_SAMPLES;
        }
    }

    record Polygon(LayerStyle style, int points, int step, VfxExpr radius, VfxExpr spin)
            implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Polygon> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Polygon::style,
                ByteBufCodecs.VAR_INT, Polygon::points,
                ByteBufCodecs.VAR_INT, Polygon::step,
                VfxExpr.STREAM_CODEC, Polygon::radius,
                VfxExpr.STREAM_CODEC, Polygon::spin,
                Polygon::new);

        @Override
        public boolean isValid() {
            return style.isValid() && points >= 3 && points <= MAX_POLYGON_POINTS
                    && step >= 1 && step < points;
        }
    }

    record Curve(LayerStyle style, boolean polar, VfxExpr a, VfxExpr b, VfxExpr c, boolean closed, int samples)
            implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Curve> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Curve::style,
                ByteBufCodecs.BOOL, Curve::polar,
                VfxExpr.STREAM_CODEC, Curve::a,
                VfxExpr.STREAM_CODEC, Curve::b,
                VfxExpr.STREAM_CODEC, Curve::c,
                ByteBufCodecs.BOOL, Curve::closed,
                ByteBufCodecs.VAR_INT, Curve::samples,
                Curve::new);

        @Override
        public boolean isValid() {
            return style.isValid() && samples >= 2 && samples <= MAX_CURVE_SAMPLES;
        }
    }

    record Dome(LayerStyle style, DomeKind kind, VfxExpr radius, VfxExpr height,
                int rings, int segments, float fillAlpha, boolean wireframe) implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Dome> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Dome::style,
                enumCodec(DomeKind.class), Dome::kind,
                VfxExpr.STREAM_CODEC, Dome::radius,
                VfxExpr.STREAM_CODEC, Dome::height,
                ByteBufCodecs.VAR_INT, Dome::rings,
                ByteBufCodecs.VAR_INT, Dome::segments,
                ByteBufCodecs.FLOAT, Dome::fillAlpha,
                ByteBufCodecs.BOOL, Dome::wireframe,
                Dome::new);

        @Override
        public boolean isValid() {
            return style.isValid() && rings >= 2 && rings <= MAX_DOME_RINGS
                    && segments >= 3 && segments <= MAX_DOME_SEGMENTS
                    && rings * segments <= MAX_DOME_BUDGET
                    && Float.isFinite(fillAlpha) && fillAlpha >= 0.0F && fillAlpha <= 1.0F;
        }
    }

    record OrbitTrail(LayerStyle style, int count, float exposure, int samples, boolean cartesian,
                      VfxExpr p1, VfxExpr p2, VfxExpr p3, VfxExpr p4, VfxExpr p5) implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, OrbitTrail> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, OrbitTrail::style,
                ByteBufCodecs.VAR_INT, OrbitTrail::count,
                ByteBufCodecs.FLOAT, OrbitTrail::exposure,
                ByteBufCodecs.VAR_INT, OrbitTrail::samples,
                ByteBufCodecs.BOOL, OrbitTrail::cartesian,
                VfxExpr.STREAM_CODEC, OrbitTrail::p1,
                VfxExpr.STREAM_CODEC, OrbitTrail::p2,
                VfxExpr.STREAM_CODEC, OrbitTrail::p3,
                VfxExpr.STREAM_CODEC, OrbitTrail::p4,
                VfxExpr.STREAM_CODEC, OrbitTrail::p5,
                OrbitTrail::new);

        @Override
        public boolean isValid() {
            return style.isValid()
                    && count >= 1 && count <= MAX_ORBIT_COUNT
                    && Float.isFinite(exposure) && exposure >= 0.05F && exposure <= 10.0F
                    && samples >= 4 && samples <= MAX_ORBIT_SAMPLES
                    && (long) count * samples <= MAX_ORBIT_TOTAL;
        }
    }

    record Trail(LayerStyle style, int length, float minSpeed) implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Trail> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Trail::style,
                ByteBufCodecs.VAR_INT, Trail::length,
                ByteBufCodecs.FLOAT, Trail::minSpeed,
                Trail::new);

        @Override
        public boolean isValid() {
            return style.isValid() && length >= 2 && length <= MAX_TRAIL_LENGTH
                    && Float.isFinite(minSpeed) && minSpeed >= 0.0F;
        }
    }

    record Quad(LayerStyle style, Identifier texture, Billboard billboard, VfxExpr size, VfxExpr spin)
            implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Quad> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Quad::style,
                Identifier.STREAM_CODEC, Quad::texture,
                enumCodec(Billboard.class), Quad::billboard,
                VfxExpr.STREAM_CODEC, Quad::size,
                VfxExpr.STREAM_CODEC, Quad::spin,
                Quad::new);

        @Override
        public boolean isValid() {
            return style.isValid();
        }
    }

    record Glb(LayerStyle style, Identifier model, VfxExpr rotX, VfxExpr rotY, VfxExpr rotZ)
            implements GeometryLayer {
        public static final StreamCodec<RegistryFriendlyByteBuf, Glb> CODEC = StreamCodec.composite(
                LayerStyle.CODEC, Glb::style,
                Identifier.STREAM_CODEC, Glb::model,
                VfxExpr.STREAM_CODEC, Glb::rotX,
                VfxExpr.STREAM_CODEC, Glb::rotY,
                VfxExpr.STREAM_CODEC, Glb::rotZ,
                Glb::new);

        @Override
        public boolean isValid() {
            return style.isValid();
        }
    }

    record Geometry(List<GeometryLayer> layers) implements VfxSpec {
        public Geometry {
            layers = List.copyOf(layers);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, Geometry> CODEC =
                GeometryLayer.CODEC.apply(ByteBufCodecs.list(MAX_LAYERS))
                        .map(Geometry::new, Geometry::layers);

        @Override
        public boolean isValid() {
            if (layers.isEmpty() || layers.size() > MAX_LAYERS) {
                return false;
            }
            for (var layer : layers) {
                if (layer == null || !layer.isValid()) {
                    return false;
                }
            }
            return true;
        }
    }

    record BoxOutline(
            List<BlockPos> blocks,
            Optional<AABB> customBox,
            int color,
            int coreColor,
            float lineWidth,
            int fillColor,
            float fillAlpha,
            boolean throughWalls,
            VfxExpr alpha
    ) implements VfxSpec {
        public BoxOutline {
            blocks = List.copyOf(blocks);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, BoxOutline> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_BLOCKS)), BoxOutline::blocks,
                ByteBufCodecs.optional(AABB_CODEC()), BoxOutline::customBox,
                ByteBufCodecs.INT, BoxOutline::color,
                ByteBufCodecs.INT, BoxOutline::coreColor,
                ByteBufCodecs.FLOAT, BoxOutline::lineWidth,
                ByteBufCodecs.INT, BoxOutline::fillColor,
                ByteBufCodecs.FLOAT, BoxOutline::fillAlpha,
                ByteBufCodecs.BOOL, BoxOutline::throughWalls,
                VfxExpr.STREAM_CODEC, BoxOutline::alpha,
                BoxOutline::new);

        @Override
        public boolean isValid() {
            if (blocks.size() > MAX_BLOCKS || (blocks.isEmpty() && customBox.isEmpty())) {
                return false;
            }
            if (!Float.isFinite(lineWidth) || lineWidth <= 0.0F || lineWidth > 2.0F) {
                return false;
            }
            if (!Float.isFinite(fillAlpha) || fillAlpha < 0.0F || fillAlpha > 1.0F) {
                return false;
            }
            if (customBox.isPresent()) {
                var box = customBox.get();
                if (!Double.isFinite(box.minX) || !Double.isFinite(box.minY) || !Double.isFinite(box.minZ)
                        || !Double.isFinite(box.maxX) || !Double.isFinite(box.maxY) || !Double.isFinite(box.maxZ)
                        || box.maxX <= box.minX || box.maxY <= box.minY || box.maxZ <= box.minZ) {
                    return false;
                }
            }
            return true;
        }
    }

    enum FieldMode { DOMAIN, WAVE }
    enum FieldShape { CIRCLE, SPHERE, DIAMOND, BOX, SECTOR }
    enum FieldStyle { SURFACE, WIREFRAME, BOTH }
    enum EntityFilter { NONE, HOSTILE, LIVING, PLAYERS, ALL }

    record TargetHighlight(
            List<String> blocks,
            EntityFilter entities,
            int color,
            int durationTicks,
            boolean throughWalls,
            int maxBlocks
    ) {
        public TargetHighlight {
            blocks = List.copyOf(blocks);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, TargetHighlight> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(128).apply(ByteBufCodecs.list(64)), TargetHighlight::blocks,
                enumCodec(EntityFilter.class), TargetHighlight::entities,
                ByteBufCodecs.INT, TargetHighlight::color,
                ByteBufCodecs.VAR_INT, TargetHighlight::durationTicks,
                ByteBufCodecs.BOOL, TargetHighlight::throughWalls,
                ByteBufCodecs.VAR_INT, TargetHighlight::maxBlocks,
                TargetHighlight::new);

        public boolean isValid() {
            return blocks.size() <= 64 && durationTicks >= 1 && durationTicks <= 6000
                    && maxBlocks >= 1 && maxBlocks <= MAX_HIGHLIGHT_BLOCKS;
        }
    }

    record FieldBounds(
            FieldMode mode,
            FieldShape shape,
            float maxRadius,
            VfxExpr radiusExpr,
            float yaw,
            float arcAngle
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, FieldBounds> CODEC = StreamCodec.composite(
                enumCodec(FieldMode.class), FieldBounds::mode,
                enumCodec(FieldShape.class), FieldBounds::shape,
                ByteBufCodecs.FLOAT, FieldBounds::maxRadius,
                VfxExpr.STREAM_CODEC, FieldBounds::radiusExpr,
                ByteBufCodecs.FLOAT, FieldBounds::yaw,
                ByteBufCodecs.FLOAT, FieldBounds::arcAngle,
                FieldBounds::new);

        public boolean isValid() {
            return Float.isFinite(maxRadius) && maxRadius > 0.0F && maxRadius <= MAX_TERRAIN_RADIUS
                    && Float.isFinite(yaw) && Float.isFinite(arcAngle)
                    && arcAngle > 0.0F && arcAngle <= 360.0F;
        }
    }

    record FieldVisual(
            FieldStyle style,
            int fillColor,
            float fillAlpha,
            int edgeColor,
            float edgeWidth,
            float bandWidth,
            float wallHeight,
            VfxExpr alpha
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, FieldVisual> CODEC = StreamCodec.composite(
                enumCodec(FieldStyle.class), FieldVisual::style,
                ByteBufCodecs.INT, FieldVisual::fillColor,
                ByteBufCodecs.FLOAT, FieldVisual::fillAlpha,
                ByteBufCodecs.INT, FieldVisual::edgeColor,
                ByteBufCodecs.FLOAT, FieldVisual::edgeWidth,
                ByteBufCodecs.FLOAT, FieldVisual::bandWidth,
                ByteBufCodecs.FLOAT, FieldVisual::wallHeight,
                VfxExpr.STREAM_CODEC, FieldVisual::alpha,
                FieldVisual::new);

        public boolean isValid() {
            return Float.isFinite(fillAlpha) && fillAlpha >= 0.0F && fillAlpha <= 1.0F
                    && Float.isFinite(edgeWidth) && edgeWidth > 0.0F && edgeWidth <= 2.0F
                    && Float.isFinite(bandWidth) && bandWidth >= 0.1F && bandWidth <= MAX_TERRAIN_RADIUS
                    && Float.isFinite(wallHeight) && wallHeight >= 0.0F && wallHeight <= 64.0F;
        }
    }

    record TerrainField(
            FieldBounds bounds,
            FieldVisual visual,
            Optional<TargetHighlight> highlight
    ) implements VfxSpec {
        public static final StreamCodec<RegistryFriendlyByteBuf, TerrainField> CODEC = StreamCodec.composite(
                FieldBounds.CODEC, TerrainField::bounds,
                FieldVisual.CODEC, TerrainField::visual,
                ByteBufCodecs.optional(TargetHighlight.CODEC), TerrainField::highlight,
                TerrainField::new);

        @Override
        public boolean isValid() {
            return bounds.isValid() && visual.isValid()
                    && highlight.map(TargetHighlight::isValid).orElse(true);
        }
    }

    static boolean isFiniteVec(Vec3 v) {
        return v != null && Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    static List<GeometryLayer> copyLayers(List<GeometryLayer> raw) {
        return new ArrayList<>(raw);
    }
}
