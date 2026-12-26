package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Vector3f;

/**
 * Shared vertex/ribbon helpers for camera-facing glowing quads using {@code DefaultVertexFormat.BLOCK}.
 * Automatically scales outer fake-halo alpha when an Iris shaderpack is active.
 */
public final class VfxQuadEmitter {
    private static final Vector3f TMP_DIR = new Vector3f();
    private static final Vector3f TMP_VIEW = new Vector3f();
    private static final Vector3f TMP_SIDE = new Vector3f();

    private VfxQuadEmitter() {}

    public static int argb(int rgb, float alpha01) {
        int a = Math.clamp(Math.round(alpha01 * 255.0F), 0, 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    public static int resolveColor(int baseRgb, double hue, double colorMix, int coreRgb) {
        int c = baseRgb & 0xFFFFFF;
        if (hue >= 0.0) {
            c = hsvToRgb((float) (hue - Math.floor(hue)), 0.85F, 1.0F);
        }
        if (colorMix > 0.0) {
            float m = (float) Math.clamp(colorMix, 0.0, 1.0);
            c = lerpRgb(c, coreRgb & 0xFFFFFF, m);
        }
        return c;
    }

    public static int lerpRgb(int a, int b, float t) {
        float k = Math.clamp(t, 0.0F, 1.0F);
        int ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * k);
        int g = Math.round(ag + (bg - ag) * k);
        int bl = Math.round(ab + (bb - ab) * k);
        return (r << 16) | (g << 8) | bl;
    }

    public static int hsvToRgb(float h, float s, float v) {
        float c = v * s;
        float x = c * (1.0F - Math.abs((h * 6.0F) % 2.0F - 1.0F));
        float m = v - c;
        float r, g, b;
        float h6 = h * 6.0F;
        if (h6 < 1) { r = c; g = x; b = 0; }
        else if (h6 < 2) { r = x; g = c; b = 0; }
        else if (h6 < 3) { r = 0; g = c; b = x; }
        else if (h6 < 4) { r = 0; g = x; b = c; }
        else if (h6 < 5) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        int ri = Math.clamp(Math.round((r + m) * 255.0F), 0, 255);
        int gi = Math.clamp(Math.round((g + m) * 255.0F), 0, 255);
        int bi = Math.clamp(Math.round((b + m) * 255.0F), 0, 255);
        return (ri << 16) | (gi << 8) | bi;
    }

    /**
     * Emits a camera-facing segment ribbon between two points in the pose's local space.
     * {@code camLocalX/Y/Z} is the camera position transformed into the same local space.
     */
    public static void emitRibbonSegment(PoseStack.Pose pose, VertexConsumer vc,
                                         float ax, float ay, float az,
                                         float bx, float by, float bz,
                                         float camLocalX, float camLocalY, float camLocalZ,
                                         float halfWidthA, float halfWidthB,
                                         int argbA, int argbB) {
        if ((argbA >>> 24) == 0 && (argbB >>> 24) == 0) return;
        TMP_DIR.set(bx - ax, by - ay, bz - az);
        float lenSq = TMP_DIR.lengthSquared();
        if (lenSq < 1.0e-8F) return;
        TMP_VIEW.set(camLocalX - (ax + bx) * 0.5F, camLocalY - (ay + by) * 0.5F, camLocalZ - (az + bz) * 0.5F);
        TMP_DIR.cross(TMP_VIEW, TMP_SIDE);
        float sideLenSq = TMP_SIDE.lengthSquared();
        if (sideLenSq < 1.0e-8F) {
            TMP_SIDE.set(0, 1, 0).cross(TMP_DIR, TMP_SIDE);
            if (TMP_SIDE.lengthSquared() < 1.0e-8F) {
                TMP_SIDE.set(1, 0, 0).cross(TMP_DIR, TMP_SIDE);
            }
        }
        TMP_SIDE.normalize();
        float sxA = TMP_SIDE.x * halfWidthA, syA = TMP_SIDE.y * halfWidthA, szA = TMP_SIDE.z * halfWidthA;
        float sxB = TMP_SIDE.x * halfWidthB, syB = TMP_SIDE.y * halfWidthB, szB = TMP_SIDE.z * halfWidthB;

        vertex(pose, vc, ax - sxA, ay - syA, az - szA, 0.0F, 0.0F, argbA, 0, 1, 0);
        vertex(pose, vc, ax + sxA, ay + syA, az + szA, 1.0F, 0.0F, argbA, 0, 1, 0);
        vertex(pose, vc, bx + sxB, by + syB, bz + szB, 1.0F, 1.0F, argbB, 0, 1, 0);
        vertex(pose, vc, bx - sxB, by - syB, bz - szB, 0.0F, 1.0F, argbB, 0, 1, 0);
    }

    /**
     * Dual-layer glowing segment (outer tinted halo scaled for Iris Bloom + crisp inner core).
     */
    public static void emitGlowSegment(PoseStack.Pose pose, VertexConsumer vc,
                                       float ax, float ay, float az,
                                       float bx, float by, float bz,
                                       float camLocalX, float camLocalY, float camLocalZ,
                                       float widthA, float widthB,
                                       int outerRgbA, int outerRgbB,
                                       int coreRgb, float alphaA, float alphaB) {
        float outerScale = IrisCompat.outerGlowAlphaScale();
        float coreScale = IrisCompat.emissiveCoreScale();
        emitRibbonSegment(pose, vc, ax, ay, az, bx, by, bz, camLocalX, camLocalY, camLocalZ,
                widthA * 1.15F, widthB * 1.15F,
                argb(outerRgbA, alphaA * 0.45F * outerScale),
                argb(outerRgbB, alphaB * 0.45F * outerScale));
        emitRibbonSegment(pose, vc, ax, ay, az, bx, by, bz, camLocalX, camLocalY, camLocalZ,
                widthA * 0.38F, widthB * 0.38F,
                argb(coreRgb, alphaA * 0.92F * coreScale),
                argb(coreRgb, alphaB * 0.92F * coreScale));
    }

    public static void emitQuad(PoseStack.Pose pose, VertexConsumer vc,
                                float x0, float y0, float z0,
                                float x1, float y1, float z1,
                                float x2, float y2, float z2,
                                float x3, float y3, float z3,
                                int argb, float nx, float ny, float nz) {
        if ((argb >>> 24) == 0) return;
        vertex(pose, vc, x0, y0, z0, 0.0F, 0.0F, argb, nx, ny, nz);
        vertex(pose, vc, x1, y1, z1, 1.0F, 0.0F, argb, nx, ny, nz);
        vertex(pose, vc, x2, y2, z2, 1.0F, 1.0F, argb, nx, ny, nz);
        vertex(pose, vc, x3, y3, z3, 0.0F, 1.0F, argb, nx, ny, nz);
    }

    public static void vertex(PoseStack.Pose pose, VertexConsumer vc,
                              float x, float y, float z,
                              float u, float v, int argb,
                              float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z)
                .setColor(argb)
                .setUv(u, v)
                .setLight(LightCoordsUtil.FULL_BRIGHT)
                .setNormal(pose, nx, ny, nz);
    }
}
