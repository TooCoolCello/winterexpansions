package dev.eyesandhands;

import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/**
 * The client's bridge: seeing, inspecting and acting ({@link Eyes}, {@link Inspect}, {@link Hands}), started at the
 * client's setup. Its server side is the integrated server or, with {@code -Deyesandhands.server}, a dedicated one
 * ({@link ServerSide}).
 */
final class ClientEyes {
    static final boolean BACKGROUND = Boolean.getBoolean("eyesandhands.background");

    private static boolean mouseCut;

    private ClientEyes() {
    }

    static void start() {
        BridgeServer server = new BridgeServer(EyesAndHands.gameDir().resolve("eyesandhands.json"));
        Eyes.routes(server);
        Inspect.routes(server);
        Hands.routes(server);
        Cam.routes(server);
        Walk.routes(server);
        try {
            server.start();
        } catch (IOException e) {
            EyesAndHands.LOG.error("[eyes] the bridge could not start", e);
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "eyesandhands-stop"));
        GameThread.register();
        Cam.register();
        Walk.register();
        NeoForge.EVENT_BUS.addListener(TestWorld::tick);
        if (BACKGROUND) {
            NeoForge.EVENT_BUS.addListener(ClientEyes::background);
        }
        EyesAndHands.LOG.info("[eyes] bridge on {}:{} (token in {}){}", server.address().getHostAddress(), server.port(),
                EyesAndHands.gameDir().resolve("eyesandhands.json"), ServerSide.DEDICATED ? ", its server's bridge: " + ServerSide.TOKEN_FILE : "");
    }

    /**
     * A background session never pauses when it loses the focus it never had, and the real mouse passing over its window
     * does nothing: the bridge moves the game's cursor itself.
     */
    private static void background(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        if (!mouseCut) {
            mouseCut = true;
            long window = mc.getWindow().getWindow();
            GLFW.glfwSetCursorPosCallback(window, null);
            GLFW.glfwSetMouseButtonCallback(window, null);
            GLFW.glfwSetScrollCallback(window, null);
        }
    }
}
