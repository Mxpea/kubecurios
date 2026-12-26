package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.aurelith.kubecurios.visual.vfx.VfxExpr;
import com.aurelith.kubecurios.visual.vfx.VfxSpec;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.List;
import java.util.function.IntFunction;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Renders all 8 unified {@link VfxSpec.GeometryLayer} types in either world-space or bone-local space.
 */
public final class ParametricGeometryRenderer {
    private static final int MAX_BUF = 257;
    private static final float[] PX = new float[MAX_BUF];
    private static final float[] PY = new float[MAX_BUF];
    private static final float[] PZ = new float[MAX_BUF];
    private static final float[] PW = new float[MAX_BUF];
    private static final float[] PA = new float[MAX_BUF];
    private static final int[] PC = new int[MAX_BUF];
    private static final Matrix4f INV_MAT = new Matrix4f();
    private static final Vector3f CAM_LOCAL = new Vector3f();
    private static final Vector3f TMP_VEC = new Vector3f();
    private static final Quaternionf TMP_QUAT = new Quaternionf();

    private ParametricGeometryRenderer() {}

    /** Ring buffer for real-motion {@code trail} layers. */
    public static final class TrailBuffer {
        private final float[] xs = new float[VfxSpec.MAX_TRAIL_LENGTH];
        private final float[] ys = new float[VfxSpec.MAX_TRAIL_LENGTH];
        private final float[] zs = new float[VfxSpec.MAX_TRAIL_LENGTH];
        private int head;
        private int count;
        private boolean initialized;
        private double lastX, lastY, lastZ;

        public void sample(double wx, double wy, double wz, int maxLen, float minSpeed) {
            int cap = Math.clamp(maxLen, 2, VfxSpec.MAX_TRAIL_LENGTH);
            if (!initialized) {
                push(wx, wy, wz, cap);
                initialized = true;
                return;
            }
            double dx = wx - lastX, dy = wy - lastY, dz = wz - lastZ;
            if (dx * dx + dy * dy + dz * dz >= minSpeed * minSpeed) {
                push(wx, wy, wz, cap);
            }
        }

        private void push(double x, double y, double z, int cap) {
            head = (head + 1) % VfxSpec.MAX_TRAIL_LENGTH;
            xs[head] = (float) x;
            ys[head] = (float) y;
            zs[head] = (float) z;
            lastX = x;
            lastY = y;
            lastZ = z;
            if (count < cap) count++;
            else if (count > cap) count = cap;
        }

        public int size() { return count; }

        public void getWorld(int ageIndex, Vector3f out) {
            int idx = (head - ageIndex + VfxSpec.MAX_TRAIL_LENGTH) % VfxSpec.MAX_TRAIL_LENGTH;
            out.set(xs[idx], ys[idx], zs[idx]);
        }

        public void clear() {
            head = 0;
            count = 0;
            initialized = false;
        }
    }

