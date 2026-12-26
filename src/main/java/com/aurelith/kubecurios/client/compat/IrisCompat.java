package com.aurelith.kubecurios.client.compat;

import com.aurelith.kubecurios.KubeCurios;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * Reflection-isolated soft-dependency bridge for Iris Shaders (optional runtime mod).
 * Safe when Iris is absent or when an Iris API version differs.
 */
public final class IrisCompat {
    private static final float SHADER_OUTER_GLOW_SCALE = 0.34F;
    private static final float SHADER_EMISSIVE_CORE_SCALE = 0.50F;

    private static volatile boolean initialized;
    private static boolean irisLoaded;
    private static @Nullable Object irisApiInstance;
    private static @Nullable Method isShaderPackInUseMethod;
    private static @Nullable Method isRenderingShadowPassMethod;
    private static @Nullable Method assignPipelineMethod;
    private static @Nullable Class<?> irisProgramClass;
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private IrisCompat() {}

    private static void ensureInit() {
        if (initialized) return;
        synchronized (IrisCompat.class) {
            if (initialized) return;
            irisLoaded = ModList.get().isLoaded("iris");
            if (irisLoaded) {
                try {
                    Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                    Method getInstance = apiClass.getMethod("getInstance");
                    irisApiInstance = getInstance.invoke(null);
                    isShaderPackInUseMethod = apiClass.getMethod("isShaderPackInUse");
                    isRenderingShadowPassMethod = apiClass.getMethod("isRenderingShadowPass");
                    try {
                        irisProgramClass = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
                        assignPipelineMethod = apiClass.getMethod("assignPipeline", RenderPipeline.class, irisProgramClass);
                    } catch (ReflectiveOperationException ex) {
                        warnOnce("assign_pipeline_lookup", "Iris assignPipeline API unavailable; using vanilla fallback: " + ex.getMessage());
                    }
                } catch (Throwable ex) {
                    warnOnce("api_init", "Failed to initialize Iris compatibility bridge; falling back to non-Iris mode: " + ex.getMessage());
                    irisApiInstance = null;
                }
            }
            initialized = true;
        }
    }

    public static boolean isIrisLoaded() {
        ensureInit();
        return irisLoaded;
    }

    public static boolean isShaderPackInUse() {
        ensureInit();
        if (irisApiInstance == null || isShaderPackInUseMethod == null) return false;
        try {
            return Boolean.TRUE.equals(isShaderPackInUseMethod.invoke(irisApiInstance));
        } catch (Throwable ex) {
            warnOnce("shader_pack_check", "Iris isShaderPackInUse() failed: " + ex.getMessage());
            return false;
        }
    }

    public static boolean isRenderingShadowPass() {
        ensureInit();
        if (irisApiInstance == null || isRenderingShadowPassMethod == null) return false;
        try {
            return Boolean.TRUE.equals(isRenderingShadowPassMethod.invoke(irisApiInstance));
        } catch (Throwable ex) {
            warnOnce("shadow_pass_check", "Iris isRenderingShadowPass() failed: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Registers a custom Blaze3D RenderPipeline with an IrisProgram by enum name.
     * Returns {@code true} only when Iris accepted the assignment without error.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean assignPipeline(RenderPipeline pipeline, String irisProgramName) {
        ensureInit();
        if (!irisLoaded) return true; // non-Iris runs custom RenderPipelines natively
        if (irisApiInstance == null || assignPipelineMethod == null || irisProgramClass == null) {
            return false;
        }
        try {
            Object program = Enum.valueOf((Class<? extends Enum>) irisProgramClass, irisProgramName);
            assignPipelineMethod.invoke(irisApiInstance, pipeline, program);
            return true;
        } catch (Throwable ex) {
            warnOnce("assign_" + pipeline.getLocation(),
                    "Iris rejected pipeline " + pipeline.getLocation() + " as " + irisProgramName
                            + "; falling back to vanilla RenderType: " + ex.getMessage());
            return false;
        }
    }

    /**
     * Outer fake-halo alpha multiplier: reduced when shaderpack Bloom is active to prevent whiteout.
     */
    public static float outerGlowAlphaScale() {
        return isShaderPackInUse() ? SHADER_OUTER_GLOW_SCALE : 1.0F;
    }

    /**
     * Emissive core alpha multiplier: prevents Complementary/Iris BEACON_BEAM HDR Bloom from blowing out to solid white.
     */
    public static float emissiveCoreScale() {
        return isShaderPackInUse() ? SHADER_EMISSIVE_CORE_SCALE : 1.0F;
    }

    private static void warnOnce(String key, String message) {
        if (WARNED.add(key)) {
            KubeCurios.LOGGER.warn("[KubeCurios/IrisCompat] {}", message);
        }
    }
}
