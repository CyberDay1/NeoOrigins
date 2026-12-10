package com.cyberday1.neoorigins.compat.action;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Operates on a single ItemStack — Apoli's "item action" model. Parallel
 * to {@link EntityAction} (player-targeted) but the target is a stack
 * already in some inventory slot. Used by {@code equipped_item_action}
 * and {@code modify_inventory} to let pack authors mutate items in
 * place (NBT merges, count changes, enchantment edits, etc.) without
 * needing one-off Java code per behaviour.
 *
 * <p>Implementations should mutate the stack directly. The caller is
 * responsible for ensuring the result is reflected back into the
 * inventory if the implementation returns a different instance — but
 * since {@link ItemStack} is mutated in place by Mojang's API for
 * count / data-component / damage edits, in-place mutation is the
 * common case.
 *
 * <p>{@code holder} is the player holding the stack, or {@code null} when
 * the caller has none. Only {@code holder_action} reads it; combinators
 * must pass it through to their children.
 */
@FunctionalInterface
public interface ItemAction {
    void execute(ItemStack stack, @Nullable ServerPlayer holder);

    /** Run with no holder; {@code holder_action} is then a no-op. */
    default void execute(ItemStack stack) { execute(stack, null); }

    static ItemAction noop() { return (s, h) -> {}; }
}