    public static void renderLayers(List<VfxSpec.GeometryLayer> layers, PoseStack pose, VfxPipelines.SubmitSink sink,
                                    VfxExpr.EvalContext ctx, float fade, Vec3 camWorldPos, Vec3 anchorWorldPos,
                                    @Nullable IntFunction<TrailBuffer> trailProvider, @Nullable Quaternionf camRot) {
        if (IrisCompat.isRenderingShadowPass() || fade <= 0.002F) {
            return;
        }
        double baseT = ctx.t;
        for (int layerIdx = 0; layerIdx < layers.size(); layerIdx++) {
            var layer = layers.get(layerIdx);
            resetPerVertex(ctx, baseT);

            var style = layer.style();
            float scale = (float) style.scale().eval(ctx);
            if (!Float.isFinite(scale) || scale <= 0.0001F) continue;
            float baseAlpha = (float) Math.clamp(style.alpha().eval(ctx), 0.0, 1.0) * fade;
            if (baseAlpha <= 0.003F && style.alpha().isPerFrame()) continue;

            if (layer instanceof VfxSpec.Trail trail) {
                TrailBuffer buf = trailProvider != null ? trailProvider.apply(layerIdx) : null;
                if (buf != null && buf.size() >= 2) {
                    renderWorldTrail(trail, buf, pose, sink, ctx, fade, camWorldPos, anchorWorldPos);
                }
                continue;
            }

            pose.pushPose();
            try {
                pose.translate(style.offset().x, style.offset().y, style.offset().z);
                if (style.rot().x != 0) pose.mulPose(Axis.XP.rotationDegrees((float) style.rot().x));
                if (style.rot().y != 0) pose.mulPose(Axis.YP.rotationDegrees((float) style.rot().y));
                if (style.rot().z != 0) pose.mulPose(Axis.ZP.rotationDegrees((float) style.rot().z));
                pose.scale(scale, scale, scale);

                // pose.last().pose() maps local space to camera-relative space (camera at origin).
                Vector3f camLocal = computeCamLocal(pose.last().pose());
                var renderType = style.emissive() ? VfxPipelines.additive() : VfxPipelines.translucent();

                switch (layer) {
                    case VfxSpec.Ring ring -> {
                        float cx = camLocal.x, cy = camLocal.y, cz = camLocal.z;
                        sink.submit(pose, renderType, (transform, vc) -> {
                            resetPerVertex(ctx, baseT);
                            renderRing(ring, transform, vc, ctx, fade, cx, cy, cz);
                        });
                    }
                    case VfxSpec.Polygon poly -> {
                        float cx = camLocal.x, cy = camLocal.y, cz = camLocal.z;
                        sink.submit(pose, renderType, (transform, vc) -> {
                            resetPerVertex(ctx, baseT);
                            renderPolygon(poly, transform, vc, ctx, fade, cx, cy, cz);
                        });
                    }
                    case VfxSpec.Curve curve -> {
                        float cx = camLocal.x, cy = camLocal.y, cz = camLocal.z;
                        sink.submit(pose, renderType, (transform, vc) -> {
                            resetPerVertex(ctx, baseT);
                            renderCurve(curve, transform, vc, ctx, fade, cx, cy, cz);
                        });
                    }
                    case VfxSpec.Dome dome -> {
                        float cx = camLocal.x, cy = camLocal.y, cz = camLocal.z;
                        sink.submit(pose, renderType, (transform, vc) -> {
                            resetPerVertex(ctx, baseT);
                            renderDome(dome, transform, vc, ctx, fade, cx, cy, cz);
                        });
                    }
                    case VfxSpec.OrbitTrail orbit -> {
                        float cx = camLocal.x, cy = camLocal.y, cz = camLocal.z;
                        sink.submit(pose, renderType, (transform, vc) -> {
                            resetPerVertex(ctx, baseT);
                            renderOrbitTrail(orbit, transform, vc, ctx, fade, cx, cy, cz);
                        });
                    }
                    case VfxSpec.Quad quad -> renderQuad(quad, pose, sink, ctx, fade, camRot);
                    case VfxSpec.Glb glb -> renderGlb(glb, pose, sink, ctx, fade);
                    case VfxSpec.Trail ignored -> {}
                }
            } finally {
                pose.popPose();
            }
        }
        resetPerVertex(ctx, baseT);
    }

    private static void resetPerVertex(VfxExpr.EvalContext ctx, double baseT) {
        ctx.t = baseT;
        ctx.u = 0.0;
        ctx.theta = 0.0;
        ctx.lag = 0.0;
        ctx.i = 0.0;
        ctx.count = 0.0;
    }

    private static Vector3f computeCamLocal(Matrix4f modelMat) {
        INV_MAT.set(modelMat).invert();
        return INV_MAT.transformPosition(0.0F, 0.0F, 0.0F, CAM_LOCAL);
    }

    private static void renderRing(VfxSpec.Ring ring, PoseStack.Pose pose, VertexConsumer vc,
                                   VfxExpr.EvalContext ctx, float fade, float camX, float camY, float camZ) {
        resetPerVertex(ctx, ctx.t);
        var style = ring.style();
        int n = Math.clamp(ring.samples(), 3, VfxSpec.MAX_RING_SAMPLES);
        float radius = (float) ring.radius().eval(ctx);
        if (radius <= 0.001F) return;
        float spin = (float) ring.spin().eval(ctx);
        float arcStart = ring.arcStart();
        float arcSpan = ring.arcEnd() - arcStart;
        boolean fullCircle = Math.abs(Math.abs(arcSpan) - Math.TAU) < 0.01;
        float frameW = style.width().isPerFrame() ? (float) style.width().eval(ctx) : 0;
        float frameA = style.alpha().isPerFrame() ? (float) Math.clamp(style.alpha().eval(ctx), 0, 1) * fade : 0;
        double frameH = style.hue().isPerFrame() ? style.hue().eval(ctx) : -1;
        double frameM = style.colorMix().isPerFrame() ? style.colorMix().eval(ctx) : 0;

        int pts = fullCircle ? n + 1 : n + 1;
        for (int k = 0; k < pts; k++) {
            float u = k / (float) n;
            float angle = spin + arcStart + arcSpan * u;
            ctx.u = u;
            ctx.theta = angle;
            float r = ring.radius().isPerFrame() ? radius : (float) ring.radius().eval(ctx);
            PX[k] = (float) Math.cos(angle) * r;
            PY[k] = 0.0F;
            PZ[k] = (float) Math.sin(angle) * r;
            PW[k] = Math.max(0.002F, style.width().isPerFrame() ? frameW : (float) style.width().eval(ctx));
            PA[k] = style.alpha().isPerFrame() ? frameA : (float) Math.clamp(style.alpha().eval(ctx), 0, 1) * fade;
            double h = style.hue().isPerFrame() ? frameH : style.hue().eval(ctx);
            double m = style.colorMix().isPerFrame() ? frameM : style.colorMix().eval(ctx);
            PC[k] = VfxQuadEmitter.resolveColor(style.color(), h, m, style.coreColor());
        }
        emitPolyline(pose, vc, pts, false, camX, camY, camZ, style.coreColor());
    }

