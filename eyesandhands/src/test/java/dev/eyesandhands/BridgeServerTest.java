package dev.eyesandhands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The bridge's door: loopback only, the token on every request, the token file written and removed. */
class BridgeServerTest {
    @TempDir
    Path dir;
    private BridgeServer server;
    private Path tokenFile;

    @BeforeEach
    void start() throws Exception {
        tokenFile = dir.resolve("eyesandhands.json");
        server = new BridgeServer(tokenFile);
        server.route("echo", args -> args);
        server.route("refuse", args -> {
            throw new BridgeServer.Refused("no");
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    private HttpResponse<String> post(String route, String token, String host, String body) throws Exception {
        // the JDK client only sends a Host of its own choosing with this switch (set before its first use)
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "host");
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/" + route))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            b.header(BridgeServer.TOKEN_HEADER, token);
        }
        if (host != null) {
            b.header("Host", host);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void bindsToLoopbackOnly() {
        assertEquals("127.0.0.1", server.address().getHostAddress());
    }

    @Test
    void tokenFileHoldsPortTokenAndPid() throws Exception {
        JsonObject file = JsonParser.parseString(Files.readString(tokenFile)).getAsJsonObject();
        assertEquals(server.port(), file.get("port").getAsInt());
        assertEquals(server.token(), file.get("token").getAsString());
        assertEquals(ProcessHandle.current().pid(), file.get("pid").getAsLong());
        assertEquals(64, server.token().length());
    }

    @Test
    void rightTokenIsAnswered() throws Exception {
        HttpResponse<String> r = post("echo", server.token(), null, "{\"a\":1}");
        assertEquals(200, r.statusCode());
        assertEquals("{\"a\":1}", r.body());
    }

    @Test
    void noTokenAndWrongTokenAreTurnedAway() throws Exception {
        assertEquals(401, post("echo", null, null, "{}").statusCode());
        assertEquals(401, post("echo", "0".repeat(64), null, "{}").statusCode());
    }

    @Test
    void foreignHostIsTurnedAwayEvenWithTheToken() throws Exception {
        assertEquals(403, post("echo", server.token(), "evil.example:" + server.port(), "{}").statusCode());
    }

    @Test
    void unknownRouteAndRefusalAreTheCallersErrors() throws Exception {
        assertEquals(404, post("nothing", server.token(), null, "{}").statusCode());
        HttpResponse<String> r = post("refuse", server.token(), null, "");
        assertEquals(400, r.statusCode());
        assertEquals("{\"error\":\"no\"}", r.body());
    }

    @Test
    void stopRemovesTheTokenFile() {
        server.stop();
        assertFalse(Files.exists(tokenFile));
    }
}
