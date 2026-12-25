package com.cyberday1.neoorigins.network;

import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.attachment.PlayerOriginData;
import com.cyberday1.neoorigins.client.ClientPowerCache;
import com.cyberday1.neoorigins.config.ContentTogglesConfig;
import com.cyberday1.neoorigins.config.GameplayConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.payload.SyncActiveThemePayload;
import com.cyberday1.neoorigins.network.payload.SyncEvolutionConfigPayload;
import com.cyberday1.neoorigins.network.payload.SyncEvolutionProgressPayload;
import com.cyberday1.neoorigins.network.payload.SyncKeybindRegistryPayload;
import com.cyberday1.neoorigins.network.payload.SyncLayerUnlocksPayload;
import com.cyberday1.neoorigins.network.payload.SyncMobOriginPayload;
import com.cyberday1.neoorigins.network.payload.SyncNightVisionPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginRegistryPayload;
import com.cyberday1.neoorigins.network.payload.SyncOriginsPayload;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Registry and player attachment sync. Send origin resets before restoring HUD state. */
final class PlayerSync {
    private PlayerSync() {}

    // Reuse the existing hidden flag so older clients also suppress the filename fallback.
    private static final ClientPowerCache.Entry GATED_POWER =
        new ClientPowerCache.Entry(Component.empty(), Component.empty(), false, false, true);

    static void sendNightVisionState(ServerPlayer player) {
        boolean enabled = !com.cyberday1.neoorigins.config.ContentTogglesConfig.isNightVisionDisabled()
            && player.getData(OriginAttachments.originData()).isNightVisionEnabled();
        PacketDistributor.sendToPlayer(player,
            new SyncNightVisionPayload(enabled));
    }

    static void syncMobOriginToTrackers(net.minecraft.world.entity.LivingEntity mob,
                                        Optional<Identifier> originId) {
        PacketDistributor.sendToPlayersTrackingEntity(mob,
            new SyncMobOriginPayload(mob.getId(), originId));
    }

    static void syncActiveThemeToPlayer(ServerPlayer player) {
        Identifier id = com.cyberday1.neoorigins.data.ActiveThemeManager.INSTANCE.getSelected();
        PacketDistributor.sendToPlayer(player,
            new SyncActiveThemePayload(id == null ? "" : id.toString()));
    }

    static void syncEvolutionProgressToPlayer(ServerPlayer sp) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        PacketDistributor.sendToPlayer(sp,
            new SyncEvolutionProgressPayload(data.getEssenceKills(), data.getEvolutionTier()));
    }

    static void syncEvolutionToPlayer(ServerPlayer sp) {
        PlayerOriginData data = sp.getData(OriginAttachments.originData());
        PacketDistributor.sendToPlayer(sp, new SyncEvolutionConfigPayload(
            GameplayConfig.isEvolutionEnabled(),
            GameplayConfig.evolutionTier1Kills(),
            GameplayConfig.evolutionTier2Kills(),
            GameplayConfig.evolutionTier3Kills(),
            GameplayConfig.evolutionMessageInterval(),
            data.getEssenceKills(),
            data.getEvolutionTier()
        ));
    }

    static void syncToPlayer(ServerPlayer player) {
        syncOriginsOnlyToPlayer(player);
        PowerSync.syncActivePowersToPlayer(player);
        // Night-vision master switch. Rides the same triggers as everything else
        // here (login, respawn, dimension change, origin change) so the client's
        // enhanced_vision gate can never be left holding a stale value.
        sendNightVisionState(player);
    }

    static void syncOriginsOnlyToPlayer(ServerPlayer player) {
        PlayerOriginData data = player.getData(OriginAttachments.originData());
        PacketDistributor.sendToPlayer(player,
            new SyncOriginsPayload(data.getOrigins(), data.isHadAllOrigins()));
        // SyncOriginsPayload wipes the client's ClientResourceState (handleSyncOrigins)
        // to drop stale HUD state from a previous session. That clear assumed the
        // server's tick-sync would re-send current values — but a static resource
        // (regen_rate 0, never spent) is never dirty, so its bar would vanish and
        // never return. Re-push resources right after the origins payload; packets
        // on this connection are ordered, so this always lands after the clear.
        com.cyberday1.neoorigins.compat.CompatAttachments.syncResourcesToClient(player);
    }

    static void syncKeybindRegistryToPlayer(ServerPlayer player) {
        List<String> keys = com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry.declaredKeys();
        List<Boolean> flags = new ArrayList<>(keys.size());
        for (String k : keys) flags.add(com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry.isContinuous(k));
        PacketDistributor.sendToPlayer(player,
            new SyncKeybindRegistryPayload(
                keys, flags, com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry.powerToKey()));
    }

    static ClientPowerCache.Entry clientPowerEntry(PowerHolder<?> holder) {
        return new ClientPowerCache.Entry(holder.name(), holder.description(),
            com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry.takesSkillSlot(holder), PowerSnapshot.isToggleLike(holder), holder.hidden());
    }

    static void syncRegistryToPlayer(ServerPlayer player) {
        // Build power display entries from all known powers
        Map<Identifier, ClientPowerCache.Entry> powerEntries = new HashMap<>();
        for (var entry : PowerDataManager.INSTANCE.getAllPowers().entrySet()) {
            powerEntries.put(entry.getKey(), clientPowerEntry(entry.getValue()));
        }

        for (var id : PowerDataManager.INSTANCE.modGatedPowerIds()) {
            powerEntries.putIfAbsent(id, GATED_POWER);
        }

        // Filter out config-disabled origins from the client sync — they stay
        // registered server-side for /neoorigins set but shouldn't appear in the GUI.
        Map<Identifier, com.cyberday1.neoorigins.api.origin.Origin> visibleOrigins = new HashMap<>(OriginDataManager.INSTANCE.getOrigins());
        visibleOrigins.entrySet().removeIf(e -> ContentTogglesConfig.isOriginDisabled(e.getKey()));

        PacketDistributor.sendToPlayer(player, new SyncOriginRegistryPayload(
            visibleOrigins,
            LayerDataManager.INSTANCE.getSortedLayers(),
            powerEntries,
            com.cyberday1.neoorigins.compat.OriginsMultipleExpander.MULTIPLE_EXPANSION_MAP,
            com.cyberday1.neoorigins.compat.OriginsMultipleExpander.MULTIPLE_DISPLAY_MAP
        ));
        syncLayerUnlocks(player);
    }

    static void syncLayerUnlocks(ServerPlayer player) {
        var checks = LayerDataManager.INSTANCE.getPlayerChecks();
        // Fake players have a packet sink but no negotiated Netty channel.
        if (!checks.isEmpty() && player.connection != null
                && !(player.connection.player instanceof net.neoforged.neoforge.common.util.FakePlayer)
                && player.connection.hasChannel(SyncLayerUnlocksPayload.TYPE)) {
            PacketDistributor.sendToPlayer(player, SyncLayerUnlocksPayload.capture(player, checks));
        }
    }
}
