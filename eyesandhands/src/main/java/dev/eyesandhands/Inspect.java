package dev.eyesandhands;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Phase 2, inspecting as text: a block and its block entity, the open screen's widgets, the open menu's slots. */
final class Inspect {
    /** A screen with more widgets than this is cut (a list with hundreds of rows); the answer says how many were left out. */
    private static final int MAX_WIDGETS = 120;
    private static final com.google.gson.Gson GSON = new com.google.gson.Gson();

    private Inspect() {
    }

    static void routes(BridgeServer s) {
        s.route("block_info", Inspect::blockInfo);
        s.route("screen_inspect", a -> GameThread.client(() -> screen(a)));
        s.route("container_slots", a -> GameThread.client(() -> slots(a)));
    }

    static BlockPos pos(JsonObject a, String key) {
        var p = Eyes.point(a.get(key));
        return BlockPos.containing(p);
    }

    /** {@code pos} [x, y, z], {@code max_chars} of block entity data (default 1500): read on the server thread. */
    private static JsonObject blockInfo(JsonObject a) {
        BlockPos pos = pos(a, "pos");
        int max = a.has("max_chars") ? a.get("max_chars").getAsInt() : 1500;
        return ServerSide.blockInfo(pos, max);
    }

    /** {@code filter}: only widgets whose type or label holds this text. Bounds are GUI pixels: [x, y, w, h]. */
    private static JsonObject screen(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        JsonObject o = new JsonObject();
        Screen screen = mc.screen;
        if (screen == null) {
            o.add("screen", JsonNull.INSTANCE);
            return o;
        }
        o.addProperty("screen", screen.getClass().getName());
        o.addProperty("title", screen.getTitle().getString());
        o.add("size", Eyes.ints(screen.width, screen.height));
        String filter = a.has("filter") ? a.get("filter").getAsString().toLowerCase(Locale.ROOT) : null;
        JsonArray widgets = new JsonArray();
        int skipped = 0;
        for (AbstractWidget w : widgets(screen, new ArrayList<>(), 0)) {
            String type = w.getClass().getSimpleName().isEmpty() ? w.getClass().getName() : w.getClass().getSimpleName();
            String label = w.getMessage().getString();
            if (filter != null && !type.toLowerCase(Locale.ROOT).contains(filter) && !label.toLowerCase(Locale.ROOT).contains(filter)) {
                continue;
            }
            if (widgets.size() >= MAX_WIDGETS) {
                skipped++;
                continue;
            }
            JsonObject e = new JsonObject();
            e.addProperty("type", type);
            e.addProperty("label", label);
            e.add("rect", Eyes.ints(w.getX(), w.getY(), w.getWidth(), w.getHeight()));
            if (!w.active) {
                e.addProperty("active", false);
            }
            if (!w.visible) {
                e.addProperty("visible", false);
            }
            if (w.isFocused()) {
                e.addProperty("focused", true);
            }
            if (w instanceof EditBox box) {
                e.addProperty("value", box.getValue());
            }
            widgets.add(e);
        }
        o.add("widgets", widgets);
        if (skipped > 0) {
            o.addProperty("widgets_left_out", skipped);
        }
        Map<?, ?> own = own(screen);
        if (own != null) {
            if (own.get("state") != null) {
                o.add("state", GSON.toJsonTree(own.get("state")));
            }
            JsonArray regions = new JsonArray();
            int left = 0;
            for (Map<?, ?> r : regions(own)) {
                String name = String.valueOf(r.get("name"));
                if (filter != null && !name.toLowerCase(Locale.ROOT).contains(filter)) {
                    continue;
                }
                if (regions.size() >= MAX_WIDGETS) {
                    left++;
                    continue;
                }
                JsonObject e = new JsonObject();
                e.addProperty("name", name);
                JsonArray rect = new JsonArray();
                for (String k : new String[] {"x", "y", "w", "h"}) {
                    rect.add(Math.round(number(r, k) * 10) / 10.0);
                }
                e.add("rect", rect);
                if (Boolean.FALSE.equals(r.get("enabled"))) {
                    e.addProperty("enabled", false);
                }
                if (Boolean.TRUE.equals(r.get("occluded"))) {
                    e.addProperty("occluded", true);
                }
                regions.add(e);
            }
            o.add("regions", regions);
            if (left > 0) {
                o.addProperty("regions_left_out", left);
            }
        }
        return o;
    }

