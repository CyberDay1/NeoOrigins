package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.config.AdminConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Whether a power may change a block for a player: build rights, spawn protection
 * and the world border, then the NeoForge place or break event a block item or a
 * pickaxe fires, which is where claim mods refuse edits. The player checked is the
 * power's holder when one is recorded, so an action run on a struck player still
 * uses the caster's rights. Off when admin.toml's {@code respect_build_protection} is false.
 */
// hub: neoorigins/block-placement-guard.md
public final class BlockPlacementGuard {

    public enum Result { CHANGED, UNCHANGED, REFUSED }

    private static final ThreadLocal<Boolean> PROBING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<ServerPlayer> EXPLOSION_OWNER = new ThreadLocal<>();
    private static final ThreadLocal<ServerPlayer> HOLDER = new ThreadLocal<>();

    private BlockPlacementGuard() {}

    /** True while this guard's own event is on the bus, so our listeners stand aside. */
    public static boolean isProbing() { return PROBING.get(); }

    public static boolean enforced() { return AdminConfig.respectBuildProtection(); }

    /** The holder of the power that is running, if one is recorded; otherwise {@code executing}. */
    public static ServerPlayer holderOf(ServerPlayer executing) {
        ServerPlayer holder = HOLDER.get();
        return holder != null ? holder : executing;
    }

    /** Records {@code holder} as the player whose power is running. Returns the prior value for {@link #restoreHolder}. */
    public static ServerPlayer enterHolder(ServerPlayer holder) {
        ServerPlayer prior = HOLDER.get();
        HOLDER.set(holder);
        return prior;
    }

    public static void restoreHolder(ServerPlayer prior) {
        // The next dispatch immediately reads this slot again. Reuse the entry
        // with a null value on outermost exit so it retains no player.
        HOLDER.set(prior);
    }

    /** Runs {@code body}, an action about to run on another player, with {@code actor}'s holder recorded. */
    public static void onBehalfOf(ServerPlayer actor, Runnable body) {
        ServerPlayer prior = enterHolder(holderOf(actor));
        try {
            body.run();
        } finally {
            restoreHolder(prior);
        }
    }

    /** {@code holder}'s current player object (a respawn replaces it), or {@code holder} itself when offline. */
    public static ServerPlayer live(ServerPlayer holder) {
        var server = holder.level().getServer();
        ServerPlayer now = server == null ? null : server.getPlayerList().getPlayer(holder.getUUID());
        return now != null ? now : holder;
    }

