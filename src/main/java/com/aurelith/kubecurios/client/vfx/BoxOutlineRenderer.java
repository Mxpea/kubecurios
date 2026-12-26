package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.aurelith.kubecurios.visual.vfx.VfxSpec;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Renders block / batch-block / custom AABB wireframes and optional translucent fills
 * using camera-facing quad ribbons (never GL_LINES or DEBUG_* pipelines).
 */
public final class BoxOutlineRenderer {
    private static final double EXPAND = 0.004;

    private BoxOutlineRenderer() {}

    public static void render(VfxSpec.BoxOutline spec, PoseStack pose, VfxPipelines.SubmitSink sink,
                              Vec3 camPos, float alpha01) {
        if (IrisCompat.isRenderingShadowPass() || alpha01 <= 0.003F) {
            return;
        }
        var renderType = spec.throughWalls() ? VfxPipelines.throughWall() : VfxPipelines.translucent();
        float camX = (float) camPos.x;
        float camY = (float) camPos.y;
        float camZ = (float) camPos.z;

        sink.submit(pose, renderType, (transform, vc) -> {
            for (BlockPos bp : spec.blocks()) {
                drawBox(transform, vc,
                        bp.getX() - EXPAND - camX, bp.getY() - EXPAND - camY, bp.getZ() - EXPAND - camZ,
                        bp.getX() + 1.0 + EXPAND - camX, bp.getY() + 1.0 + EXPAND - camY, bp.getZ() + 1.0 + EXPAND - camZ,
                        spec.color(), spec.coreColor(), spec.lineWidth(), spec.fillColor(), spec.fillAlpha(), alpha01);
            }
            spec.customBox().ifPresent(box ->
                    drawBox(transform, vc,
                            box.minX - EXPAND - camX, box.minY - EXPAND - camY, box.minZ - EXPAND - camZ,
                            box.maxX + EXPAND - camX, box.maxY + EXPAND - camY, box.maxZ + EXPAND - camZ,
                            spec.color(), spec.coreColor(), spec.lineWidth(), spec.fillColor(), spec.fillAlpha(), alpha01));
        });
    }

    public static void renderSingleBox(PoseStack pose, VfxPipelines.SubmitSink sink, AABB box, Vec3 camPos,
                                       int color, int coreColor, float lineWidth, float fillAlpha,
                                       boolean throughWalls, float alpha01) {
        if (IrisCompat.isRenderingShadowPass() || alpha01 <= 0.003F) {
            return;
        }
        var renderType = throughWalls ? VfxPipelines.throughWall() : VfxPipelines.translucent();
        double x0 = box.minX - EXPAND - camPos.x, y0 = box.minY - EXPAND - camPos.y, z0 = box.minZ - EXPAND - camPos.z;
        double x1 = box.maxX + EXPAND - camPos.x, y1 = box.maxY + EXPAND - camPos.y, z1 = box.maxZ + EXPAND - camPos.z;
        sink.submit(pose, renderType, (transform, vc) ->
                drawBox(transform, vc, x0, y0, z0, x1, y1, z1, color, coreColor, lineWidth, color, fillAlpha, alpha01));
    }

    public static void drawBox(PoseStack.Pose pose, VertexConsumer vc,
                               double dx0, double dy0, double dz0,
                               double dx1, double dy1, double dz1,
                               int color, int coreColor, float lineWidth,
                               int fillColor, float fillAlpha, float alpha01) {
        float x0 = (float) dx0, y0 = (float) dy0, z0 = (float) dz0;
        float x1 = (float) dx1, y1 = (float) dy1, z1 = (float) dz1;

        if (fillAlpha > 0.003F) {
            int fArgb = VfxQuadEmitter.argb(fillColor, fillAlpha * alpha01);
            // Bottom / Top / North / South / West / East
            VfxQuadEmitter.emitQuad(pose, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, fArgb, 0, -1, 0);
            VfxQuadEmitter.emitQuad(pose, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, fArgb, 0, 1, 0);
            VfxQuadEmitter.emitQuad(pose, vc, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, fArgb, 0, 0, -1);
            VfxQuadEmitter.emitQuad(pose, vc, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1, fArgb, 0, 0, 1);
            VfxQuadEmitter.emitQuad(pose, vc, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, fArgb, -1, 0, 0);
            VfxQuadEmitter.emitQuad(pose, vc, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, fArgb, 1, 0, 0);
        }

        // Camera is at local origin (0, 0, 0) since vertices are camera-relative.
        edge(pose, vc, x0, y0, z0, x1, y0, z0, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x1, y0, z0, x1, y0, z1, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x1, y0, z1, x0, y0, z1, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x0, y0, z1, x0, y0, z0, lineWidth, color, coreColor, alpha01);

        edge(pose, vc, x0, y1, z0, x1, y1, z0, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x1, y1, z0, x1, y1, z1, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x1, y1, z1, x0, y1, z1, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x0, y1, z1, x0, y1, z0, lineWidth, color, coreColor, alpha01);

        edge(pose, vc, x0, y0, z0, x0, y1, z0, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x1, y0, z0, x1, y1, z0, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x1, y0, z1, x1, y1, z1, lineWidth, color, coreColor, alpha01);
        edge(pose, vc, x0, y0, z1, x0, y1, z1, lineWidth, color, coreColor, alpha01);
    }

    private static void edge(PoseStack.Pose pose, VertexConsumer vc,
                             float ax, float ay, float az,
                             float bx, float by, float bz,
                             float width, int color, int coreColor, float alpha01) {
        VfxQuadEmitter.emitGlowSegment(pose, vc, ax, ay, az, bx, by, bz,
                0, 0, 0, width, width, color, color, coreColor, alpha01, alpha01);
    }
}
