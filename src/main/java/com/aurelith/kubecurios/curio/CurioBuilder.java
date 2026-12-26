package com.aurelith.kubecurios.curio;

import com.aurelith.kubecurios.KubeCurios;
import com.aurelith.kubecurios.MyCuriosUtils;
import com.aurelith.kubecurios.combat.CurioAggro;
import com.aurelith.kubecurios.combat.CurioCombatEffects;
import com.aurelith.kubecurios.script.CurioActiveSkill;
import com.aurelith.kubecurios.script.CurioEffects;
import com.aurelith.kubecurios.script.CurioScriptContext;
import com.aurelith.kubecurios.script.CurioScripts;
import com.aurelith.kubecurios.visual.CurioArmorAppearance;
import com.aurelith.kubecurios.visual.CurioItemAppearance;
import com.aurelith.kubecurios.visual.CurioSlotContext;
import com.aurelith.kubecurios.visual.CurioTooltipContext;
import com.aurelith.kubecurios.visual.vfx.CurioVfxAttachment;
import dev.latvian.mods.kubejs.item.ItemBuilder;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CurioAttributeModifiers;
import top.theillusivec4.curios.api.CuriosDataComponents;
import top.theillusivec4.curios.api.CuriosSlotTypes;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

public final class CurioBuilder extends ItemBuilder {
    private final Set<String> slots = new LinkedHashSet<>();
    private final List<AttributeSpec> attributes = new ArrayList<>();
    private final List<HeldTooltip> heldTooltips = new ArrayList<>();
    private final List<Consumer<CurioTooltipContext>> dynamicTooltips = new ArrayList<>();
    private @Nullable SlotGlow slotGlow;
    private @Nullable SlotBadge slotBadge;
    private @Nullable SlotBar slotBar;
    private boolean hudDisplay;
    private final Map<EquipmentSlot, CurioArmorAppearance> armorAppearances = new EnumMap<>(EquipmentSlot.class);
    private @Nullable CurioItemAppearance itemAppearance;
    private final List<CurioItemAppearance> modelAppearances = new ArrayList<>();
    private final List<CurioVfxAttachment> curioVfxAttachments = new ArrayList<>();
    private Consumer<EquipContext> equipCallback;
    private Consumer<EquipContext> unequipCallback;
    private @Nullable CurioCombatEffects.HurtTrigger hurtTrigger;
    private @Nullable String activeCommand;
    private int activeCooldownTicks = 20;
    private double hostileDetectionRangePercent;
    private double provokeRadius;
    private final Set<CurioAggro.HostileFilter> ignoredHostileMobs = new LinkedHashSet<>();
    private double incomingDamagePercent;
    private double outgoingDamagePercent;
    private final Map<CurioCombatEffects.DamageFilter, Double> damageByType = new LinkedHashMap<>();
    private boolean hideAttributes;
    private @Nullable Identifier scriptId;
    private final Map<CurioScripts.Hook, CurioScripts.Handler> inlineHandlers = new EnumMap<>(CurioScripts.Hook.class);
    private int fatalDamageCooldownTicks = 6000;
    private int fatalDamagePriority;
    private boolean distinctBySlot;

    public CurioBuilder(Identifier id) {
        super(id);
        maxStackSize(1);
    }

    public CurioBuilder slot(CurioSlot slot) {
        slots.add(slot.id());
        return this;
    }

    public CurioBuilder attribute(String attribute, double amount, String operation) {
        if (!Double.isFinite(amount)) {
            throw new IllegalArgumentException("Non-finite Curio attribute amount for " + id);
        }
        var op = CurioEffects.parseOperation(operation);
        attributes.add(new AttributeSpec(Identifier.parse(attribute), amount, op));
        return this;
    }

    public CurioBuilder script(String id) {
        var parsed = CurioScripts.parseId(id);
        if (scriptId != null && !scriptId.equals(parsed)) {
            throw new IllegalArgumentException("Curio " + this.id + " already binds script " + scriptId);
        }
        scriptId = parsed;
        return this;
    }

    public CurioBuilder onHit(Function<CurioScriptContext.Combat, Object> callback) {
        return combatCallback(CurioScripts.Hook.HIT, CurioScriptContext.Combat.class, callback);
    }

    public CurioBuilder onKill(Function<CurioScriptContext.CombatSource, Object> callback) {
        return combatCallback(CurioScripts.Hook.KILL, CurioScriptContext.CombatSource.class, callback);
    }

