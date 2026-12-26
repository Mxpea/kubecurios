package com.aurelith.kubecurios.visual.vfx;

import dev.latvian.mods.rhino.Wrapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Declarative worn-curio VFX specification attached via {@code CurioBuilder.curioVfx(...)}.
 * Rendered purely client-side from equipped Curios slots with zero extra runtime sync packets.
 */
public record CurioVfxAttachment(AnchorBone bone, List<VfxSpec.GeometryLayer> layers) {
    public static final int MAX_ATTACHMENTS = 8;
    public static final int MAX_TOTAL_LAYERS = VfxSpec.MAX_LAYERS;

    public CurioVfxAttachment {
        layers = List.copyOf(layers);
    }

    public enum AnchorBone {
        ORIGIN, HEAD, BODY, LEFT_ARM, RIGHT_ARM, LEFT_LEG, RIGHT_LEG;

        public static AnchorBone parse(@Nullable Object raw) {
            Object unwrapped = Wrapper.unwrapped(raw);
            if (unwrapped == null) {
                return ORIGIN;
            }
            String s = unwrapped.toString().strip().toLowerCase(Locale.ROOT);
            return switch (s) {
                case "origin", "root", "" -> ORIGIN;
                case "head" -> HEAD;
                case "body", "torso", "chest" -> BODY;
                case "left_arm" -> LEFT_ARM;
                case "right_arm" -> RIGHT_ARM;
                case "left_leg" -> LEFT_LEG;
                case "right_leg" -> RIGHT_LEG;
                default -> throw new IllegalArgumentException("Unknown curio VFX bone anchor: " + s);
            };
        }
    }

    public static final class Builder {
        private final List<CurioVfxAttachment> attachments = new ArrayList<>();
        private int totalLayers;

        public Builder geometry(@Nullable Map<String, ?> options) {
            var opts = CurioVfx.unwrapMap(options);
            var bone = AnchorBone.parse(opts.get("bone"));
            var layers = CurioVfx.parseGeometryLayers(opts);
            return add(bone, layers);
        }

        public Builder magicCircle(@Nullable Map<String, ?> options) {
            var opts = new LinkedHashMap<>(CurioVfx.unwrapMap(options));
            var bone = AnchorBone.parse(opts.get("bone"));
            var spec = CurioVfx.buildMagicCircleSpec(opts);
            return add(bone, spec.layers());
        }

        public Builder trail(@Nullable Map<String, ?> options) {
            var opts = new LinkedHashMap<>(CurioVfx.unwrapMap(options));
            opts.putIfAbsent("type", "trail");
            var bone = AnchorBone.parse(opts.get("bone"));
            var layers = CurioVfx.parseGeometryLayers(opts);
            return add(bone, layers);
        }

        public Builder glb(@Nullable Map<String, ?> options) {
            var opts = new LinkedHashMap<>(CurioVfx.unwrapMap(options));
            opts.putIfAbsent("type", "glb");
            var bone = AnchorBone.parse(opts.get("bone"));
            var layers = CurioVfx.parseGeometryLayers(opts);
            return add(bone, layers);
        }

        private Builder add(AnchorBone bone, List<VfxSpec.GeometryLayer> layers) {
            if (layers.isEmpty()) {
                throw new IllegalArgumentException("Curio VFX attachment requires at least one layer");
            }
            if (attachments.size() >= MAX_ATTACHMENTS) {
                throw new IllegalArgumentException("Curio VFX exceeds max attachments " + MAX_ATTACHMENTS);
            }
            if (totalLayers + layers.size() > MAX_TOTAL_LAYERS) {
                throw new IllegalArgumentException("Curio VFX exceeds max total layers " + MAX_TOTAL_LAYERS);
            }
            totalLayers += layers.size();
            attachments.add(new CurioVfxAttachment(bone, layers));
            return this;
        }

        public List<CurioVfxAttachment> build() {
            return List.copyOf(attachments);
        }
    }
}
