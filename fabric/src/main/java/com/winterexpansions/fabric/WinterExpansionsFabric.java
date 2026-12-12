package com.winterexpansions.fabric;

import com.winterexpansions.WinterExpansions;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public final class WinterExpansionsFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        // ponytail: Fabric is not wired yet (no chunk marks, events or mixins): snow stays vanilla there until it is.
        WinterExpansions.init(FabricLoader.getInstance().getConfigDir(), null);
    }
}
