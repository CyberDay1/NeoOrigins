package com.cyberday1.neoorigins.compat;

import com.cyberday1.neoorigins.api.origin.Impact;
import com.cyberday1.neoorigins.api.origin.Origin;
import com.cyberday1.neoorigins.api.origin.OriginLayer;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.command.CommandScore;
import com.cyberday1.neoorigins.command.OriginCommand;
import com.cyberday1.neoorigins.config.AdminConfig;
import com.cyberday1.neoorigins.data.LayerDataManager;
import com.cyberday1.neoorigins.data.OriginDataManager;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.network.NeoOriginsNetwork;
import com.cyberday1.neoorigins.power.keybind.PowerKeybindRegistry;
import com.cyberday1.neoorigins.rig.InMemoryConfig;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealCommands;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.gamerules.GameRules;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyFormCommandTest {
    @Test
    void automaticFormGrantsToolbarActionAndCanReturnToItsParent() throws Exception {
        var commands = RealCommands.fresh();
        OriginCommand.register(commands.getDispatcher());
        var server = RealCommands.server(commands);
        var player = PlayerLifecycle.realPlayer(server);
        when(player.level().getGameRules()).thenReturn(new GameRules(FeatureFlags.DEFAULT_FLAGS));
        var source = player.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput();
        var data = player.getData(OriginAttachments.originData());
        data.setHadAllOrigins(true);

        var primary = layer("neoorigins:origin", false);
        var forms = layer("forms:origin", true);
        var base = origin("forms:base", false, "forms:setup");
        var normal = origin("forms:normal", false, "forms:choose");
        var changing = origin("forms:changing", true, "forms:choose");
        var hotkey = Identifier.parse("forms:switch");
        var layers = LayerDataManager.INSTANCE;
        var oldLayers = layers.getLayers();
        var oldOrder = layers.getSortedLayers();
        var oldOrigins = OriginDataManager.INSTANCE.getOrigins();
        boolean loaded = InMemoryConfig.loadIfAbsent(AdminConfig.SPEC);
        try (var network = mockStatic(NeoOriginsNetwork.class)) {
            layers.setClientData(Map.of(primary.id(), primary, forms.id(), forms), List.of(primary, forms));
            OriginDataManager.INSTANCE.setClientData(Map.of(base.id(), base, normal.id(), normal, changing.id(), changing));
            power("forms:setup", """
                {"type":"origins:action_on_callback","entity_action_added":
                  {"type":"origins:execute_command","command":"/origin set @s forms:origin forms:normal"}}
                """);
            power("forms:choose", """
                {"type":"origins:action_on_callback","entity_action_chosen":[
                  {"type":"origins:execute_command","command":"/origin set @s origins:origin forms:base"},
                  {"type":"origins:grant_power","power":"forms:switch"}]}
                """);
            power("forms:switch", """
                {"type":"origins:active_self","key":"key.loadToolbarActivator","cooldown":20,
                 "entity_action":[
                   {"type":"origins:execute_command","command":"/origin set @s origins:origin forms:changing"},
                   {"type":"origins:execute_command","command":"/origin gui @s forms:origin"}]}
                """);

            assertEquals(1, CommandScore.run(source, "origin set @s origins:origin forms:base"));
            assertEquals(normal.id(), data.getOrigin(forms.id()));
            assertTrue(data.hasDynamicGrant(hotkey));
            PowerKeybindRegistry.dispatch(player, "key.loadToolbarActivator", false);
            assertEquals(changing.id(), data.getOrigin(primary.id()));
            assertTrue(data.isPendingAdminReselect(forms.id()));
            assertFalse(data.isPendingAdminReselect(primary.id()));
            network.verify(() -> NeoOriginsNetwork.openSelectionScreen(player, false, true, List.of(forms.id())));

            EventPowerIndex.dispatch(player, EventPowerIndex.Event.CHOSEN, normal.id());
            assertEquals(base.id(), data.getOrigin(primary.id()));
            assertEquals(1, CommandScore.run(source, "origin set @s forms:origin origins:empty"));
            assertFalse(data.hasOriginForLayer(forms.id()));
            assertEquals(base.id(), data.getOrigin(primary.id()));
            assertTrue(data.hasDynamicGrant(hotkey));
            assertEquals(0, EventPowerIndex.handlerCount(player, EventPowerIndex.Event.CHOSEN));
        } finally {
            layers.setClientData(oldLayers, oldOrder);
            OriginDataManager.INSTANCE.setClientData(oldOrigins);
            for (String path : List.of("forms:setup", "forms:choose", "forms:switch")) {
                PowerDataManager.INSTANCE.unregisterCodePower(Identifier.parse(path));
            }
            PowerKeybindRegistry.clear();
            EventPowerIndex.clearAll(player.getUUID());
            ActiveOriginService.invalidate(player.getUUID());
            if (loaded) InMemoryConfig.unload(AdminConfig.SPEC);
        }
    }

    private static void power(String key, String body) {
        var id = Identifier.parse(key);
        var json = JsonParser.parseString(body).getAsJsonObject();
        var config = OriginsCompatPowerLoader.compileForTest(id, json.get("type").getAsString(), json);
        assertNotNull(config);
        PowerDataManager.INSTANCE.registerCodePower(new PowerHolder<>(id, CompatPower.INSTANCE, config,
            Component.empty(), Component.empty()));
    }

    private static OriginLayer layer(String id, boolean auto) {
        return new OriginLayer(Identifier.parse(id), auto ? 1 : 0, List.of(), true, Component.empty(),
            false, Optional.empty(), auto, false, List.of());
    }

    private static Origin origin(String id, boolean hidden, String power) {
        return new Origin(Identifier.parse(id), List.of(Identifier.parse(power)), ItemStack.EMPTY,
            Impact.NONE, 0, hidden, false, Component.empty(), Component.empty(), List.of(), Optional.empty(),
            List.of(), Optional.empty(), Optional.empty());
    }
}