    private static void renderPolygon(VfxSpec.Polygon poly, PoseStack.Pose pose, VertexConsumer vc,
                                      VfxExpr.EvalContext ctx, float fade, float camX, float camY, float camZ) {
        resetPerVertex(ctx, ctx.t);
        var style = poly.style();
        int points = poly.points();
        int step = poly.step();
        float radius = (float) poly.radius().eval(ctx);
        float spin = (float) poly.spin().eval(ctx);
        float width = Math.max(0.002F, (float) style.width().eval(ctx));
        float alpha = (float) Math.clamp(style.alpha().eval(ctx), 0, 1) * fade;
        int color = VfxQuadEmitter.resolveColor(style.color(), style.hue().eval(ctx), style.colorMix().eval(ctx), style.coreColor());
        if (radius <= 0.001F || alpha <= 0.002F) return;

        for (int k = 0; k < points; k++) {
            int idxA = k;
            int idxB = (k + step) % points;
            double a0 = spin + idxA * Math.TAU / points;
            double a1 = spin + idxB * Math.TAU / points;
            VfxQuadEmitter.emitGlowSegment(pose, vc,
                    (float) Math.cos(a0) * radius, 0, (float) Math.sin(a0) * radius,
                    (float) Math.cos(a1) * radius, 0, (float) Math.sin(a1) * radius,
                    camX, camY, camZ, width, width, color, color, style.coreColor(), alpha, alpha);
        }
    }

    private static void renderCurve(VfxSpec.Curve curve, PoseStack.Pose pose, VertexConsumer vc,
                                    VfxExpr.EvalContext ctx, float fade, float camX, float camY, float camZ) {
        resetPerVertex(ctx, ctx.t);
        var style = curve.style();
        int n = Math.clamp(curve.samples(), 2, VfxSpec.MAX_CURVE_SAMPLES);
        float frameW = style.width().isPerFrame() ? (float) style.width().eval(ctx) : 0;
        float frameA = style.alpha().isPerFrame() ? (float) Math.clamp(style.alpha().eval(ctx), 0, 1) * fade : 0;
        double frameH = style.hue().isPerFrame() ? style.hue().eval(ctx) : -1;
        double frameM = style.colorMix().isPerFrame() ? style.colorMix().eval(ctx) : 0;

        int pts = curve.closed() ? n : n + 1;
        if (pts > MAX_BUF) pts = MAX_BUF;
        for (int k = 0; k < pts; k++) {
            float u = curve.closed() ? k / (float) pts : k / (float) (pts - 1);
            double theta = u * Math.TAU;
            ctx.u = u;
            ctx.theta = theta;
            if (curve.polar()) {
                double r = curve.a().eval(ctx);
                PX[k] = (float) (Math.cos(theta) * r);
                PY[k] = 0.0F;
                PZ[k] = (float) (Math.sin(theta) * r);
            } else {
                PX[k] = (float) curve.a().eval(ctx);
                PY[k] = (float) curve.b().eval(ctx);
                PZ[k] = (float) curve.c().eval(ctx);
            }
            PW[k] = Math.max(0.002F, style.width().isPerFrame() ? frameW : (float) style.width().eval(ctx));
            PA[k] = style.alpha().isPerFrame() ? frameA : (float) Math.clamp(style.alpha().eval(ctx), 0, 1) * fade;
            double h = style.hue().isPerFrame() ? frameH : style.hue().eval(ctx);
            double m = style.colorMix().isPerFrame() ? frameM : style.colorMix().eval(ctx);
            PC[k] = VfxQuadEmitter.resolveColor(style.color(), h, m, style.coreColor());
        }
        emitPolyline(pose, vc, pts, curve.closed(), camX, camY, camZ, style.coreColor());
    }

