package com.cyberday1.neoorigins.smoke;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.power.PowerHolder;
import com.cyberday1.neoorigins.attachment.OriginAttachments;
import com.cyberday1.neoorigins.compat.Toggles;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.event.PlayerLifecycleEvents;
import com.cyberday1.neoorigins.power.builtin.ActiveAbilityPower;
import com.cyberday1.neoorigins.power.util.PowerFlight;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Runs the same addon bytecode against the pinned release and the working tree. */
final class ReportChecks {
    private static final Identifier SOURCE = Identifier.parse("api_smoke:check");

    static void run(ServerLevel level, boolean baseline) throws IOException {
        level.getChunk(0, 0);
        ServerPlayer p = FakePlayerFactory.get(level, new GameProfile(new UUID(301, 14), "ReportChecks"));
        level.setBlockAndUpdate(new BlockPos(2, 69, 2), Blocks.STONE.defaultBlockState());
        p.setPos(2.5, 71, 2.5);
        PlayerLifecycleEvents.onPlayerLogin(new PlayerEvent.PlayerLoggedInEvent(p));
        p.move(MoverType.SELF, new Vec3(0, -3, 0));
        check(!p.noPhysics && p.getY() == 70, "server movement before initial selection");
        System.out.println("[ISSUES] New player stopped at floor before selection");
        swords(p);
        if (Boolean.getBoolean("neoorigins.checkMythic")) wings(p);
        orbs(p, baseline);
        raycast(p, level, baseline);
    }

    private static PowerHolder<?> power(String id) {
        var h = PowerDataManager.INSTANCE.getPower(Identifier.parse(id));
        check(h != null, "Missing " + id);
        return h;
    }

