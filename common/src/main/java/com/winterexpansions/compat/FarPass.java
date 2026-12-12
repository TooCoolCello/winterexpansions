package com.winterexpansions.compat;

import com.winterexpansions.snow.SnowSync;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * When a LoD adapter's far snow pass is due (D20): a sync for this dimension that could change the far snow, or a move
 * of {@code moveBlocks}, at most once a minute, and never while the last pass still runs. One per adapter.
 */
final class FarPass {
    private static final long MIN_GAP_MILLIS = 60_000; // the sync's period: at most one pass per sync (D20)

    private final String thread;
    private long lastPass;
    private @Nullable SnowSync lastSync; // the sync the last pass used
    private int lastX, lastZ;
    private @Nullable Thread worker;

    FarPass(String thread) {
        this.thread = thread;
    }

    /** A new LoD world: a pass as soon as its sync is in. */
    void reset() {
        lastPass = 0;
        lastSync = null;
    }

    /** The sync to pass with, and the pass counted as started; null when no pass is due. */
    @Nullable SnowSync due(ClientLevel level, Player player, int moveBlocks) {
        SnowSync sync = SnowSync.client;
        if (sync == null || !sync.dimension().equals(level.dimension().location()) || worker != null && worker.isAlive()) return null;
        long now = System.currentTimeMillis();
        int moved = Math.max(Math.abs(player.getBlockX() - lastX), Math.abs(player.getBlockZ() - lastZ));
        if (now - lastPass < MIN_GAP_MILLIS || !sync.changedSince(lastSync) && moved < moveBlocks) return null;
        lastPass = now;
        lastSync = sync;
        lastX = player.getBlockX();
        lastZ = player.getBlockZ();
        return sync;
    }

    /** The sync the last pass used, while no pass runs; null otherwise or before the first pass. */
    @Nullable SnowSync idle() {
        return worker != null && worker.isAlive() ? null : lastSync;
    }

    void start(Runnable pass) {
        worker = Thread.ofPlatform().name(thread).daemon().priority(Thread.MIN_PRIORITY).start(pass);
    }
}
