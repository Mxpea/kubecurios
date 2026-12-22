package com.aurelith.kubecurios;

import com.aurelith.kubecurios.combat.CurioDeathEffects;
import com.aurelith.kubecurios.combat.CurioFatalCooldown;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.curio.CurioEquipment;
import com.aurelith.kubecurios.curio.CurioSlotWhitelist;
import com.aurelith.kubecurios.curio.CurioWearTime;
import com.aurelith.kubecurios.script.CurioActiveSkill;
import com.aurelith.kubecurios.script.CurioScriptRuntime;
import com.aurelith.kubecurios.script.CurioScripts;
import com.aurelith.kubecurios.visual.CurioGlow;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class CurioDebugCommands {
    private static final int TICKS_PER_SECOND = 20;

    private static final SimpleCommandExceptionType ERROR_NOT_LIVING =
            new SimpleCommandExceptionType(Component.literal("Target must be a living entity"));
    private static final DynamicCommandExceptionType ERROR_NOT_CURIO =
            new DynamicCommandExceptionType(id -> Component.literal("Item is not a registered KubeCurios curio: " + id));
    private static final DynamicCommandExceptionType ERROR_NO_ACTIVE_SKILL =
            new DynamicCommandExceptionType(id -> Component.literal("Curio has no active skill: " + id));
    private static final DynamicCommandExceptionType ERROR_NO_FATAL_DAMAGE =
            new DynamicCommandExceptionType(id -> Component.literal("Curio has no onFatalDamage handler: " + id));
    private static final DynamicCommandExceptionType ERROR_INVALID_COOLDOWN =
            new DynamicCommandExceptionType(value -> Component.literal(
                    "Cooldown seconds must convert to 0-" + Integer.MAX_VALUE + " ticks: " + value));

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_ALL_CURIOS =
            (context, builder) -> SharedSuggestionProvider.suggest(curioIds(item -> true), builder);
    private static final SuggestionProvider<CommandSourceStack> SUGGEST_ACTIVE_CURIOS =
            (context, builder) -> SharedSuggestionProvider.suggest(curioIds(item -> item.activeSkill() != null), builder);
    private static final SuggestionProvider<CommandSourceStack> SUGGEST_FATAL_CURIOS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    curioIds(item -> item.hasHandler(CurioScripts.Hook.FATAL_DAMAGE)), builder);

    private CurioDebugCommands() {}

    public static void register(IEventBus gameBus) {
        gameBus.addListener(CurioDebugCommands::onRegisterCommands);
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kubecurios")
                .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                .then(Commands.literal("inspect")
                        .executes(context -> inspect(context.getSource(), requireLiving(context.getSource().getEntityOrException())))
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(context -> inspect(context.getSource(), requireLiving(EntityArgument.getEntity(context, "target"))))))
                .then(Commands.literal("cooldown")
                        .then(Commands.literal("reset")
                                .executes(context -> resetCooldowns(context.getSource(), requireLiving(context.getSource().getEntityOrException())))
                                .then(Commands.argument("target", EntityArgument.entity())
                                        .executes(context -> resetCooldowns(context.getSource(), requireLiving(EntityArgument.getEntity(context, "target"))))))
                        .then(Commands.literal("active")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("item", IdentifierArgument.id())
                                                .suggests(SUGGEST_ACTIVE_CURIOS)
                                                .then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0))
                                                        .executes(context -> setActiveCooldown(
                                                                context.getSource(),
                                                                EntityArgument.getPlayer(context, "player"),
                                                                IdentifierArgument.getId(context, "item"),
                                                                DoubleArgumentType.getDouble(context, "seconds")))))))
                        .then(Commands.literal("fatal")
                                .then(Commands.argument("target", EntityArgument.entity())
                                        .then(Commands.argument("item", IdentifierArgument.id())
                                                .suggests(SUGGEST_FATAL_CURIOS)
                                                .then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0))
                                                        .executes(context -> setFatalCooldown(
                                                                context.getSource(),
                                                                requireLiving(EntityArgument.getEntity(context, "target")),
                                                                IdentifierArgument.getId(context, "item"),
                                                                DoubleArgumentType.getDouble(context, "seconds"))))))))
                .then(Commands.literal("weartime")
                        .then(Commands.literal("get")
                                .then(Commands.argument("target", EntityArgument.entity())
                                        .then(Commands.argument("item", IdentifierArgument.id())
                                                .suggests(SUGGEST_ALL_CURIOS)
                                                .executes(context -> getWearTime(
                                                        context.getSource(),
                                                        requireLiving(EntityArgument.getEntity(context, "target")),
                                                        IdentifierArgument.getId(context, "item"))))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("target", EntityArgument.entity())
                                        .then(Commands.argument("item", IdentifierArgument.id())
                                                .suggests(SUGGEST_ALL_CURIOS)
                                                .then(Commands.argument("ticks", LongArgumentType.longArg(0))
                                                        .executes(context -> setWearTime(
                                                                context.getSource(),
                                                                requireLiving(EntityArgument.getEntity(context, "target")),
                                                                IdentifierArgument.getId(context, "item"),
                                                                LongArgumentType.getLong(context, "ticks")))))))
                        .then(Commands.literal("add")
                                .then(Commands.argument("target", EntityArgument.entity())
                                        .then(Commands.argument("item", IdentifierArgument.id())
                                                .suggests(SUGGEST_ALL_CURIOS)
                                                .then(Commands.argument("ticks", LongArgumentType.longArg())
                                                        .executes(context -> addWearTime(
                                                                context.getSource(),
                                                                requireLiving(EntityArgument.getEntity(context, "target")),
                                                                IdentifierArgument.getId(context, "item"),
                                                                LongArgumentType.getLong(context, "ticks"))))))))
                .then(Commands.literal("validate")
                        .executes(context -> validate(context.getSource())))
                .then(Commands.literal("fatalorder")
                        .executes(context -> fatalOrder(context.getSource())))
                .then(Commands.literal("diagnostics")
                        .then(Commands.literal("list")
                                .executes(context -> listDiagnostics(context.getSource())))
                        .then(Commands.literal("clear")
                                .executes(context -> clearDiagnostics(context.getSource()))))
                .then(Commands.literal("glow")
                        .then(Commands.literal("clear")
                                .executes(context -> clearGlow(context.getSource(), context.getSource().getPlayerOrException()))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(context -> clearGlow(context.getSource(), EntityArgument.getPlayer(context, "player")))))));
    }

    private static List<String> curioIds(Predicate<CurioBuilder.ScriptedCurioItem> filter) {
        var ids = new ArrayList<String>();
        for (var item : BuiltInRegistries.ITEM) {
            if (item instanceof CurioBuilder.ScriptedCurioItem curio && filter.test(curio)) {
                ids.add(BuiltInRegistries.ITEM.getKey(item).toString());
            }
        }
        ids.sort(null);
        return ids;
    }

    private static LivingEntity requireLiving(Entity entity) throws CommandSyntaxException {
        if (entity instanceof LivingEntity living) {
            return living;
        }
        throw ERROR_NOT_LIVING.create();
    }

    private static CurioBuilder.ScriptedCurioItem requireCurio(Identifier id) throws CommandSyntaxException {
        if (!BuiltInRegistries.ITEM.containsKey(id)
                || !(BuiltInRegistries.ITEM.getValue(id) instanceof CurioBuilder.ScriptedCurioItem curio)) {
            throw ERROR_NOT_CURIO.create(id);
        }
        return curio;
    }

    private static int secondsToTicks(double seconds) throws CommandSyntaxException {
        double raw = seconds * TICKS_PER_SECOND;
        if (!Double.isFinite(raw) || raw < 0 || raw > Integer.MAX_VALUE) {
            throw ERROR_INVALID_COOLDOWN.create(seconds);
        }
        return (int) Math.ceil(raw);
    }

    private static String formatSeconds(long ticks) {
        return String.format(Locale.ROOT, "%.2f", ticks / (double) TICKS_PER_SECOND);
    }

    private static int inspect(CommandSourceStack source, LivingEntity target) {
        var equipped = new TreeMap<>(CurioEquipment.snapshot(target));
        String targetName = target.getName().getString();
        if (equipped.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No active KubeCurios items on " + targetName), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Active KubeCurios on " + targetName + " (" + equipped.size() + "):"), false);
        for (var entry : equipped.entrySet()) {
            var key = entry.getKey();
            var curio = entry.getValue();
            var item = curio.item();
            var line = new StringBuilder();
            line.append("- ").append(key.itemId())
                    .append(" [").append(curio.source().id()).append('#').append(curio.source().index()).append(']');
            var script = item.script();
            if (script != null) {
                line.append(" script=").append(script.id());
            }
            if (target instanceof ServerPlayer player && item.activeSkill() != null) {
                int remaining = CurioActiveSkill.remainingTicks(player, key.itemId());
                line.append(" active=").append(remaining).append("t (").append(formatSeconds(remaining)).append("s)");
            }
            if (item.hasHandler(CurioScripts.Hook.FATAL_DAMAGE)) {
                int remaining = CurioFatalCooldown.remaining(target, key.itemId());
                line.append(" fatal=").append(remaining).append("t (").append(formatSeconds(remaining))
                        .append("s) priority=").append(item.fatalDamagePriority());
            }
            long wearTicks = CurioWearTime.get(target, key.itemId());
            line.append(" wear=").append(wearTicks).append("t (").append(formatSeconds(wearTicks)).append("s)");
            String text = line.toString();
            source.sendSuccess(() -> Component.literal(text), false);
        }
        return equipped.size();
    }

    private static int resetCooldowns(CommandSourceStack source, LivingEntity target) {
        int activeCleared = target instanceof ServerPlayer player ? CurioActiveSkill.resetAllCooldowns(player) : 0;
        int fatalCleared = CurioFatalCooldown.resetAll(target);
        int total = activeCleared + fatalCleared;
        String targetName = target.getName().getString();
        source.sendSuccess(() -> Component.literal("Cleared " + total + " active cooldown(s) on " + targetName
                + " (active=" + activeCleared + ", fatal=" + fatalCleared + ")"), true);
        return total;
    }

    private static int setActiveCooldown(CommandSourceStack source, ServerPlayer player, Identifier id, double seconds)
            throws CommandSyntaxException {
        var curio = requireCurio(id);
        if (curio.activeSkill() == null) {
            throw ERROR_NO_ACTIVE_SKILL.create(id);
        }
        int ticks = secondsToTicks(seconds);
        boolean changed = CurioActiveSkill.setCooldownSeconds(player, id.toString(), seconds, true);
        String playerName = player.getName().getString();
        source.sendSuccess(() -> Component.literal(changed
                ? "Set active skill cooldown for " + id + " on " + playerName + " to " + ticks + "t (" + formatSeconds(ticks) + "s)"
                : "Active skill cooldown for " + id + " on " + playerName + " unchanged (" + ticks + "t)"), true);
        return changed ? 1 : 0;
    }

    private static int setFatalCooldown(CommandSourceStack source, LivingEntity target, Identifier id, double seconds)
            throws CommandSyntaxException {
        var curio = requireCurio(id);
        if (!curio.hasHandler(CurioScripts.Hook.FATAL_DAMAGE)) {
            throw ERROR_NO_FATAL_DAMAGE.create(id);
        }
        int ticks = secondsToTicks(seconds);
        boolean changed = CurioFatalCooldown.set(target, id.toString(), ticks);
        String targetName = target.getName().getString();
        source.sendSuccess(() -> Component.literal(changed
                ? "Set fatal damage cooldown for " + id + " on " + targetName + " to " + ticks + "t (" + formatSeconds(ticks) + "s)"
                : "Fatal damage cooldown for " + id + " on " + targetName + " unchanged (" + ticks + "t)"), true);
        return changed ? 1 : 0;
    }

    private static int getWearTime(CommandSourceStack source, LivingEntity target, Identifier id)
            throws CommandSyntaxException {
        requireCurio(id);
        long ticks = CurioWearTime.get(target, id.toString());
        String targetName = target.getName().getString();
        source.sendSuccess(() -> Component.literal("Wear time for " + id + " on " + targetName + ": "
                + ticks + "t (" + formatSeconds(ticks) + "s)"), false);
        return (int) Math.min(Integer.MAX_VALUE, ticks);
    }

    private static int setWearTime(CommandSourceStack source, LivingEntity target, Identifier id, long ticks)
            throws CommandSyntaxException {
        requireCurio(id);
        boolean changed = CurioWearTime.set(target, id.toString(), ticks);
        String targetName = target.getName().getString();
        source.sendSuccess(() -> Component.literal(changed
                ? "Set wear time for " + id + " on " + targetName + " to " + ticks + "t (" + formatSeconds(ticks) + "s)"
                : "Wear time for " + id + " on " + targetName + " unchanged (" + ticks + "t)"), true);
        return changed ? 1 : 0;
    }

    private static int addWearTime(CommandSourceStack source, LivingEntity target, Identifier id, long delta)
            throws CommandSyntaxException {
        requireCurio(id);
        long updated = CurioWearTime.add(target, id.toString(), delta);
        String targetName = target.getName().getString();
        source.sendSuccess(() -> Component.literal("Adjusted wear time for " + id + " on " + targetName
                + " by " + delta + "t -> " + updated + "t (" + formatSeconds(updated) + "s)"), true);
        return (int) Math.min(Integer.MAX_VALUE, updated);
    }

    private static int validate(CommandSourceStack source) {
        var diagnostics = CurioSlotWhitelist.collectDiagnostics();
        if (diagnostics.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Curios whitelist validation passed with no warnings.")
                    .withStyle(ChatFormatting.GREEN), false);
            return 0;
        }
        int warnings = 0;
        for (var diagnostic : diagnostics) {
            if (diagnostic.warning()) {
                warnings++;
                source.sendSuccess(() -> Component.literal("[WARN] " + diagnostic.message())
                        .withStyle(ChatFormatting.YELLOW), false);
            } else {
                source.sendSuccess(() -> Component.literal("[INFO] " + diagnostic.message())
                        .withStyle(ChatFormatting.GRAY), false);
            }
        }
        int finalWarnings = warnings;
        source.sendSuccess(() -> Component.literal("Validation completed: " + finalWarnings + " warning(s), "
                + (diagnostics.size() - finalWarnings) + " info."), false);
        return warnings;
    }

    private static int fatalOrder(CommandSourceStack source) {
        var order = CurioDeathEffects.fatalDamageOrder();
        if (order.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No curios with onFatalDamage registered."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Fatal damage priority order (" + order.size() + "):"), false);
        for (var item : order) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            int cooldown = item.fatalDamageCooldownTicks();
            source.sendSuccess(() -> Component.literal("- " + id + " priority=" + item.fatalDamagePriority()
                    + " cooldown=" + cooldown + "t (" + formatSeconds(cooldown) + "s)"), false);
        }
        return order.size();
    }

    private static int listDiagnostics(CommandSourceStack source) {
        var entries = CurioScriptRuntime.diagnostics(source.getServer());
        if (entries.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No deduplicated script diagnostics recorded."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Script diagnostics (" + entries.size() + "):"), false);
        for (var entry : entries) {
            boolean isError = "error".equals(entry.level());
            String prefix = isError ? "[ERROR] " : "[WARN] ";
            var color = isError ? ChatFormatting.RED : ChatFormatting.YELLOW;
            source.sendSuccess(() -> Component.literal(prefix + entry.item() + " script=" + entry.script()
                    + " hook=" + entry.hook()).withStyle(color), false);
        }
        return entries.size();
    }

    private static int clearDiagnostics(CommandSourceStack source) {
        int cleared = CurioScriptRuntime.clearDiagnostics(source.getServer());
        source.sendSuccess(() -> Component.literal("Cleared " + cleared + " script diagnostic(s)."), true);
        return cleared;
    }

    private static int clearGlow(CommandSourceStack source, ServerPlayer player) {
        boolean cleared = CurioGlow.clearAll(player);
        String playerName = player.getName().getString();
        source.sendSuccess(() -> Component.literal(cleared
                ? "Cleared all custom entity glows for " + playerName
                : "No active custom entity glows for " + playerName), true);
        return cleared ? 1 : 0;
    }
}
