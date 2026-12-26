package com.aurelith.kubecurios.client.vfx;

import com.aurelith.kubecurios.client.compat.IrisCompat;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.visual.vfx.CurioVfxAttachment;
import com.aurelith.kubecurios.visual.vfx.VfxExpr;
import com.aurelith.kubecurios.visual.vfx.VfxSpec;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import top.theillusivec4.curios.api.CuriosCapability;
import top.theillusivec4.curios.api.SlotContext;

/**
 * Purely client-side renderer for declarative worn-curio VFX attached via {@code CurioBuilder.curioVfx(...)}.
 * Invoked by {@code CurioItemRenderer} so item appearance and VFX share one {@code ICurioRenderer} registration.
 */
public final class CurioBoneVfxRenderer {
    private static final VfxExpr.EvalContext EVAL_CTX = new VfxExpr.EvalContext();
    private static final Map<TrailKey, ParametricGeometryRenderer.TrailBuffer> TRAILS = new ConcurrentHashMap<>();

    private record TrailKey(int entityId, String slot, int slotIndex, int attachmentIndex, int layerIndex) {}

    private CurioBoneVfxRenderer() {}

    public static void clearTrails() {
        TRAILS.clear();
    }

    public static void render(CurioBuilder.ScriptedCurioItem item, ItemStack stack, SlotContext slot,
                              HumanoidModel<?> humanoid, PoseStack pose, SubmitNodeCollector collector) {
        if (IrisCompat.isRenderingShadowPass()) {
            return;
        }
        var attachments = item.curioVfxAttachments();
        if (attachments.isEmpty()) return;
        var wearer = slot.entity();
        if (wearer == null || !item.appliesTo(slot.identifier())) return;
        if (!slot.cosmetic()) {
            var inventory = wearer.getCapability(CuriosCapability.INVENTORY);
            if (!slot.visible() || inventory == null || !inventory.isSlotActive(slot.identifier(), slot.index())) {
                return;
            }
        }
        var mc = Minecraft.getInstance();
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 camPos = camera.position();
        Quaternionf camRot = new Quaternionf(camera.rotation());
        double worldTime = wearer.level().getGameTime();
        double tSec = (wearer.tickCount + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)) / 20.0;
        var customData = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = customData == null ? null : customData.copyTag();

        populateWearerContext(EVAL_CTX, wearer, tSec, worldTime, camPos, tag);
        var tmpBone = new Vector3f();
        var tmpTrail = new Vector3f();
        Vec3 wearerMid = wearer.position().add(0, wearer.getBbHeight() * 0.5, 0);

        for (int idx = 0; idx < attachments.size(); idx++) {
            var att = attachments.get(idx);
            ModelPart bonePart = resolveBone(humanoid, att.bone());
            if (bonePart != null && !bonePart.visible) continue;

            pose.pushPose();
            try {
                if (bonePart != null) {
                    humanoid.root().translateAndRotate(pose);
                    bonePart.translateAndRotate(pose);
                    pose.mulPose(Axis.XP.rotationDegrees(180));
                }

                pose.last().pose().transformPosition(0.0F, 0.0F, 0.0F, tmpBone);
                double relX = wearerMid.x - camPos.x;
                double relY = wearerMid.y - camPos.y;
                double relZ = wearerMid.z - camPos.z;
                double distSq = (tmpBone.x - relX) * (tmpBone.x - relX)
                        + (tmpBone.y - relY) * (tmpBone.y - relY)
                        + (tmpBone.z - relZ) * (tmpBone.z - relZ);
                boolean inWorld = CurioVfxClient.isInLevelRender() && mc.screen == null && distSq <= 16.0 * 16.0;

                if (inWorld) {
                    Map<Integer, ParametricGeometryRenderer.TrailBuffer> trailMap = null;
                    var layers = att.layers();
                    for (int layerIdx = 0; layerIdx < layers.size(); layerIdx++) {
                        if (layers.get(layerIdx) instanceof VfxSpec.Trail t) {
                            var key = new TrailKey(wearer.getId(), slot.identifier(), slot.index(), idx, layerIdx);
                            var buf = TRAILS.computeIfAbsent(key, ignored -> new ParametricGeometryRenderer.TrailBuffer());
                            Vec3 off = t.style().offset();
                            pose.last().pose().transformPosition((float) off.x, (float) off.y, (float) off.z, tmpTrail);
                            buf.sample(tmpTrail.x + camPos.x, tmpTrail.y + camPos.y, tmpTrail.z + camPos.z,
                                    t.length(), t.minSpeed());
                            if (trailMap == null) trailMap = new HashMap<>();
                            trailMap.put(layerIdx, buf);
                        }
                    }
                    IntFunction<ParametricGeometryRenderer.TrailBuffer> trailProvider =
                            trailMap == null ? null : trailMap::get;
                    CurioVfxClient.queueBoneVfx(
                            att.layers(), new Matrix4f(pose.last().pose()),
                            EVAL_CTX.snapshot(), camPos, wearerMid, trailProvider, camRot);
                } else {
                    ParametricGeometryRenderer.renderLayers(
                            att.layers(), pose, collector::submitCustomGeometry, EVAL_CTX.snapshot(), 1.0F,
                            camPos, wearerMid, null, camRot);
                }
            } finally {
                pose.popPose();
            }
        }
    }

    private static @Nullable ModelPart resolveBone(HumanoidModel<?> model, CurioVfxAttachment.AnchorBone bone) {
        return switch (bone) {
            case ORIGIN -> null;
            case HEAD -> model.head;
            case BODY -> model.body;
            case LEFT_ARM -> model.leftArm;
            case RIGHT_ARM -> model.rightArm;
            case LEFT_LEG -> model.leftLeg;
            case RIGHT_LEG -> model.rightLeg;
        };
    }

    private static void populateWearerContext(VfxExpr.EvalContext ctx, LivingEntity wearer,
                                              double tSec, double worldTime, Vec3 camPos,
                                              @Nullable CompoundTag customData) {
        ctx.reset();
        ctx.t = tSec;
        ctx.p = 0.0;
        ctx.worldTime = worldTime;
        ctx.hp = wearer.getHealth();
        ctx.maxHp = Math.max(1.0, wearer.getMaxHealth());
        ctx.hpRatio = Math.clamp(ctx.hp / ctx.maxHp, 0.0, 1.0);
        Vec3 vel = wearer.getDeltaMovement();
        ctx.speed = Math.hypot(vel.x, vel.z);
        ctx.vy = vel.y;
        ctx.sneaking = wearer.isShiftKeyDown() ? 1.0 : 0.0;
        ctx.inAir = wearer.onGround() ? 0.0 : 1.0;
        ctx.swing = wearer.getAttackAnim(0.0F);
        ctx.camDist = wearer.position().distanceTo(camPos);
        if (customData != null) {
            ctx.itemData = (k, fb) -> customData.get(k) instanceof NumericTag num ? num.doubleValue() : fb;
        }
    }
}
