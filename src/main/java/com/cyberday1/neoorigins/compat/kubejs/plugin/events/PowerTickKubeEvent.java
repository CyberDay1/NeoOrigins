package com.cyberday1.neoorigins.compat.kubejs.plugin.events;

import dev.latvian.mods.kubejs.event.KubeEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Fired once per server tick for each power a player holds while a script
 * listens to this event. A power can stay granted when its condition blocks
 * its native tick. Check any conditions your script needs before applying effects.
 *
 * <p>Use sparingly — a typical pack can have 50+ powers across 20+ players,
 * which is 1000+ fires per tick if you listen broadly. Filter on
 * {@code event.powerId} early.
 *
 * <p>JS:
 * <pre>
 *   NeoOriginsEvents.powerTick(event => {
 *     if (event.powerId != 'mypack:gradual_heal') return
 *     if (event.player.health &lt; event.player.maxHealth) {
 *       event.player.heal(0.1)
 *     }
 *   })
 * </pre>
 */
public class PowerTickKubeEvent implements KubeEvent {
    private final ServerPlayer player;
    private final ResourceLocation powerId;

    public PowerTickKubeEvent(ServerPlayer player, ResourceLocation powerId) {
        this.player = player;
        this.powerId = powerId;
    }

    public ServerPlayer getPlayer() { return player; }
    public ResourceLocation getPowerId() { return powerId; }
}
