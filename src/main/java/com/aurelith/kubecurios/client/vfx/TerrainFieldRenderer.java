package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.aurelith.kubecurios.visual.vfx.VfxExpr;
import com.aurelith.kubecurios.visual.vfx.VfxSpec;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Generalized voxel exposed-surface projection engine unifying domains, telegraph zones,
 * and terrain-hugging radar waves (plus capped block/entity target highlights).
 */
public final class TerrainFieldRenderer {
    public static final int MAX_FACES = 12_000;
    private static final float NORMAL_OFFSET = 0.006F;
    private static final int REFRESH_INTERVAL_TICKS = 20;

    private TerrainFieldRenderer() {}

    public record ExposedFace(
            int bx, int by, int bz,
            Direction normal,
            float distXZ, float dist3D, float theta
    ) {}

    public static final class Cache {
        private final List<ExposedFace> faces = new ArrayList<>();
        private final List<BlockPos> matchedBlocks = new ArrayList<>();
        private final Set<BlockPos> spawnedHighlights = new HashSet<>();
        private final Set<Block> blockMatchSet = new HashSet<>();
        private final List<TagKey<Block>> blockTagList = new ArrayList<>();
        private boolean matchersParsed;
        private int lastRefreshTick = Integer.MIN_VALUE;
        private BlockPos lastOrigin = BlockPos.ZERO;

        public void refreshIfNeeded(ClientLevel level, Vec3 origin, VfxSpec.TerrainField spec, int currentTick) {
            BlockPos bpOrigin = BlockPos.containing(origin);
            if (currentTick - lastRefreshTick < REFRESH_INTERVAL_TICKS && bpOrigin.equals(lastOrigin) && !faces.isEmpty()) {
                return;
            }
            lastRefreshTick = currentTick;
            lastOrigin = bpOrigin;
            parseMatchers(spec);
            faces.clear();
            matchedBlocks.clear();

            float maxR = spec.bounds().maxRadius();
            int rx = (int) Math.ceil(maxR);
            int ry = Math.min(12, Math.max(4, (int) Math.ceil(maxR * 0.6)));
            int maxHlBlocks = spec.highlight().map(VfxSpec.TargetHighlight::maxBlocks).orElse(0);
            var mutable = new BlockPos.MutableBlockPos();
            var neighbor = new BlockPos.MutableBlockPos();

            int oy = bpOrigin.getY();
            for (int dy = -ry; dy <= ry; dy++) {
                int y = oy + dy;
                if (y < level.getMinY() || y >= level.getMaxY()) continue;
                for (int dx = -rx; dx <= rx; dx++) {
                    for (int dz = -rx; dz <= rx; dz++) {
                        double horizDist = Math.hypot(dx, dz);
                        double fullDist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (spec.bounds().shape() == VfxSpec.FieldShape.SPHERE) {
                            if (fullDist > maxR + 1.0) continue;
                        } else if (horizDist > maxR + 1.5 && Math.abs(dx) > maxR + 1.0 && Math.abs(dz) > maxR + 1.0) {
                            continue;
                        }
                        mutable.set(bpOrigin.getX() + dx, y, bpOrigin.getZ() + dz);
                        BlockState state = level.getBlockState(mutable);
                        if (state.isAir()) continue;

                        if (maxHlBlocks > 0 && matchedBlocks.size() < maxHlBlocks && matchesBlock(state)) {
                            matchedBlocks.add(mutable.immutable());
                        }
                        if (faces.size() >= MAX_FACES) continue;

                        for (Direction dir : Direction.values()) {
                            neighbor.setWithOffset(mutable, dir);
                            if (level.getBlockState(neighbor).isAir()) {
                                float fx = mutable.getX() + 0.5F + dir.getStepX() * 0.5F - (float) origin.x;
                                float fy = mutable.getY() + 0.5F + dir.getStepY() * 0.5F - (float) origin.y;
                                float fz = mutable.getZ() + 0.5F + dir.getStepZ() * 0.5F - (float) origin.z;
                                float dXZ = (float) Math.hypot(fx, fz);
                                float d3D = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
                                float theta = (float) Math.atan2(fz, fx);
                                faces.add(new ExposedFace(mutable.getX(), mutable.getY(), mutable.getZ(), dir, dXZ, d3D, theta));
                                if (faces.size() >= MAX_FACES) break;
                            }
                        }
                    }
                }
            }
        }

