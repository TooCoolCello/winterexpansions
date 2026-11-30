package dev.eyesandhands;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * The bridge's HTTP side: JSON in, JSON out, on the loopback address only, every request carrying the token of this
 * run. Nothing of the game is imported here; the routes are added by the mod (and by the unit test).
 *
 * <p>A request is {@code POST /<route>} with a JSON object as its body (empty = no arguments), the header
 * {@code X-Eyes-Token} and a {@code Host} of 127.0.0.1 or localhost (a web page that reaches the port by DNS
 * rebinding carries its own host name). The token file ({@code port}, {@code token}, {@code pid}) is written when the
 * server starts and removed when it stops.
 */
public final class BridgeServer {
    /** One route: the request's arguments in, the answer out. A {@link Refused} is the caller's mistake (HTTP 400). */
    public interface Route {
        Object handle(JsonObject args) throws Exception;
    }

    /** The request cannot be done as asked (a bad argument, no world loaded): HTTP 400 with the message. */
    public static final class Refused extends RuntimeException {
        public Refused(String message) {
            super(message);
        }
    }

    public static final String TOKEN_HEADER = "X-Eyes-Token";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private final Map<String, Route> routes = new ConcurrentHashMap<>();
    private final Path tokenFile;
    private final String token;
    private HttpServer server;

    public BridgeServer(Path tokenFile) {
        this.tokenFile = tokenFile;
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        this.token = HexFormat.of().formatHex(secret);
    }

    public void route(String name, Route route) {
        routes.put(name, route);
    }

    public String token() {
        return token;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public InetAddress address() {
        return server.getAddress().getAddress();
    }

    public void start() throws IOException {
        // 127.0.0.1 by its bytes: getLoopbackAddress() is ::1 in a JVM that prefers IPv6 (the game's is one)
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 0), 0);
        server.createContext("/", this::serve);
        server.setExecutor(Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "eyesandhands-http");
            t.setDaemon(true);
            return t;
        }));
        server.start();
        JsonObject file = new JsonObject();
        file.addProperty("port", port());
        file.addProperty("token", token);
        file.addProperty("pid", ProcessHandle.current().pid());
        Files.createDirectories(tokenFile.toAbsolutePath().getParent());
        Files.writeString(tokenFile, GSON.toJson(file));
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        try {
            Files.deleteIfExists(tokenFile);
        } catch (IOException e) {
            // the next start overwrites it
        }
    }

    private void serve(HttpExchange ex) throws IOException {
        int status = 200;
        Object answer;
        try {
            answer = answer(ex);
        } catch (Status s) {
            status = s.code;
            answer = error(s.getMessage());
        } catch (Refused | IllegalArgumentException | UnsupportedOperationException | ClassCastException | IllegalStateException e) {
            status = 400;
            answer = error(e.getMessage() == null ? e.toString() : e.getMessage());
        } catch (Throwable e) {
            status = 500;
            answer = error(e.toString());
        }
        byte[] body = GSON.toJson(answer).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, body.length);
        try (var out = ex.getResponseBody()) {
            out.write(body);
        }
    }

    private Object answer(HttpExchange ex) throws Exception {
        String host = ex.getRequestHeaders().getFirst("Host");
        String name = host == null ? "" : host.replaceFirst(":\\d+$", "");
        if (!name.equals("127.0.0.1") && !name.equalsIgnoreCase("localhost")) {
            throw new Status(403, "this bridge answers on 127.0.0.1 only");
        }
        String sent = ex.getRequestHeaders().getFirst(TOKEN_HEADER);
        if (sent == null || !MessageDigest.isEqual(sent.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            throw new Status(401, "missing or wrong " + TOKEN_HEADER);
        }
        if (!ex.getRequestMethod().equals("POST")) {
            throw new Status(405, "POST only");
        }
        Route route = routes.get(ex.getRequestURI().getPath().substring(1));
        if (route == null) {
            throw new Status(404, "no such route: " + ex.getRequestURI().getPath());
        }
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonObject args = body.isBlank() ? new JsonObject() : JsonParser.parseString(body).getAsJsonObject();
        Object result = route.handle(args);
        return result == null ? new JsonObject() : result;
    }

    private static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("error", message);
        return o;
    }

    private static final class Status extends Exception {
        final int code;

        Status(int code, String message) {
            super(message);
            this.code = code;
        }
    }
}
