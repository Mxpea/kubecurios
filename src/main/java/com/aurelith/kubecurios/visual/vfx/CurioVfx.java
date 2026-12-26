package com.aurelith.kubecurios.visual.vfx;

import com.aurelith.kubecurios.script.CurioScriptContext;
import dev.latvian.mods.rhino.Wrapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side KubeJS entry point ({@code CuriosVfx}) and option-map parser for the unified VFX system.
 */
public final class CurioVfx {
    public static final int MAX_ACTIVE_WORLD_VFX = 256;
    public static final int MAX_DURATION_TICKS = 6000;
    public static final double RANGE = 96.0;

    private CurioVfx() {}

    // -------------------------------------------------------------------------
    // Public KubeJS binding: CuriosVfx.*
    // -------------------------------------------------------------------------

    public static int geometry(@Nullable ServerLevel level, @Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        var spec = new VfxSpec.Geometry(parseGeometryLayers(opts));
        return spawnInternal(level, anchorOrPos, opts, spec);
    }

    public static int magicCircle(@Nullable ServerLevel level, @Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        return spawnInternal(level, anchorOrPos, opts, buildMagicCircleSpec(opts));
    }

    public static int shockwave(@Nullable ServerLevel level, @Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        double maxR = numberOr(opts, "radius", 5.0);
        int color = colorOr(opts, "color", 0x66CCFF);
        int coreColor = colorOr(opts, "coreColor", 0xFFFFFF);
        double width = numberOr(opts, "width", 0.25);
        int rings = Math.clamp(intOr(opts, "rings", 2), 1, 6);
        var layers = new ArrayList<VfxSpec.GeometryLayer>(rings);
        for (int r = 0; r < rings; r++) {
            double delay = r * 0.12;
            String pExpr = "clamp((p - " + delay + ") / " + (1.0 - delay) + ", 0, 1)";
            var style = new VfxSpec.LayerStyle(
                    new VfxExprVec(0, 0.08 + r * 0.05, 0).toVec3(), Vec3.ZERO,
                    VfxExpr.ONE,
                    VfxExpr.compile("(1 - " + pExpr + ") * smoothstep(0, 0.1, " + pExpr + ")"),
                    VfxExpr.compile(width + " * (1 - 0.6 * " + pExpr + ")"),
                    color, coreColor, VfxExpr.ofConstant(-1), VfxExpr.ZERO, true);
            layers.add(new VfxSpec.Ring(style, VfxExpr.compile(maxR + " * (1 - (1 - " + pExpr + ")^2)"),
                    VfxExpr.ZERO, 0.0F, (float) Math.TAU, 64));
        }
        var mutable = new LinkedHashMap<>(opts);
        mutable.putIfAbsent("duration", 25);
        return spawnInternal(level, anchorOrPos, mutable, new VfxSpec.Geometry(layers));
    }

    public static int shieldDome(@Nullable ServerLevel level, @Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        var radius = VfxExpr.fromObject(opt(opts, "radiusExpr", "radius"), 2.2);
        int color = colorOr(opts, "color", 0x55AAFF);
        int coreColor = colorOr(opts, "coreColor", 0xCCEEFF);
        double fillAlpha = numberOr(opts, "fillAlpha", 0.22);
        boolean wireframe = boolOr(opts, "wireframe", true);
        int rings = Math.clamp(intOr(opts, "rings", 8), 2, VfxSpec.MAX_DOME_RINGS);
        int segments = Math.clamp(intOr(opts, "segments", 16), 3, VfxSpec.MAX_DOME_SEGMENTS);
        if (rings * segments > VfxSpec.MAX_DOME_BUDGET) {
            throw new IllegalArgumentException("Dome rings * segments exceeds budget " + VfxSpec.MAX_DOME_BUDGET);
        }
        var style = parseLayerStyle(opts, color, coreColor, 0.045);
        var kind = parseDomeKind(opts.get("kind"), VfxSpec.DomeKind.DOME);
        var layer = new VfxSpec.Dome(style, kind, radius, VfxExpr.fromObject(opt(opts, "heightExpr", "height"), 2.5),
                rings, segments, (float) Math.clamp(fillAlpha, 0.0, 1.0), wireframe);
        var mutable = new LinkedHashMap<>(opts);
        mutable.putIfAbsent("duration", 100);
        return spawnInternal(level, anchorOrPos, mutable, new VfxSpec.Geometry(List.of(layer)));
    }

    public static int box(@Nullable ServerLevel level, @Nullable Object boxOrBlockPos, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        Object unwrapped = Wrapper.unwrapped(boxOrBlockPos);
        List<BlockPos> blocks = List.of();
        Optional<AABB> customBox = Optional.empty();
        Vec3 center;
        if (unwrapped instanceof BlockPos bp) {
            blocks = List.of(bp.immutable());
            center = Vec3.atCenterOf(bp);
        } else if (unwrapped instanceof AABB aabb) {
            customBox = Optional.of(aabb);
            center = aabb.getCenter();
        } else if (unwrapped instanceof Map<?, ?> m) {
            AABB parsed = parseAabbMap(m);
            customBox = Optional.of(parsed);
            center = parsed.getCenter();
        } else {
            throw new IllegalArgumentException("CuriosVfx.box expects BlockPos, AABB, or {minX..maxZ} map");
        }
        var spec = new VfxSpec.BoxOutline(
                blocks, customBox,
                colorOr(opts, "color", 0xFFCC44),
                colorOr(opts, "coreColor", 0xFFFFFF),
                (float) numberOr(opts, "lineWidth", 0.04),
                colorOr(opts, "fillColor", colorOr(opts, "color", 0xFFCC44)),
                (float) numberOr(opts, "fillAlpha", 0.12),
                boolOr(opts, "throughWalls", false),
                VfxExpr.fromObject(opt(opts, "alphaExpr", "alpha"), 1.0));
        return spawnInternal(level, center, opts, spec);
    }

