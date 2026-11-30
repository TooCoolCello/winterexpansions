package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.util.ObfuscationReflectionHelper;
import org.lwjgl.glfw.GLFW;

/**
 * Phase 3, acting as a player does. Blocks go through {@code MultiPlayerGameMode} (the packets a click sends, so the
 * server runs the block's own use, attack and placement code); screens get the mouse and keyboard through Minecraft's
 * own handlers ({@code MouseHandler.onPress}, {@code KeyboardHandler.keyPress} and {@code charTyped}), so screen events
 * and key mappings fire as for real input.
 */
final class Hands {
    /** Farther than this from the point to click and the player is first moved next to it (the server checks reach). */
    private static final double REACH = 4.0;

    private static final Field MOUSE_X = ObfuscationReflectionHelper.findField(MouseHandler.class, "xpos");
    private static final Field MOUSE_Y = ObfuscationReflectionHelper.findField(MouseHandler.class, "ypos");
    private static final Method MOUSE_PRESS = ObfuscationReflectionHelper.findMethod(MouseHandler.class, "onPress", long.class, int.class, int.class, int.class);
    private static final Method CHAR_TYPED = ObfuscationReflectionHelper.findMethod(KeyboardHandler.class, "charTyped", long.class, int.class, int.class);

    private Hands() {
    }