    private static void swords(ServerPlayer p) throws IOException {
        var dir = Path.of(System.getProperty("neoorigins.bench.root"),
            "src/main/resources/data/neoorigins/origins/powers");
        if ("baseline".equals(System.getProperty("neoorigins.bench"))) {
            dir = Path.of(System.getProperty("neoorigins.bench.root"),
                "build/gameplay/baseline/src/main/resources/data/neoorigins/origins/powers");
        }
        int count = 0;
        try (var files = Files.newDirectoryStream(dir, "jianxian_*.json")) {
            for (var file : files) {
                var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                if (!json.has("condition")) continue;
                power("neoorigins:" + file.getFileName().toString().replace(".json", ""));
                var gate = NeoOriginsAPI.parseCondition(json.getAsJsonObject("condition"), file.toString());
                p.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.DIAMOND_SWORD));
                check(!gate.test(p), "offhand only " + file);
                p.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                for (var item : List.of(Items.WOODEN_SWORD, Items.DIAMOND_SWORD, Items.STICK, Items.TRIDENT)) {
                    p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(item));
                    check(gate.test(p) == (item != Items.TRIDENT), file + " with " + item);
                }
                count++;
            }
        }
        check(count == 9, "sword gates " + count);
        var ride = power("neoorigins:jianxian_riding_sword");
        p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        NeoOriginsAPI.grantPower(p, ride.id(), SOURCE);
        ride.onTick(p);
        if (!PowerFlight.hasAny(p)) ride.onActivated(p);
        ride.onTick(p);
        check(PowerFlight.hasAny(p), "sword flight");
        p.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        ride.onTick(p);
        check(!PowerFlight.hasAny(p), "sheathed sword");
        NeoOriginsAPI.revokePower(p, ride.id(), SOURCE);
        var slash = power("neoorigins:jianxian_flickering_slash");
        var data = p.getData(OriginAttachments.originData());
        slash.onActivated(p);
        check(!data.isOnCooldown(p, slash.id().toString()), "unarmed slash");
        p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
        slash.onActivated(p);
        check(data.isOnCooldown(p, slash.id().toString()), "slash with tagged item");
        p.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        System.out.println("[ISSUES] Nine sword gates, including tag extension, flight and sheathing passed");
    }

    private static void wings(ServerPlayer p) {
        var flight = power("mythic:winged_flight");
        var slam = (ActiveAbilityPower.Config) power("mythic:valkyrie_slam").config();
        var guarded = (ActiveAbilityPower.Config) power("api_smoke:guarded_slam").config();
        NeoOriginsAPI.grantPower(p, flight.id(), SOURCE);
        p.setOnGround(false);
        if (Toggles.isOn(p, flight.id().toString())) flight.onActivated(p);
        check(!Toggles.isOn(p, flight.id().toString()), "wings off");
        check(slam.condition().test(p), "expected ungated Mythic slam");
        var data = p.getData(OriginAttachments.originData());
        power("mythic:valkyrie_slam").onActivated(p);
        power("api_smoke:guarded_slam").onActivated(p);
        check(data.isOnCooldown(p, "mythic:valkyrie_slam"), "ungated slam should fire");
        check(!data.isOnCooldown(p, "api_smoke:guarded_slam"), "guarded slam fired with wings off");
        check(!guarded.condition().test(p), "guarded slam with wings off");
        flight.onActivated(p);
        check(guarded.condition().test(p), "guarded slam with wings on");
        power("api_smoke:guarded_slam").onActivated(p);
        check(data.isOnCooldown(p, "api_smoke:guarded_slam"), "slam should fire with wings on");
        p.setOnGround(true);
        check(!guarded.condition().test(p), "guarded slam on ground");
        NeoOriginsAPI.revokePower(p, flight.id(), SOURCE);
        System.out.println("[ISSUES] Mythic slam eligible with wings off, override gates on wings and air");
    }

    private static void orbs(ServerPlayer p, boolean baseline) {
        var first = power("neoorigins:umbral_shadow_orb");
        var second = power("neoorigins:darkness_mage_shadow_orb");
        var data = p.getData(OriginAttachments.originData());
        p.setPos(2.5, 70, 2.5);
        var pos = p.blockPosition();
        first.onActivated(p);
        p.setPos(6.5, 70, 2.5);
        second.onActivated(p);
        check(data.getShadowOrbs().size() == 2, "both orb activations");
        second.onRevoked(p);
        System.out.println("[ISSUES] Umbral anchors after revoking Mage = " + data.getShadowOrbs());
        check(data.getShadowOrbs().equals(baseline ? List.of() : List.of(pos)), "independent revocation");
        first.onRevoked(p);
        check(data.getShadowOrbs().isEmpty(), "orb cleanup");
    }

    private static void raycast(ServerPlayer p, ServerLevel level, boolean baseline) {
        p.setPos(2.5, 70, 2.5);
        p.setYRot(0);
        p.setXRot(0);
        var target = EntityTypes.ARMOR_STAND.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        check(target != null, "armor stand creation");
        target.setPos(2.5, 70, 6.5);
        check(level.addFreshEntity(target), "spawn target");
        check(level.getEntities(p, p.getBoundingBox().inflate(10), e -> e == target).contains(target),
            "target must actually be queryable on both versions");
        var gate = NeoOriginsAPI.parseCondition(JsonParser.parseString("""
            {"type":"origins:raycast","entity":true,"block":false,"bientity_condition":{
              "type":"origins:target_condition","condition":{"type":"origins:and","conditions":[
                {"type":"origins:in_set","set":"marked"},
                {"type":"origins:entity_type","entity_type":"minecraft:armor_stand"}]}}}
            """).getAsJsonObject(), "issue160");
        check(!gate.test(p), "unmarked target");
        p.getData(OriginAttachments.originData()).addToEntitySet(p, "marked", target.getUUID());
        boolean matches = gate.test(p);
        System.out.println("[ISSUES] Marked target visible = " + matches);
        check(matches != baseline, "marked target");
        var nearer = EntityTypes.ARMOR_STAND.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        check(nearer != null, "nearby armor stand creation");
        nearer.setPos(2.5, 70, 4.5);
        check(level.addFreshEntity(nearer), "spawn nearer target");
        check(!gate.test(p), "a nearer unmarked target blocks the ray");
        nearer.discard();
        level.setBlockAndUpdate(new BlockPos(2, 71, 4), Blocks.STONE.defaultBlockState());
        check(!gate.test(p), "occluded target");
        target.discard();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
