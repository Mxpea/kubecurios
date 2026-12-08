package com.aurelith.kubecurios.client;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.visual.CurioBeam;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioBeamClient {
    private static final int MAX_ACTIVE = 256;
    private static final int SIDES = 8;
    private static final ArrayDeque<Beam> ACTIVE = new ArrayDeque<>();
    private static final ContextKey<List<Frame>> FRAMES = new ContextKey<>(Identifier.fromNamespaceAndPath(KubeCurios.MODID, "beam_frames"));
    private static @Nullable ClientLevel world;
    private static long tick;

    private CurioBeamClient() {}

    private static final class Anchor {
        private final CurioBeam.Endpoint endpoint;
        private Vec3 lastPosition;

        private Anchor(CurioBeam.Endpoint endpoint) {
            this.endpoint = endpoint;
            this.lastPosition = endpoint.position();
        }

        Vec3 position(ClientLevel level, float partialTick) {
            var tracked = endpoint.tracked().orElse(null);
            if (tracked != null) {
                var entity = level.getEntity(tracked.entityId());
                if (entity != null && entity.isAlive() && tracked.uuid().equals(entity.getUUID())) {
                    lastPosition = entity.getPosition(partialTick).add(0, tracked.yOffset(), 0);
                }
            }
            return lastPosition;
        }
    }

    private record Beam(Anchor start, Anchor end, CurioBeam.Style style, long born) {}
    private record Frame(Vec3 start, Vec3 axis, float radius, float opacity, float turn, float scroll, int color, int coreColor) {}

    @SubscribeEvent
    public static void registerPayload(RegisterClientPayloadHandlersEvent event) {
        event.register(CurioBeam.SpawnBeamPayload.TYPE, (packet, context) -> {
            var level = Minecraft.getInstance().level;
            useWorld(level);
            if (level != null && level.dimension().identifier().equals(packet.dimension()) && packet.style().isValid()
                    && CurioBeam.validLength(packet.start().position(), packet.end().position())) {
                if (ACTIVE.size() >= MAX_ACTIVE) ACTIVE.removeFirst();
                ACTIVE.addLast(new Beam(new Anchor(packet.start()), new Anchor(packet.end()), packet.style(), tick));
            }
        });
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var level = client.level;
        useWorld(level);
        if (level != null && !client.isPaused() && level.tickRateManager().runsNormally()) {
            tick++;
            if (!ACTIVE.isEmpty()) ACTIVE.removeIf(beam -> tick - beam.born() >= beam.style().durationTicks());
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        useWorld(null);
    }

    private static void useWorld(@Nullable ClientLevel level) {
        if (world != level) {
            ACTIVE.clear();
            tick = 0;
            world = level;
        }
    }

    @SubscribeEvent
    public static void extract(ExtractLevelRenderStateEvent event) {
        var level = event.getLevel();
        useWorld(level);
        if (ACTIVE.isEmpty()) {
            event.getRenderState().setRenderData(FRAMES, null);
            return;
        }
        var frames = new ArrayList<Frame>(ACTIVE.size());
        float partial = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double animation = Math.floorMod(level.getGameTime(), 400L) + (double) partial;
        for (var beam : ACTIVE) {
            var style = beam.style();
            float age = (float) (tick - beam.born()) + partial;
            float fade = Math.min(smooth(age, style.fadeInTicks()), smooth(style.durationTicks() - age, style.fadeOutTicks()));
            if (fade <= 0 || age >= style.durationTicks()) continue;

            Vec3 start = beam.start().position(level, partial);
            Vec3 end = beam.end().position(level, partial);
            if (!CurioBeam.validLength(start, end)
                    || !event.getFrustum().isVisible(new AABB(start, end).inflate(style.radius() * 1.2))) continue;
            frames.add(new Frame(start.subtract(event.getCamera().position()), end.subtract(start), style.radius() * fade, fade,
                    (float) (animation * Math.TAU / 100), (float) (-animation * 0.10), style.color(), style.coreColor()));
        }
        event.getRenderState().setRenderData(FRAMES, frames);
    }

    // Submit like a vanilla beacon. The collector routes the blending RenderType to the translucent feature pass.
    @SubscribeEvent
    public static void submit(SubmitCustomGeometryEvent event) {
        var frames = event.getLevelRenderState().getRenderData(FRAMES);
        if (frames == null || frames.isEmpty()) return;
        var collector = event.getSubmitNodeCollector();
        var pose = event.getPoseStack();
        var translucent = RenderTypes.beaconBeam(BeaconRenderer.BEAM_LOCATION, true);
        var opaque = RenderTypes.beaconBeam(BeaconRenderer.BEAM_LOCATION, false);
        for (var frame : frames) {
            boolean solid = frame.opacity() >= 1;
            collector.submitCustomGeometry(pose, solid ? opaque : translucent,
                    (transform, buffer) -> tube(transform, buffer, frame, 0.4F, 0, 0, argb(frame.coreColor(), 255 * frame.opacity())));
            collector.submitCustomGeometry(pose, translucent,
                    (transform, buffer) -> tube(transform, buffer, frame, 1.2F, frame.turn(), frame.scroll(), argb(frame.color(), 80 * frame.opacity())));
        }
    }

    private static float smooth(float elapsed, int duration) {
        if (duration == 0) return 1;
        float fraction = Math.clamp(elapsed / duration, 0, 1);
        return fraction * fraction * (3 - 2 * fraction);
    }

    private static int argb(int rgb, float alpha) {
        return (Math.round(alpha) << 24) | (rgb & 0xFFFFFF);
    }

    private static void tube(PoseStack.Pose pose, VertexConsumer buffer, Frame frame, float scale, float turn, float v, int color) {
        if ((color >>> 24) == 0) return;
        Vec3 axis = frame.axis().normalize();
        Vec3 u = (Math.abs(axis.y) < 0.95 ? Vec3.Y_AXIS : Vec3.X_AXIS).cross(axis).normalize();
        Vec3 w = axis.cross(u);
        double radius = frame.radius() * scale;
        float endV = v + (float) frame.axis().length();
        Vec3 previous = rim(frame.start(), u, w, radius, turn);
        for (int side = 0; side < SIDES; side++) {
            Vec3 next = rim(frame.start(), u, w, radius, turn + (side + 1) * Math.TAU / SIDES);
            float s = side / (float) SIDES;
            float t = (side + 1) / (float) SIDES;
            vertex(pose, buffer, previous, s, v, color);
            vertex(pose, buffer, next, t, v, color);
            vertex(pose, buffer, next.add(frame.axis()), t, endV, color);
            vertex(pose, buffer, previous.add(frame.axis()), s, endV, color);
            previous = next;
        }
    }

    private static Vec3 rim(Vec3 center, Vec3 u, Vec3 w, double radius, double angle) {
        return center.add(u.scale(Math.cos(angle) * radius)).add(w.scale(Math.sin(angle) * radius));
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, Vec3 point, float u, float v, int color) {
        buffer.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(color)
                .setUv(u, v).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }
}