        private void parseMatchers(VfxSpec.TerrainField spec) {
            if (matchersParsed) return;
            matchersParsed = true;
            spec.highlight().ifPresent(hl -> {
                for (String raw : hl.blocks()) {
                    if (raw.startsWith("#")) {
                        Identifier id = Identifier.tryParse(raw.substring(1));
                        if (id != null) blockTagList.add(TagKey.create(Registries.BLOCK, id));
                    } else {
                        Identifier id = Identifier.tryParse(raw);
                        if (id != null) BuiltInRegistries.BLOCK.getOptional(id).ifPresent(blockMatchSet::add);
                    }
                }
            });
        }

        private boolean matchesBlock(BlockState state) {
            if (blockMatchSet.contains(state.getBlock())) return true;
            for (var tag : blockTagList) {
                if (state.is(tag)) return true;
            }
            return false;
        }
    }

    public static void render(ClientLevel level, VfxSpec.TerrainField spec, Cache cache,
                              Vec3 origin, Vec3 camPos, PoseStack pose, VfxPipelines.SubmitSink sink,
                              VfxExpr.EvalContext ctx, float fade, float progress01) {
        if (IrisCompat.isRenderingShadowPass() || fade <= 0.003F) {
            return;
        }
        var bounds = spec.bounds();
        var visual = spec.visual();
        float fieldAlpha = (float) Math.clamp(visual.alpha().eval(ctx), 0.0, 1.0) * fade;
        if (fieldAlpha <= 0.003F) return;

        boolean drawSurface = visual.style() != VfxSpec.FieldStyle.WIREFRAME && visual.fillAlpha() > 0.003F;
        boolean drawWire = visual.style() != VfxSpec.FieldStyle.SURFACE;
        boolean isWave = bounds.mode() == VfxSpec.FieldMode.WAVE;
        float waveRadius = isWave ? bounds.maxRadius() * progress01 : bounds.maxRadius();
        float band = visual.bandWidth();
        float yawRad = (float) Math.toRadians(bounds.yaw());
        float halfArcRad = (float) Math.toRadians(bounds.arcAngle() * 0.5F);
        boolean perFrameR = bounds.radiusExpr().isPerFrame();
        float frameR = perFrameR ? (float) Math.clamp(bounds.radiusExpr().eval(ctx), 0.1, bounds.maxRadius() * 1.2) : bounds.maxRadius();

        var renderType = VfxPipelines.translucent();
        float camX = (float) camPos.x;
        float camY = (float) camPos.y;
        float camZ = (float) camPos.z;

        sink.submit(pose, renderType, (transform, vc) -> {
            for (var face : cache.faces) {
                if (bounds.shape() == VfxSpec.FieldShape.SECTOR && !inSector(face.theta(), yawRad, halfArcRad)) {
                    continue;
                }
                float rLim = isWave
                        ? (perFrameR ? frameR : evalRadius(bounds.radiusExpr(), ctx, face.theta(), bounds.maxRadius())) * progress01
                        : (perFrameR ? frameR : evalRadius(bounds.radiusExpr(), ctx, face.theta(), bounds.maxRadius()));
                float d = metricDist(bounds.shape(), face, origin);
                if (d > rLim) continue;

                float edgeFactor;
                if (isWave) {
                    if (d < rLim - band) continue;
                    edgeFactor = Math.clamp(1.0F - (rLim - d) / band, 0.0F, 1.0F);
                } else {
                    edgeFactor = d >= rLim - Math.min(band, 1.0F) ? 1.0F : 0.0F;
                }

                if (drawSurface) {
                    float a = visual.fillAlpha() * fieldAlpha * (isWave ? 0.35F + 0.65F * edgeFactor : 1.0F);
                    int fillColor = edgeFactor > 0.6F ? visual.edgeColor() : visual.fillColor();
                    emitFace(transform, vc, face, camX, camY, camZ, VfxQuadEmitter.argb(fillColor, a));
                }
                if (drawWire && edgeFactor > 0.05F) {
                    float a = fieldAlpha * (isWave ? edgeFactor : 0.9F);
                    emitFaceBorder(transform, vc, face, camX, camY, camZ, visual.edgeWidth(),
                            visual.edgeColor(), a);
                }
            }

            if (visual.wallHeight() > 0.05F && bounds.shape() != VfxSpec.FieldShape.SPHERE) {
                float wallR = isWave ? waveRadius : frameR;
                emitCurtain(transform, vc, origin, camX, camY, camZ, wallR, visual.wallHeight(),
                        bounds.shape(), yawRad, halfArcRad, visual.edgeColor(), visual.fillAlpha() * fieldAlpha * 0.7F);
            }
        });

        // Target highlighting (blocks + entities) capped by highlight.maxBlocks.
        spec.highlight().ifPresent(hl -> {
            float hlRadius = isWave ? waveRadius : frameR;
            for (BlockPos bp : cache.matchedBlocks) {
                double d = Math.hypot(bp.getX() + 0.5 - origin.x, bp.getZ() + 0.5 - origin.z);
                if (d <= hlRadius && cache.spawnedHighlights.add(bp)) {
                    CurioVfxClient.spawnLocalBoxHighlight(bp, hl.color(), hl.durationTicks(), hl.throughWalls());
                }
            }
            if (hl.entities() != VfxSpec.EntityFilter.NONE) {
                AABB search = new AABB(origin, origin).inflate(hlRadius + 1.0);
                for (Entity e : level.getEntities((Entity) null, search, ent -> matchesEntity(ent, hl.entities()))) {
                    double d = Math.hypot(e.getX() - origin.x, e.getZ() - origin.z);
                    if (d <= hlRadius) {
                        BoxOutlineRenderer.renderSingleBox(pose, sink, e.getBoundingBox(), camPos,
                                hl.color(), 0xFFFFFF, 0.03F, 0.08F, hl.throughWalls(), fieldAlpha);
                    }
                }
            }
        });
    }