    private static void renderDome(VfxSpec.Dome dome, PoseStack.Pose pose, VertexConsumer vc,
                                   VfxExpr.EvalContext ctx, float fade, float camX, float camY, float camZ) {
        resetPerVertex(ctx, ctx.t);
        var style = dome.style();
        float r = (float) dome.radius().eval(ctx);
        float h = (float) dome.height().eval(ctx);
        if (r <= 0.001F) return;
        float alpha = (float) Math.clamp(style.alpha().eval(ctx), 0, 1) * fade;
        float width = Math.max(0.002F, (float) style.width().eval(ctx));
        int color = VfxQuadEmitter.resolveColor(style.color(), style.hue().eval(ctx), style.colorMix().eval(ctx), style.coreColor());
        int rings = dome.rings();
        int segs = dome.segments();
        float fillA = dome.fillAlpha() * alpha;
        int fillArgb = VfxQuadEmitter.argb(color, fillA);

        for (int ri = 0; ri < rings; ri++) {
            float v0 = ri / (float) rings;
            float v1 = (ri + 1) / (float) rings;
            for (int si = 0; si < segs; si++) {
                float u0 = si / (float) segs;
                float u1 = (si + 1) / (float) segs;
                float x00 = domeX(dome.kind(), r, u0, v0), y00 = domeY(dome.kind(), r, h, v0), z00 = domeZ(dome.kind(), r, u0, v0);
                float x10 = domeX(dome.kind(), r, u1, v0), y10 = domeY(dome.kind(), r, h, v0), z10 = domeZ(dome.kind(), r, u1, v0);
                float x11 = domeX(dome.kind(), r, u1, v1), y11 = domeY(dome.kind(), r, h, v1), z11 = domeZ(dome.kind(), r, u1, v1);
                float x01 = domeX(dome.kind(), r, u0, v1), y01 = domeY(dome.kind(), r, h, v1), z01 = domeZ(dome.kind(), r, u0, v1);
                if (fillA > 0.003F) {
                    VfxQuadEmitter.emitQuad(pose, vc, x00, y00, z00, x10, y10, z10, x11, y11, z11, x01, y01, z01,
                            fillArgb, 0, 1, 0);
                }
                if (dome.wireframe() && alpha > 0.003F) {
                    VfxQuadEmitter.emitGlowSegment(pose, vc, x00, y00, z00, x10, y10, z10,
                            camX, camY, camZ, width, width, color, color, style.coreColor(), alpha, alpha);
                    VfxQuadEmitter.emitGlowSegment(pose, vc, x00, y00, z00, x01, y01, z01,
                            camX, camY, camZ, width, width, color, color, style.coreColor(), alpha, alpha);
                }
            }
        }
    }

    private static float domeX(VfxSpec.DomeKind kind, float r, float u, float v) {
        double phi = u * Math.TAU;
        if (kind == VfxSpec.DomeKind.WALL) return (float) Math.cos(phi) * r;
        double lat = kind == VfxSpec.DomeKind.DOME ? v * (Math.PI * 0.5) : (v - 0.5) * Math.PI;
        return (float) (Math.cos(lat) * Math.cos(phi) * r);
    }

    private static float domeY(VfxSpec.DomeKind kind, float r, float h, float v) {
        if (kind == VfxSpec.DomeKind.WALL) return v * h;
        double lat = kind == VfxSpec.DomeKind.DOME ? v * (Math.PI * 0.5) : (v - 0.5) * Math.PI;
        return (float) (Math.sin(lat) * r);
    }

    private static float domeZ(VfxSpec.DomeKind kind, float r, float u, float v) {
        double phi = u * Math.TAU;
        if (kind == VfxSpec.DomeKind.WALL) return (float) Math.sin(phi) * r;
        double lat = kind == VfxSpec.DomeKind.DOME ? v * (Math.PI * 0.5) : (v - 0.5) * Math.PI;
        return (float) (Math.cos(lat) * Math.sin(phi) * r);
    }