    static void routes(BridgeServer s) {
        s.route("use_block", a -> useBlock(Inspect.pos(a, "pos"), face(a, null), a.has("sneak") && a.get("sneak").getAsBoolean()));
        s.route("attack_block", Hands::attackBlock);
        s.route("place_block", Hands::placeBlock);
        s.route("give_item", Hands::giveItem);
        s.route("select_hotbar", Hands::selectHotbar);
        s.route("screen_click", Hands::screenClick);
        s.route("bet_place", Hands::betPlace);
        s.route("screen_type", Hands::screenType);
        s.route("key_press", Hands::keyPress);
        s.route("close_screen", a -> {
            GameThread.client(() -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.screen != null) {
                    mc.screen.onClose();
                }
            });
            GameThread.ticks(2);
            return screenNow();
        });
        s.route("wait_ticks", a -> {
            int n = a.get("ticks").getAsInt();
            if (n < 1 || n > 1200) {
                throw new BridgeServer.Refused("ticks: 1 to 1200 (a minute)");
            }
            GameThread.ticks(n);
            return screenNow();
        });
    }

    // ---- blocks -----------------------------------------------------------------------------------------------------------

    private static Direction face(JsonObject a, Direction fallback) {
        if (!a.has("face")) {
            return fallback;
        }
        Direction d = Direction.byName(a.get("face").getAsString().toLowerCase(Locale.ROOT));
        if (d == null) {
            throw new BridgeServer.Refused("face: down, up, north, south, west or east");
        }
        return d;
    }

    /**
     * The hit a click on {@code face} of the block gives, with the player in reach and looking at it. No face given: the
     * one towards the player when they are in reach, the top otherwise. A click on a top face keeps the player's yaw, so
     * a block placed that way faces as the yaw says.
     */
    private static BlockHitResult aim(BlockPos pos, Direction face) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gameMode == null) {
            throw new BridgeServer.Refused("no world is loaded");
        }
        Vec3 centre = Vec3.atCenterOf(pos);
        Vec3 eye = GameThread.client(() -> mc.player.getEyePosition());
        float yaw = mc.player.getYRot();
        if (face == null) {
            Vec3 to = eye.subtract(centre);
            face = eye.distanceTo(centre) <= REACH ? Direction.getNearest(to.x, to.y, to.z) : Direction.UP;
        }
        Vec3 out = Vec3.atLowerCornerOf(face.getNormal());
        Vec3 hit = centre.add(out.scale(0.5));
        if (eye.distanceTo(hit) > REACH || eye.subtract(hit).dot(out) <= 0) {
            // in front of a side face; for the top or bottom, three blocks back the way the player faces and a little above
            // (below): out of the way of what gets placed there, and the yaw stays exactly as it was set
            eye = face.getAxis().isVertical() ? hit.subtract(Vec3.directionFromRotation(0, yaw).scale(3)).add(out.scale(1.6)) : hit.add(out.scale(2.5));
        }
        float[] angles = Eyes.angles(eye, hit, yaw);
        Eyes.moveEye(eye, angles[0], angles[1]);
        return new BlockHitResult(hit, face, pos, false);
    }

    private static String blockAt(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? null : BlockStateParser.serialize(mc.level.getBlockState(pos));
    }

    /** Right-click on a block with the held item: {@code useItemOn}, then {@code useItem} when the block did nothing, as the use key does. */
    private static JsonObject useBlock(BlockPos pos, Direction face, boolean sneak) {
        Minecraft mc = Minecraft.getInstance();
        BlockHitResult hit = aim(pos, face);
        if (sneak) {
            GameThread.client(() -> mc.options.keyShift.setDown(true));
            GameThread.ticks(2); // the server hears of the sneak with the next movement packet
        }
        String result;
        try {
            result = GameThread.client(() -> {
                InteractionHand hand = InteractionHand.MAIN_HAND;
                InteractionResult r = mc.gameMode.useItemOn(mc.player, hand, hit);
                if (r.consumesAction()) {
                    if (r.shouldSwing()) {
                        mc.player.swing(hand);
                    }
                    return r.name();
                }
                if (r != InteractionResult.FAIL && !mc.player.getItemInHand(hand).isEmpty()) {
                    InteractionResult r2 = mc.gameMode.useItem(mc.player, hand);
                    if (r2.shouldSwing()) {
                        mc.player.swing(hand);
                    }
                    return r.name() + ", item " + r2.name();
                }
                return r.name();
            });
        } finally {
            if (sneak) {
                GameThread.client(() -> mc.options.keyShift.setDown(false));
            }
        }
        GameThread.ticks(4); // the server's answer: a block change, a seat, a screen
        JsonObject o = screenNow();
        o.addProperty("result", result);
        o.addProperty("face", hit.getDirection().getName());
        o.addProperty("block", GameThread.client(() -> blockAt(pos)));
        return o;
    }

    /**
     * Left-click on a block: {@code startDestroyBlock} (the block's attack code runs; in creative it breaks at once).
     * ponytail: a survival break needs the attack key held with the crosshair on the block; not done here, add a hold
     * (keyAttack down until the block changes) when a survival test needs it.
     */
    private static JsonObject attackBlock(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = Inspect.pos(a, "pos");
        BlockHitResult hit = aim(pos, face(a, null));
        String before = GameThread.client(() -> blockAt(pos));
        boolean started = GameThread.client(() -> {
            boolean ok = mc.gameMode.startDestroyBlock(pos, hit.getDirection());
            mc.player.swing(InteractionHand.MAIN_HAND);
            return ok;
        });
        GameThread.ticks(4);
        JsonObject o = new JsonObject();
        o.addProperty("started", started);
        o.addProperty("before", before);
        o.addProperty("block", GameThread.client(() -> blockAt(pos)));
        return o;
    }

    /** {@code item} (as /give writes it), {@code count}, {@code slot} 0-8 of the hotbar (none: wherever /give puts it). */
    private static JsonObject giveItem(JsonObject a) {
        String item = a.get("item").getAsString();
        int count = a.has("count") ? a.get("count").getAsInt() : 1;
        JsonObject o = a.has("slot")
                ? Eyes.run("item replace entity @s hotbar." + hotbar(a.get("slot").getAsInt()) + " with " + item + " " + count)
                : Eyes.run("give @s " + item + " " + count);
        GameThread.ticks(2); // the inventory reaches the client
        return o;
    }

    private static int hotbar(int slot) {
        if (slot < 0 || slot > 8) {
            throw new BridgeServer.Refused("slot: 0 to 8");
        }
        return slot;
    }

    private static JsonObject selectHotbar(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        int slot = hotbar(a.get("slot").getAsInt());
        String held = GameThread.client(() -> {
            mc.player.getInventory().selected = slot;
            return mc.player.getMainHandItem().toString();
        });
        GameThread.ticks(2); // the game mode tells the server on its next tick
        JsonObject o = new JsonObject();
        o.addProperty("slot", slot);
        o.addProperty("held", held);
        return o;
    }

    /**
     * Places as a player does: {@code item} into the main hand, then a use on the block the new one stands against.
     * {@code pos} is where the block should be; {@code face} is the face of its neighbour to click (default up: the
     * block below). A multi-block item is used at {@code pos} the same way.
     */
    private static JsonObject placeBlock(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = Inspect.pos(a, "pos");
        Direction face = face(a, Direction.UP);
        BlockPos against = pos.relative(face.getOpposite());
        if (GameThread.client(() -> mc.level != null && mc.level.getBlockState(against).isAir())) {
            throw new BridgeServer.Refused("nothing to place against at " + against.toShortString() + " (face " + face.getName() + " of the neighbour)");
        }
        JsonObject given = Eyes.run("item replace entity @s weapon.mainhand with " + a.get("item").getAsString());
        if (!given.get("ok").getAsBoolean()) {
            return given;
        }
        GameThread.ticks(3);
        JsonObject o = useBlock(against, face, false);
        o.addProperty("placed", GameThread.client(() -> blockAt(pos)));
        o.remove("block");
        return o;
    }

    // ---- screens ----------------------------------------------------------------------------------------------------------

    private static JsonObject screenNow() {
        Minecraft mc = Minecraft.getInstance();
        JsonObject o = new JsonObject();
        o.addProperty("screen", GameThread.client(() -> mc.screen == null ? null : mc.screen.getClass().getName()));
        return o;
    }

    /**
     * {@code label} (a widget or region of {@code screen_inspect}: the exact label, or the only one containing it) or
     * {@code x}, {@code y} in GUI pixels; {@code button} 0 left, 1 right, 2 middle. The cursor moves there, a frame is
     * drawn (so hover-driven code sees it), then the button goes down and up. A region the screen marks {@code occluded}
     * is refused by label unless {@code force} is true (the click would go to what covers it); x, y are never refused.
     */
    private static JsonObject screenClick(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        int button = a.has("button") ? a.get("button").getAsInt() : 0;
        JsonObject o = new JsonObject();
        double[] at = GameThread.client(() -> {
            if (mc.screen == null) {
                throw new BridgeServer.Refused("no screen is open");
            }
            if (!a.has("label")) {
                return new double[] {a.get("x").getAsDouble(), a.get("y").getAsDouble()};
            }
            Inspect.Target t = pick(Inspect.targets(mc.screen), a.get("label").getAsString());
            if (t.occluded() && !(a.has("force") && a.get("force").getAsBoolean())) {
                throw new BridgeServer.Refused("\"" + t.label() + "\" is occluded: another part of the screen lies over it, so a click there would not reach it. "
                        + "Move what covers it, or pass force:true to click the point anyway");
            }
            o.addProperty("label", t.label());
            if (t.occluded()) {
                o.addProperty("occluded", true);
            }
            return new double[] {t.x() + t.w() / 2, t.y() + t.h() / 2};
        });
        GameThread.client(() -> moveMouse(mc, at[0], at[1]));
        GameThread.frames(2);
        GameThread.client(() -> press(mc, button, GLFW.GLFW_PRESS));
        GameThread.frames(1);
        GameThread.client(() -> press(mc, button, GLFW.GLFW_RELEASE));
        GameThread.ticks(2);
        JsonArray clicked = new JsonArray();
        clicked.add(Eyes.round(at[0]));
        clicked.add(Eyes.round(at[1]));
        o.add("clicked", clicked);
        o.add("screen", screenNow().get("screen"));
        return o;
    }

    /**
     * One chip of a chosen value on a chosen bet, as one call (D396, the trailer's late bet on cue): the rack's chip clicked,
     * the felt's point clicked, back to back (about four frames from the call), so a script times the chip's landing by when
     * it calls. {@code bet}: a screen_inspect bet label ("19", "Red") or "straight 19"; {@code chip}: dollars, as the
     * rack's "chip:" labels. Refused, nothing clicked, when either is not on the screen or the bet is occluded.
     */
    private static JsonObject betPlace(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        String bet = a.get("bet").getAsString().trim().replaceFirst("(?i)^straight\\s+", "");
        String chip = "chip:" + new java.math.BigDecimal(a.get("chip").getAsString()).stripTrailingZeros().toPlainString();
        double[][] at = GameThread.client(() -> {
            if (mc.screen == null) {
                throw new BridgeServer.Refused("no screen is open: sit at the table first");
            }
            List<Inspect.Target> targets = Inspect.targets(mc.screen);
            Inspect.Target c = pick(targets, chip), b = pick(targets, "bet:" + bet);
            if (b.occluded()) {
                throw new BridgeServer.Refused("\"" + b.label() + "\" is occluded: a click there would not reach the felt");
            }
            return new double[][]{{c.x() + c.w() / 2, c.y() + c.h() / 2}, {b.x() + b.w() / 2, b.y() + b.h() / 2}};
        });
        JsonObject o = new JsonObject();
        o.addProperty("called_tick", GameThread.client(() -> mc.level == null ? -1 : mc.level.getGameTime()));
        GameThread.client(() -> moveMouse(mc, at[0][0], at[0][1]));
        GameThread.frames(1);
        GameThread.client(() -> press(mc, 0, GLFW.GLFW_PRESS));
        GameThread.client(() -> press(mc, 0, GLFW.GLFW_RELEASE));
        GameThread.client(() -> moveMouse(mc, at[1][0], at[1][1]));
        GameThread.frames(1); // the felt's hover is found as a frame is drawn
        long placed = GameThread.client(() -> {
            press(mc, 0, GLFW.GLFW_PRESS);
            press(mc, 0, GLFW.GLFW_RELEASE);
            return mc.level == null ? -1 : mc.level.getGameTime();
        });
        o.addProperty("placed_tick", placed);
        o.addProperty("chip", chip);
        o.addProperty("bet", "bet:" + bet);
        return o;
    }

    private static Inspect.Target pick(List<Inspect.Target> targets, String label) {
        String want = label.toLowerCase(Locale.ROOT);
        List<Inspect.Target> exact = targets.stream().filter(t -> t.label().equalsIgnoreCase(label)).toList();
        List<Inspect.Target> found = exact.isEmpty() ? targets.stream().filter(t -> t.label().toLowerCase(Locale.ROOT).contains(want)).toList() : exact;
        if (found.isEmpty()) {
            throw new BridgeServer.Refused("nothing on this screen is labelled \"" + label + "\": see screen_inspect");
        }
        if (found.size() > 1 && exact.isEmpty()) {
            throw new BridgeServer.Refused("\"" + label + "\" fits " + found.size() + " labels: " + found.stream().map(Inspect.Target::label).limit(8).toList());
        }
        return found.get(0);
    }

    private static void moveMouse(Minecraft mc, double guiX, double guiY) {
        var w = mc.getWindow();
        try {
            MOUSE_X.setDouble(mc.mouseHandler, guiX * w.getScreenWidth() / w.getGuiScaledWidth());
            MOUSE_Y.setDouble(mc.mouseHandler, guiY * w.getScreenHeight() / w.getGuiScaledHeight());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void press(Minecraft mc, int button, int action) {
        try {
            MOUSE_PRESS.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, action, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * {@code text} typed into the open screen a character at a time. {@code clear}: Ctrl+A first, so the text replaces
     * what the focused box holds; {@code enter}: the Enter key afterwards.
     */
    private static JsonObject screenType(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        String text = a.get("text").getAsString();
        if (a.has("clear") && a.get("clear").getAsBoolean()) {
            key(mc, GLFW.GLFW_KEY_A, GLFW.GLFW_MOD_CONTROL);
        }
        GameThread.client(() -> {
            if (mc.screen == null) {
                throw new BridgeServer.Refused("no screen is open");
            }
            long window = mc.getWindow().getWindow();
            try {
                for (int cp : text.codePoints().toArray()) {
                    CHAR_TYPED.invoke(mc.keyboardHandler, window, cp, 0);
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        if (a.has("enter") && a.get("enter").getAsBoolean()) {
            key(mc, GLFW.GLFW_KEY_ENTER, 0);
        }
        GameThread.ticks(1);
        return screenNow();
    }

    /**
     * {@code key}: a name as Minecraft's key ids have it after {@code key.keyboard.} ("e", "escape", "enter", "f3",
     * "left.shift", "space", "up") or a GLFW code; {@code mods}: any of "shift", "ctrl", "alt". Down for a tick, then up.
     */
    private static JsonObject keyPress(JsonObject a) {
        var k = a.get("key").getAsJsonPrimitive();
        int code;
        if (k.isNumber()) {
            code = k.getAsInt();
        } else {
            String name = k.getAsString().toLowerCase(Locale.ROOT);
            name = switch (name) {
                case "esc" -> "escape";
                case "return" -> "enter";
                case "shift" -> "left.shift";
                case "ctrl", "control" -> "left.control";
                case "alt" -> "left.alt";
                default -> name;
            };
            try {
                code = InputConstants.getKey("key.keyboard." + name).getValue();
            } catch (IllegalArgumentException e) {
                throw new BridgeServer.Refused("no such key: " + name + " (names as in key.keyboard.<name>, or a GLFW code)");
            }
        }
        int mods = 0;
        if (a.has("mods")) {
            for (var m : a.getAsJsonArray("mods")) {
                mods |= switch (m.getAsString().toLowerCase(Locale.ROOT)) {
                    case "shift" -> GLFW.GLFW_MOD_SHIFT;
                    case "ctrl", "control" -> GLFW.GLFW_MOD_CONTROL;
                    case "alt" -> GLFW.GLFW_MOD_ALT;
                    default -> throw new BridgeServer.Refused("mods: shift, ctrl, alt");
                };
            }
        }
        key(Minecraft.getInstance(), code, mods);
        GameThread.ticks(2);
        return screenNow();
    }

    private static void key(Minecraft mc, int code, int mods) {
        long window = mc.getWindow().getWindow();
        int scan = GLFW.glfwGetKeyScancode(code);
        GameThread.client(() -> mc.keyboardHandler.keyPress(window, code, scan, GLFW.GLFW_PRESS, mods));
        GameThread.ticks(1);
        GameThread.client(() -> mc.keyboardHandler.keyPress(window, code, scan, GLFW.GLFW_RELEASE, mods));
    }
}
