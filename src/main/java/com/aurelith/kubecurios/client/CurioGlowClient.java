package com.aurelith.kubecurios.client;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.visual.CurioGlow;
import com.google.common.reflect.TypeToken;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.client.renderstate.AvatarRenderStateModifier;
import net.neoforged.neoforge.client.renderstate.RegisterRenderStateModifiersEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = KubeCurios.MODID, value = Dist.CLIENT)
public final class CurioGlowClient {
    private static Map<Integer, Integer> colors = Map.of();
    private static @Nullable ClientLevel world;

    private CurioGlowClient() {}

    @SubscribeEvent
    public static void registerPayload(RegisterClientPayloadHandlersEvent event) {
        event.register(CurioGlow.SyncGlowPayload.TYPE, (packet, context) -> {
            var level = Minecraft.getInstance().level;
            useWorld(level);
            if (level != null && level.dimension().identifier().equals(packet.dimension())) {
                colors = Map.copyOf(packet.colors());
            }
        });
    }

    @SubscribeEvent
    public static void registerRenderState(RegisterRenderStateModifiersEvent event) {
        event.registerEntityModifier(new TypeToken<LivingEntityRenderer<LivingEntity, LivingEntityRenderState, ?>>() {},
                (entity, state) -> {
                    if (!(entity instanceof Avatar && entity instanceof ClientAvatarEntity)) {
                        apply(entity, state);
                    }
                });
        event.registerAvatarEntityModifier(new AvatarRenderStateModifier() {
            @Override
            public <T extends Avatar & ClientAvatarEntity> void accept(T avatar, AvatarRenderState state) {
                apply(avatar, state);
            }
        });
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        useWorld(Minecraft.getInstance().level);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        world = null;
        colors = Map.of();
    }

    private static void apply(LivingEntity entity, LivingEntityRenderState state) {
        useWorld(Minecraft.getInstance().level);
        if (entity.level() == world) {
            Integer color = colors.get(entity.getId());
            if (color != null) {
                state.outlineColor = color | 0xFF000000;
            }
        }
    }

    private static void useWorld(@Nullable ClientLevel level) {
        if (world != level) {
            world = level;
            colors = Map.of();
        }
    }
}
