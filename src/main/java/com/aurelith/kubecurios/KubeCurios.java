package com.aurelith.kubecurios;

import com.aurelith.kubecurios.combat.CurioCombatEffects;
import com.aurelith.kubecurios.combat.CurioFatalCooldown;
import com.aurelith.kubecurios.curio.CurioSlotWhitelist;
import com.aurelith.kubecurios.curio.CurioBuilder;
import com.aurelith.kubecurios.script.CurioScripts;
import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.core.registries.BuiltInRegistries;
import com.aurelith.kubecurios.curio.CurioWearTime;
import com.aurelith.kubecurios.script.CurioActiveSkill;
import com.aurelith.kubecurios.script.CurioScriptRuntime;
import com.aurelith.kubecurios.visual.CurioBeam;
import com.aurelith.kubecurios.visual.CurioGlow;
import com.aurelith.kubecurios.visual.CurioHudConfig;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

@Mod(KubeCurios.MODID)
public class KubeCurios {
    public static final String MODID = "kubecurios";
    public static final Logger LOGGER = LogUtils.getLogger();

    public KubeCurios(IEventBus modBus, ModContainer container) {
        CurioHudConfig.register(container);
        var gameBus = NeoForge.EVENT_BUS;
        CurioWearTime.register(modBus, gameBus);
        CurioFatalCooldown.register(modBus, gameBus);
        CurioActiveSkill.register(modBus, gameBus);
        CurioGlow.register(modBus, gameBus);
        modBus.addListener(CurioBeam::registerPayload);
        gameBus.addListener(this::validateSlots);
        CurioCombatEffects.register(gameBus);
        CurioScriptRuntime.register(gameBus);
    }

    private void validateSlots(ServerStartedEvent event) {
        CurioSlotWhitelist.validate();
        var order = new ArrayList<CurioBuilder.ScriptedCurioItem>();
        for (var item : BuiltInRegistries.ITEM) {
            if (item instanceof CurioBuilder.ScriptedCurioItem curio) {
                curio.validateScript();
                if (curio.hasHandler(CurioScripts.Hook.FATAL_DAMAGE)) {
                    order.add(curio);
                }
            }
        }
        order.sort(Comparator.comparingInt(CurioBuilder.ScriptedCurioItem::fatalDamagePriority).reversed()
                .thenComparing(item -> BuiltInRegistries.ITEM.getKey(item).toString()));
        LOGGER.info("Fatal damage priority order: {}", order.stream()
                .map(item -> BuiltInRegistries.ITEM.getKey(item) + " (" + item.fatalDamagePriority() + ")").toList());
    }
}
