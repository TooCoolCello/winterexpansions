package dev.eyesandhands;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The only way a route touches the game: its HTTP thread hands the work to the thread that owns it and waits.
 * {@link #client} is the client thread (which is the render thread), {@link #server} the integrated server's;
 * {@link #frameEnd} runs after whole frames, GUI included (RenderFrameEvent.Post), {@link #ticks} waits client ticks.
 */
public final class GameThread {
    private static final long TIMEOUT_S = 30;

    private record Waiter(int[] left, Supplier<?> work, CompletableFuture<Object> done) {
    }

    private static final Queue<Waiter> FRAMES = new ConcurrentLinkedQueue<>();
    private static final Queue<Waiter> TICKS = new ConcurrentLinkedQueue<>();

    private GameThread() {
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post e) -> run(FRAMES));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> run(TICKS));
    }

    private static void run(Queue<Waiter> queue) {
        for (var it = queue.iterator(); it.hasNext();) {
            Waiter w = it.next();
            if (--w.left[0] > 0) {
                continue;
            }
            it.remove();
            try {
                w.done.complete(w.work == null ? null : w.work.get());
            } catch (Throwable t) {
                w.done.completeExceptionally(t);
            }
        }
    }

    /** On the client thread, in its next batch of tasks. */
    public static <T> T client(Supplier<T> work) {
        return await(Minecraft.getInstance().submit(work), TIMEOUT_S);
    }

    public static void client(Runnable work) {
        client(() -> {
            work.run();
            return null;
        });
    }

    /** On the integrated server's thread, with this client's player there. Refused when there is no such server. */
    public static <T> T server(java.util.function.BiFunction<MinecraftServer, ServerPlayer, T> work) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) {
            throw new BridgeServer.Refused("no singleplayer world is loaded");
        }
        java.util.UUID id = mc.player.getUUID();
        return await(server.submit(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                throw new BridgeServer.Refused("the player is not in the world yet");
            }
            return work.apply(server, player);
        }), TIMEOUT_S);
    }

    /** At the end of the {@code n}-th whole frame from now (n >= 1), on the render thread. */
    public static <T> T frameEnd(int n, Supplier<T> work) {
        return queued(FRAMES, n, work);
    }

    public static void frames(int n) {
        queued(FRAMES, n, null);
    }

    /** After {@code n} client ticks. */
    public static void ticks(int n) {
        queued(TICKS, n, null);
    }

    /** Polls {@code test} on the client thread once a tick until it holds; false when {@code maxTicks} pass first. */
    public static boolean until(int maxTicks, Supplier<Boolean> test) {
        for (int i = 0; i < maxTicks; i++) {
            if (client(test)) {
                return true;
            }
            ticks(1);
        }
        return client(test);
    }

    @SuppressWarnings("unchecked")
    private static <T> T queued(Queue<Waiter> queue, int n, Supplier<T> work) {
        CompletableFuture<Object> done = new CompletableFuture<>();
        queue.add(new Waiter(new int[] {Math.max(1, n)}, work, done));
        return (T) await(done, TIMEOUT_S + n / 20);
    }

    static <T> T await(CompletableFuture<T> f, long seconds) {
        return ServerWork.await(f, seconds);
    }
}
