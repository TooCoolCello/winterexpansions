package com.winterexpansions.neoforge;

import com.winterexpansions.WinterExpansions;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(WinterExpansions.MOD_ID)
public final class WinterExpansionsNeoForge {
    public WinterExpansionsNeoForge(IEventBus modBus) {
        WinterExpansions.init();
    }
}
