package com.aurelith.kubecurios.script;

import com.aurelith.kubecurios.combat.CurioAggro;
import com.aurelith.kubecurios.combat.CurioFatalCooldown;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.visual.CurioBeam;
import com.aurelith.kubecurios.visual.CurioGlow;
import com.aurelith.kubecurios.visual.vfx.CurioVfx;
import dev.latvian.mods.rhino.BaseFunction;
import dev.latvian.mods.rhino.Context;
import dev.latvian.mods.rhino.CustomMember;
import dev.latvian.mods.rhino.NativeJavaObject;
import dev.latvian.mods.rhino.Scriptable;
import dev.latvian.mods.rhino.ScriptRuntime;
import dev.latvian.mods.rhino.type.TypeInfo;
import dev.latvian.mods.rhino.util.CustomJavaToJsWrapper;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public class CurioScriptContext implements CustomJavaToJsWrapper {
    private final LivingEntity entity;
    private final CurioEquipment.Key scopeKey;
    private final String itemId;
    private final CurioEquipment.Slot source;
    private final long equippedTicks;
    private final Consumer<String> diagnostic;
    private boolean active = true;
    private boolean readOnlySlot;
    private boolean activation;
    private boolean fatalDamage;
    private @Nullable Integer pendingFatalCooldown;

    CurioScriptContext(LivingEntity entity, CurioEquipment.Key scopeKey, CurioEquipment.Slot source, long equippedTicks,
                       Consumer<String> diagnostic) {
        this.entity = entity;
        this.scopeKey = scopeKey;
        this.itemId = scopeKey.itemId();
        this.source = source;
        this.equippedTicks = equippedTicks;
        this.diagnostic = diagnostic;
    }

    public LivingEntity entity() {
        return entity;
    }

    public String itemId() {
        return itemId;
    }

    public String slot() {
        return source.id();
    }

    public int slotIndex() {
        return source.index();
    }

    void markReadOnlySlot() {
        readOnlySlot = true;
    }

    private boolean canMutateSlot() {
        return active && !readOnlySlot && entity.level() instanceof ServerLevel level
                && level.getServer().isSameThread() && source.isCurrent(entity);
    }

    private CompoundTag customData() {
        var component = source.stack().get(DataComponents.CUSTOM_DATA);
        return component == null ? new CompoundTag() : component.copyTag();
    }

    public int getInt(String key, int fallback) {
        return key == null ? fallback : customData().getIntOr(key, fallback);
    }

    public double getDouble(String key, double fallback) {
        return key == null ? fallback : customData().getDoubleOr(key, fallback);
    }

    public String getString(String key, String fallback) {
        return key == null ? fallback : customData().getStringOr(key, fallback);
    }

    public boolean getBoolean(String key, boolean fallback) {
        return key == null ? fallback : customData().getBooleanOr(key, fallback);
    }

    public boolean setInt(String key, int value) {
        if (key == null || key.isEmpty() || !canMutateSlot()) {
            return false;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, source.stack(), tag -> tag.putInt(key, value));
        return true;
    }

    public boolean setDouble(String key, double value) {
        if (key == null || key.isEmpty() || !Double.isFinite(value) || !canMutateSlot()) {
            return false;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, source.stack(), tag -> tag.putDouble(key, value));
        return true;
    }

    public boolean setString(String key, @Nullable String value) {
        if (key == null || key.isEmpty() || !canMutateSlot()) {
            return false;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, source.stack(), tag -> {
            if (value == null) {
                tag.remove(key);
            } else {
                tag.putString(key, value);
            }
        });
        return true;
    }

    public boolean setBoolean(String key, boolean value) {
        if (key == null || key.isEmpty() || !canMutateSlot()) {
            return false;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, source.stack(), tag -> tag.putBoolean(key, value));
        return true;
    }

    public boolean consumeCurio() {
        if (!canMutateSlot() || !source.clear(entity)) {
            return false;
        }
        CurioScriptRuntime.cleanupRemovedModifiers(entity, scopeKey);
        return true;
    }

    public boolean replaceCurio(@Nullable Object replacement) {
        var stack = CurioEquipment.resolveReplacement(replacement);
        if (stack == null || !canMutateSlot() || !source.replace(entity, stack)) {
            return false;
        }
        CurioScriptRuntime.cleanupRemovedModifiers(entity, scopeKey);
        return true;
    }

    void markActivation() {
        activation = true;
    }

    /** Overrides this activation's cooldown before the built-in client sync. */
    public boolean setActiveSkillCooldown(int ticks) {
        if (ticks <= 0) {
            throw new IllegalArgumentException("Active skill cooldown must be positive");
        }
        if (!active || !activation || !(entity instanceof ServerPlayer player) || !source.isCurrent(player)) {
            return false;
        }
        var server = player.level().getServer();
        CurioActiveSkill.startCooldown(player, itemId, server.overworld().getGameTime(), ticks);
        return true;
    }

    public boolean setActiveSkillCooldownPercent(double percent) {
        return active && entity instanceof ServerPlayer player && source.isCurrent(player)
                && CurioActiveSkill.setCooldownPercent(player, itemId, percent, !activation);
    }

    public boolean setActiveSkillCooldownSeconds(double seconds) {
        return active && entity instanceof ServerPlayer player && source.isCurrent(player)
                && CurioActiveSkill.setCooldownSeconds(player, itemId, seconds, !activation);
    }

    public boolean resetActiveSkillCooldown() {
        return active && entity instanceof ServerPlayer player && source.isCurrent(player)
                && CurioActiveSkill.resetCooldown(player, itemId, !activation);
    }

    public long gameTime() {
        return entity.level() instanceof ServerLevel level ? level.getServer().overworld().getGameTime() : 0;
    }

    void markFatalDamage() { fatalDamage = true; }
    @Nullable Integer pendingFatalCooldown() { return pendingFatalCooldown; }

    public boolean setFatalDamageCooldown(int ticks) {
        if (ticks < 0) throw new IllegalArgumentException("Fatal damage cooldown must be nonnegative");
        if (!active || !(entity.level() instanceof ServerLevel) || !source.isCurrent(entity)) return false;
        if (fatalDamage) {
            pendingFatalCooldown = ticks;
            return true;
        }
        return CurioFatalCooldown.set(entity, itemId, ticks);
    }

    public boolean resetFatalDamageCooldown() {
        return setFatalDamageCooldown(0);
    }

    public boolean commandSucceeds(String command) {
        return active && CurioScriptCommands.run(entity, command, diagnostic).accepted();
    }

    public @Nullable Integer commandResult(String command) {
        return active ? CurioScriptCommands.run(entity, command, diagnostic).result() : null;
    }

    public boolean setAggro(@Nullable LivingEntity mob, @Nullable LivingEntity target) {
        return active && mob != null && mob.level() == entity.level() && CurioAggro.set(mob, target);
    }

    public boolean clearAggro(@Nullable LivingEntity mob, @Nullable LivingEntity target) {
        return active && mob != null && mob.level() == entity.level() && CurioAggro.clear(mob, target);
    }

    /** Refreshes a private hostile-mob outline scoped to this equipped curio. */
    public int glowNearbyHostiles(double radius, int rgbColor) {
        return active && entity instanceof ServerPlayer viewer ? CurioGlow.scanHostiles(viewer, itemId, source, radius, rgbColor) : 0;
    }

    public int spawnBeam(Vec3 start, Vec3 end, int color, float radius, int durationTicks) {
        return spawnBeam(start, end, color, radius, durationTicks, null);
    }

    public int spawnBeam(Vec3 start, Vec3 end, int color, float radius, int durationTicks, @Nullable Map<String, ?> options) {
        return entity.level() instanceof ServerLevel level ? spawnBeam(level, start, end, color, radius, durationTicks, options) : 0;
    }

    public int spawnBeam(ServerLevel level, Vec3 start, Vec3 end, int color, float radius, int durationTicks) {
        return spawnBeam(level, start, end, color, radius, durationTicks, null);
    }

    public int spawnBeam(ServerLevel level, Vec3 start, Vec3 end, int color, float radius, int durationTicks,
                         @Nullable Map<String, ?> options) {
        return active && level == entity.level() ? CurioBeam.spawn(level, start, end, color, radius, durationTicks, options) : 0;
    }

    public int spawnEntityBeam(Entity from, Entity to, int color, float radius, int durationTicks) {
        return spawnEntityBeam(from, to, color, radius, durationTicks, null);
    }

    public int spawnEntityBeam(Entity from, Entity to, int color, float radius, int durationTicks, @Nullable Map<String, ?> options) {
        return active && from != null && from.level() == entity.level() ? CurioBeam.spawnEntities(from, to, color, radius, durationTicks, options) : 0;
    }

    public int countOtherEquipped(String tag) {
        if (!tag.startsWith("#")) {
            throw new IllegalArgumentException("Expected an item tag, e.g. #mypack:blood_set");
        }
        return CurioEquipment.countOtherEquipped(entity, source, CurioScripts.parseId(tag.substring(1)));
    }

    /** Completed equipped ticks for this wearer and item ID, including past sessions. */
    public long equippedTicks() {
        return equippedTicks;
    }

    public @Nullable Integer maxDurability() {
        int max = source.stack().getMaxDamage();
        return max > 0 ? max : null;
    }

    public @Nullable Integer remainingDurability() {
        var max = maxDurability();
        return max == null ? null : Math.clamp(max - source.stack().getDamageValue(), 0, max);
    }

    public @Nullable Double remainingDurabilityPercent() {
        var max = maxDurability();
        return max == null ? null : remainingDurability() * 100.0 / max;
    }

    public int enchantmentLevel(String id) {
        if (id == null) {
            throw new IllegalArgumentException("Invalid enchantment ID 'null' for curio " + itemId);
        }
        var enchantmentId = Identifier.tryParse(id);
        if (enchantmentId == null || id.indexOf(':') <= 0 || id.endsWith(":")) {
            throw new IllegalArgumentException("Invalid enchantment ID '" + id + "' for curio " + itemId
                    + " (expected namespace:path, e.g. minecraft:unbreaking)");
        }
        var key = ResourceKey.create(Registries.ENCHANTMENT, enchantmentId);
        var enchantment = entity.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown enchantment ID '" + enchantmentId + "' for curio " + itemId));
        return EnchantmentHelper.getTagEnchantmentLevel(enchantment, source.stack());
    }

    public boolean isActive() {
        return active;
    }

    public CurioVfx.ScriptHandle vfx() {
        return new CurioVfx.ScriptHandle(this);
    }

    void expire() {
        active = false;
    }

    @Override
    public Scriptable convertJavaToJs(Context context, Scriptable scope, TypeInfo type) {
        return new ScriptContextWrapper(scope, this, type, context);
    }

    private static final class ScriptContextWrapper extends NativeJavaObject {
        ScriptContextWrapper(Scriptable scope, CurioScriptContext value, TypeInfo type, Context context) {
            super(scope, value, type, context);
            // Return nullable numbers directly; reflection wraps boxed primitives as Java objects.
            addCustomFunction("remainingDurability", TypeInfo.NONE, cx -> value.remainingDurability());
            addCustomFunction("maxDurability", TypeInfo.NONE, cx -> value.maxDurability());
            addCustomFunction("remainingDurabilityPercent", TypeInfo.NONE, cx -> value.remainingDurabilityPercent());
            var commandResult = new BaseFunction() {
                @Override
                public Object call(Context cx, Scriptable scope, Scriptable self, Object[] args) {
                    if (args.length != 1 || !(args[0] instanceof CharSequence command)) {
                        throw ScriptRuntime.typeError(cx, "commandResult expects one command string");
                    }
                    return value.commandResult(command.toString());
                }
            };
            commandResult.setParentScope(scope);
            addCustomMember(new CustomMember("commandResult", TypeInfo.NONE, commandResult));
        }
    }

    public static class CombatSource extends CurioScriptContext {
        private final CurioScriptRuntime.CombatEvent event;

        CombatSource(LivingEntity entity, CurioEquipment.Key scopeKey, CurioEquipment.Slot source, long equippedTicks,
                     Consumer<String> diagnostic, CurioScriptRuntime.CombatEvent event) {
            super(entity, scopeKey, source, equippedTicks, diagnostic);
            this.event = event;
        }

        public @Nullable LivingEntity attacker() { return event.attacker(); }
        public LivingEntity target() { return event.target(); }
        public DamageSource damageSource() { return event.source(); }
    }

    public static final class Combat extends CombatSource {
        private final float amount;

        Combat(LivingEntity entity, CurioEquipment.Key scopeKey, CurioEquipment.Slot source, long equippedTicks,
               Consumer<String> diagnostic, CurioScriptRuntime.Damage damage) {
            super(entity, scopeKey, source, equippedTicks, diagnostic, damage);
            amount = damage.amount();
        }

        public float damage() { return amount; }
    }
}
