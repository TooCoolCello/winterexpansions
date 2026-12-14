package com.winterexpansions.fabric;

import com.winterexpansions.gametest.SnowChecks;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/** Fabric's `fabric-gametest` entrypoint for the shared GameTests ({@link SnowChecks}); Fabric takes each structure name whole. */
public final class SnowGameTests {
    @GameTest(template = "winterexpansions:empty", skyAccess = true) // no barrier roof: the snow must reach the ground
    public static void snowLandsStaysDugAndMelts(GameTestHelper helper) {
        SnowChecks.snowLandsStaysDugAndMelts(helper);
    }

    @GameTest(template = "winterexpansions:pond", skyAccess = true)
    public static void lakeIceFreezesShallowFirstAndThaws(GameTestHelper helper) {
        SnowChecks.lakeIceFreezesShallowFirstAndThaws(helper);
    }

    @GameTest(template = "winterexpansions:pond", skyAccess = true)
    public static void slabWaterFreezesAndThaws(GameTestHelper helper) {
        SnowChecks.slabWaterFreezesAndThaws(helper);
    }

    @GameTest(template = "winterexpansions:pond", skyAccess = true)
    public static void lightKeepsSnowAndIceAway(GameTestHelper helper) {
        SnowChecks.lightKeepsSnowAndIceAway(helper);
    }

    @GameTest(template = "winterexpansions:empty", skyAccess = true, batch = "yearCarry") // moves the shared log on a year
    public static void snowLeftLastYearMeltsNextSpring(GameTestHelper helper) {
        SnowChecks.snowLeftLastYearMeltsNextSpring(helper);
    }

    @GameTest(template = "winterexpansions:empty", timeoutTicks = 400)
    public static void footstepsPackSnow(GameTestHelper helper) {
        SnowChecks.footstepsPackSnow(helper);
    }

    @GameTest(template = "winterexpansions:empty", skyAccess = true)
    public static void thinIceBreaksUnderAMob(GameTestHelper helper) {
        SnowChecks.thinIceBreaksUnderAMob(helper);
    }

    @GameTest(template = "winterexpansions:pond", skyAccess = true)
    public static void clientSyncPredictsNewChunks(GameTestHelper helper) {
        SnowChecks.clientSyncPredictsNewChunks(helper);
    }

    @GameTest(template = "winterexpansions:empty")
    public static void temperaturesMatchSereneSeasons(GameTestHelper helper) {
        SnowChecks.temperaturesMatchSereneSeasons(helper);
    }

    @GameTest(template = "winterexpansions:empty", skyAccess = true)
    public static void srmCoversPlantsAndFences(GameTestHelper helper) {
        SnowChecks.srmCoversPlantsAndFences(helper);
    }
}
