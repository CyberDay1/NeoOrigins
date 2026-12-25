package com.cyberday1.neoorigins.command;

import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.rig.PlayerLifecycle;
import com.cyberday1.neoorigins.rig.RealCommands;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OriginHasCommandTest {
    @Test
    void foxTrackerCanQueryTheMergedLayerWithoutChangingThePowerCommand() throws Exception {
        var commands = RealCommands.fresh();
        OriginCommand.register(commands.getDispatcher());
        var server = RealCommands.server(commands);
        var player = PlayerLifecycle.realPlayer(server);
        var source = new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, player.serverLevel(),
            2, "rig", Component.literal("rig"), server, player);
        var data = player.getData(OriginAttachments.originData());
        var layer = ResourceLocation.parse("neoorigins:origin");
        var fox = ResourceLocation.parse("thorigins:fox");
        String check = "origin has @s origins:origin thorigins:fox";
        assertEquals(0, CommandScore.run(source, check));
        data.setOrigin(layer, fox);
        assertEquals(1, CommandScore.run(source, check));
        assertEquals(1, CommandScore.run(source, "neoorigins has @s neoorigins:origin thorigins:fox"));
        assertEquals(0, CommandScore.run(source, "origin has @s origins:origin thorigins:element_fox"));
        assertEquals(0, CommandScore.run(source, "origin has @s other:origin thorigins:fox"));
        assertEquals(0, CommandScore.run(source, "neoorigins has @s thorigins:fox"));
        assertTrue(OriginsCompatCommands.parsesCleanly(source, "origin has @a[distance=..18] origins:origin thorigins:fox"));
        assertFalse(OriginsCompatCommands.parsesCleanly(source.withPermission(0), check));
        data.removeOrigin(layer);
        assertEquals(0, CommandScore.run(source, check));
    }
}