    public CurioBuilder onFatalDamage(Function<CurioScriptContext.CombatSource, Object> callback) {
        return combatCallback(CurioScripts.Hook.FATAL_DAMAGE, CurioScriptContext.CombatSource.class, callback);
    }

    public CurioBuilder onFatalDamage(int cooldownTicks, Function<CurioScriptContext.CombatSource, Object> callback) {
        return fatalDamageCooldown(cooldownTicks).onFatalDamage(callback);
    }

    public CurioBuilder fatalDamageCooldown(int ticks) {
        if (ticks <= 0) {
            throw new IllegalArgumentException("Curio fatal damage cooldown must be positive for " + id);
        }
        fatalDamageCooldownTicks = ticks;
        return this;
    }

    public CurioBuilder fatalDamagePriority(int priority) {
        fatalDamagePriority = priority;
        return this;
    }

    public CurioBuilder distinctBySlot() {
        distinctBySlot = true;
        return this;
    }

    private <T extends CurioScriptContext> CurioBuilder combatCallback(CurioScripts.Hook hook, Class<T> type,
                                                                      Function<T, Object> callback) {
        Objects.requireNonNull(callback, "Curio combat callback");
        if (inlineHandlers.put(hook, context -> callback.apply(type.cast(context))) != null) {
            KubeCurios.LOGGER.warn("Curio '{}' overwrites previously registered {} callback", id, hook.scriptName());
        }
        return this;
    }

    public CurioBuilder armorAppearance(String part, String equipmentAsset) {
        var appearance = CurioArmorAppearance.parse(part, equipmentAsset);
        armorAppearances.put(appearance.slot(), appearance);
        return this;
    }

    public CurioBuilder itemAppearance(String anchor, double x, double y, double z, double scale) {
        itemAppearance = CurioItemAppearance.parse(anchor, x, y, z, scale);
        return this;
    }

    public CurioBuilder itemAppearance(String anchor, String modelId, double x, double y, double z, double scale) {
        modelAppearances.add(CurioItemAppearance.parse(anchor, x, y, z, scale, Identifier.parse(modelId)));
        return this;
    }

    public CurioBuilder curioVfx(Consumer<CurioVfxAttachment.Builder> config) {
        Objects.requireNonNull(config, "Curio VFX configurator");
        var builder = new CurioVfxAttachment.Builder();
        config.accept(builder);
        var built = builder.build();
        if (curioVfxAttachments.size() + built.size() > CurioVfxAttachment.MAX_ATTACHMENTS) {
            throw new IllegalArgumentException("Curio " + id + " exceeds max VFX attachments "
                    + CurioVfxAttachment.MAX_ATTACHMENTS);
        }
        int layers = curioVfxAttachments.stream().mapToInt(a -> a.layers().size()).sum()
                + built.stream().mapToInt(a -> a.layers().size()).sum();
        if (layers > CurioVfxAttachment.MAX_TOTAL_LAYERS) {
            throw new IllegalArgumentException("Curio " + id + " exceeds max VFX layers "
                    + CurioVfxAttachment.MAX_TOTAL_LAYERS);
        }
        curioVfxAttachments.addAll(built);
        return this;
    }

    private List<CurioItemAppearance> itemAppearances() {
        if (itemAppearance == null) {
            return List.copyOf(modelAppearances);
        }
        var appearances = new ArrayList<CurioItemAppearance>(modelAppearances.size() + 1);
        appearances.add(itemAppearance);
        appearances.addAll(modelAppearances);
        return List.copyOf(appearances);
    }

