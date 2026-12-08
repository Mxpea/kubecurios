package com.aurelith.kubecurios.visual;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class CurioHudConfig {
    public enum Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue ENABLED;
    private static final ModConfigSpec.EnumValue<Corner> CORNER;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("battleHud");
        ENABLED = builder.comment("Show equipped curios that opt in with hudDisplay().").define("enabled", true);
        CORNER = builder.comment("Screen corner used by the battle HUD.").defineEnum("corner", Corner.TOP_LEFT);
        builder.pop();
        SPEC = builder.build();
    }

    private CurioHudConfig() {}

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC);
    }

    public static boolean enabled() {
        return ENABLED.get();
    }

    public static Corner corner() {
        return CORNER.get();
    }
}
