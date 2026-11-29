package com.winterexpansions.fabric;

import com.winterexpansions.WinterExpansions;
import net.fabricmc.api.ModInitializer;

public final class WinterExpansionsFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        WinterExpansions.init();
    }
}