    /** What the screen says of itself ({@link EyesInspectable}: found by the method's name and shape, not by the type), or null. */
    private static Map<?, ?> own(Screen screen) {
        try {
            Method m = screen.getClass().getMethod("eyesInspect");
            return Map.class.isAssignableFrom(m.getReturnType()) ? (Map<?, ?>) m.invoke(screen) : null;
        } catch (NoSuchMethodException e) {
            return null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(screen.getClass().getName() + ".eyesInspect() failed: " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    private static List<Map<?, ?>> regions(Map<?, ?> own) {
        List<Map<?, ?>> out = new ArrayList<>();
        if (own.get("regions") instanceof Iterable<?> list) {
            for (Object r : list) {
                if (r instanceof Map<?, ?> region && region.get("name") != null) {
                    out.add(region);
                }
            }
        }
        return out;
    }

    private static double number(Map<?, ?> region, String key) {
        return region.get(key) instanceof Number n ? n.doubleValue() : 0;
    }

    /** Every widget reachable from the screen's children, four levels deep (a list's rows, a row's buttons). */
    private static List<AbstractWidget> widgets(ContainerEventHandler parent, List<AbstractWidget> out, int depth) {
        for (GuiEventListener child : parent.children()) {
            if (child instanceof AbstractWidget w) {
                out.add(w);
            }
            if (child instanceof ContainerEventHandler nested && depth < 4) {
                widgets(nested, out, depth + 1);
            }
        }
        return out;
    }

    /**
     * Something on a screen that a click can be aimed at by its label; the rect is in GUI pixels. {@code occluded}: the
     * screen says something else of it lies over this region, so a click there would not reach it.
     */
    record Target(String label, double x, double y, double w, double h, boolean occluded) {
    }

    /** What {@code screen_click} can find by label: the visible, active widgets with a label, and the screen's own enabled regions. */
    static List<Target> targets(Screen screen) {
        List<Target> out = new ArrayList<>();
        Map<?, ?> own = own(screen);
        if (own != null) {
            for (Map<?, ?> r : regions(own)) {
                if (!Boolean.FALSE.equals(r.get("enabled"))) {
                    out.add(new Target(String.valueOf(r.get("name")), number(r, "x"), number(r, "y"), number(r, "w"), number(r, "h"),
                            Boolean.TRUE.equals(r.get("occluded"))));
                }
            }
        }
        for (AbstractWidget w : widgets(screen, new ArrayList<>(), 0)) {
            String label = w.getMessage().getString();
            if (w.visible && w.active && !label.isBlank()) {
                out.add(new Target(label, w.getX(), w.getY(), w.getWidth(), w.getHeight(), false));
            }
        }
        return out;
    }

    /** The open menu's slots: non-empty ones, or with {@code all} every slot. {@code at} is the slot's centre in GUI pixels. */
    private static JsonObject slots(JsonObject a) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            throw new BridgeServer.Refused("no world is loaded");
        }
        boolean all = a.has("all") && a.get("all").getAsBoolean();
        var menu = mc.player.containerMenu;
        JsonObject o = new JsonObject();
        o.addProperty("menu", menu.getClass().getName());
        o.addProperty("slot_count", menu.slots.size());
        AbstractContainerScreen<?> screen = mc.screen instanceof AbstractContainerScreen<?> s ? s : null;
        JsonArray slots = new JsonArray();
        for (Slot slot : menu.slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty() && !all) {
                continue;
            }
            JsonObject e = new JsonObject();
            e.addProperty("slot", slot.index);
            if (!stack.isEmpty()) {
                e.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                e.addProperty("count", stack.getCount());
            }
            if (slot.container instanceof Inventory) {
                e.addProperty("player", true);
            }
            if (screen != null) {
                e.add("at", Eyes.ints(screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8));
            }
            slots.add(e);
        }
        o.add("slots", slots);
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            o.addProperty("carried", BuiltInRegistries.ITEM.getKey(carried.getItem()) + " x" + carried.getCount());
        }
        return o;
    }
}