    private static boolean matchesEntity(Entity ent, VfxSpec.EntityFilter filter) {
        if (!ent.isAlive()) return false;
        return switch (filter) {
            case NONE -> false;
            case HOSTILE -> ent instanceof Enemy;
            case LIVING -> ent instanceof LivingEntity;
            case PLAYERS -> ent instanceof Player;
            case ALL -> true;
        };
    }

    private static float evalRadius(VfxExpr expr, VfxExpr.EvalContext ctx, float theta, float maxR) {
        ctx.theta = theta;
        return (float) Math.clamp(expr.eval(ctx), 0.1, maxR * 1.2);
    }

    private static float metricDist(VfxSpec.FieldShape shape, ExposedFace face, Vec3 origin) {
        float dx = Math.abs(face.bx() + 0.5F - (float) origin.x);
        float dz = Math.abs(face.bz() + 0.5F - (float) origin.z);
        return switch (shape) {
            case SPHERE -> face.dist3D();
            case DIAMOND -> dx + dz;
            case BOX -> Math.max(dx, dz);
            case CIRCLE, SECTOR -> face.distXZ();
        };
    }

    private static boolean inSector(float theta, float yawRad, float halfArcRad) {
        float diff = theta - yawRad;
        while (diff > Math.PI) diff -= (float) Math.TAU;
        while (diff < -Math.PI) diff += (float) Math.TAU;
        return Math.abs(diff) <= halfArcRad;
    }