    private static void renderOrbitTrail(VfxSpec.OrbitTrail orbit, PoseStack.Pose pose, VertexConsumer vc,
                                         VfxExpr.EvalContext ctx, float fade, float camX, float camY, float camZ) {
        resetPerVertex(ctx, ctx.t);
        var style = orbit.style();
        int count = orbit.count();
        int samples = orbit.samples();
        float exposure = orbit.exposure();
        double baseT = ctx.t;
        ctx.count = count;

        for (int inst = 0; inst < count; inst++) {
            ctx.i = inst;
            for (int k = 0; k < samples; k++) {
                float lag = k / (float) (samples - 1);
                ctx.lag = lag;
                ctx.u = 1.0 - lag;
                ctx.t = baseT - lag * exposure;
                if (orbit.cartesian()) {
                    PX[k] = (float) orbit.p1().eval(ctx);
                    PY[k] = (float) orbit.p2().eval(ctx);
                    PZ[k] = (float) orbit.p3().eval(ctx);
                } else {
                    double r = orbit.p1().eval(ctx);
                    double ang = orbit.p2().eval(ctx);
                    double tx = orbit.p3().eval(ctx);
                    double ty = orbit.p4().eval(ctx);
                    double tz = orbit.p5().eval(ctx);
                    TMP_VEC.set((float) (Math.cos(ang) * r), 0.0F, (float) (Math.sin(ang) * r));
                    TMP_QUAT.identity().rotateXYZ((float) tx, (float) ty, (float) tz);
                    TMP_VEC.rotate(TMP_QUAT);
                    PX[k] = TMP_VEC.x;
                    PY[k] = TMP_VEC.y;
                    PZ[k] = TMP_VEC.z;
                }
                PW[k] = Math.max(0.002F, (float) style.width().eval(ctx));
                PA[k] = (float) Math.clamp(style.alpha().eval(ctx), 0.0, 1.0) * fade * (1.0F - lag * 0.92F);
                PC[k] = VfxQuadEmitter.resolveColor(style.color(), style.hue().eval(ctx), style.colorMix().eval(ctx), style.coreColor());
            }
            emitPolyline(pose, vc, samples, false, camX, camY, camZ, style.coreColor());
        }
        ctx.t = baseT;
    }

    private static void renderWorldTrail(VfxSpec.Trail trail, TrailBuffer buf, PoseStack pose, VfxPipelines.SubmitSink sink,
                                         VfxExpr.EvalContext ctx, float fade, Vec3 camWorldPos, Vec3 anchorWorldPos) {
        resetPerVertex(ctx, ctx.t);
        var style = trail.style();
        int n = Math.min(buf.size(), trail.length());
        if (n < 2) return;
        var renderType = style.emissive() ? VfxPipelines.additive() : VfxPipelines.translucent();
        final double baseT = ctx.t;

        sink.submit(pose, renderType, (transform, vc) -> {
            resetPerVertex(ctx, baseT);
            INV_MAT.set(transform.pose()).invert();
            INV_MAT.transformPosition(0.0F, 0.0F, 0.0F, CAM_LOCAL);
            for (int k = 0; k < n; k++) {
                float lag = k / (float) (n - 1);
                ctx.lag = lag;
                ctx.u = 1.0 - lag;
                buf.getWorld(k, TMP_VEC);
                INV_MAT.transformPosition(
                        TMP_VEC.x - (float) camWorldPos.x,
                        TMP_VEC.y - (float) camWorldPos.y,
                        TMP_VEC.z - (float) camWorldPos.z,
                        TMP_VEC);
                PX[k] = TMP_VEC.x;
                PY[k] = TMP_VEC.y;
                PZ[k] = TMP_VEC.z;
                PW[k] = Math.max(0.002F, (float) style.width().eval(ctx));
                PA[k] = (float) Math.clamp(style.alpha().eval(ctx), 0.0, 1.0) * fade * (1.0F - lag * 0.92F);
                PC[k] = VfxQuadEmitter.resolveColor(style.color(), style.hue().eval(ctx), style.colorMix().eval(ctx), style.coreColor());
            }
            emitPolyline(transform, vc, n, false, CAM_LOCAL.x, CAM_LOCAL.y, CAM_LOCAL.z, style.coreColor());
        });
    }