    public CurioBuilder holdTooltip(String key, Component title, Component... lines) {
        if (key == null) {
            throw new IllegalArgumentException("Curio holdTooltip requires a non-null key for " + id);
        }
        if (title == null) {
            throw new IllegalArgumentException("Curio holdTooltip requires a non-null title for " + id);
        }
        String normalized = key.strip().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || lines == null || lines.length == 0) {
            throw new IllegalArgumentException("Curio holdTooltip requires a key and at least one detail line for " + id);
        }
        for (int i = 0; i < lines.length; i++) {
            if (lines[i] == null) {
                throw new IllegalArgumentException("Curio holdTooltip detail line " + i + " must not be null for " + id);
            }
        }
        heldTooltips.add(new HeldTooltip(normalized, title, List.of(lines), null));
        return this;
    }

    public CurioBuilder dynamicTooltip(Consumer<CurioTooltipContext> callback) {
        dynamicTooltips.add(Objects.requireNonNull(callback));
        return this;
    }

    public CurioBuilder slotGlow(int rgbColor) {
        return slotGlow(rgbColor, "pulse");
    }

    public CurioBuilder slotGlow(int rgbColor, String mode) {
        slotGlow = new SlotGlow(rgbColor, switch (mode.strip().toLowerCase(Locale.ROOT)) {
            case "pulse" -> GlowMode.PULSE;
            case "solid" -> GlowMode.SOLID;
            case "ready" -> GlowMode.READY;
            default -> throw new IllegalArgumentException("Unknown slot glow mode for " + id + ": " + mode);
        });
        return this;
    }

    public CurioBuilder slotBadge(Function<CurioSlotContext, Object> provider) {
        return slotBadge(provider, 0xFFFFFF);
    }

    public CurioBuilder slotBadge(Function<CurioSlotContext, Object> provider, int rgbColor) {
        slotBadge = new SlotBadge(Objects.requireNonNull(provider), rgbColor);
        return this;
    }

    public CurioBuilder slotBar(Function<CurioSlotContext, Double> progressProvider, int rgbColor) {
        slotBar = new SlotBar(Objects.requireNonNull(progressProvider), rgbColor);
        return this;
    }

    public CurioBuilder hudDisplay() {
        hudDisplay = true;
        return this;
    }

    public CurioBuilder holdDynamicTooltip(String key, Component title, Consumer<CurioTooltipContext> callback) {
        if (key == null) {
            throw new IllegalArgumentException("Curio holdDynamicTooltip requires a non-null key for " + id);
        }
        if (title == null) {
            throw new IllegalArgumentException("Curio holdDynamicTooltip requires a non-null title for " + id);
        }
        String normalized = key.strip().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Curio holdDynamicTooltip requires a key for " + id);
        }
        heldTooltips.add(new HeldTooltip(normalized, title, List.of(), Objects.requireNonNull(callback)));
        return this;
    }

    public CurioBuilder onEquip(Consumer<EquipContext> callback) {
        if (this.equipCallback != null) {
            KubeCurios.LOGGER.warn("Curio '{}' overwrites previously registered onEquip callback", id);
        }
        this.equipCallback = callback;
        return this;
    }

    public CurioBuilder onUnequip(Consumer<EquipContext> callback) {
        if (this.unequipCallback != null) {
            KubeCurios.LOGGER.warn("Curio '{}' overwrites previously registered onUnequip callback", id);
        }
        this.unequipCallback = callback;
        return this;
    }

    public CurioBuilder onHurtCommand(String command, int cooldownTicks) {
        return onHurtCommand(command, cooldownTicks, "self");
    }

    public CurioBuilder onHurtCommand(String command, int cooldownTicks, String executor) {
        return onHurtCommand(command, cooldownTicks, executor, 100);
    }

    public CurioBuilder onHurtCommand(String command, int cooldownTicks, double chancePercent) {
        return onHurtCommand(command, cooldownTicks, "self", chancePercent);
    }

    public CurioBuilder onHurtCommand(String command, int cooldownTicks, String executor, double chancePercent) {
        String line = requireCommand(command);
        requireCooldown(cooldownTicks);
        if (!Double.isFinite(chancePercent) || chancePercent < 0 || chancePercent > 100) {
            throw new IllegalArgumentException("Curio command chance must be between 0 and 100 for " + id);
        }
        var trigger = switch (executor) {
            case "self" -> new CurioCombatEffects.HurtTrigger(cooldownTicks, chancePercent,
                    (wearer, attacker) -> CurioCombatEffects.runCommand(wearer, line));
            case "attacker" -> new CurioCombatEffects.HurtTrigger(cooldownTicks, chancePercent,
                    (wearer, attacker) -> CurioCombatEffects.runCommand(attacker, line));
            default -> throw new IllegalArgumentException("Curio command executor must be 'self' or 'attacker' for " + id);
        };
        if (hurtTrigger != null) {
            KubeCurios.LOGGER.warn("Curio '{}' overwrites previously registered hurt trigger", id);
        }
        hurtTrigger = trigger;
        return this;
    }

    public CurioBuilder hostileDetectionRangePercent(double percent) {
        if (!Double.isFinite(percent) || percent < -100) {
            throw new IllegalArgumentException("Curio detection range percent must be finite and at least -100 for " + id);
        }
        hostileDetectionRangePercent = percent;
        return this;
    }

    public CurioBuilder provokeNeutralMobs(double radius) {
        if (!Double.isFinite(radius) || radius < 0 || radius > 128) {
            throw new IllegalArgumentException("Curio provocation radius must be between 0 and 128 blocks for " + id);
        }
        provokeRadius = radius;
        return this;
    }

    public CurioBuilder ignoreHostileMob(String typeOrTag) {
        ignoredHostileMobs.add(CurioAggro.HostileFilter.parse(typeOrTag));
        return this;
    }

    public CurioBuilder onActiveCommand(String command, int cooldownTicks) {
        String line = requireCommand(command);
        activeSkillCooldown(cooldownTicks);
        if (activeCommand != null) {
            KubeCurios.LOGGER.warn("Curio '{}' overwrites previously registered onActiveCommand", id);
        }
        activeCommand = line;
        return this;
    }

    public CurioBuilder activeSkillCooldown(int cooldownTicks) {
        if (cooldownTicks <= 0) {
            throw new IllegalArgumentException("Curio active skill cooldown must be positive for " + id);
        }
        activeCooldownTicks = cooldownTicks;
        return this;
    }

    private String requireCommand(String command) {
        String line = command.strip();
        if (command.contains("\n") || command.contains("\r") || line.isEmpty() || line.equals("/")) {
            throw new IllegalArgumentException("Expected one nonempty Curio command for " + id);
        }
        return line;
    }

    /** Existing scripts can migrate to onHurtCommand. */
    @Deprecated
    public CurioBuilder resistanceOnHurt(int durationTicks, int cooldownTicks) {
        if (durationTicks <= 0) {
            throw new IllegalArgumentException("Curio resistance duration must be positive for " + id);
        }
        requireCooldown(cooldownTicks);
        if (hurtTrigger != null) {
            KubeCurios.LOGGER.warn("Curio '{}' overwrites previously registered hurt trigger", id);
        }
        hurtTrigger = new CurioCombatEffects.HurtTrigger(cooldownTicks, 100,
                (wearer, attacker) -> wearer.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, durationTicks)));
        return this;
    }

    /** Existing scripts can migrate to outgoingDamagePercent. */
    @Deprecated
    public CurioBuilder damageBonusPercent(double percent) {
        return outgoingDamagePercent(percent);
    }

    public CurioBuilder incomingDamagePercent(double percent) {
        incomingDamagePercent = requireDamagePercent(percent);
        return this;
    }

    public CurioBuilder outgoingDamagePercent(double percent) {
        outgoingDamagePercent = requireDamagePercent(percent);
        return this;
    }

    public CurioBuilder incomingDamageTypePercent(String typeOrTag, double percent) {
        requireDamagePercent(percent);
        var filter = CurioCombatEffects.DamageFilter.parse(typeOrTag);
        if (percent == 0) {
            damageByType.remove(filter);
        } else {
            damageByType.put(filter, percent);
        }
        return this;
    }

    public CurioBuilder armor(double amount) {
        return attribute("minecraft:armor", amount, "add_value");
    }

    public CurioBuilder armorToughness(double amount) {
        return attribute("minecraft:armor_toughness", amount, "add_value");
    }

    public CurioBuilder hideAttribute() {
        hideAttributes = true;
        return this;
    }

    private void requireCooldown(int ticks) {
        if (ticks <= 0) {
            throw new IllegalArgumentException("Curio hurt cooldown must be positive for " + id);
        }
    }

    private double requireDamagePercent(double percent) {
        if (!Double.isFinite(percent) || percent < -100) {
            throw new IllegalArgumentException("Curio damage percent must be finite and at least -100 for " + id);
        }
        return percent;
    }

    @Override
    public Item createObject() {
        if (slots.isEmpty()) {
            throw new IllegalStateException("Specify at least one Curios slot for " + id);
        }
        Item.Properties properties = createItemProperties();
        if (!attributes.isEmpty()) {
            var modifiers = CurioAttributeModifiers.builder();
            for (int i = 0; i < attributes.size(); i++) {
                var spec = attributes.get(i);
                var attribute = BuiltInRegistries.ATTRIBUTE.get(spec.id()).orElseThrow(
                        () -> new IllegalArgumentException("Unknown attribute " + spec.id() + " for " + id));
                var modifierId = id.withPrefix("curio/").withSuffix("/" + i);
                modifiers.addModifier(attribute, new AttributeModifier(modifierId, spec.amount(), spec.operation()));
            }
            properties.component(CuriosDataComponents.ATTRIBUTE_MODIFIERS, modifiers.build().withTooltip(!hideAttributes));
        }
        var combatEffects = hurtTrigger == null && incomingDamagePercent == 0 && outgoingDamagePercent == 0 && damageByType.isEmpty()
                ? null : new CurioCombatEffects(hurtTrigger, incomingDamagePercent,
                        outgoingDamagePercent, new LinkedHashMap<>(damageByType));
        var tooltips = new ArrayList<Component>();
        int activeSkillTooltipIndex = 0;
        if (!hideAttributes) {
            if (combatEffects != null) {
                tooltips.addAll(combatEffects.tooltips());
            }
            if (hostileDetectionRangePercent != 0) {
                boolean increase = hostileDetectionRangePercent > 0;
                tooltips.add(Component.translatable("kubecurios.tooltip.detection." + (increase ? "increase" : "decrease"),
                        CurioCombatEffects.formatPercent(hostileDetectionRangePercent))
                        .withStyle(increase ? ChatFormatting.RED : ChatFormatting.BLUE));
            }
            activeSkillTooltipIndex = tooltips.size();
            if (provokeRadius > 0) {
                tooltips.add(Component.translatable("kubecurios.tooltip.aggro.provoke",
                        CurioCombatEffects.formatNumber(provokeRadius)).withStyle(ChatFormatting.RED));
            }
            for (var filter : ignoredHostileMobs) {
                tooltips.add(Component.translatable("kubecurios.tooltip.aggro.ignore", filter.label()).withStyle(ChatFormatting.BLUE));
            }
        }
        Item item = new ScriptedCurioItem(properties, equipCallback, unequipCallback, combatEffects, List.copyOf(tooltips),
                activeSkillTooltipIndex, hideAttributes, Set.copyOf(slots), scriptId, Map.copyOf(armorAppearances),
                itemAppearances(), List.copyOf(curioVfxAttachments), hostileDetectionRangePercent, activeCommand, activeCooldownTicks,
                new CurioAggro.Rules(provokeRadius, Set.copyOf(ignoredHostileMobs)),
                List.copyOf(heldTooltips), List.copyOf(dynamicTooltips),
                slotGlow == null && slotBadge == null && slotBar == null ? null : new SlotVisual(slotGlow, slotBadge, slotBar),
                hudDisplay, Map.copyOf(inlineHandlers), fatalDamageCooldownTicks, fatalDamagePriority, distinctBySlot);
        slots.forEach(slot -> CurioSlotWhitelist.allow(slot, id));
        return item;
    }

    private record AttributeSpec(Identifier id, double amount, AttributeModifier.Operation operation) {}

    public record HeldTooltip(String key, Component title, List<Component> lines, @Nullable Consumer<CurioTooltipContext> callback) {}

    public enum GlowMode { SOLID, PULSE, READY }
    public record SlotGlow(int color, GlowMode mode) {}
    public record SlotBadge(Function<CurioSlotContext, Object> provider, int color) {}
    public record SlotBar(Function<CurioSlotContext, Double> provider, int color) {}
    public record SlotVisual(@Nullable SlotGlow glow, @Nullable SlotBadge badge, @Nullable SlotBar bar) {}

    /** Java-owned item ID and slot data; scripts do not have to inspect ItemStack wrappers. */
    public record EquipContext(LivingEntity entity, String slot, int index, String itemId) {}

    public static final class ScriptedCurioItem extends Item implements ICurioItem {
        private static final Component ACTIVE_SKILL_TOOLTIP = Component.translatable(
                "kubecurios.tooltip.active_skill", Component.keybind(CurioActiveSkill.KEY_NAME));

        private final Consumer<EquipContext> equipCallback;
        private final Consumer<EquipContext> unequipCallback;
        private final @Nullable CurioCombatEffects combatEffects;
        private final List<Component> combatTooltips;
        private final int activeSkillTooltipIndex;
        private final boolean hideAttributes;
        private final Set<String> slots;
        private final @Nullable Identifier scriptId;
        private final Map<EquipmentSlot, CurioArmorAppearance> armorAppearances;
        private final List<CurioItemAppearance> itemAppearances;
        private final List<CurioVfxAttachment> curioVfxAttachments;
        private final double hostileDetectionRangePercent;
        private final @Nullable String activeCommand;
        private final CurioActiveSkill activeSkillSpec;
        private final CurioAggro.Rules aggroRules;
        private final List<HeldTooltip> heldTooltips;
        private final List<Consumer<CurioTooltipContext>> dynamicTooltips;
        private final boolean hasDynamicTooltips;
        private final @Nullable SlotVisual slotVisual;
        private final boolean hudDisplay;
        private final Map<CurioScripts.Hook, CurioScripts.Handler> inlineHandlers;
        private final int fatalDamageCooldownTicks;
        private final int fatalDamagePriority;
        private final boolean distinctBySlot;

        private ScriptedCurioItem(Properties properties, Consumer<EquipContext> equipCallback,
                                  Consumer<EquipContext> unequipCallback, @Nullable CurioCombatEffects combatEffects,
                                  List<Component> combatTooltips, int activeSkillTooltipIndex, boolean hideAttributes,
                                  Set<String> slots, @Nullable Identifier scriptId,
                                  Map<EquipmentSlot, CurioArmorAppearance> armorAppearances,
                                  List<CurioItemAppearance> itemAppearances, List<CurioVfxAttachment> curioVfxAttachments,
                                  double hostileDetectionRangePercent,
                                  @Nullable String activeCommand, int activeCooldownTicks, CurioAggro.Rules aggroRules,
                                  List<HeldTooltip> heldTooltips, List<Consumer<CurioTooltipContext>> dynamicTooltips,
                                  @Nullable SlotVisual slotVisual, boolean hudDisplay,
                                  Map<CurioScripts.Hook, CurioScripts.Handler> inlineHandlers,
                                  int fatalDamageCooldownTicks, int fatalDamagePriority, boolean distinctBySlot) {
            super(properties);
            this.equipCallback = equipCallback;
            this.unequipCallback = unequipCallback;
            this.combatEffects = combatEffects;
            this.combatTooltips = combatTooltips;
            this.activeSkillTooltipIndex = activeSkillTooltipIndex;
            this.hideAttributes = hideAttributes;
            this.slots = slots;
            this.scriptId = scriptId;
            this.armorAppearances = armorAppearances;
            this.itemAppearances = itemAppearances;
            this.curioVfxAttachments = curioVfxAttachments;
            this.hostileDetectionRangePercent = hostileDetectionRangePercent;
            this.activeCommand = activeCommand;
            this.activeSkillSpec = new CurioActiveSkill(activeCommand, activeCooldownTicks);
            this.aggroRules = aggroRules;
            this.heldTooltips = heldTooltips;
            this.dynamicTooltips = dynamicTooltips;
            this.hasDynamicTooltips = !dynamicTooltips.isEmpty() || heldTooltips.stream().anyMatch(section -> section.callback() != null);
            this.slotVisual = slotVisual;
            this.hudDisplay = hudDisplay;
            this.inlineHandlers = inlineHandlers;
            this.fatalDamageCooldownTicks = fatalDamageCooldownTicks;
            this.fatalDamagePriority = fatalDamagePriority;
            this.distinctBySlot = distinctBySlot;
        }

        public void validateScript() {
            if (scriptId != null && script() == null) {
                KubeCurios.LOGGER.error("Curio '{}' references undefined script '{}'",
                        BuiltInRegistries.ITEM.getKey(this), scriptId);
            }
        }

        public boolean hasCombatEffects() {
            return combatEffects != null || script() != null || !inlineHandlers.isEmpty();
        }

        public boolean hasHandler(CurioScripts.Hook hook) {
            var resolved = script();
            return inlineHandlers.containsKey(hook) || (resolved != null && resolved.handlers().containsKey(hook));
        }

        public @Nullable CurioScripts.Handler inlineHandler(CurioScripts.Hook hook) {
            return inlineHandlers.get(hook);
        }

        public int fatalDamageCooldownTicks() {
            return fatalDamageCooldownTicks;
        }

        public int fatalDamagePriority() {
            return fatalDamagePriority;
        }

        public boolean distinctBySlot() {
            return distinctBySlot;
        }

        public boolean showsOnHud() {
            return hudDisplay && (activeSkill() != null || (slotVisual != null
                    && (slotVisual.badge() != null || slotVisual.bar() != null)));
        }

        public @Nullable SlotVisual slotVisual() {
            return slotVisual;
        }

        public List<HeldTooltip> heldTooltips() {
            return heldTooltips;
        }

        public List<Consumer<CurioTooltipContext>> dynamicTooltips() {
            return dynamicTooltips;
        }

        public boolean hasDynamicTooltips() {
            return hasDynamicTooltips;
        }

        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
                                    Consumer<Component> builder, TooltipFlag flag) {
            super.appendHoverText(stack, context, display, builder, flag);
            boolean showActiveSkill = !hideAttributes && activeSkill() != null;
            for (int i = 0; i < combatTooltips.size(); i++) {
                if (showActiveSkill && i == activeSkillTooltipIndex) {
                    builder.accept(ACTIVE_SKILL_TOOLTIP);
                }
                builder.accept(combatTooltips.get(i));
            }
            if (showActiveSkill && activeSkillTooltipIndex == combatTooltips.size()) {
                builder.accept(ACTIVE_SKILL_TOOLTIP);
            }
        }

        @Override
        public List<Component> getAttributesTooltip(List<Component> tooltips, TooltipContext context, ItemStack stack) {
            // Curios 15 builds these lines without checking the component's showInTooltip flag.
            return hideAttributes ? List.of() : ICurioItem.super.getAttributesTooltip(tooltips, context, stack);
        }

        public boolean appliesTo(String slot) {
            String universal = CuriosSlotTypes.Preset.CURIO.id();
            return slots.contains(slot) || universal.equals(slot) || slots.contains(universal);
        }

        public @Nullable CurioScripts.Definition script() {
            return scriptId == null ? null : CurioScripts.get(scriptId);
        }

        public @Nullable CurioCombatEffects combatEffects() {
            return combatEffects;
        }

        public double hostileDetectionRangePercent() {
            return hostileDetectionRangePercent;
        }

        public @Nullable CurioActiveSkill activeSkill() {
            if (activeCommand != null) {
                return activeSkillSpec;
            }
            var resolved = script();
            return resolved != null && resolved.handlers().containsKey(CurioScripts.Hook.ACTIVATE) ? activeSkillSpec : null;
        }

        public CurioAggro.Rules aggroRules() {
            return aggroRules;
        }

        public Map<EquipmentSlot, CurioArmorAppearance> armorAppearances() {
            return armorAppearances;
        }

        public List<CurioItemAppearance> itemAppearances() {
            return itemAppearances;
        }

        public List<CurioVfxAttachment> curioVfxAttachments() {
            return curioVfxAttachments;
        }

        private boolean tracksWearTime() {
            return script() != null || !inlineHandlers.isEmpty() || hasDynamicTooltips;
        }

        @Override
        public void curioTick(SlotContext context, ItemStack stack) {
            var wearer = context.entity();
            if (context.cosmetic() || !appliesTo(context.identifier()) || wearer == null || !wearer.isAlive()
                    || stack.isEmpty() || !(wearer.level() instanceof ServerLevel level)) {
                return;
            }
            if (tracksWearTime()) {
                String item = MyCuriosUtils.itemId(stack);
                if (item != null) {
                    CurioWearTime.tick(wearer, item, level.getServer().getTickCount());
                }
            }
            if (aggroRules.provokeRadius() > 0 && wearer.tickCount % 10 == 0) {
                CurioAggro.tickProvocation(wearer, level, context.identifier(), context.index());
            }
        }

        @Override
        public void onEquip(SlotContext context, ItemStack previous, ItemStack stack) {
            invokeCallback("onEquip", equipCallback, context, stack);
        }

        @Override
        public void onUnequip(SlotContext context, ItemStack next, ItemStack stack) {
            invokeCallback("onUnequip", unequipCallback, context, stack);
        }

        private void invokeCallback(String name, Consumer<EquipContext> callback, SlotContext context, ItemStack stack) {
            var entity = context.entity();
            if (callback == null || entity == null || entity.level().isClientSide() || context.cosmetic()
                    || !appliesTo(context.identifier())) {
                return;
            }
            String itemId = MyCuriosUtils.itemId(stack);
            if (itemId == null) {
                return;
            }
            try {
                callback.accept(new EquipContext(entity, context.identifier(), context.index(), itemId));
            } catch (RuntimeException ex) {
                KubeCurios.LOGGER.error("Curio {} failed for {} in {}[{}]", name, itemId, context.identifier(), context.index(), ex);
            }
        }
    }
}
