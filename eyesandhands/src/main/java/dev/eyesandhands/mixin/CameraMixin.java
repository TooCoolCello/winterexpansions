package dev.eyesandhands.mixin;

import dev.eyesandhands.Cam;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The cinematic rig's camera ({@link Cam}): while a path holds or plays, the camera is put on it at the end of
 * {@code Camera.setup}, every rendered frame. Priority 2000: applied after the host mod's own camera mixin (1000, the
 * same injection point), so this runs last and the rig wins over a table's play camera. Without a path it does nothing.
 */
@Mixin(value = Camera.class, priority = 2000)
public abstract class CameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot, float roll);

    @Inject(method = "setup", at = @At("TAIL"))
    private void eyesandhands$rig(BlockGetter level, Entity entity, boolean detachedIn, boolean mirrored, float partialTick, CallbackInfo ci) {
        double[] p = Cam.frame(partialTick);
        if (p != null) {
            setPosition(new Vec3(p[0], p[1], p[2]));
            setRotation((float) p[3], (float) p[4], (float) p[5]);
            // detached: the player is drawn like any other. A spectator (the session's camera client) is not: it would
            // see its own translucent head
            detached = !entity.isSpectator();
        }
    }
}
