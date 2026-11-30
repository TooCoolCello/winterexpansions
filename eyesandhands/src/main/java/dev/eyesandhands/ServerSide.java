package dev.eyesandhands;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The client bridge's way to the server, for what only the server can do (a command as this player, a block's data, a
 * teleport). In singleplayer: the integrated server, on its thread ({@link GameThread#server}). In a multiplayer
 * session ({@code -Deyesandhands.server=<token file>}, D376): the dedicated server's bridge ({@link ServerEyes}), over
 * HTTP on 127.0.0.1, as this client's player. The same {@link ServerWork} answers in both.
 */
final class ServerSide {
    /** The dedicated server's token file, or null in singleplayer. */
    static final Path TOKEN_FILE = System.getProperty("eyesandhands.server", "").isBlank() ? null : Path.of(System.getProperty("eyesandhands.server"));
    static final boolean DEDICATED = TOKEN_FILE != null;

    private static final HttpClient HTTP = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(5)).build();
    private static final Gson GSON = new Gson();

    private ServerSide() {
    }

    /** {@code cmd} as this client's player at permission 4. */
    static JsonObject command(String cmd) {
        if (!DEDICATED) {
            return GameThread.server((server, player) -> ServerWork.command(server, player, cmd));
        }
        JsonObject a = new JsonObject();
        a.addProperty("player", me());
        a.addProperty("cmd", cmd);
        return call("command", a);
    }

    static JsonObject blockInfo(BlockPos pos, int max) {
        if (!DEDICATED) {
            return GameThread.server((server, player) -> ServerWork.blockInfo(player.serverLevel(), pos, max));
        }
        JsonObject a = new JsonObject();
        JsonArray p = new JsonArray();
        p.add(pos.getX());
        p.add(pos.getY());
        p.add(pos.getZ());
        a.add("pos", p);
        a.addProperty("max_chars", max);
        return call("block_info", a);
    }

    static void teleport(Vec3 feet, float yaw, float pitch) {
        if (!DEDICATED) {
            GameThread.server((server, player) -> {
                ServerWork.teleport(player, feet, yaw, pitch);
                return null;
            });
            return;
        }
        JsonObject a = new JsonObject();
        a.addProperty("player", me());
        a.add("feet", Eyes.vec(feet));
        a.addProperty("yaw", yaw);
        a.addProperty("pitch", pitch);
        call("teleport", a);
    }

    private static String me() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            throw new BridgeServer.Refused("not on the server yet");
        }
        return mc.player.getGameProfile().getName();
    }

    /** A route of the server's bridge; its token file is read each time (the server may have started again). */
    private static JsonObject call(String route, JsonObject args) {
        JsonObject t;
        try {
            t = JsonParser.parseString(Files.readString(TOKEN_FILE)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            throw new BridgeServer.Refused("the server's bridge is not running (no " + TOKEN_FILE + ")");
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + t.get("port").getAsInt() + "/" + route))
                .timeout(Duration.ofSeconds(40)).header(BridgeServer.TOKEN_HEADER, t.get("token").getAsString())
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(args))).build();
        HttpResponse<String> r;
        try {
            r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new BridgeServer.Refused("the server's bridge does not answer: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
        JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
        if (r.statusCode() != 200) {
            throw new BridgeServer.Refused("the server: " + (o.has("error") ? o.get("error").getAsString() : "HTTP " + r.statusCode()));
        }
        return o;
    }
}
