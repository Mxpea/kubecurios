package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

/**
 * Custom Blaze3D RenderPipelines and memoized RenderTypes built purely from vanilla
 * {@link RenderPipelines#BEACON_BEAM_SNIPPET} (zero custom GLSL / FBOs), with automatic
 * Iris pipeline registration and graceful vanilla fallback.
 */
@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class VfxPipelines {
    public static final Identifier WHITE_TEXTURE = Identifier.fromNamespaceAndPath(KubeCurios.MODID, "vfx/white");

    public static final int BUCKET_OPAQUE = 0;
    public static final int BUCKET_TRANSLUCENT = 1;
    public static final int BUCKET_ADDITIVE = 2;
    public static final int BUCKET_THROUGH_WALL = 3;

    @FunctionalInterface
    public interface SubmitSink {
        void submit(PoseStack pose, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer renderer);
    }

    public static final RenderPipeline VFX_TRANSLUCENT = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "pipeline/vfx_translucent"))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
            .withCull(false)
            .build();

    // Alpha-weighted additive blend (SRC_ALPHA, ONE) so alphaExpr, fades, trails and Iris scaling work properly.
    public static final RenderPipeline VFX_ADDITIVE = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "pipeline/vfx_additive"))
            .withColorTargetState(new ColorTargetState(
                    new BlendFunction(SourceFactor.SRC_ALPHA, DestFactor.ONE, SourceFactor.ZERO, DestFactor.ONE)))
            .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
            .withCull(false)
            .build();

    public static final RenderPipeline VFX_THROUGH_WALL = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "pipeline/vfx_through_wall"))
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
            .withDepthStencilState(Optional.empty())
            .withCull(false)
            .build();

    public static final RenderPipeline VFX_MESH_OPAQUE = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "pipeline/vfx_mesh_opaque"))
            .withDepthStencilState(DepthStencilState.DEFAULT)
            .withCull(true)
            .build();

    private static boolean whiteUploaded;
    private static boolean translucentOk = true;
    private static boolean additiveOk = true;
    private static boolean throughWallOk = true;
    private static boolean meshOpaqueOk = true;

    private record CacheKey(int kind, Identifier texture) {}
    private static final Map<CacheKey, RenderType> CACHE = new ConcurrentHashMap<>();
    private static final Map<RenderType, Integer> BUCKETS = new ConcurrentHashMap<>();

    private VfxPipelines() {}

    @SubscribeEvent
    public static void register(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(VFX_TRANSLUCENT);
        event.registerPipeline(VFX_ADDITIVE);
        event.registerPipeline(VFX_THROUGH_WALL);
        event.registerPipeline(VFX_MESH_OPAQUE);
        if (IrisCompat.isIrisLoaded()) {
            // Iris 1.11.4 maps BEACON_BEAM -> ShaderKey.BEACON (DefaultVertexFormat.BLOCK, FULLBRIGHT).
            translucentOk = IrisCompat.assignPipeline(VFX_TRANSLUCENT, "BEACON_BEAM");
            additiveOk = IrisCompat.assignPipeline(VFX_ADDITIVE, "BEACON_BEAM");
            throughWallOk = IrisCompat.assignPipeline(VFX_THROUGH_WALL, "BEACON_BEAM");
            meshOpaqueOk = IrisCompat.assignPipeline(VFX_MESH_OPAQUE, "BEACON_BEAM");
        }
        CACHE.clear();
        BUCKETS.clear();
    }

    public static void ensureWhiteTexture() {
        if (whiteUploaded) return;
        var tm = Minecraft.getInstance().getTextureManager();
        var img = new NativeImage(1, 1, false);
        img.setPixel(0, 0, 0xFFFFFFFF);
        var tex = new DynamicTexture(() -> "kubecurios_vfx_white", img);
        tm.register(WHITE_TEXTURE, tex);
        whiteUploaded = true;
    }

    public static void onResourceReload() {
        whiteUploaded = false;
        CACHE.clear();
        BUCKETS.clear();
    }

    public static int bucketOf(RenderType rt) {
        return BUCKETS.getOrDefault(rt, BUCKET_TRANSLUCENT);
    }

    public static RenderType translucent() {
        ensureWhiteTexture();
        return translucent(WHITE_TEXTURE);
    }

    public static RenderType translucent(Identifier texture) {
        if (!translucentOk) {
            var rt = RenderTypes.beaconBeam(texture, true);
            BUCKETS.putIfAbsent(rt, BUCKET_TRANSLUCENT);
            return rt;
        }
        return CACHE.computeIfAbsent(new CacheKey(0, texture), key -> {
            var rt = RenderType.create("kubecurios_vfx_translucent",
                    RenderSetup.builder(VFX_TRANSLUCENT).withTexture("Sampler0", key.texture())
                            .useOverlay().useLightmap().sortOnUpload().createRenderSetup());
            BUCKETS.put(rt, BUCKET_TRANSLUCENT);
            return rt;
        });
    }

    public static RenderType additive() {
        ensureWhiteTexture();
        return additive(WHITE_TEXTURE);
    }

    public static RenderType additive(Identifier texture) {
        if (!additiveOk) {
            var rt = RenderTypes.beaconBeam(texture, true);
            BUCKETS.putIfAbsent(rt, BUCKET_ADDITIVE);
            return rt;
        }
        return CACHE.computeIfAbsent(new CacheKey(1, texture), key -> {
            var rt = RenderType.create("kubecurios_vfx_additive",
                    RenderSetup.builder(VFX_ADDITIVE).withTexture("Sampler0", key.texture())
                            .useOverlay().useLightmap().createRenderSetup());
            BUCKETS.put(rt, BUCKET_ADDITIVE);
            return rt;
        });
    }

    public static RenderType throughWall() {
        ensureWhiteTexture();
        return throughWall(WHITE_TEXTURE);
    }

    public static RenderType throughWall(Identifier texture) {
        if (!throughWallOk) {
            var rt = RenderTypes.beaconBeam(texture, true);
            BUCKETS.putIfAbsent(rt, BUCKET_THROUGH_WALL);
            return rt;
        }
        return CACHE.computeIfAbsent(new CacheKey(2, texture), key -> {
            var rt = RenderType.create("kubecurios_vfx_through_wall",
                    RenderSetup.builder(VFX_THROUGH_WALL).withTexture("Sampler0", key.texture())
                            .useOverlay().useLightmap().sortOnUpload().createRenderSetup());
            BUCKETS.put(rt, BUCKET_THROUGH_WALL);
            return rt;
        });
    }

    public static RenderType meshOpaque(Identifier texture) {
        if (!meshOpaqueOk) {
            var rt = RenderTypes.beaconBeam(texture, false);
            BUCKETS.putIfAbsent(rt, BUCKET_OPAQUE);
            return rt;
        }
        return CACHE.computeIfAbsent(new CacheKey(3, texture), key -> {
            var rt = RenderType.create("kubecurios_vfx_mesh_opaque",
                    RenderSetup.builder(VFX_MESH_OPAQUE).withTexture("Sampler0", key.texture())
                            .useOverlay().useLightmap().createRenderSetup());
            BUCKETS.put(rt, BUCKET_OPAQUE);
            return rt;
        });
    }
}
