package dev.eyesandhands;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Every session starts the same way: with {@code -Deyesandhands.world=<save>} the first title screen opens that save,
 * creating it when it is missing: superflat, creative, cheats on, peaceful, a fixed seed, no daylight or weather cycle,
 * no mobs. In {@link #FIXED} (the default world) each join also sets noon and clear weather and puts the player, flying,
 * at {@link ServerWork#START}; any other save is opened as it is.
 *
 * <p>A client of a multiplayer session ({@code -Deyesandhands.server}, D376) opens no save: Minecraft's own quick play
 * joins the server, whose bridge sets the player up ({@link ServerEyes}); the client is settled once it is flying.
 */
final class TestWorld {
    static final String FIXED = ServerWork.FIXED;

    private static final String WORLD = System.getProperty("eyesandhands.world", "");
    private static boolean opened;
    private static boolean settled;

    private TestWorld() {
    }

    /** True once the world asked for is loaded and set up (or none was asked for). */
    static boolean settled() {
        return WORLD.isBlank() && !ServerSide.DEDICATED || settled;
    }

    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (ServerSide.DEDICATED) { // the server set this player up when it was flying: creative and flying is its last step
            settled = mc.level != null && mc.player != null && (settled || mc.player.getAbilities().flying);
            return;
        }
        if (WORLD.isBlank()) {
            return;
        }
        if (!opened) {
            if (mc.screen instanceof TitleScreen && mc.getOverlay() == null && mc.level == null) {
                opened = true;
                open(mc);
            }
            return;
        }
        if (mc.level == null) {
            settled = false; // left the world: the next join is set up again
        } else if (!settled && mc.player != null && mc.getSingleplayerServer() != null) {
            settled = true;
            if (WORLD.equals(FIXED)) {
                mc.getSingleplayerServer().execute(TestWorld::setUp);
            }
        }
    }

    private static void open(Minecraft mc) {
        if (mc.getLevelSource().levelExists(WORLD)) {
            EyesAndHands.LOG.info("[eyes] opening the world {}", WORLD);
            mc.createWorldOpenFlows().openWorld(WORLD, () -> mc.setScreen(new TitleScreen()));
            return;
        }
        EyesAndHands.LOG.info("[eyes] creating the test world {}", WORLD);
        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                mc.screen);
    }

    /** On the server thread, as the world's one player joins. */
    private static void setUp() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerWork.setUpWorld(server);
        ServerWork.setUpPlayer(server.getPlayerList().getPlayers().get(0), true);
    }
}
