package com.winterexpansions.neoforge;

import com.winterexpansions.WinterExpansions;
import com.winterexpansions.gametest.SnowChecks;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** NeoForge's holder for the shared GameTests ({@link SnowChecks}); NeoForge prefixes the holder's namespace to each structure. */
@GameTestHolder(WinterExpansions.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SnowGameTests {
    @GameTest(template = "empty", skyAccess = true) // no barrier roof: the snow must reach the ground
    public static void snowLandsStaysDugAndMelts(GameTestHelper helper) {
        SnowChecks.snowLandsStaysDugAndMelts(helper);
    }

    @GameTest(template = "pond", skyAccess = true)
    public static void lakeIceFreezesShallowFirstAndThaws(GameTestHelper helper) {
        SnowChecks.lakeIceFreezesShallowFirstAndThaws(helper);
    }

    @GameTest(template = "pond", skyAccess = true)
    public static void slabWaterFreezesAndThaws(GameTestHelper helper) {
        SnowChecks.slabWaterFreezesAndThaws(helper);
    }

    @GameTest(template = "pond", skyAccess = true)
    public static void lightKeepsSnowAndIceAway(GameTestHelper helper) {
        SnowChecks.lightKeepsSnowAndIceAway(helper);
    }

    @GameTest(template = "empty", skyAccess = true, batch = "yearCarry") // moves the shared log on a year
    public static void snowLeftLastYearMeltsNextSpring(GameTestHelper helper) {
        SnowChecks.snowLeftLastYearMeltsNextSpring(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void footstepsPackSnow(GameTestHelper helper) {
        SnowChecks.footstepsPackSnow(helper);
    }

    @GameTest(template = "empty", skyAccess = true)
    public static void thinIceBreaksUnderAMob(GameTestHelper helper) {
        SnowChecks.thinIceBreaksUnderAMob(helper);
    }

    @GameTest(template = "pond", skyAccess = true)
    public static void clientSyncPredictsNewChunks(GameTestHelper helper) {
        SnowChecks.clientSyncPredictsNewChunks(helper);
    }

    @GameTest(template = "empty")
    public static void temperaturesMatchSereneSeasons(GameTestHelper helper) {
        SnowChecks.temperaturesMatchSereneSeasons(helper);
    }

    @GameTest(template = "empty", skyAccess = true)
    public static void srmCoversPlantsAndFences(GameTestHelper helper) {
        SnowChecks.srmCoversPlantsAndFences(helper);
    }
}
