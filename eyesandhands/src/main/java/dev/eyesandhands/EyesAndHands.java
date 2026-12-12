package dev.eyesandhands;

import java.nio.file.Path;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Eyes & Hands: a development tool. It lets a program on this computer look at the running game and use it, over HTTP
 * on 127.0.0.1 with a token ({@link BridgeServer}). It never starts in a production game, and in a development one
 * only when the JVM has {@code -Deyesandhands.enabled=true}.
 *
 * <p>In a client: {@link ClientEyes}. On a dedicated server (phase 5, D376): {@link ServerEyes}, the server's half of a
 * multiplayer session, which the clients' bridges call for what only the server can do. This class names nothing of
 * either side, so it loads on both.
 *
 * <p>System properties: {@code eyesandhands.enabled}; {@code eyesandhands.world} (the save to open at the title
 * screen, {@link TestWorld}); {@code eyesandhands.background} (the window opens unfocused behind the others, never
 * pauses and ignores the real mouse); {@code eyesandhands.server} (a client in a multiplayer session: the server
 * bridge's token file, {@link ServerSide}).
 */
@Mod(EyesAndHands.ID)
public final class EyesAndHands {
    public static final String ID = "eyesandhands";
    static final Logger LOG = LoggerFactory.getLogger(ID);

    public EyesAndHands(IEventBus modBus) {
        // a production client only with a second flag: the far LoD checks run Voxy, which needs one (winterexpansions D17)
        if (FMLEnvironment.production && !Boolean.getBoolean("eyesandhands.production")) {
            LOG.error("[eyes] Eyes & Hands is a development tool and does not run in a production game. Remove it.");
            return;
        }
        if (!Boolean.getBoolean("eyesandhands.enabled")) {
            LOG.info("[eyes] present but off (no -Deyesandhands.enabled=true)");
            return;
        }
        if (FMLEnvironment.dist.isClient()) {
            modBus.addListener((FMLClientSetupEvent e) -> ClientEyes.start());
        } else {
            ServerEyes.start();
        }
    }

    static Path gameDir() {
        return FMLPaths.GAMEDIR.get();
    }
}
