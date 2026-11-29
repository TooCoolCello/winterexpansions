package com.winterexpansions;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Loader-independent entry point: each loader's mod class calls {@link #init()} once. */
public final class WinterExpansions {
    public static final String MOD_ID = "winterexpansions";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    private WinterExpansions() {}

    public static void init() {
        LOG.info("Winter Expansions loading");
    }
}
