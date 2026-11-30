package dev.eyesandhands;

import java.util.Map;

/**
 * For screens that draw their own buttons: what the bridge cannot find among a screen's widgets, the screen tells it.
 *
 * <p><b>The contract is the method, not this type.</b> The bridge looks on the open screen for a public method
 * {@code eyesInspect()} with no arguments that returns a {@code Map}, by reflection. A screen that ships in a mod
 * cannot implement an interface of a tool that never ships (its class would fail to load without the tool), so such a
 * screen just declares the method. A dev-only screen may implement this interface to have the compiler check it.
 *
 * <p>The map (JDK types only: maps, lists, strings, numbers, booleans):
 * <ul>
 * <li>{@code "state"}: a small map of whatever tells a test what the screen shows (a phase, a selected value).
 * <li>{@code "regions"}: a list of maps, one per clickable area: {@code "name"} (unique enough to click by),
 * {@code "x"}, {@code "y"}, {@code "w"}, {@code "h"} in GUI-scaled pixels as {@code mouseClicked} gets them, and
 * optionally {@code "enabled"} (false: listed, but {@code screen_click} will not pick it by name) and
 * {@code "occluded"} (true: something else of the screen lies over it and would take the click; {@code screen_click}
 * refuses it by name unless told {@code force}).
 * </ul>
 * It is called on the client thread between frames, so a screen that fills its areas while drawing reports the last
 * whole frame.
 */
public interface EyesInspectable {
    Map<String, Object> eyesInspect();
}
