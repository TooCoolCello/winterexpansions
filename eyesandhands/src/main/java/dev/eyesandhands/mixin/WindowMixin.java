package dev.eyesandhands.mixin;

import com.mojang.blaze3d.platform.DisplayData;
import com.mojang.blaze3d.platform.ScreenManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.WindowEventHandler;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.system.Platform;
import org.lwjgl.system.windows.User32;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * With {@code -Deyesandhands.background=true} the game's window opens without taking the focus, behind the other
 * windows, so a session never gets in the way of whoever is using the computer: GLFW ignores a cursor move for an
 * unfocused window, and no key typed elsewhere reaches the game. Needs FML's {@code earlyWindowControl = false} (the
 * launcher writes it): with the early window, the window exists before this constructor runs.
 */
@Mixin(Window.class)
public abstract class WindowMixin {
    @Unique
    private static boolean eyesandhands$background() {
        return Boolean.getBoolean("eyesandhands.enabled") && Boolean.getBoolean("eyesandhands.background");
    }

    /** After the last of the window's hints (NeoForge then makes it, ImmediateWindowHandler.setupMinecraftWindow). */
    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwWindowHint(II)V", ordinal = 5, shift = At.Shift.AFTER,
            remap = false))
    private void eyesandhands$unfocused(WindowEventHandler events, ScreenManager screens, DisplayData data, String videoMode, String title, CallbackInfo ci) {
        if (eyesandhands$background()) {
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
        }
    }

    /** Behind every other window (Windows: shown without activation, then sent to the bottom of the order). */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void eyesandhands$behind(WindowEventHandler events, ScreenManager screens, DisplayData data, String videoMode, String title, CallbackInfo ci) {
        if (eyesandhands$background() && Platform.get() == Platform.WINDOWS) {
            long hwnd = GLFWNativeWin32.glfwGetWin32Window(((Window) (Object) this).getWindow());
            User32.SetWindowPos(hwnd, User32.HWND_BOTTOM, 0, 0, 0, 0, User32.SWP_NOMOVE | User32.SWP_NOSIZE | User32.SWP_NOACTIVATE);
        }
    }
}