    public static int blocks(@Nullable ServerLevel level, @Nullable Object posList, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        var parsedBlocks = parseBlockPosList(posList);
        if (parsedBlocks.isEmpty()) {
            throw new IllegalArgumentException("CuriosVfx.blocks requires at least one BlockPos");
        }
        if (parsedBlocks.size() > VfxSpec.MAX_BLOCKS) {
            throw new IllegalArgumentException("CuriosVfx.blocks exceeds max block count " + VfxSpec.MAX_BLOCKS
                    + " (" + parsedBlocks.size() + ")");
        }
        double cx = 0, cy = 0, cz = 0;
        for (var bp : parsedBlocks) {
            cx += bp.getX() + 0.5;
            cy += bp.getY() + 0.5;
            cz += bp.getZ() + 0.5;
        }
        Vec3 center = new Vec3(cx / parsedBlocks.size(), cy / parsedBlocks.size(), cz / parsedBlocks.size());
        var spec = new VfxSpec.BoxOutline(
                parsedBlocks, Optional.empty(),
                colorOr(opts, "color", 0x44EEFF),
                colorOr(opts, "coreColor", 0xFFFFFF),
                (float) numberOr(opts, "lineWidth", 0.035),
                colorOr(opts, "fillColor", colorOr(opts, "color", 0x44EEFF)),
                (float) numberOr(opts, "fillAlpha", 0.10),
                boolOr(opts, "throughWalls", false),
                VfxExpr.fromObject(opt(opts, "alphaExpr", "alpha"), 1.0));
        return spawnInternal(level, center, opts, spec);
    }

    public static int terrainField(@Nullable ServerLevel level, @Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
        var opts = unwrapMap(options);
        var spec = parseTerrainFieldSpec(opts);
        return spawnInternal(level, anchorOrPos, opts, spec);
    }

    public static int radarScan(@Nullable ServerLevel level, @Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
        var opts = new LinkedHashMap<>(unwrapMap(options));
        opts.putIfAbsent("mode", "wave");
        opts.putIfAbsent("shape", "circle");
        opts.putIfAbsent("style", "both");
        opts.putIfAbsent("duration", 60);
        opts.putIfAbsent("bandWidth", 2.0);
        return spawnInternal(level, anchorOrPos, opts, parseTerrainFieldSpec(opts));
    }

    public static int update(@Nullable ServerLevel level, @Nullable String id, @Nullable Map<String, ?> uniforms) {
        return update(level, id, uniforms, 0.25);
    }

    public static int update(@Nullable ServerLevel level, @Nullable String id, @Nullable Map<String, ?> uniforms, double lerpSeconds) {
        if (level == null || !level.getServer().isSameThread()) {
            return 0;
        }
        if (id == null || id.isEmpty() || id.length() > VfxPayloads.MAX_ID_LENGTH) {
            throw new IllegalArgumentException("Invalid VFX id for update");
        }
        float lerp = (float) lerpSeconds;
        if (!Float.isFinite(lerp) || lerp < 0.0F || lerp > 60.0F) {
            throw new IllegalArgumentException("VFX uniform lerpSeconds must be in [0, 60]");
        }
        var parsed = parseUniforms(uniforms);
        if (parsed.isEmpty()) {
            return 0;
        }
        var payload = new VfxPayloads.UpdateVfxUniformsPayload(level.dimension().identifier(), id, parsed, lerp);
        int sent = 0;
        for (var player : level.players()) {
            if (send(player, payload)) sent++;
        }
        return sent;
    }

    public static int remove(@Nullable ServerLevel level, @Nullable String id) {
        if (level == null || !level.getServer().isSameThread()) {
            return 0;
        }
        if (id == null || id.isEmpty() || id.length() > VfxPayloads.MAX_ID_LENGTH) {
            throw new IllegalArgumentException("Invalid VFX id for remove");
        }
        var payload = new VfxPayloads.RemoveVfxPayload(level.dimension().identifier(), id);
        int sent = 0;
        for (var player : level.players()) {
            if (send(player, payload)) sent++;
        }
        return sent;
    }

    // -------------------------------------------------------------------------
    // Scoped handle for ctx.vfx()
    // -------------------------------------------------------------------------

    public static final class ScriptHandle {
        private final CurioScriptContext ctx;

        public ScriptHandle(CurioScriptContext ctx) {
            this.ctx = ctx;
        }

        private @Nullable ServerLevel level() {
            return ctx.isActive() && ctx.entity().level() instanceof ServerLevel sl ? sl : null;
        }

        private Map<String, Object> withDefaults(@Nullable Map<String, ?> options) {
            var map = new LinkedHashMap<String, Object>(unwrapMap(options));
            if (boolOr(map, "viewerOnly", false) && !map.containsKey("viewer")) {
                if (ctx.entity() instanceof ServerPlayer player) {
                    map.put("viewer", player);
                } else {
                    map.put("viewer", null); // force private guard to return 0 instead of broadcasting
                }
            }
            return map;
        }

        public int geometry(@Nullable Map<String, ?> options) {
            return geometry(ctx.entity(), options);
        }

        public int geometry(@Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.geometry(sl, anchorOrPos, withDefaults(options));
        }

        public int magicCircle(@Nullable Map<String, ?> options) {
            return magicCircle(ctx.entity(), options);
        }

        public int magicCircle(@Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.magicCircle(sl, anchorOrPos, withDefaults(options));
        }

        public int shockwave(@Nullable Map<String, ?> options) {
            return shockwave(ctx.entity(), options);
        }

        public int shockwave(@Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.shockwave(sl, anchorOrPos, withDefaults(options));
        }

        public int shieldDome(@Nullable Map<String, ?> options) {
            return shieldDome(ctx.entity(), options);
        }

        public int shieldDome(@Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.shieldDome(sl, anchorOrPos, withDefaults(options));
        }

        public int box(@Nullable Object boxOrBlockPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.box(sl, boxOrBlockPos, withDefaults(options));
        }

        public int blocks(@Nullable Object posList, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.blocks(sl, posList, withDefaults(options));
        }

        public int terrainField(@Nullable Map<String, ?> options) {
            return terrainField(ctx.entity(), options);
        }

        public int terrainField(@Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.terrainField(sl, anchorOrPos, withDefaults(options));
        }

