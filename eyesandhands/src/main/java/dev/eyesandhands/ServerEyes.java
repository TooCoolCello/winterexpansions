package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * The dedicated server's half of a multiplayer session (phase 5, D376): a bridge with what only the server can do,
 * which the clients' bridges call ({@link ServerSide}) and the MCP server too (its {@code client: "server"}). Its token
 * file is written once the server has started, so a launcher waiting for it waits for a server that takes players.
 * Routes: {@code status}, {@code command} ({@code cmd}, {@code player}: as that player, else as the server; permission
 * 4 either way), {@code block_info}, {@code teleport} ({@code player}, {@code feet}, {@code yaw}, {@code pitch}),
 * {@code stop}. In the fixed test world it sets what {@link TestWorld} sets in singleplayer; every player who joins is
 * made creative and flying.
 */
final class ServerEyes {
    private static BridgeServer bridge;
    private static volatile MinecraftServer server;
    /** The players this bridge made operators (server thread only). */
    private static final java.util.Set<java.util.UUID> OPPED = new java.util.HashSet<>();

    private ServerEyes() {
    }

    static void start() {
        NeoForge.EVENT_BUS.addListener(ServerEyes::started);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> {
            if (bridge != null) {
                bridge.stop();
                bridge = null;
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                // an operator while in the session, as the singleplayer player is (cheats): a table they place is the
                // server's own, not a player casino's waiting for its ledger. Only the ones opped here are deopped again,
                // so run/ops.json ends as it was
                var list = p.getServer().getPlayerList();
                if (!list.isOp(p.getGameProfile())) {
                    list.op(p.getGameProfile());
                    OPPED.add(p.getUUID());
                }
                ServerWork.setUpPlayer(p, fixedWorld(p.getServer()));
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p && OPPED.remove(p.getUUID())) {
                p.getServer().getPlayerList().deop(p.getGameProfile());
            }
        });
    }

    private static boolean fixedWorld(MinecraftServer s) {
        return save(s).equals(ServerWork.FIXED);
    }

    /** The save's folder name (--world): a new world's own level name is server.properties' level-name. */
    private static String save(MinecraftServer s) {
        return String.valueOf(s.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName());
    }

    private static void started(ServerStartedEvent e) {
        server = e.getServer();
        // a session killed before its players left keeps them in ops.json; nobody has joined yet, so take back what only
        // this bridge gives (the session's own names, by their offline profiles; any other entry is left alone)
        var ops = server.getPlayerList().getOps();
        java.util.List<String> names = new java.util.ArrayList<>(ServerWork.PLAYERS);
        names.add(ServerWork.CAMERA);
        for (String name : names) {
            if (java.util.Arrays.asList(ops.getUserList()).contains(name)) {
                server.getPlayerList().deop(net.minecraft.core.UUIDUtil.createOfflineProfile(name));
                EyesAndHands.LOG.info("[eyes] {} was left an operator by an earlier session: deopped", name);
            }
        }
        if (fixedWorld(server)) {
            ServerWork.setUpWorld(server);
        }
        BridgeServer b = new BridgeServer(EyesAndHands.gameDir().resolve("eyesandhands.json"));
        b.route("status", a -> ServerWork.onServer(server, ServerEyes::status));
        b.route("command", a -> {
            String cmd = a.get("cmd").getAsString();
            String name = a.has("player") ? a.get("player").getAsString() : null;
            return ServerWork.onServer(server, () -> ServerWork.command(server, name == null ? null : player(name), cmd));
        });
        b.route("block_info", a -> {
            BlockPos pos = BlockPos.containing(ServerWork.point(a.get("pos")));
            int max = a.has("max_chars") ? a.get("max_chars").getAsInt() : 1500;
            return ServerWork.onServer(server, () -> ServerWork.blockInfo(server.overworld(), pos, max));
        });
        b.route("teleport", a -> {
            String name = a.get("player").getAsString();
            Vec3 feet = ServerWork.point(a.get("feet"));
            float yaw = a.get("yaw").getAsFloat(), pitch = a.get("pitch").getAsFloat();
            return ServerWork.onServer(server, () -> {
                ServerWork.teleport(player(name), feet, yaw, pitch);
                return null;
            });
        });
        b.route("stop", a -> {
            server.execute(() -> server.halt(false)); // saves the world, as /stop does
            return null;
        });
        try {
            b.start();
        } catch (IOException ex) {
            EyesAndHands.LOG.error("[eyes] the server's bridge could not start", ex);
            return;
        }
        bridge = b;
        Runtime.getRuntime().addShutdownHook(new Thread(b::stop, "eyesandhands-stop"));
        EyesAndHands.LOG.info("[eyes] server bridge on {}:{} (token in {}), world {}", b.address().getHostAddress(), b.port(),
                EyesAndHands.gameDir().resolve("eyesandhands.json"), save(server));
    }

    private static ServerPlayer player(String name) {
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        if (p == null) {
            throw new BridgeServer.Refused("no player " + name + " on the server");
        }
        return p;
    }

    private static JsonObject status() {
        JsonObject o = new JsonObject();
        o.addProperty("ready", true);
        o.addProperty("server", true);
        o.addProperty("world", save(server));
        o.addProperty("port", server.getPort());
        JsonArray players = new JsonArray();
        server.getPlayerList().getPlayers().forEach(p -> players.add(p.getGameProfile().getName()));
        o.add("players", players);
        o.addProperty("tps", Math.round(Math.min(20, 1000.0 / Math.max(1e-3, server.getCurrentSmoothedTickTime())) * 10) / 10.0);
        return o;
    }
}