    /** Build rights, spawn protection and world border, with no event fired. */
    public static boolean mayEdit(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!enforced()) return true;
        player = holderOf(player);
        return player.mayBuild() && level.mayInteract(player, pos);
    }

    /** {@link #place} without the face, for verbs that have none. */
    public static Result place(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        return place(player, level, pos, state, Direction.UP, Block.UPDATE_ALL);
    }

    /**
     * Sets {@code state} the way a block item does: placed with neighbour updates held
     * back, offered to EntityPlaceEvent, then kept or rolled back. A change to air is
     * a removal and asks the break event instead.
     */
    public static Result place(ServerPlayer player, ServerLevel level, BlockPos pos,
                               BlockState state, Direction face, int flags) {
        if (!enforced()) return changed(level.setBlock(pos, state, flags));
        player = holderOf(player);
        if (!mayEdit(player, level, pos)) return Result.REFUSED;
        BlockState current = level.getBlockState(pos);
        if (state.isAir()) {
            if (current.isAir()) return Result.UNCHANGED;
            if (!postBreak(player, level, pos, current)) return Result.REFUSED;
            return changed(level.setBlock(pos, state, flags));
        }
        // Ask first when nesting inside another capture, or when the old block's
        // onRemove would drop container contents that a rollback then duplicates.
        if (level.captureBlockSnapshots || current.hasBlockEntity()) {
            if (firePlace(player, List.of(BlockSnapshot.create(level.dimension(), level, pos, flags)), face)) {
                return Result.REFUSED;
            }
            return changed(level.setBlock(pos, state, flags));
        }
        level.captureBlockSnapshots = true;
        boolean set;
        try {
            set = level.setBlock(pos, state, flags);
        } finally {
            level.captureBlockSnapshots = false;
        }
        List<BlockSnapshot> snaps = new ArrayList<>(level.capturedBlockSnapshots);
        level.capturedBlockSnapshots.clear();
        if (!set || snaps.isEmpty()) return changed(set);
        if (firePlace(player, snaps, face)) {
            for (int i = snaps.size() - 1; i >= 0; i--) {
                BlockSnapshot snap = snaps.get(i);
                level.restoringBlockSnapshots = true;
                try {
                    snap.restore(snap.getFlags() | Block.UPDATE_CLIENTS);
                } finally {
                    level.restoringBlockSnapshots = false;
                }
            }
            return Result.REFUSED;
        }
        // Mirrors CommonHooks#onPlaceItemIntoWorld's accept branch.
        for (BlockSnapshot snap : snaps) {
            BlockState placed = level.getBlockState(snap.getPos());
            placed.onPlace(level, snap.getPos(), snap.getState(), false);
            level.markAndNotifyBlock(snap.getPos(), level.getChunkAt(snap.getPos()),
                snap.getState(), placed, snap.getFlags(), 512);
        }
        return Result.CHANGED;
    }

    /** May {@code player} remove {@code current} at {@code pos}: the gates, then BreakEvent. */
    public static boolean canBreak(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState current) {
        if (!enforced()) return true;
        player = holderOf(player);
        return mayEdit(player, level, pos) && postBreak(player, level, pos, current);
    }

    /**
     * Gates plus a place probe on the current block, for changes that cannot be
     * captured one block at a time (bonemeal growth). True when the change may go ahead.
     */
    public static boolean mayChangeUncaptured(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!enforced()) return true;
        player = holderOf(player);
        return mayEdit(player, level, pos)
            && !firePlace(player, List.of(BlockSnapshot.create(level.dimension(), level, pos)), Direction.UP);
    }

    /** Runs a power's explosion with {@code owner} recorded for {@link #filterExplosion}. */
    public static void explodeAs(ServerPlayer owner, Runnable explosion) {
        ServerPlayer prior = EXPLOSION_OWNER.get();
        EXPLOSION_OWNER.set(holderOf(owner));
        try {
            explosion.run();
        } finally {
            if (prior == null) EXPLOSION_OWNER.remove(); else EXPLOSION_OWNER.set(prior);
        }
    }

    /** Drops the positions a power explosion's owner could not build at; no-op for other explosions. */
    public static void filterExplosion(ServerLevel level, List<BlockPos> affected) {
        ServerPlayer owner = EXPLOSION_OWNER.get();
        if (owner == null || !enforced()) return;
        affected.removeIf(p -> !mayEdit(owner, level, p));
    }

    private static Result changed(boolean set) { return set ? Result.CHANGED : Result.UNCHANGED; }

    private static boolean postBreak(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState current) {
        boolean prior = PROBING.get();
        PROBING.set(true);
        try {
            return !NeoForge.EVENT_BUS.post(new BreakBlockEvent(level, pos, current, player)).isCanceled();
        } finally {
            PROBING.set(prior);
        }
    }

    /** True when a listener cancelled the placement. */
    private static boolean firePlace(ServerPlayer player, List<BlockSnapshot> snaps, Direction face) {
        boolean prior = PROBING.get();
        PROBING.set(true);
        try {
            return snaps.size() > 1
                ? EventHooks.onMultiBlockPlace(player, snaps, face)
                : EventHooks.onBlockPlace(player, snaps.get(0), face);
        } finally {
            PROBING.set(prior);
        }
    }
}
