package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.aurelith.kubecurios.visual.vfx.CurioVfx;
import com.aurelith.kubecurios.visual.vfx.VfxAnchor;
import com.aurelith.kubecurios.visual.vfx.VfxExpr;
import com.aurelith.kubecurios.visual.vfx.VfxPayloads;
import com.aurelith.kubecurios.visual.vfx.VfxSpec;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Client-side manager for active world-space VFX instances, uniform smoothing,
 * history trails, and Extract/Submit rendering.
 */
@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioVfxClient {
    private static final ContextKey<RenderBatch> RENDER_KEY =
            new ContextKey<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "vfx_batch"));

    private static final ArrayDeque<ActiveVfx> ACTIVE = new ArrayDeque<>();
    private static final Map<String, ActiveVfx> BY_ID = new HashMap<>();
    private static final List<QueuedBoneVfx> QUEUED_BONE_VFX = new ArrayList<>();

    private record QueuedBoneVfx(
            List<VfxSpec.GeometryLayer> layers,
            Matrix4f modelMatrix,
            VfxExpr.EvalContext evalCtx,
            Vec3 camPos,
            Vec3 wearerPos,
            @Nullable IntFunction<ParametricGeometryRenderer.TrailBuffer> trailProvider,
            Quaternionf camRot
    ) {}

    private record DrawCall(
            PoseStack.Pose pose,
            RenderType renderType,
            SubmitNodeCollector.CustomGeometryRenderer renderer
    ) {}

    public static void queueBoneVfx(List<VfxSpec.GeometryLayer> layers, Matrix4f modelMatrix,
                                    VfxExpr.EvalContext evalCtx, Vec3 camPos, Vec3 wearerPos,
                                    @Nullable IntFunction<ParametricGeometryRenderer.TrailBuffer> trailProvider,
                                    Quaternionf camRot) {
        QUEUED_BONE_VFX.add(new QueuedBoneVfx(layers, modelMatrix, evalCtx, camPos, wearerPos, trailProvider, camRot));
    }

    private static boolean inLevelRender;

    public static boolean isInLevelRender() {
        return inLevelRender;
    }

    private static @Nullable ClientLevel currentWorld;
    private static long tick;
    private static long lastFrameNanos;

    private CurioVfxClient() {}

    private static final class ActiveVfx {
        final @Nullable String id;
        final VfxAnchor anchor;
        final int durationTicks;
        final int fadeInTicks;
        final int fadeOutTicks;
        final VfxSpec spec;
        final long bornTick;
        final Map<String, Double> currentUniforms = new HashMap<>();
        final Map<String, Double> targetUniforms = new HashMap<>();
        float lerpRatePerSec;
        Vec3 lastPos;
        final @Nullable Map<Integer, ParametricGeometryRenderer.TrailBuffer> trailBuffers;
        final @Nullable TerrainFieldRenderer.Cache terrainCache;
        final VfxExpr.EvalContext evalCtx = new VfxExpr.EvalContext();

        ActiveVfx(VfxPayloads.SpawnVfxPayload p, long bornTick) {
            this.id = p.id().orElse(null);
            this.anchor = p.anchor();
            this.durationTicks = p.durationTicks();
            this.fadeInTicks = p.fadeInTicks();
            this.fadeOutTicks = p.fadeOutTicks();
            this.spec = p.spec();
            this.bornTick = bornTick;
            this.lastPos = p.anchor().position();
            this.currentUniforms.putAll(p.initialUniforms());
            this.targetUniforms.putAll(p.initialUniforms());
            Map<Integer, ParametricGeometryRenderer.TrailBuffer> trails = null;
            if (p.spec() instanceof VfxSpec.Geometry g) {
                var layers = g.layers();
                for (int i = 0; i < layers.size(); i++) {
                    if (layers.get(i) instanceof VfxSpec.Trail) {
                        if (trails == null) trails = new HashMap<>();
                        trails.put(i, new ParametricGeometryRenderer.TrailBuffer());
                    }
                }
            }
            this.trailBuffers = trails;
            this.terrainCache = p.spec() instanceof VfxSpec.TerrainField ? new TerrainFieldRenderer.Cache() : null;
        }

        Vec3 resolvePos(ClientLevel level, float partialTick) {
            var tracked = anchor.tracked().orElse(null);
            if (tracked != null && tracked.follow()) {
                Entity e = level.getEntity(tracked.entityId());
                if (e != null && e.isAlive() && tracked.uuid().equals(e.getUUID())) {
                    lastPos = e.getPosition(partialTick).add(0, tracked.yOffset(), 0);
                }
            }
            return lastPos;
        }

        double resolveRefDist(ClientLevel level, Vec3 pos, float partialTick) {
            var ref = anchor.refPoint().orElse(null);
            if (ref == null) return 0.0;
            Vec3 rp = ref.position();
            var tracked = ref.tracked().orElse(null);
            if (tracked != null) {
                Entity e = level.getEntity(tracked.entityId());
                if (e != null && e.isAlive() && tracked.uuid().equals(e.getUUID())) {
                    rp = e.getPosition(partialTick).add(0, tracked.yOffset(), 0);
                }
            }
            return pos.distanceTo(rp);
        }

        void smoothUniforms(float dt) {
            if (lerpRatePerSec <= 0.0F || dt <= 0.0F) {
                currentUniforms.putAll(targetUniforms);
                return;
            }
            double alpha = 1.0 - Math.exp(-lerpRatePerSec * dt);
            for (var e : targetUniforms.entrySet()) {
                String k = e.getKey();
                double target = e.getValue();
                double cur = currentUniforms.getOrDefault(k, target);
                double next = cur + (target - cur) * alpha;
                if (Math.abs(target - next) < 1.0e-5) next = target;
                currentUniforms.put(k, next);
            }
        }
    }

    private record Frame(ActiveVfx vfx, Vec3 pos, float ageTicks, float fade, double refDist,
                         @Nullable LivingEntity trackedLiving, double camDist) {}

    private record RenderBatch(List<Frame> frames, Vec3 camPos, Quaternionf camRot, long worldTime, float partialTick) {}

    @SubscribeEvent
    public static void registerPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(VfxPayloads.SpawnVfxPayload.TYPE, (packet, ctx) -> {
            var level = Minecraft.getInstance().level;
            useWorld(level);
            if (level == null || !level.dimension().identifier().equals(packet.dimension()) || !packet.isValid()) {
                return;
            }
            packet.id().ifPresent(existingId -> {
                var old = BY_ID.remove(existingId);
                if (old != null) ACTIVE.remove(old);
            });
            while (ACTIVE.size() >= CurioVfx.MAX_ACTIVE_WORLD_VFX) {
                var evicted = ACTIVE.removeFirst();
                if (evicted.id != null) BY_ID.remove(evicted.id, evicted);
            }
            var entry = new ActiveVfx(packet, tick);
            ACTIVE.addLast(entry);
            if (entry.id != null) BY_ID.put(entry.id, entry);
        });

        event.register(VfxPayloads.UpdateVfxUniformsPayload.TYPE, (packet, ctx) -> {
            var level = Minecraft.getInstance().level;
            if (level == null || !level.dimension().identifier().equals(packet.dimension())) return;
            var entry = BY_ID.get(packet.id());
            if (entry == null) return;
            entry.targetUniforms.putAll(packet.uniforms());
            if (packet.lerpSeconds() <= 0.001F) {
                entry.currentUniforms.putAll(packet.uniforms());
                entry.lerpRatePerSec = 0.0F;
            } else {
                entry.lerpRatePerSec = 4.0F / packet.lerpSeconds();
            }
        });

        event.register(VfxPayloads.RemoveVfxPayload.TYPE, (packet, ctx) -> {
            var level = Minecraft.getInstance().level;
            if (level == null || !level.dimension().identifier().equals(packet.dimension())) return;
            var removed = BY_ID.remove(packet.id());
            if (removed != null) ACTIVE.remove(removed);
        });
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var level = client.level;
        useWorld(level);
        if (level == null || client.isPaused() || !level.tickRateManager().runsNormally()) {
            return;
        }
        tick++;
        Iterator<ActiveVfx> it = ACTIVE.iterator();
        while (it.hasNext()) {
            var vfx = it.next();
            if (tick - vfx.bornTick >= vfx.durationTicks) {
                it.remove();
                if (vfx.id != null) BY_ID.remove(vfx.id, vfx);
                continue;
            }
            if (vfx.trailBuffers != null && vfx.spec instanceof VfxSpec.Geometry g) {
                Vec3 pos = vfx.resolvePos(level, 1.0F);
                var layers = g.layers();
                for (var entry : vfx.trailBuffers.entrySet()) {
                    if (layers.get(entry.getKey()) instanceof VfxSpec.Trail t) {
                        Vec3 off = t.style().offset();
                        entry.getValue().sample(pos.x + off.x, pos.y + off.y, pos.z + off.z,
                                t.length(), t.minSpeed());
                    }
                }
            }
            if (vfx.terrainCache != null && vfx.spec instanceof VfxSpec.TerrainField tf) {
                vfx.terrainCache.refreshIfNeeded(level, vfx.resolvePos(level, 1.0F), tf, (int) tick);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        useWorld(null);
    }

    private static void useWorld(@Nullable ClientLevel level) {
        if (currentWorld != level) {
            ACTIVE.clear();
            BY_ID.clear();
            QUEUED_BONE_VFX.clear();
            inLevelRender = false;
            tick = 0;
            lastFrameNanos = 0;
            currentWorld = level;
            CurioBoneVfxRenderer.clearTrails();
        }
    }

    @SubscribeEvent
    public static void extract(ExtractLevelRenderStateEvent event) {
        var level = event.getLevel();
        useWorld(level);
        QUEUED_BONE_VFX.clear();
        inLevelRender = !IrisCompat.isRenderingShadowPass();
        if (ACTIVE.isEmpty() || IrisCompat.isRenderingShadowPass()) {
            event.getRenderState().setRenderData(RENDER_KEY, null);
            return;
        }
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0.016F : Math.clamp((now - lastFrameNanos) * 1.0e-9F, 0.0F, 0.1F);
        lastFrameNanos = now;

        float partial = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 camPos = event.getCamera().position();
        Quaternionf camRot = new Quaternionf(event.getCamera().rotation());
        var frames = new ArrayList<Frame>(ACTIVE.size());

        for (var vfx : ACTIVE) {
            float age = (float) (tick - vfx.bornTick) + partial;
            if (age >= vfx.durationTicks) continue;
            float fade = Math.min(smooth(age, vfx.fadeInTicks), smooth(vfx.durationTicks - age, vfx.fadeOutTicks));
            if (fade <= 0.002F) continue;
            vfx.smoothUniforms(dt);
            Vec3 pos = vfx.resolvePos(level, partial);
            double refDist = vfx.resolveRefDist(level, pos, partial);
            LivingEntity living = null;
            var tracked = vfx.anchor.tracked().orElse(null);
            if (tracked != null && level.getEntity(tracked.entityId()) instanceof LivingEntity le
                    && tracked.uuid().equals(le.getUUID())) {
                living = le;
            }
            if (vfx.terrainCache != null && vfx.spec instanceof VfxSpec.TerrainField tf) {
                vfx.terrainCache.refreshIfNeeded(level, pos, tf, (int) tick);
            }
            frames.add(new Frame(vfx, pos, age, fade, refDist, living, pos.distanceTo(camPos)));
        }
        event.getRenderState().setRenderData(RENDER_KEY,
                frames.isEmpty() ? null : new RenderBatch(frames, camPos, camRot, level.getGameTime(), partial));
    }

    @SubscribeEvent
    public static void onAfterTranslucentBlocks(RenderLevelStageEvent.AfterTranslucentBlocks event) {
        try {
            if (IrisCompat.isRenderingShadowPass()) {
                return;
            }
            var batch = event.getLevelRenderState().getRenderData(RENDER_KEY);
            boolean hasWorld = batch != null && !batch.frames().isEmpty();
            boolean hasBone = !QUEUED_BONE_VFX.isEmpty();
            if (!hasWorld && !hasBone) return;
            var level = Minecraft.getInstance().level;
            if (level == null) return;

            List<List<DrawCall>> buckets = List.of(
                    new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
            VfxPipelines.SubmitSink sink = (p, rt, renderer) ->
                    buckets.get(VfxPipelines.bucketOf(rt)).add(new DrawCall(p.last().copy(), rt, renderer));

            var pose = event.getPoseStack();
            if (hasWorld) {
                Vec3 camPos = batch.camPos();
                for (var frame : batch.frames()) {
                    var vfx = frame.vfx();
                    var evalCtx = vfx.evalCtx;
                    populateEvalContext(evalCtx, vfx, frame, batch.worldTime(), batch.partialTick());

                    switch (vfx.spec) {
                        case VfxSpec.Geometry geom -> {
                            pose.pushPose();
                            try {
                                pose.translate(frame.pos().x - camPos.x, frame.pos().y - camPos.y, frame.pos().z - camPos.z);
                                IntFunction<ParametricGeometryRenderer.TrailBuffer> trailProvider =
                                        vfx.trailBuffers == null ? null : vfx.trailBuffers::get;
                                ParametricGeometryRenderer.renderLayers(
                                        geom.layers(), pose, sink, evalCtx, frame.fade(),
                                        camPos, frame.pos(), trailProvider, batch.camRot());
                            } finally {
                                pose.popPose();
                            }
                        }
                        case VfxSpec.BoxOutline box -> {
                            float a = (float) Math.clamp(box.alpha().eval(evalCtx), 0.0, 1.0) * frame.fade();
                            BoxOutlineRenderer.render(box, pose, sink, camPos, a);
                        }
                        case VfxSpec.TerrainField field -> {
                            if (vfx.terrainCache != null) {
                                float prog = Math.clamp(frame.ageTicks() / Math.max(1.0F, vfx.durationTicks), 0.0F, 1.0F);
                                TerrainFieldRenderer.render(level, field, vfx.terrainCache, frame.pos(), camPos,
                                        pose, sink, evalCtx, frame.fade(), prog);
                            }
                        }
                    }
                }
            }

            if (hasBone) {
                for (var q : QUEUED_BONE_VFX) {
                    pose.pushPose();
                    try {
                        pose.mulPose(q.modelMatrix());
                        ParametricGeometryRenderer.renderLayers(
                                q.layers(), pose, sink, q.evalCtx(), 1.0F,
                                q.camPos(), q.wearerPos(), q.trailProvider(), q.camRot());
                    } finally {
                        pose.popPose();
                    }
                }
            }

            MultiBufferSource.BufferSource bufferSource = Minecraft.getInstance().renderBuffers().bufferSource();
            for (int b = 0; b < buckets.size(); b++) {
                var calls = buckets.get(b);
                if (calls.isEmpty()) continue;
                var usedTypes = new java.util.LinkedHashSet<RenderType>();
                for (var dc : calls) {
                    usedTypes.add(dc.renderType());
                    dc.renderer().render(dc.pose(), bufferSource.getBuffer(dc.renderType()));
                }
                for (var rt : usedTypes) {
                    bufferSource.endBatch(rt);
                }
            }
        } finally {
            inLevelRender = false;
            QUEUED_BONE_VFX.clear();
        }
    }

    /** Spawns a client-local block outline highlight (e.g. discovered by a TerrainField wave). */
    public static void spawnLocalBoxHighlight(BlockPos pos, int color, int durationTicks, boolean throughWalls) {
        var level = Minecraft.getInstance().level;
        if (level == null || durationTicks <= 0) return;
        useWorld(level);
        while (ACTIVE.size() >= CurioVfx.MAX_ACTIVE_WORLD_VFX) {
            var evicted = ACTIVE.removeFirst();
            if (evicted.id != null) BY_ID.remove(evicted.id, evicted);
        }
        int safeDuration = Math.min(durationTicks, CurioVfx.MAX_DURATION_TICKS);
        int fadeOut = Math.min(10, safeDuration / 3);
        var spec = new VfxSpec.BoxOutline(
                List.of(pos.immutable()), Optional.empty(),
                color & 0xFFFFFF, 0xFFFFFF, 0.035F,
                color & 0xFFFFFF, 0.14F, throughWalls, VfxExpr.ONE);
        var payload = new VfxPayloads.SpawnVfxPayload(
                level.dimension().identifier(), Optional.empty(),
                VfxAnchor.fixed(Vec3.atCenterOf(pos)),
                safeDuration, 0, fadeOut, Map.of(), spec);
        ACTIVE.addLast(new ActiveVfx(payload, tick));
    }

    private static void populateEvalContext(VfxExpr.EvalContext ctx, ActiveVfx vfx, Frame frame,
                                            long worldTime, float partialTick) {
        ctx.reset();
        ctx.t = frame.ageTicks() / 20.0;
        ctx.p = Math.clamp(frame.ageTicks() / Math.max(1.0F, vfx.durationTicks), 0.0, 1.0);
        ctx.worldTime = worldTime + partialTick;
        ctx.dist = frame.refDist();
        ctx.camDist = frame.camDist();
        ctx.uniform = (k, fb) -> vfx.currentUniforms.getOrDefault(k, fb);
        var living = frame.trackedLiving();
        if (living != null) {
            ctx.hp = living.getHealth();
            ctx.maxHp = Math.max(1.0, living.getMaxHealth());
            ctx.hpRatio = Math.clamp(ctx.hp / ctx.maxHp, 0.0, 1.0);
            Vec3 vel = living.getDeltaMovement();
            ctx.speed = Math.hypot(vel.x, vel.z);
            ctx.vy = vel.y;
            ctx.sneaking = living.isShiftKeyDown() ? 1.0 : 0.0;
            ctx.inAir = living.onGround() ? 0.0 : 1.0;
            ctx.swing = living.getAttackAnim(partialTick);
        }
    }

    private static float smooth(float elapsed, int duration) {
        if (duration <= 0) return 1.0F;
        float f = Math.clamp(elapsed / duration, 0.0F, 1.0F);
        return f * f * (3.0F - 2.0F * f);
    }
}
