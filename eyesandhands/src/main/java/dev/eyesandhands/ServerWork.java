package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * What only the server can do, the same on the integrated server (a singleplayer session, through {@link GameThread})
 * and on a dedicated one ({@link ServerEyes}, a multiplayer session): a command as a player, a block's data, a
 * teleport, the test world's setup. Every method runs on the server thread. Nothing of the client is named here.
 */
final class ServerWork {
    /** The one save that a fresh session may delete and that is set up on every join. */
    static final String FIXED = "eyes_test";
    /**
     * The camera client of a shooting session: a spectator, so no other player sees it (the trailer's rig, {@link Cam}).
     * {@code -Deyesandhands.camera=<name>} names it otherwise.
     */
    static final String CAMERA = System.getProperty("eyesandhands.camera", "Camera");
    /** A session's players by name, a to d; {@code -Deyesandhands.players=Ace,Jinx,...} names them otherwise (the trailer's actors). */
    static final List<String> PLAYERS = List.of(System.getProperty("eyesandhands.players", "Eyes,EyesB,EyesC,EyesD").split(","));
    /** The player's feet at the start of the fixed test world: on the grass of a default superflat world, facing south. */
    static final double[] START = {0.5, -60, 0.5};

    private ServerWork() {
    }

    /** {@code cmd} at permission 4, as {@code player}, or as the server when null; what it printed comes back. */
    static JsonObject command(MinecraftServer server, ServerPlayer player, String cmd) {
        List<String> lines = new ArrayList<>();
        boolean[] ok = {false};
        int[] result = {0};
        CommandSourceStack base = player != null ? player.createCommandSourceStack() : server.createCommandSourceStack();
        CommandSourceStack source = base.withPermission(4).withSource(new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                lines.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        }).withCallback((success, value) -> {
            ok[0] |= success;
            result[0] = value;
        });
        server.getCommands().performPrefixedCommand(source, cmd);
        JsonObject o = new JsonObject();
        o.addProperty("ok", ok[0]);
        o.addProperty("result", result[0]);
        JsonArray out = new JsonArray();
        for (String line : lines.subList(0, Math.min(lines.size(), 30))) {
            out.add(line.length() > 300 ? line.substring(0, 300) + "..." : line);
        }
        o.add("output", out);
        if (lines.size() > 30) {
            o.addProperty("more_lines", lines.size() - 30);
        }
        return o;
    }

    /** The block state at {@code pos} and its block entity's type and saved data (cut at {@code max} characters). */
    static JsonObject blockInfo(ServerLevel level, BlockPos pos, int max) {
        JsonObject o = new JsonObject();
        o.addProperty("block", BlockStateParser.serialize(level.getBlockState(pos)));
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null) {
            o.addProperty("block_entity", String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType())));
            String nbt = be.saveWithoutMetadata(level.registryAccess()).toString();
            o.addProperty("nbt", nbt.length() > max ? nbt.substring(0, max) + "..." : nbt);
            if (nbt.length() > max) {
                o.addProperty("nbt_chars", nbt.length());
            }
        }
        return o;
    }

    /** The player, flying (or it falls out of the picture), with their feet at {@code feet} looking along yaw and pitch. */
    static void teleport(ServerPlayer player, Vec3 feet, float yaw, float pitch) {
        if (player.getAbilities().mayfly && !player.getAbilities().flying) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
        player.teleportTo(player.serverLevel(), feet.x, feet.y, feet.z, yaw, pitch);
    }

    /** The fixed test world: noon, clear, and no daylight cycle, weather or mobs. */
    static void setUpWorld(MinecraftServer server) {
        GameRules rules = server.getGameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        ServerLevel level = server.overworld();
        level.setDayTime(6000);
        level.setWeatherParameters(1_000_000, 0, false, false);
    }

    /**
     * A test player as they join: creative (the camera: a spectator) and flying (the client's sign that it is set up), and in the fixed test world
     * at the start, each session member two blocks east of the one before ({@link #slot}) so they never push each other.
     */
    static void setUpPlayer(ServerPlayer player, boolean fixedWorld) {
        player.setGameMode(player.getGameProfile().getName().equals(CAMERA) ? GameType.SPECTATOR : GameType.CREATIVE);
        if (fixedWorld) {
            player.teleportTo(player.serverLevel(), START[0] + 2 * slot(player.getGameProfile().getName()), START[1], START[2], 0, 0);
        }
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
    }

    /** A session member's place by its player's name ({@link #PLAYERS}: Eyes 0, EyesB 1, EyesC 2, EyesD 3); anyone else 0. */
    static int slot(String name) {
        return Math.max(0, PLAYERS.indexOf(name));
    }

    /** The answer of {@code server.submit(work)}, waited for here (the HTTP thread). */
    static <T> T onServer(MinecraftServer server, Supplier<T> work) {
        return await(server.submit(work), 30);
    }

    static <T> T await(CompletableFuture<T> f, long seconds) {
        try {
            return f.get(seconds, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            throw new RuntimeException(e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("the game did not answer in " + seconds + " s (is it paused or loading?)");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted");
        }
    }

    static Vec3 point(JsonElement e) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() != 3) {
            throw new BridgeServer.Refused("a position is [x, y, z]");
        }
        JsonArray p = e.getAsJsonArray();
        return new Vec3(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble());
    }
}
