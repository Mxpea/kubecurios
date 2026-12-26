package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.aurelith.kubecurios.visual.vfx.GlbParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Client cache & renderer for static glTF 2.0 (.glb) resources loaded via {@link GlbParser}.
 * Releases all DynamicTextures cleanly on client resource reload.
 */
@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class GlbModelLoader implements ResourceManagerReloadListener {
    private static final Map<Identifier, LoadedModel> CACHE = new ConcurrentHashMap<>();
    private static final Set<Identifier> FAILED = ConcurrentHashMap.newKeySet();
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private GlbModelLoader() {}

    private record LoadedModel(GlbParser.ParsedModel parsed, List<Identifier> textureIds) {}

    @SubscribeEvent
    public static void onAddReloadListeners(AddClientReloadListenersEvent event) {
        event.addListener(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "glb_vfx_loader"), new GlbModelLoader());
    }

    @Override
    public void onResourceManagerReload(ResourceManager manager) {
        clearCache();
        VfxPipelines.onResourceReload();
    }

    public static void clearCache() {
        var tm = Minecraft.getInstance().getTextureManager();
        for (var model : CACHE.values()) {
            for (var texId : model.textureIds()) {
                tm.release(texId);
            }
        }
        CACHE.clear();
        FAILED.clear();
    }

    public static void render(Identifier modelId, PoseStack pose, VfxPipelines.SubmitSink sink,
                              int tintRgb, float alpha01, boolean emissive) {
        if (IrisCompat.isRenderingShadowPass() || alpha01 <= 0.004F) {
            return;
        }
        var loaded = getOrLoad(modelId);
        if (loaded == null) return;
        boolean translucent = alpha01 < 0.995F || emissive;

        for (var prim : loaded.parsed().primitives()) {
            int factor = prim.baseColorArgb();
            float fr = ((factor >>> 16) & 0xFF) / 255.0F;
            float fg = ((factor >>> 8) & 0xFF) / 255.0F;
            float fb = (factor & 0xFF) / 255.0F;
            float fa = ((factor >>> 24) & 0xFF) / 255.0F;
            int r = Math.clamp(Math.round(((tintRgb >>> 16) & 0xFF) * fr), 0, 255);
            int g = Math.clamp(Math.round(((tintRgb >>> 8) & 0xFF) * fg), 0, 255);
            int b = Math.clamp(Math.round((tintRgb & 0xFF) * fb), 0, 255);
            int a = Math.clamp(Math.round(alpha01 * fa * 255.0F), 0, 255);
            if (a <= 0) continue;
            int finalArgb = (a << 24) | (r << 16) | (g << 8) | b;

            Identifier texId = prim.textureIndex() >= 0 && prim.textureIndex() < loaded.textureIds().size()
                    ? loaded.textureIds().get(prim.textureIndex())
                    : VfxPipelines.WHITE_TEXTURE;
            if (VfxPipelines.WHITE_TEXTURE.equals(texId)) {
                VfxPipelines.ensureWhiteTexture();
            }
            boolean primTranslucent = translucent || fa < 0.995F;
            var renderType = emissive
                    ? VfxPipelines.additive(texId)
                    : (primTranslucent ? VfxPipelines.translucent(texId) : VfxPipelines.meshOpaque(texId));

            sink.submit(pose, renderType, (transform, vc) ->
                    emitPrimitive(transform, vc, prim, finalArgb));
        }
    }

    private static void emitPrimitive(PoseStack.Pose pose, VertexConsumer vc, GlbParser.Primitive prim, int argb) {
        float[] pos = prim.positions();
        float[] norm = prim.normals();
        float[] uv = prim.uvs();
        int[] idx = prim.indices();
        // DefaultVertexFormat.BLOCK uses QUADS mode: emit each triangle as a degenerate quad (v0, v1, v2, v2).
        for (int t = 0; t + 2 < idx.length; t += 3) {
            emitVert(pose, vc, pos, norm, uv, idx[t], argb);
            emitVert(pose, vc, pos, norm, uv, idx[t + 1], argb);
            emitVert(pose, vc, pos, norm, uv, idx[t + 2], argb);
            emitVert(pose, vc, pos, norm, uv, idx[t + 2], argb);
        }
    }

    private static void emitVert(PoseStack.Pose pose, VertexConsumer vc,
                                 float[] pos, float[] norm, float[] uv, int v, int argb) {
        VfxQuadEmitter.vertex(pose, vc,
                pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2],
                uv[v * 2], uv[v * 2 + 1],
                argb,
                norm[v * 3], norm[v * 3 + 1], norm[v * 3 + 2]);
    }

    private static @Nullable LoadedModel getOrLoad(Identifier modelId) {
        var cached = CACHE.get(modelId);
        if (cached != null) return cached;
        if (FAILED.contains(modelId)) return null;

        var rm = Minecraft.getInstance().getResourceManager();
        var resource = rm.getResource(modelId);
        if (resource.isEmpty()) {
            FAILED.add(modelId);
            warnOnce(modelId.toString(), "GLB VFX model not found: " + modelId);
            return null;
        }
        try (InputStream in = resource.get().open()) {
            byte[] bytes = in.readAllBytes();
            var parsed = GlbParser.parse(bytes);
            for (String w : parsed.warnings()) {
                warnOnce(modelId + ":" + w, "GLB " + modelId + ": " + w);
            }
            var tm = Minecraft.getInstance().getTextureManager();
            var texIds = new ArrayList<Identifier>(parsed.embeddedPngs().size());
            for (int i = 0; i < parsed.embeddedPngs().size(); i++) {
                byte[] png = parsed.embeddedPngs().get(i);
                var texId = Identifier.fromNamespaceAndPath(KubeCurios.MODID,
                        "vfx/glb/" + modelId.getNamespace() + "/" + modelId.getPath().replace('/', '_') + "_" + i);
                final int texIndex = i;
                var img = NativeImage.read(png);
                var dyn = new DynamicTexture(() -> "kubecurios_glb_" + modelId + "_" + texIndex, img);
                tm.register(texId, dyn);
                texIds.add(texId);
            }
            var loaded = new LoadedModel(parsed, List.copyOf(texIds));
            CACHE.put(modelId, loaded);
            return loaded;
        } catch (IOException | RuntimeException ex) {
            FAILED.add(modelId);
            warnOnce(modelId.toString(), "Failed to load GLB VFX model " + modelId + ": " + ex.getMessage());
            return null;
        }
    }

    private static void warnOnce(String key, String message) {
        if (WARNED.add(key)) {
            KubeCurios.LOGGER.warn("[KubeCurios/GLB] {}", message);
        }
    }
}