    private static void emitFace(PoseStack.Pose pose, VertexConsumer vc, ExposedFace f,
                                 float camX, float camY, float camZ, int argb) {
        if ((argb >>> 24) == 0) return;
        float x0 = f.bx() - camX, y0 = f.by() - camY, z0 = f.bz() - camZ;
        float x1 = x0 + 1, y1 = y0 + 1, z1 = z0 + 1;
        float o = NORMAL_OFFSET;
        switch (f.normal()) {
            case UP -> VfxQuadEmitter.emitQuad(pose, vc, x0, y1 + o, z1, x1, y1 + o, z1, x1, y1 + o, z0, x0, y1 + o, z0, argb, 0, 1, 0);
            case DOWN -> VfxQuadEmitter.emitQuad(pose, vc, x0, y0 - o, z0, x1, y0 - o, z0, x1, y0 - o, z1, x0, y0 - o, z1, argb, 0, -1, 0);
            case NORTH -> VfxQuadEmitter.emitQuad(pose, vc, x0, y0, z0 - o, x0, y1, z0 - o, x1, y1, z0 - o, x1, y0, z0 - o, argb, 0, 0, -1);
            case SOUTH -> VfxQuadEmitter.emitQuad(pose, vc, x1, y0, z1 + o, x1, y1, z1 + o, x0, y1, z1 + o, x0, y0, z1 + o, argb, 0, 0, 1);
            case WEST -> VfxQuadEmitter.emitQuad(pose, vc, x0 - o, y0, z1, x0 - o, y1, z1, x0 - o, y1, z0, x0 - o, y0, z0, argb, -1, 0, 0);
            case EAST -> VfxQuadEmitter.emitQuad(pose, vc, x1 + o, y0, z0, x1 + o, y1, z0, x1 + o, y1, z1, x1 + o, y0, z1, argb, 1, 0, 0);
        }
    }

    private static void emitFaceBorder(PoseStack.Pose pose, VertexConsumer vc, ExposedFace f,
                                       float camX, float camY, float camZ, float width, int color, float alpha) {
        if (f.normal() != Direction.UP) return;
        float x0 = f.bx() - camX, y = f.by() + 1.0F + NORMAL_OFFSET - camY, z0 = f.bz() - camZ;
        float x1 = x0 + 1, z1 = z0 + 1;
        VfxQuadEmitter.emitGlowSegment(pose, vc, x0, y, z0, x1, y, z0, 0, 0, 0, width, width, color, color, 0xFFFFFF, alpha, alpha);
        VfxQuadEmitter.emitGlowSegment(pose, vc, x1, y, z0, x1, y, z1, 0, 0, 0, width, width, color, color, 0xFFFFFF, alpha, alpha);
        VfxQuadEmitter.emitGlowSegment(pose, vc, x1, y, z1, x0, y, z1, 0, 0, 0, width, width, color, color, 0xFFFFFF, alpha, alpha);
        VfxQuadEmitter.emitGlowSegment(pose, vc, x0, y, z1, x0, y, z0, 0, 0, 0, width, width, color, color, 0xFFFFFF, alpha, alpha);
    }

    private static void emitCurtain(PoseStack.Pose pose, VertexConsumer vc, Vec3 origin,
                                    float camX, float camY, float camZ, float radius, float height,
                                    VfxSpec.FieldShape shape, float yawRad, float halfArcRad,
                                    int color, float alpha) {
        int segs = 48;
        int bottomArgb = VfxQuadEmitter.argb(color, alpha);
        int topArgb = VfxQuadEmitter.argb(color, 0.0F);
        float oy = (float) origin.y - camY;
        float ox = (float) origin.x - camX;
        float oz = (float) origin.z - camZ;
        for (int i = 0; i < segs; i++) {
            float a0 = shape == VfxSpec.FieldShape.SECTOR ? yawRad - halfArcRad + (2 * halfArcRad) * i / segs : (float) (i * Math.TAU / segs);
            float a1 = shape == VfxSpec.FieldShape.SECTOR ? yawRad - halfArcRad + (2 * halfArcRad) * (i + 1) / segs : (float) ((i + 1) * Math.TAU / segs);
            float x0 = ox + (float) Math.cos(a0) * radius;
            float z0 = oz + (float) Math.sin(a0) * radius;
            float x1 = ox + (float) Math.cos(a1) * radius;
            float z1 = oz + (float) Math.sin(a1) * radius;
            VfxQuadEmitter.vertex(pose, vc, x0, oy, z0, 0, 0, bottomArgb, 0, 1, 0);
            VfxQuadEmitter.vertex(pose, vc, x1, oy, z1, 1, 0, bottomArgb, 0, 1, 0);
            VfxQuadEmitter.vertex(pose, vc, x1, oy + height, z1, 1, 1, topArgb, 0, 1, 0);
            VfxQuadEmitter.vertex(pose, vc, x0, oy + height, z0, 0, 1, topArgb, 0, 1, 0);
        }
    }
}