        public int radarScan(@Nullable Map<String, ?> options) {
            return radarScan(ctx.entity(), options);
        }

        public int radarScan(@Nullable Object anchorOrPos, @Nullable Map<String, ?> options) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.radarScan(sl, anchorOrPos, withDefaults(options));
        }

        public int update(@Nullable String id, @Nullable Map<String, ?> uniforms) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.update(sl, id, uniforms);
        }

        public int update(@Nullable String id, @Nullable Map<String, ?> uniforms, double lerpSeconds) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.update(sl, id, uniforms, lerpSeconds);
        }

        public int remove(@Nullable String id) {
            var sl = level();
            return sl == null ? 0 : CurioVfx.remove(sl, id);
        }
    }

    // -------------------------------------------------------------------------
    // Core dispatch & validation
    // -------------------------------------------------------------------------

    private static int spawnInternal(@Nullable ServerLevel level, @Nullable Object anchorOrPos,
                                     Map<String, ?> opts, VfxSpec spec) {
        if (level == null || !level.getServer().isSameThread()) {
            return 0;
        }
        if (!spec.isValid()) {
            throw new IllegalArgumentException("Invalid VFX specification: " + spec.getClass().getSimpleName());
        }
        // Strictly reject private requests whose viewer is missing, invalid, or in another dimension.
        boolean privateRequest = opts.containsKey("viewer") || boolOr(opts, "viewerOnly", false);
        ServerPlayer viewer = null;
        if (opts.containsKey("viewer")) {
            Object rawViewer = Wrapper.unwrapped(opts.get("viewer"));
            if (!(rawViewer instanceof ServerPlayer sp) || sp.level() != level) {
                return 0;
            }
            viewer = sp;
        }
        if (privateRequest && viewer == null) {
            return 0;
        }

        var anchor = parseAnchor(level, anchorOrPos, opts);
        if (anchor == null) {
            return 0;
        }
        int duration = intOr(opts, "duration", intOr(opts, "durationTicks", 60));
        if (duration <= 0 || duration > MAX_DURATION_TICKS) {
            throw new IllegalArgumentException("VFX duration must be in [1, " + MAX_DURATION_TICKS + "], got " + duration);
        }
        int fadeIn = intOr(opts, "fadeIn", intOr(opts, "fadeInTicks", Math.min(5, duration / 4)));
        int fadeOut = intOr(opts, "fadeOut", intOr(opts, "fadeOutTicks", Math.min(10, duration / 3)));
        if (fadeIn < 0 || fadeOut < 0 || (long) fadeIn + fadeOut > duration) {
            throw new IllegalArgumentException("VFX fades must be nonnegative and sum to at most duration");
        }
        Optional<String> id = parseOptionalId(opts.get("id"));
        var uniforms = parseUniforms(opts.get("uniforms") instanceof Map<?, ?> m ? castStringMap(m) : null);

        var payload = new VfxPayloads.SpawnVfxPayload(
                level.dimension().identifier(), id, anchor, duration, fadeIn, fadeOut, uniforms, spec);
        if (!payload.isValid()) {
            throw new IllegalArgumentException("Invalid VFX payload");
        }
        if (viewer != null) {
            return send(viewer, payload) ? 1 : 0;
        }
        double range = Math.clamp(numberOr(opts, "range", RANGE), 4.0, RANGE);
        double rangeSq = range * range;
        ChunkPos chunk = ChunkPos.containing(BlockPos.containing(anchor.position()));
        int sent = 0;
        for (var player : level.players()) {
            if (player.position().distanceToSqr(anchor.position()) <= rangeSq
                    && player.getChunkTrackingView().contains(chunk)
                    && send(player, payload)) {
                sent++;
            }
        }
        return sent;
    }

    private static boolean send(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection == null || !player.connection.getConnection().isConnected()
                || !NetworkRegistry.hasChannel(player.connection, payload.type().id())) {
            return false;
        }
        PacketDistributor.sendToPlayer(player, payload);
        return true;
    }

    // -------------------------------------------------------------------------
    // Shared parsers (used by both CuriosVfx and CurioVfxAttachment)
    // -------------------------------------------------------------------------

    static VfxSpec.Geometry buildMagicCircleSpec(Map<String, ?> opts) {
        int color = colorOr(opts, "color", 0x66CCFF);
        int coreColor = colorOr(opts, "coreColor", 0xFFFFFF);
        int points = Math.clamp(intOr(opts, "points", 6), 3, VfxSpec.MAX_POLYGON_POINTS);
        int step = Math.clamp(intOr(opts, "step", points >= 5 ? 2 : 1), 1, points - 1);
        Vec3 offset = vec3Or(opts, "offset", new Vec3(0, 0.05, 0));
        Vec3 rot = vec3Or(opts, "rot", Vec3.ZERO);
        VfxExpr scale = VfxExpr.fromObject(opt(opts, "scaleExpr", "scale"), 1.0);
        VfxExpr alpha = VfxExpr.fromObject(opt(opts, "alphaExpr", "alpha"), 1.0);
        VfxExpr hue = VfxExpr.fromObject(opt(opts, "hueExpr", "hue"), -1.0);
        VfxExpr colorMix = VfxExpr.fromObject(opt(opts, "colorMixExpr", "colorMix"), 0.0);
        boolean emissive = boolOr(opts, "emissive", true);

        VfxExpr outerW = VfxExpr.fromObject(opt(opts, "widthExpr", "width"), 0.06);
        VfxExpr innerW = outerW.isConstant()
                ? VfxExpr.ofConstant(outerW.constantValue() * 0.75)
                : VfxExpr.compile("(" + outerW.source() + ") * 0.75");

        Object rawRadius = opt(opts, "radiusExpr", "radius");
        VfxExpr outerR;
        VfxExpr midR;
        VfxExpr innerR;
        if (rawRadius instanceof CharSequence cs) {
            String src = cs.toString().strip();
            outerR = VfxExpr.compile(src);
            midR = VfxExpr.compile("(" + src + ") * 0.88");
            innerR = VfxExpr.compile("(" + src + ") * 0.52");
        } else if (rawRadius instanceof VfxExpr expr) {
            if (expr.isConstant()) {
                double rv = expr.constantValue();
                outerR = VfxExpr.ofConstant(rv);
                midR = VfxExpr.ofConstant(rv * 0.88);
                innerR = VfxExpr.ofConstant(rv * 0.52);
            } else {
                String src = expr.toString().strip();
                outerR = expr;
                midR = VfxExpr.compile("(" + src + ") * 0.88");
                innerR = VfxExpr.compile("(" + src + ") * 0.52");
            }
        } else {
            double radius = numberOr(opts, "radius", 2.0);
            outerR = VfxExpr.ofConstant(radius);
            midR = VfxExpr.ofConstant(radius * 0.88);
            innerR = VfxExpr.ofConstant(radius * 0.52);
        }

        VfxExpr outerSpin;
        VfxExpr innerSpin;
        Object rawSpinExpr = Wrapper.unwrapped(opts.get("spinExpr"));
        if (rawSpinExpr != null) {
            if (rawSpinExpr instanceof Number n) {
                double v = n.doubleValue();
                if (!Double.isFinite(v)) {
                    throw new IllegalArgumentException("VFX numeric value must be finite");
                }
                outerSpin = VfxExpr.ofConstant(v);
                innerSpin = VfxExpr.ofConstant(-v * 1.4);
            } else if (rawSpinExpr instanceof CharSequence cs) {
                String src = cs.toString().strip();
                outerSpin = VfxExpr.compile(src);
                innerSpin = VfxExpr.compile("-(" + src + ") * 1.4");
            } else if (rawSpinExpr instanceof VfxExpr expr) {
                if (expr.isConstant()) {
                    double v = expr.constantValue();
                    outerSpin = VfxExpr.ofConstant(v);
                    innerSpin = VfxExpr.ofConstant(-v * 1.4);
                } else {
                    String src = expr.toString().strip();
                    outerSpin = expr;
                    innerSpin = VfxExpr.compile("-(" + src + ") * 1.4");
                }
            } else {
                throw new IllegalArgumentException("Expected number or math expression string for spinExpr");
            }
        } else {
            Object rawSpin = opt(opts, "spinSpeed", "spin");
            if (rawSpin instanceof CharSequence cs) {
                String src = cs.toString().strip();
                outerSpin = VfxExpr.compile(src);
                innerSpin = VfxExpr.compile("-(" + src + ") * 1.4");
            } else if (rawSpin instanceof VfxExpr expr) {
                if (expr.isConstant()) {
                    double v = expr.constantValue();
                    outerSpin = VfxExpr.ofConstant(v);
                    innerSpin = VfxExpr.ofConstant(-v * 1.4);
                } else {
                    String src = expr.toString().strip();
                    outerSpin = expr;
                    innerSpin = VfxExpr.compile("-(" + src + ") * 1.4");
                }
            } else {
                double spinSpeed = rawSpin instanceof Number n ? n.doubleValue() : 0.5;
                if (!Double.isFinite(spinSpeed)) {
                    throw new IllegalArgumentException("VFX numeric value must be finite");
                }
                outerSpin = VfxExpr.compile("t * " + spinSpeed);
                innerSpin = VfxExpr.compile("-t * " + (spinSpeed * 1.4));
            }
        }

        var outerStyle = new VfxSpec.LayerStyle(offset, rot, scale, alpha,
                outerW, color, coreColor, hue, colorMix, emissive);
        var innerStyle = new VfxSpec.LayerStyle(offset, rot, scale, alpha,
                innerW, color, coreColor, hue, colorMix, emissive);
        var layers = List.<VfxSpec.GeometryLayer>of(
                new VfxSpec.Ring(outerStyle, outerR, outerSpin, 0.0F, (float) Math.TAU, 64),
                new VfxSpec.Polygon(innerStyle, points, step, midR, innerSpin),
                new VfxSpec.Ring(innerStyle, innerR, VfxExpr.ZERO, 0.0F, (float) Math.TAU, 48));
        return new VfxSpec.Geometry(layers);
    }

    static List<VfxSpec.GeometryLayer> parseGeometryLayers(Map<String, ?> opts) {
        Object rawLayers = Wrapper.unwrapped(opts.get("layers"));
        if (rawLayers != null) {
            var list = toList(rawLayers);
            if (list.isEmpty() || list.size() > VfxSpec.MAX_LAYERS) {
                throw new IllegalArgumentException("VFX layers count must be in [1, " + VfxSpec.MAX_LAYERS + "]");
            }
            var parsed = new ArrayList<VfxSpec.GeometryLayer>(list.size());
            for (Object entry : list) {
                parsed.add(parseSingleLayer(asStringMap(entry)));
            }
            return List.copyOf(parsed);
        }
        return List.of(parseSingleLayer(opts));
    }

    private static VfxSpec.GeometryLayer parseSingleLayer(Map<String, ?> map) {
        String type = stringOr(map, "type", "ring").toLowerCase(Locale.ROOT);
        var style = parseLayerStyle(map, 0x66CCFF, 0xFFFFFF, 0.08);
        return switch (type) {
            case "ring" -> new VfxSpec.Ring(
                    style,
                    VfxExpr.fromObject(opt(map, "radiusExpr", "radius"), 1.5),
                    VfxExpr.fromObject(opt(map, "spinExpr", "spin"), 0.0),
                    (float) numberOr(map, "arcStart", 0.0),
                    (float) numberOr(map, "arcEnd", Math.TAU),
                    Math.clamp(intOr(map, "samples", 48), 3, VfxSpec.MAX_RING_SAMPLES));
            case "polygon", "star" -> {
                int points = intOr(map, "points", type.equals("star") ? 5 : 6);
                if (points < 3 || points > VfxSpec.MAX_POLYGON_POINTS) {
                    throw new IllegalArgumentException("Polygon points must be in [3, " + VfxSpec.MAX_POLYGON_POINTS + "]");
                }
                int defaultStep = type.equals("star") && points >= 5 ? 2 : 1;
                int step = intOr(map, "step", defaultStep);
                if (step < 1 || step >= points) {
                    throw new IllegalArgumentException("Polygon step must be in [1, points - 1]");
                }
                yield new VfxSpec.Polygon(style, points, step,
                        VfxExpr.fromObject(opt(map, "radiusExpr", "radius"), 1.5),
                        VfxExpr.fromObject(opt(map, "spinExpr", "spin"), 0.0));
            }
            case "curve" -> {
                Object rVal = opt(map, "rExpr", "r");
                boolean polar = rVal != null;
                VfxExpr a = polar ? VfxExpr.fromObject(rVal, 1.0) : VfxExpr.fromObject(opt(map, "xExpr", "x"), 0.0);
                VfxExpr b = polar ? VfxExpr.ZERO : VfxExpr.fromObject(opt(map, "yExpr", "y"), 0.0);
                VfxExpr c = polar ? VfxExpr.ZERO : VfxExpr.fromObject(opt(map, "zExpr", "z"), 0.0);
                yield new VfxSpec.Curve(style, polar, a, b, c,
                        boolOr(map, "closed", polar),
                        Math.clamp(intOr(map, "samples", 64), 2, VfxSpec.MAX_CURVE_SAMPLES));
            }
            case "dome", "sphere", "wall" -> {
                var kind = switch (type) {
                    case "sphere" -> VfxSpec.DomeKind.SPHERE;
                    case "wall" -> VfxSpec.DomeKind.WALL;
                    default -> VfxSpec.DomeKind.DOME;
                };
                int rings = intOr(map, "rings", kind == VfxSpec.DomeKind.WALL ? 4 : 8);
                int segments = intOr(map, "segments", 16);
                if (rings < 2 || rings > VfxSpec.MAX_DOME_RINGS
                        || segments < 3 || segments > VfxSpec.MAX_DOME_SEGMENTS
                        || rings * segments > VfxSpec.MAX_DOME_BUDGET) {
                    throw new IllegalArgumentException("Dome rings/segments exceed vertex budget");
                }
                yield new VfxSpec.Dome(style, kind,
                        VfxExpr.fromObject(opt(map, "radiusExpr", "radius"), 2.0),
                        VfxExpr.fromObject(opt(map, "heightExpr", "height"), 2.5),
                        rings, segments,
                        (float) Math.clamp(numberOr(map, "fillAlpha", 0.2), 0.0, 1.0),
                        boolOr(map, "wireframe", true));
            }
            case "orbittrail", "orbit_trail" -> {
                int count = intOr(map, "count", 3);
                float exposure = (float) numberOr(map, "exposure", 1.2);
                int samples = intOr(map, "samples", 24);
                if (count < 1 || count > VfxSpec.MAX_ORBIT_COUNT) {
                    throw new IllegalArgumentException("orbitTrail count must be in [1, " + VfxSpec.MAX_ORBIT_COUNT + "]");
                }
                if (!Float.isFinite(exposure) || exposure < 0.05F || exposure > 10.0F) {
                    throw new IllegalArgumentException("orbitTrail exposure must be in [0.05, 10.0]");
                }
                if (samples < 4 || samples > VfxSpec.MAX_ORBIT_SAMPLES || (long) count * samples > VfxSpec.MAX_ORBIT_TOTAL) {
                    throw new IllegalArgumentException("orbitTrail samples/total exceed cap (" + VfxSpec.MAX_ORBIT_TOTAL + ")");
                }
                Object xVal = opt(map, "xExpr", "x");
                Object yVal = opt(map, "yExpr", "y");
                Object zVal = opt(map, "zExpr", "z");
                boolean cartesian = xVal != null || yVal != null || zVal != null;
                VfxExpr p1, p2, p3, p4, p5;
                if (cartesian) {
                    p1 = VfxExpr.fromObject(xVal, 0.0);
                    p2 = VfxExpr.fromObject(yVal, 0.0);
                    p3 = VfxExpr.fromObject(zVal, 0.0);
                    p4 = VfxExpr.ZERO;
                    p5 = VfxExpr.ZERO;
                } else {
                    Object angVal = opt(map, "angleExpr", "angle");
                    p1 = VfxExpr.fromObject(opt(map, "radiusExpr", "radius"), 1.5);
                    p2 = angVal != null
                            ? VfxExpr.fromObject(angVal, 0.0)
                            : VfxExpr.compile("t * 2 + i * tau / count");
                    p3 = VfxExpr.fromObject(opt(map, "tiltXExpr", "tiltX"), 0.0);
                    p4 = VfxExpr.fromObject(opt(map, "tiltYExpr", "tiltY"), 0.0);
                    p5 = VfxExpr.fromObject(opt(map, "tiltZExpr", "tiltZ"), 0.0);
                }
                yield new VfxSpec.OrbitTrail(style, count, exposure, samples, cartesian, p1, p2, p3, p4, p5);
            }
            case "trail" -> new VfxSpec.Trail(style,
                    Math.clamp(intOr(map, "length", 20), 2, VfxSpec.MAX_TRAIL_LENGTH),
                    (float) Math.max(0.0, numberOr(map, "minSpeed", 0.02)));
            case "quad" -> {
                Identifier tex = parseResourceId(map.get("texture"), "quad.texture");
                var bb = parseBillboard(map.get("billboard"));
                yield new VfxSpec.Quad(style, tex, bb,
                        VfxExpr.fromObject(opt(map, "sizeExpr", "size"), 1.0),
                        VfxExpr.fromObject(opt(map, "spinExpr", "spin"), 0.0));
            }
            case "glb" -> {
                Identifier model = parseResourceId(map.get("model"), "glb.model");
                // style.rot() is already applied by ParametricGeometryRenderer.renderLayers;
                // default dynamic rotX/rotY/rotZ to ZERO so static tilt is never doubled.
                VfxExpr rx = VfxExpr.ZERO;
                VfxExpr ry = VfxExpr.ZERO;
                VfxExpr rz = VfxExpr.ZERO;
                Object rawRotExpr = Wrapper.unwrapped(map.get("rotExpr"));
                if (rawRotExpr != null) {
                    var rotList = toList(rawRotExpr);
                    if (rotList.size() != 3) {
                        throw new IllegalArgumentException("glb.rotExpr must be a 3-element array [rx, ry, rz]");
                    }
                    rx = VfxExpr.fromObject(rotList.get(0), 0.0);
                    ry = VfxExpr.fromObject(rotList.get(1), 0.0);
                    rz = VfxExpr.fromObject(rotList.get(2), 0.0);
                }
                Object rxOpt = opt(map, "rotXExpr", "rotX");
                Object ryOpt = opt(map, "rotYExpr", "rotY");
                Object rzOpt = opt(map, "rotZExpr", "rotZ");
                if (rxOpt != null) rx = VfxExpr.fromObject(rxOpt, 0.0);
                if (ryOpt != null) ry = VfxExpr.fromObject(ryOpt, 0.0);
                if (rzOpt != null) rz = VfxExpr.fromObject(rzOpt, 0.0);
                yield new VfxSpec.Glb(style, model, rx, ry, rz);
            }
            default -> throw new IllegalArgumentException("Unknown VFX layer type: " + type);
        };
    }

    private static VfxSpec.LayerStyle parseLayerStyle(Map<String, ?> map, int defColor, int defCore, double defWidth) {
        return new VfxSpec.LayerStyle(
                vec3Or(map, "offset", Vec3.ZERO),
                vec3Or(map, "rot", Vec3.ZERO),
                VfxExpr.fromObject(opt(map, "scaleExpr", "scale"), 1.0),
                VfxExpr.fromObject(opt(map, "alphaExpr", "alpha"), 1.0),
                VfxExpr.fromObject(opt(map, "widthExpr", "width"), defWidth),
                colorOr(map, "color", defColor),
                colorOr(map, "coreColor", defCore),
                VfxExpr.fromObject(opt(map, "hueExpr", "hue"), -1.0),
                VfxExpr.fromObject(opt(map, "colorMixExpr", "colorMix"), 0.0),
                boolOr(map, "emissive", true));
    }

    private static @Nullable Object opt(Map<String, ?> map, String primary, String fallback) {
        Object p = Wrapper.unwrapped(map.get(primary));
        return p != null ? p : Wrapper.unwrapped(map.get(fallback));
    }

    static VfxSpec.TerrainField parseTerrainFieldSpec(Map<String, ?> opts) {
        var mode = switch (stringOr(opts, "mode", "domain").toLowerCase(Locale.ROOT)) {
            case "wave", "radar", "scan" -> VfxSpec.FieldMode.WAVE;
            default -> VfxSpec.FieldMode.DOMAIN;
        };
        var shape = switch (stringOr(opts, "shape", "circle").toLowerCase(Locale.ROOT)) {
            case "sphere" -> VfxSpec.FieldShape.SPHERE;
            case "diamond" -> VfxSpec.FieldShape.DIAMOND;
            case "box", "square" -> VfxSpec.FieldShape.BOX;
            case "sector", "cone", "wedge" -> VfxSpec.FieldShape.SECTOR;
            default -> VfxSpec.FieldShape.CIRCLE;
        };
        float maxRadius = (float) numberOr(opts, "maxRadius", numberOr(opts, "radius", 8.0));
        if (!Float.isFinite(maxRadius) || maxRadius <= 0.0F || maxRadius > VfxSpec.MAX_TERRAIN_RADIUS) {
            throw new IllegalArgumentException("TerrainField radius must be in (0, " + VfxSpec.MAX_TERRAIN_RADIUS + "]");
        }
        var radiusExpr = opts.containsKey("radiusExpr")
                ? VfxExpr.fromObject(opts.get("radiusExpr"), maxRadius)
                : VfxExpr.ofConstant(maxRadius);
        var bounds = new VfxSpec.FieldBounds(
                mode, shape, maxRadius, radiusExpr,
                (float) numberOr(opts, "yaw", 0.0),
                (float) Math.clamp(numberOr(opts, "arcAngle", 90.0), 1.0, 360.0));
        var style = switch (stringOr(opts, "style", "both").toLowerCase(Locale.ROOT)) {
            case "surface" -> VfxSpec.FieldStyle.SURFACE;
            case "wireframe", "wire" -> VfxSpec.FieldStyle.WIREFRAME;
            default -> VfxSpec.FieldStyle.BOTH;
        };
        var visual = new VfxSpec.FieldVisual(
                style,
                colorOr(opts, "fillColor", colorOr(opts, "color", 0x33AAFF)),
                (float) Math.clamp(numberOr(opts, "fillAlpha", 0.22), 0.0, 1.0),
                colorOr(opts, "edgeColor", colorOr(opts, "color", 0x88EEFF)),
                (float) Math.clamp(numberOr(opts, "edgeWidth", 0.06), 0.01, 2.0),
                (float) Math.clamp(numberOr(opts, "bandWidth", 1.5), 0.1, VfxSpec.MAX_TERRAIN_RADIUS),
                (float) Math.clamp(numberOr(opts, "wallHeight", 0.0), 0.0, 64.0),
                VfxExpr.fromObject(opt(opts, "alphaExpr", "alpha"), 1.0));
        Optional<VfxSpec.TargetHighlight> highlight = Optional.empty();
        Object rawHl = Wrapper.unwrapped(opts.get("highlight"));
        if (rawHl instanceof Map<?, ?> hm) {
            var hMap = castStringMap(hm);
            var blockIds = new ArrayList<String>();
            Object rawBlocks = Wrapper.unwrapped(hMap.get("blocks"));
            if (rawBlocks != null) {
                for (Object b : toList(rawBlocks)) {
                    if (b != null) blockIds.add(b.toString());
                }
            }
            var entities = switch (stringOr(hMap, "entities", "none").toLowerCase(Locale.ROOT)) {
                case "hostile", "monster", "monsters" -> VfxSpec.EntityFilter.HOSTILE;
                case "living" -> VfxSpec.EntityFilter.LIVING;
                case "players", "player" -> VfxSpec.EntityFilter.PLAYERS;
                case "all" -> VfxSpec.EntityFilter.ALL;
                default -> VfxSpec.EntityFilter.NONE;
            };
            var hl = new VfxSpec.TargetHighlight(
                    blockIds, entities,
                    colorOr(hMap, "color", 0xFFAA33),
                    Math.clamp(intOr(hMap, "duration", 80), 1, MAX_DURATION_TICKS),
                    boolOr(hMap, "throughWalls", true),
                    Math.clamp(intOr(hMap, "maxBlocks", 32), 1, VfxSpec.MAX_HIGHLIGHT_BLOCKS));
            if (!hl.isValid()) {
                throw new IllegalArgumentException("Invalid terrainField highlight config");
            }
            highlight = Optional.of(hl);
        }
        return new VfxSpec.TerrainField(bounds, visual, highlight);
    }

    private static @Nullable VfxAnchor parseAnchor(ServerLevel level, @Nullable Object raw, Map<String, ?> opts) {
        Object unwrapped = Wrapper.unwrapped(raw);
        double yOffset = numberOr(opts, "yOffset", 0.0);
        boolean follow = boolOr(opts, "follow", true);
        VfxAnchor anchor;
        if (unwrapped instanceof Entity entity) {
            if (entity.level() != level || entity.isRemoved()) {
                return null;
            }
            anchor = VfxAnchor.entity(entity, yOffset == 0.0 && !opts.containsKey("yOffset") ? entity.getBbHeight() * 0.5 : yOffset, follow);
        } else if (unwrapped instanceof Vec3 vec) {
            if (!VfxSpec.isFiniteVec(vec)) return null;
            anchor = VfxAnchor.fixed(vec.add(0, yOffset, 0));
        } else if (unwrapped instanceof BlockPos bp) {
            anchor = VfxAnchor.fixed(Vec3.atCenterOf(bp).add(0, yOffset, 0));
        } else if (unwrapped instanceof Map<?, ?> m) {
            Vec3 v = parseVec3Object(m);
            if (v == null || !VfxSpec.isFiniteVec(v)) return null;
            anchor = VfxAnchor.fixed(v.add(0, yOffset, 0));
        } else {
            throw new IllegalArgumentException("VFX anchor must be an Entity, Vec3, BlockPos, or {x,y,z} map");
        }
        Object rawRef = Wrapper.unwrapped(opts.get("ref"));
        if (rawRef instanceof Entity refEntity && refEntity.level() == level && !refEntity.isRemoved()) {
            anchor = anchor.withRef(new VfxAnchor.RefPoint(
                    refEntity.position(),
                    Optional.of(new VfxAnchor.TrackedEntity(refEntity.getId(), refEntity.getUUID(),
                            refEntity.getBbHeight() * 0.5, true))));
        } else if (rawRef instanceof Vec3 refVec && VfxSpec.isFiniteVec(refVec)) {
            anchor = anchor.withRef(new VfxAnchor.RefPoint(refVec, Optional.empty()));
        } else if (rawRef instanceof BlockPos refBp) {
            anchor = anchor.withRef(new VfxAnchor.RefPoint(Vec3.atCenterOf(refBp), Optional.empty()));
        }
        return anchor;
    }

    static Map<String, Double> parseUniforms(@Nullable Map<String, ?> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        if (raw.size() > VfxPayloads.MAX_UNIFORMS) {
            throw new IllegalArgumentException("VFX uniforms exceed max count " + VfxPayloads.MAX_UNIFORMS);
        }
        var out = new LinkedHashMap<String, Double>(raw.size());
        for (var entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isEmpty() || key.length() > VfxPayloads.MAX_KEY_LENGTH) {
                throw new IllegalArgumentException("Invalid VFX uniform key: " + key);
            }
            Object val = Wrapper.unwrapped(entry.getValue());
            if (!(val instanceof Number n) || !Double.isFinite(n.doubleValue())) {
                throw new IllegalArgumentException("VFX uniform '" + key + "' must be a finite number");
            }
            out.put(key, n.doubleValue());
        }
        return out;
    }

    private static Optional<String> parseOptionalId(@Nullable Object raw) {
        Object unwrapped = Wrapper.unwrapped(raw);
        if (unwrapped == null) return Optional.empty();
        String s = unwrapped.toString().strip();
        if (s.isEmpty() || s.length() > VfxPayloads.MAX_ID_LENGTH) {
            throw new IllegalArgumentException("VFX id must be 1.." + VfxPayloads.MAX_ID_LENGTH + " chars");
        }
        return Optional.of(s);
    }

    private static Identifier parseResourceId(@Nullable Object raw, String field) {
        Object unwrapped = Wrapper.unwrapped(raw);
        if (unwrapped instanceof Identifier id) return id;
        if (unwrapped instanceof CharSequence cs) {
            Identifier parsed = Identifier.tryParse(cs.toString().strip());
            if (parsed != null) return parsed;
        }
        throw new IllegalArgumentException("Invalid resource Identifier for " + field + ": " + unwrapped);
    }

    private static VfxSpec.Billboard parseBillboard(@Nullable Object raw) {
        Object unwrapped = Wrapper.unwrapped(raw);
        if (unwrapped == null) return VfxSpec.Billboard.FULL;
        return switch (unwrapped.toString().strip().toLowerCase(Locale.ROOT)) {
            case "none" -> VfxSpec.Billboard.NONE;
            case "y" -> VfxSpec.Billboard.Y;
            default -> VfxSpec.Billboard.FULL;
        };
    }

    private static VfxSpec.DomeKind parseDomeKind(@Nullable Object raw, VfxSpec.DomeKind fallback) {
        Object unwrapped = Wrapper.unwrapped(raw);
        if (unwrapped == null) return fallback;
        return switch (unwrapped.toString().strip().toLowerCase(Locale.ROOT)) {
            case "sphere" -> VfxSpec.DomeKind.SPHERE;
            case "wall" -> VfxSpec.DomeKind.WALL;
            case "dome" -> VfxSpec.DomeKind.DOME;
            default -> fallback;
        };
    }

    private static AABB parseAabbMap(Map<?, ?> m) {
        double minX = mapDouble(m, "minX");
        double minY = mapDouble(m, "minY");
        double minZ = mapDouble(m, "minZ");
        double maxX = mapDouble(m, "maxX");
        double maxY = mapDouble(m, "maxY");
        double maxZ = mapDouble(m, "maxZ");
        if (maxX <= minX || maxY <= minY || maxZ <= minZ) {
            throw new IllegalArgumentException("AABB max coordinates must be greater than min coordinates");
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static double mapDouble(Map<?, ?> m, String key) {
        Object val = Wrapper.unwrapped(m.get(key));
        if (!(val instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException("Expected finite number for '" + key + "'");
        }
        return n.doubleValue();
    }

    private static List<BlockPos> parseBlockPosList(@Nullable Object raw) {
        var list = toList(raw);
        var out = new ArrayList<BlockPos>(list.size());
        for (Object item : list) {
            Object u = Wrapper.unwrapped(item);
            if (u instanceof BlockPos bp) {
                out.add(bp.immutable());
            } else if (u instanceof Map<?, ?> m) {
                out.add(BlockPos.containing(mapDouble(m, "x"), mapDouble(m, "y"), mapDouble(m, "z")));
            } else {
                throw new IllegalArgumentException("Expected BlockPos entry in block list, got " + u);
            }
        }
        return out;
    }

    static Map<String, Object> unwrapMap(@Nullable Map<String, ?> raw) {
        if (raw == null || raw.isEmpty()) return Map.of();
        var out = new LinkedHashMap<String, Object>(raw.size());
        for (var e : raw.entrySet()) {
            out.put(e.getKey(), Wrapper.unwrapped(e.getValue()));
        }
        return out;
    }

    private static Map<String, Object> castStringMap(Map<?, ?> raw) {
        var out = new LinkedHashMap<String, Object>(raw.size());
        for (var e : raw.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey().toString(), Wrapper.unwrapped(e.getValue()));
            }
        }
        return out;
    }

    private static Map<String, Object> asStringMap(@Nullable Object raw) {
        Object u = Wrapper.unwrapped(raw);
        if (u instanceof Map<?, ?> m) return castStringMap(m);
        throw new IllegalArgumentException("Expected option map object, got " + u);
    }

    private static List<Object> toList(@Nullable Object raw) {
        Object u = Wrapper.unwrapped(raw);
        if (u == null) return List.of();
        if (u instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        if (u instanceof Iterable<?> it) {
            var out = new ArrayList<>();
            it.forEach(out::add);
            return out;
        }
        if (u instanceof Object[] arr) {
            var out = new ArrayList<>(arr.length);
            Collections.addAll(out, arr);
            return out;
        }
        throw new IllegalArgumentException("Expected list/array, got " + u.getClass().getSimpleName());
    }

    private static @Nullable Vec3 parseVec3Object(@Nullable Object raw) {
        Object u = Wrapper.unwrapped(raw);
        if (u == null) return null;
        if (u instanceof Vec3 v) return v;
        if (u instanceof List<?> list && list.size() == 3) {
            return new Vec3(asDouble(list.get(0)), asDouble(list.get(1)), asDouble(list.get(2)));
        }
        if (u instanceof Object[] arr && arr.length == 3) {
            return new Vec3(asDouble(arr[0]), asDouble(arr[1]), asDouble(arr[2]));
        }
        if (u instanceof Map<?, ?> m) {
            return new Vec3(mapDouble(m, "x"), mapDouble(m, "y"), mapDouble(m, "z"));
        }
        return null;
    }

    private static Vec3 vec3Or(Map<String, ?> map, String key, Vec3 fallback) {
        Vec3 parsed = parseVec3Object(map.get(key));
        if (parsed == null) return fallback;
        if (!VfxSpec.isFiniteVec(parsed)) {
            throw new IllegalArgumentException("VFX vector option '" + key + "' must be finite");
        }
        return parsed;
    }

    private static double asDouble(@Nullable Object raw) {
        Object u = Wrapper.unwrapped(raw);
        if (u instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw new IllegalArgumentException("Expected finite number, got " + u);
    }

    private static double numberOr(Map<String, ?> map, String key, double fallback) {
        Object u = Wrapper.unwrapped(map.get(key));
        if (u == null) return fallback;
        if (u instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw new IllegalArgumentException("VFX option '" + key + "' must be a finite number");
    }

    private static int intOr(Map<String, ?> map, String key, int fallback) {
        Object u = Wrapper.unwrapped(map.get(key));
        if (u == null) return fallback;
        if (u instanceof Number n) {
            double v = n.doubleValue();
            if (Double.isFinite(v) && v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) {
                return (int) Math.round(v);
            }
        }
        throw new IllegalArgumentException("VFX option '" + key + "' must be an integer");
    }

    private static boolean boolOr(Map<String, ?> map, String key, boolean fallback) {
        Object u = Wrapper.unwrapped(map.get(key));
        if (u == null) return fallback;
        if (u instanceof Boolean b) return b;
        throw new IllegalArgumentException("VFX option '" + key + "' must be a boolean");
    }

    private static String stringOr(Map<String, ?> map, String key, String fallback) {
        Object u = Wrapper.unwrapped(map.get(key));
        return u == null ? fallback : u.toString().strip();
    }

    private static int colorOr(Map<String, ?> map, String key, int fallback) {
        Object u = Wrapper.unwrapped(map.get(key));
        if (u == null) return fallback;
        if (u instanceof Number n) return n.intValue() & 0xFFFFFF;
        if (u instanceof CharSequence cs) {
            String s = cs.toString().strip();
            if (s.startsWith("#")) s = s.substring(1);
            else if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
            try {
                return Integer.parseInt(s, 16) & 0xFFFFFF;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid hex color for '" + key + "': " + cs);
            }
        }
        throw new IllegalArgumentException("VFX color option '" + key + "' must be an int or hex string");
    }

    private record VfxExprVec(double x, double y, double z) {
        Vec3 toVec3() { return new Vec3(x, y, z); }
    }
}