    private static void renderQuad(VfxSpec.Quad quad, PoseStack pose, VfxPipelines.SubmitSink sink,
                                   VfxExpr.EvalContext ctx, float fade, @Nullable Quaternionf camRot) {
        var style = quad.style();
        float size = (float) quad.size().eval(ctx);
        float alpha = (float) Math.clamp(style.alpha().eval(ctx), 0.0, 1.0) * fade;
        if (style.emissive()) {
            alpha *= IrisCompat.emissiveCoreScale();
        }
        if (size <= 0.001F || alpha <= 0.003F) return;
        float spin = (float) quad.spin().eval(ctx);
        int rgb = VfxQuadEmitter.resolveColor(style.color(), style.hue().eval(ctx), style.colorMix().eval(ctx), style.coreColor());
        int argb = VfxQuadEmitter.argb(rgb, alpha);
        var renderType = style.emissive() ? VfxPipelines.additive(quad.texture()) : VfxPipelines.translucent(quad.texture());
        float half = size * 0.5F;

        if ((quad.billboard() == VfxSpec.Billboard.FULL || quad.billboard() == VfxSpec.Billboard.Y) && camRot != null) {
            Vector3f trans = pose.last().pose().getTranslation(new Vector3f());
            Vector3f sc = pose.last().pose().getScale(new Vector3f());
            PoseStack bbPose = new PoseStack();
            bbPose.translate(trans.x, trans.y, trans.z);
            if (quad.billboard() == VfxSpec.Billboard.FULL) {
                bbPose.mulPose(camRot);
            } else {
                Vector3f back = new Vector3f(0.0F, 0.0F, 1.0F).rotate(camRot);
                if (back.x * back.x + back.z * back.z <= 1.0e-6F) {
                    back.set(0.0F, 1.0F, 0.0F).rotate(camRot);
                }
                float yaw = (float) Math.atan2(back.x, back.z);
                bbPose.mulPose(Axis.YP.rotation(yaw));
            }
            if (spin != 0.0F) {
                bbPose.mulPose(Axis.ZP.rotation(spin));
            }
            bbPose.scale(sc.x, sc.y, sc.z);
            sink.submit(bbPose, renderType, (transform, vc) ->
                    VfxQuadEmitter.emitQuad(transform, vc, -half, -half, 0, half, -half, 0, half, half, 0, -half, half, 0,
                            argb, 0, 0, 1));
            return;
        }

        pose.pushPose();
        try {
            if (spin != 0.0F) {
                pose.mulPose(Axis.ZP.rotation(spin));
            }
            sink.submit(pose, renderType, (transform, vc) ->
                    VfxQuadEmitter.emitQuad(transform, vc, -half, -half, 0, half, -half, 0, half, half, 0, -half, half, 0,
                            argb, 0, 0, 1));
        } finally {
            pose.popPose();
        }
    }

    private static void renderGlb(VfxSpec.Glb glb, PoseStack pose, VfxPipelines.SubmitSink sink,
                                  VfxExpr.EvalContext ctx, float fade) {
        var style = glb.style();
        float alpha = (float) Math.clamp(style.alpha().eval(ctx), 0.0, 1.0) * fade;
        if (style.emissive()) {
            alpha *= IrisCompat.emissiveCoreScale();
        }
        if (alpha <= 0.003F) return;
        float rx = (float) glb.rotX().eval(ctx);
        float ry = (float) glb.rotY().eval(ctx);
        float rz = (float) glb.rotZ().eval(ctx);
        int rgb = VfxQuadEmitter.resolveColor(style.color(), style.hue().eval(ctx), style.colorMix().eval(ctx), style.coreColor());

        pose.pushPose();
        try {
            if (rx != 0) pose.mulPose(Axis.XP.rotationDegrees(rx));
            if (ry != 0) pose.mulPose(Axis.YP.rotationDegrees(ry));
            if (rz != 0) pose.mulPose(Axis.ZP.rotationDegrees(rz));
            GlbModelLoader.render(glb.model(), pose, sink, rgb, alpha, style.emissive());
        } finally {
            pose.popPose();
        }
    }

    private static void emitPolyline(PoseStack.Pose pose, VertexConsumer vc, int count, boolean closed,
                                     float camX, float camY, float camZ, int coreColor) {
        int segs = closed ? count : count - 1;
        for (int k = 0; k < segs; k++) {
            int next = (k + 1) % count;
            if (PA[k] <= 0.002F && PA[next] <= 0.002F) continue;
            VfxQuadEmitter.emitGlowSegment(pose, vc,
                    PX[k], PY[k], PZ[k],
                    PX[next], PY[next], PZ[next],
                    camX, camY, camZ,
                    PW[k], PW[next],
                    PC[k], PC[next],
                    coreColor,
                    PA[k], PA[next]);
        }
    }
}
