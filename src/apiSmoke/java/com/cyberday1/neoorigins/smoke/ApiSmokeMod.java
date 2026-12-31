package com.cyberday1.neoorigins.smoke;

import com.cyberday1.neoorigins.api.NeoOriginsAPI;
import com.cyberday1.neoorigins.api.power.*;
import com.cyberday1.neoorigins.data.PowerDataManager;
import com.cyberday1.neoorigins.service.ActiveOriginService;
import com.cyberday1.neoorigins.service.EventPowerIndex;
import com.cyberday1.neoorigins.service.PowerReloadReconciler;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

/** An actual addon loaded by FML, on a dedicated server, without mock registries or worlds. */
@Mod("api_smoke")
public final class ApiSmokeMod {
    private static final ResourceKey<Registry<PowerType<?>>> KEY =
        ResourceKey.createRegistryKey(ResourceLocation.parse("neoorigins:power_type"));
    private static final DeferredRegister<PowerType<?>> TYPES = DeferredRegister.create(KEY, "api_smoke");
    private static final ResourceLocation SOURCE = id("owner");
    private static final ResourceLocation CHILD_SOURCE = id("child_owner");
    private static int actionTotal;
    private static final Path OVERRIDE = Path.of("world/datapacks/api_smoke_override/data/api_smoke/origins/powers/managed.json");

    public ApiSmokeMod(IEventBus modBus) {
        TYPES.register("wrapper", Wrapper::new);
        TYPES.register(modBus);
        NeoOriginsAPI.registerEntityAction(id("heal"), Codec.INT.fieldOf("amount").codec(),
            (player, amount) -> {
                require(player.getServer().isSameThread(), "action must execute on the server thread");
                actionTotal += amount;
                if (Boolean.getBoolean("neoorigins.apiSmoke.client")) {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Custom action executed: " + actionTotal));
                }
            });
        NeoOriginsAPI.registerEntityCondition(id("fall_at_least"), Codec.FLOAT.fieldOf("distance").codec(),
            (player, distance) -> player.fallDistance >= distance);
        if (System.getProperty("neoorigins.bench") != null) {
            new GameplayBenchmark().register();
            return;
        }
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, this::login);
        NeoForge.EVENT_BUS.addListener(this::commands);
    }

    private void login(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!Boolean.getBoolean("neoorigins.apiSmoke.client") || !(event.getEntity() instanceof ServerPlayer player)) return;
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        NeoOriginsAPI.setOrigin(player, ResourceLocation.parse("neoorigins:origin"), ResourceLocation.parse("neoorigins:human"));
        NeoOriginsAPI.setOrigin(player, ResourceLocation.parse("neoorigins:class"), ResourceLocation.parse("neoorigins:class_nitwit"));
        NeoOriginsAPI.grantPower(player, id("ui_action/_embedded/child"), SOURCE);
        NeoOriginsAPI.grantPower(player, id("ui_resource"), SOURCE);
        NeoOriginsAPI.grantPower(player, id("managed"), SOURCE);
    }

    private void commands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        if (!Boolean.getBoolean("neoorigins.apiSmoke.client")) return;
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("api_smoke")
            .then(net.minecraft.commands.Commands.literal("editor").executes(ctx -> {
                com.cyberday1.neoorigins.network.NeoOriginsNetwork.openCreatorFor(ctx.getSource().getPlayerOrException());
                return 1;
            }))
            .then(net.minecraft.commands.Commands.literal("revoke").executes(ctx -> {
                var player = ctx.getSource().getPlayerOrException();
                NeoOriginsAPI.revokePower(player, id("ui_action/_embedded/child"), SOURCE);
                NeoOriginsAPI.revokePower(player, id("ui_resource"), SOURCE);
                NeoOriginsAPI.revokePower(player, id("managed"), SOURCE);
                return 1;
            })));
    }

    public record Config(EmbeddedPower child, boolean managed) implements PowerConfiguration {
        static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
            NeoOriginsAPI.powerCodec("child").fieldOf("child").forGetter(Config::child),
            Codec.BOOL.optionalFieldOf("managed", false).forGetter(Config::managed)
        ).apply(i, Config::new));
    }

    public static final class Wrapper extends PowerType<Config> {
        @Override public Codec<Config> codec() { return Config.CODEC; }
        @Override public boolean isActivePower(Config config) { return true; }
        @Override public void onActivated(ServerPlayer player, Config config) { config.child().holder().onActivated(player); }
        @Override public void onGranted(ServerPlayer player, Config config) {
            if (config.managed()) NeoOriginsAPI.grantPower(player, config.child().id(), CHILD_SOURCE);
        }
        @Override public void onRevoked(ServerPlayer player, Config config) {
            if (config.managed()) NeoOriginsAPI.revokePower(player, config.child().id(), CHILD_SOURCE);
        }
    }

    private void started(ServerStartedEvent event) {
        if (Boolean.getBoolean("neoorigins.apiSmoke.client")) return;
        MinecraftServer server = event.getServer();
        server.execute(() -> {
            try {
                ServerPlayer player = FakePlayerFactory.get(server.overworld(),
                    new GameProfile(UUID.fromString("76398b67-548c-4a44-9166-dcf922450476"), "api_smoke"));
                float initialHealth = player.getMaxHealth();
                holder("legacy_leap");
                holder("legacy_bundle_inner_group_reward");
                holder("legacy_bundle_inner_group_charge");
                holder("inline").onActivated(player);
                holder("named").onActivated(player);
                require(actionTotal == 6, "nested and referenced custom actions must execute exactly once");
                var falling = NeoOriginsAPI.parseCondition(JsonParser.parseString(
                    "{\"type\":\"api_smoke:fall_at_least\",\"distance\":2}").getAsJsonObject(), "api_smoke");
                player.fallDistance = 3;
                require(falling.test(player), "a custom condition must read its config");
                player.fallDistance = 0;
                require(!falling.test(player), "a custom condition must evaluate on each test");
                // has_ingredient against the server's real recipes: a chest is made from planks, planks from logs.
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHEST));
                require(ingredient(player, "\"tag\":\"minecraft:planks\""), "a chest must read as made from planks");
                require(!ingredient(player, "\"item\":\"minecraft:oak_log\""), "depth 1 must not reach logs");
                require(ingredient(player, "\"item\":\"minecraft:oak_log\",\"depth\":2"), "depth 2 must reach logs");
                require(!ingredient(player, "\"item\":\"minecraft:diamond\",\"depth\":8"), "a chest has no diamond in it");
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                require(!ActiveOriginService.activePowerIds(player).contains(id("inline/_embedded/child")),
                    "forwarding must not implicitly grant a child");
                NeoOriginsAPI.grantPower(player, id("managed"), SOURCE);
                require(player.getMaxHealth() == initialHealth + 6, "parent-owned child grant must apply its modifier");
                var before = PowerDataManager.INSTANCE.definitions();
                var held = Set.copyOf(ActiveOriginService.activePowerIds(player));
                var changed = JsonParser.parseString(Files.readString(OVERRIDE)).getAsJsonObject();
                changed.getAsJsonObject("child").addProperty("amount", 10);
                Files.writeString(OVERRIDE, changed.toString());
                var packs = new ArrayList<>(server.getPackRepository().getSelectedIds());
                if (!packs.contains("file/api_smoke_override")) packs.add("file/api_smoke_override");
                if (!packs.contains("file/api_smoke_tags.zip")) packs.add("file/api_smoke_tags.zip");
                server.reloadResources(packs).whenCompleteAsync((ignored, error) -> {
                    try {
                        if (error != null) throw new IllegalStateException("resource reload failed", error);
                        checkZipTags();
                        // Fake players are not online connections: reconcile the real loaded generations explicitly.
                        PowerReloadReconciler.reconcile(player, before, PowerDataManager.INSTANCE.definitions(),
                            held, ActiveOriginService.activePowerIds(player));
                        require(player.getMaxHealth() == initialHealth + 10, "reload must replace old child effects exactly once");
                        holder("inline").onActivated(player);
                        require(actionTotal == 9, "custom action registration must survive reload");
                        NeoOriginsAPI.revokePower(player, id("managed"), SOURCE);
                        require(player.getMaxHealth() == initialHealth, "parent revoke must remove its child effects");
                        require(!ActiveOriginService.activePowerIds(player).contains(id("managed/_embedded/child")),
                            "parent revoke must remove its owned child grant");
                        checkLegacyActions(player, initialHealth);
                        checkImportedPowers(player);
                        checkResourceRespawn(server, player);
                        checkInventoryStorage(server, player);
                        checkInventoryReturn(server, player);
                        checkHealingArea(server, player);
                        checkAttackTarget(server, player);
                        finish(server, null);
                    } catch (Throwable failure) { finish(server, failure); }
                }, server);
            } catch (Throwable failure) { finish(server, failure); }
        });
    }

    private static void checkZipTags() {
        var legacy = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, id("legacy"));
        require(net.minecraft.world.item.Items.APPLE.getDefaultInstance().is(legacy),
            "the legacy tags/items folder must load even without tags/item");
        var priority = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, id("priority"));
        require(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState().is(priority)
                && !net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState().is(priority),
            "a modern tag must win over a legacy tag at the same ID");
    }

    private static void checkLegacyTraits(ServerPlayer player) {
        // FakePlayer hardcodes invulnerability. A server player with the fixture's
        // packet sink exercises the real damage rules without opening a client.
        var server = player.getServer();
        var subject = new ServerPlayer(server, server.overworld(), new GameProfile(UUID.randomUUID(), "traits"),
            net.minecraft.server.level.ClientInformation.createDefault());
        subject.connection = player.connection;
        var breath = net.minecraft.tags.EntityTypeTags.CAN_BREATHE_UNDER_WATER;
        var tagged = net.minecraft.advancements.critereon.EntityPredicate.Builder.entity().of(breath).build();
        var squid = net.minecraft.advancements.critereon.EntityPredicate.Builder.entity()
            .of(net.minecraft.world.entity.EntityType.SQUID).build();
        var poison = new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.POISON);
        var traits = id("legacy_traits");
        require(!subject.canBreatheUnderwater() && subject.canFreeze() && subject.canBeAffected(poison)
                && !subject.isInvulnerableTo(subject.damageSources().fall()),
            "ordinary player traits before the grant");
        NeoOriginsAPI.grantPower(subject, traits, SOURCE);
        require(subject.canBreatheUnderwater() && !subject.canFreeze() && subject.isInvertedHealAndHarm(),
            "legacy tags must change the holder's breathing, freezing and healing checks");
        require(!subject.canBeAffected(poison) && subject.isInvulnerableTo(subject.damageSources().fall()),
            "legacy poison and fall immunity must be evaluated on the holder");
        require(!player.canBreatheUnderwater() && player.canFreeze() && player.canBeAffected(poison),
            "another player must keep ordinary traits");
        require(tagged.matches(subject, subject) && !squid.matches(subject, subject) && !subject.getType().is(breath),
            "only named predicate membership changes, never a direct entity ID or the shared type");
        NeoOriginsAPI.revokePower(subject, traits, SOURCE);
        require(!tagged.matches(subject, subject) && !subject.canBreatheUnderwater() && subject.canFreeze()
                && !subject.isInvertedHealAndHarm() && subject.canBeAffected(poison)
                && !subject.isInvulnerableTo(subject.damageSources().fall()), "removal restores ordinary player traits");
    }

    private static void checkFluidWalking(ServerPlayer player) {
        var level = player.level();
        var pos = new BlockPos(7, 240, 6);
        var previous = level.getBlockState(pos);
        var start = player.position();
        var water = Blocks.WATER.defaultBlockState();
        var walk = id("legacy_walk");
        try {
            level.setBlock(pos, water, 2);
            NeoOriginsAPI.grantPower(player, walk, SOURCE);
            player.setPos(7.5, 241.25, 6.5);
            var above = CollisionContext.of(player);
            require(water.getCollisionShape(level, pos, above).max(Direction.Axis.Y) == 1.0,
                "a surface approach must still support walking");
            var grass = Blocks.SEAGRASS.defaultBlockState();
            var door = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
            var fence = Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
            for (var state : java.util.List.of(grass, Blocks.TALL_SEAGRASS.defaultBlockState(),
                    Blocks.KELP.defaultBlockState(), Blocks.KELP_PLANT.defaultBlockState(), door)) {
                require(state.getCollisionShape(level, pos, above).max(Direction.Axis.Y) == 1.0,
                    "walk on water held by " + state);
            }
            require(fence.getCollisionShape(level, pos, above).max(Direction.Axis.Y) > 1.0,
                "the fence must extend above the added surface");
            require(Blocks.OAK_TRAPDOOR.defaultBlockState().getCollisionShape(level, pos, above)
                .max(Direction.Axis.Y) < 1.0, "a dry trapdoor retains its shape");
            require(grass.getCollisionShape(level, pos, CollisionContext.empty()).isEmpty(),
                "a context without the holder cannot acquire the surface");
            level.setBlock(pos, grass, 2);
            player.move(MoverType.SELF, new Vec3(0, -0.5, 0));
            require(Math.abs(player.getY() - 241.0) < 1e-5, "land on water containing seagrass");
            player.setPos(7.5, 241.25, 6.5);
            level.setBlock(pos, water, 2);
            require(Blocks.LAVA.defaultBlockState().getCollisionShape(level, pos, above).isEmpty(),
                "a water-only grant must leave lava alone");
            player.move(MoverType.SELF, new Vec3(0, -0.5, 0));
            require(Math.abs(player.getY() - 241.0) < 1e-5, "land on the fluid surface");
            for (double depth : new double[]{0.25, 0.95}) {
                player.setPos(7.5, 241 - depth, 6.5);
                require(!player.canStandOnFluid(water.getFluidState()), "keep vanilla swimming enabled inside water");
                require(grass.getCollisionShape(level, pos, CollisionContext.of(player)).isEmpty(),
                    "a swimmer must be able to pass through seagrass");
                require(door.getCollisionShape(level, pos, CollisionContext.of(player)).max(Direction.Axis.Y)
                    == Blocks.OAK_TRAPDOOR.defaultBlockState().getCollisionShape(level, pos, CollisionContext.of(player))
                        .max(Direction.Axis.Y), "keep the solid part of a submerged trapdoor");
                require(water.getCollisionShape(level, pos, CollisionContext.of(player)).isEmpty(),
                    "the occupied water cell must not become a floor or a lid");
            }
            player.move(MoverType.SELF, new Vec3(0, 1, 0));
            require(player.getY() > 241, "the player must be able to rise out of the water");
            var top = level.getBlockState(pos.above());
            try {
                level.setBlock(pos.above(), water, 2);
                require(grass.getCollisionShape(level, pos, CollisionContext.of(player)).isEmpty(),
                    "a plant below the surface must not become an extra floor");
            } finally {
                level.setBlock(pos.above(), top, 2);
            }
        } finally {
            NeoOriginsAPI.revokePower(player, walk, SOURCE);
            boolean removed = Blocks.SEAGRASS.defaultBlockState()
                .getCollisionShape(level, pos, CollisionContext.of(player)).isEmpty();
            level.setBlock(pos, previous, 2);
            player.setPos(start.x, start.y, start.z);
            require(removed, "revoking water walking restores the plant shape");
        }
    }

    private static void checkPowderSnowClimbing(ServerPlayer player) {
        var climbing = NeoOriginsAPI.parseCondition(JsonParser.parseString(
            "{\"type\":\"neoorigins:climbing\"}").getAsJsonObject(), "api_smoke");
        var level = player.level();
        var pos = new BlockPos(8, 240, 6);
        var previous = level.getBlockState(pos);
        var start = player.position();
        var feet = player.getItemBySlot(EquipmentSlot.FEET);
        var snow = id("legacy_snow");
        try {
            level.setBlock(pos, Blocks.POWDER_SNOW.defaultBlockState(), 2);
            player.setPos(Vec3.atBottomCenterOf(pos));
            require(!PowderSnowBlock.canEntityWalkOnPowderSnow(player) && !climbing.test(player),
                "powder snow alone must not count as climbing");

            player.setItemSlot(EquipmentSlot.FEET, Items.LEATHER_BOOTS.getDefaultInstance());
            require(PowderSnowBlock.canEntityWalkOnPowderSnow(player), "leather boots allow snow walking");
            require(climbing.test(player), "leather boots allow climbing inside powder snow");
            player.setPos(Vec3.atBottomCenterOf(pos.above()));
            require(!climbing.test(player), "standing on top of powder snow is not climbing");

            player.setItemSlot(EquipmentSlot.FEET, feet);
            player.setPos(Vec3.atBottomCenterOf(pos));
            NeoOriginsAPI.grantPower(player, snow, SOURCE);
            try {
                require(PowderSnowBlock.canEntityWalkOnPowderSnow(player),
                    "the imported hidden type tag must change vanilla's walking check");
                require(climbing.test(player), "the imported type tag allows climbing without boots");
            } finally {
                NeoOriginsAPI.revokePower(player, snow, SOURCE);
            }
            require(!PowderSnowBlock.canEntityWalkOnPowderSnow(player) && !climbing.test(player),
                "removing the last grant must restore normal snow behavior");
        } finally {
            player.setItemSlot(EquipmentSlot.FEET, feet);
            level.setBlock(pos, previous, 2);
            player.setPos(start);
        }
    }

    /** Use the same clone path as a death so the test covers both attachment copy and callbacks. */
    private static void checkResourceRespawn(MinecraftServer server, ServerPlayer sink) {
        var profile = new GameProfile(UUID.randomUUID(), "resource_test");
        var info = net.minecraft.server.level.ClientInformation.createDefault();
        var original = new ServerPlayer(server, server.overworld(), profile, info);
        original.connection = sink.connection;
        NeoOriginsAPI.grantPower(original, id("ui_resource"), SOURCE);
        NeoOriginsAPI.grantPower(original, id("legacy_bundle"), SOURCE);
        var nativeBar = id("ui_resource/_embedded/child");
        var legacyBar = id("legacy_bundle_inner_group_charge");
        var attachment = com.cyberday1.neoorigins.compat.CompatAttachments.resourceState();
        var state = original.getData(attachment);
        require(state.get(nativeBar.toString(), -1) == 42 && state.get(legacyBar.toString(), -1) == 4,
            "both resources should be initialized on grant");
        state.set(nativeBar.toString(), 73);
        state.set(legacyBar.toString(), 0);

        var copy = new ServerPlayer(server, server.overworld(), profile, info);
        copy.connection = sink.connection;
        copy.restoreFrom(original, false);
        var powers = ActiveOriginService.activePowerIds(copy);
        require(powers.contains(nativeBar) && powers.contains(legacyBar), "copy should retain the grants");
        com.cyberday1.neoorigins.event.PlayerLifecycleEvents.onPlayerRespawn(
            new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent(copy, false));
        var saved = copy.getData(attachment);
        require(saved.get(nativeBar.toString(), -1) == 73, "native value should survive death");
        require(saved.get(legacyBar.toString(), -1) == 0, "a legacy resource set to zero must stay zero");
    }

    /** Under the default filters a pure heal reaches a real villager and iron golem, and damage still does not. */
    private static void checkHealingArea(MinecraftServer server, ServerPlayer player) {
        var start = player.position();
        var spot = new Vec3(8.5, 200, 6.5);
        player.setPos(spot);
        var source = server.createCommandSourceStack().withPosition(spot).withSuppressedOutput();
        for (String type : new String[] {"villager", "iron_golem"}) {
            server.getCommands().performPrefixedCommand(source,
                "summon minecraft:" + type + " ~1 ~ ~ {NoAI:1b,NoGravity:1b,Health:5f}");
        }
        var area = new net.minecraft.world.phys.AABB(spot, spot).inflate(4);
        var mobs = player.level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, area);
        try {
            require(mobs.size() == 2, "both mobs should be in range, found " + mobs.size());
            area("damage", 3).accept(player);
            require(mobs.stream().allMatch(mob -> mob.getHealth() == 5), "the filters should still stop damage");
            area("heal", 3).accept(player);
            require(mobs.stream().allMatch(mob -> mob.getHealth() == 8), "a pure heal should reach protected mobs");
        } finally {
            mobs.forEach(net.minecraft.world.entity.Entity::discard);
            player.setPos(start);
        }
    }

    /** attack_target through vanilla's swing on a real golem: weapon, enchantment, cooldown, shield, events, on-hit. */
    private static void checkAttackTarget(MinecraftServer server, ServerPlayer sink) throws ReflectiveOperationException {
        var caster = new ServerPlayer(server, server.overworld(), new GameProfile(UUID.randomUUID(), "attack_test"),
            net.minecraft.server.level.ClientInformation.createDefault());
        caster.connection = sink.connection;
        var spot = new Vec3(12.5, 200, 2.5);
        caster.setPos(spot.x, spot.y, spot.z + 2);
        server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withPosition(spot).withSuppressedOutput(),
            "summon minecraft:iron_golem ~ ~ ~ {NoAI:1b,NoGravity:1b,Health:100f,Rotation:[0f,0f]}");
        var golems = server.overworld().getEntitiesOfClass(net.minecraft.world.entity.animal.IronGolem.class,
            new net.minecraft.world.phys.AABB(spot, spot).inflate(1));
        require(golems.size() == 1, "one golem should stand at the test spot, found " + golems.size());
        var golem = golems.getFirst();
        var ticker = (com.cyberday1.neoorigins.mixin.LivingEntityAttackStrengthAccessor) caster;
        var cancel = new boolean[1];
        java.util.function.Consumer<net.neoforged.neoforge.event.entity.player.AttackEntityEvent> claim =
            event -> { if (cancel[0]) event.setCanceled(true); };
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.NORMAL, false,
            net.neoforged.neoforge.event.entity.player.AttackEntityEvent.class, claim);
        try {
            float fist = (float) caster.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            require(close(attack(caster, golem, ""), fist), "a bare hand should deal the base attack damage");
            var sword = new net.minecraft.world.item.ItemStack(Items.IRON_SWORD);
            caster.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sword);
            equip(caster);
            float swordDamage = (float) caster.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
            require(swordDamage > fist + 1, "the sword should raise the attack damage attribute");
            ticker.neoorigins$setAttackStrengthTicker(0);
            require(close(attack(caster, golem, ""), swordDamage), "a default hit is full strength while the cooldown is not ready");
            require(ticker.neoorigins$getAttackStrengthTicker() == 0, "a default hit leaves the swing cooldown alone");
            require(sword.getDamageValue() == 1, "the hit should wear the sword");
            require(golem.getKillCredit() == caster, "the caster should get the kill credit");

            ticker.neoorigins$setAttackStrengthTicker(3);
            float charge = Math.min(1f, 3.5f / caster.getCurrentItemAttackStrengthDelay());
            require(close(attack(caster, golem, ",\"use_attack_cooldown\":true"), swordDamage * (0.2f + charge * charge * 0.8f)),
                "use_attack_cooldown should scale the hit by the cooldown");
            require(ticker.neoorigins$getAttackStrengthTicker() == 0, "use_attack_cooldown should reset the cooldown");

            var sharp = new net.minecraft.world.item.ItemStack(Items.IRON_SWORD);
            sharp.enchant(server.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 1);
            caster.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, sharp);
            equip(caster);
            require(close(attack(caster, golem, ""), swordDamage + 1), "Sharpness I should add one point");

            cancel[0] = true;
            ticker.neoorigins$setAttackStrengthTicker(4);
            require(attack(caster, golem, "") == 0, "a cancelled AttackEntityEvent should stop the hit");
            require(ticker.neoorigins$getAttackStrengthTicker() == 4, "a cancelled hit leaves the cooldown alone");
            cancel[0] = false;

            golem.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new net.minecraft.world.item.ItemStack(Items.SHIELD));
            golem.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
            var remaining = LivingEntity.class.getDeclaredField("useItemRemaining");
            remaining.setAccessible(true);
            remaining.setInt(golem, golem.getUseItem().getUseDuration(golem) - 10);
            require(golem.isBlocking(), "the golem should be raising its shield");
            require(attack(caster, golem, "") == 0, "a raised shield should block the hit");
            require(pairDamage(caster, golem, "") == 3, "generic pair damage goes through a shield");
            require(pairDamage(caster, golem, ",\"damage_type\":\"minecraft:player_attack\"") == 0,
                "player_attack pair damage is blocked by a shield");
            golem.stopUsingItem();

            // The echo's own hit fires it again: the guard keeps that to one hit.
            NeoOriginsAPI.grantPower(caster, id("attack_echo"), SOURCE);
            try {
                require(close(attack(caster, golem, ""), swordDamage + 1), "an attack_target hit must not chain");
                golem.setHealth(100);
                golem.invulnerableTime = 0;
                ticker.neoorigins$setAttackStrengthTicker(0);
                caster.attack(golem);
                require(close(100 - golem.getHealth(), swordDamage + 1),
                    "an on-hit attack_target lands first and the weak swing that fired it is then inside the damage cooldown");
            } finally {
                NeoOriginsAPI.revokePower(caster, id("attack_echo"), SOURCE);
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
            golem.discard();
        }
    }

    private static float attack(ServerPlayer caster, LivingEntity target, String fields) {
        target.setHealth(100);
        target.invulnerableTime = 0;
        var action = NeoOriginsAPI.parseAction(JsonParser.parseString(
            "{\"type\":\"neoorigins:attack_target\"" + fields + "}").getAsJsonObject(), "api_smoke");
        Object prev = com.cyberday1.neoorigins.service.ActionContextHolder.set(new EventPowerIndex.EntityInteractContext(target));
        try {
            action.accept(caster);
        } finally {
            com.cyberday1.neoorigins.service.ActionContextHolder.restore(prev);
        }
        return 100 - target.getHealth();
    }

    private static float pairDamage(ServerPlayer caster, LivingEntity target, String fields) {
        target.setHealth(100);
        target.invulnerableTime = 0;
        com.cyberday1.neoorigins.compat.action.BiEntityActionParser.parse(JsonParser.parseString(
            "{\"type\":\"origins:damage\",\"amount\":3" + fields + "}").getAsJsonObject(), "api_smoke").execute(caster, target);
        return 100 - target.getHealth();
    }

    /** Applies held-item attribute modifiers, which vanilla does on the next tick. */
    private static void equip(LivingEntity entity) throws ReflectiveOperationException {
        var detect = LivingEntity.class.getDeclaredMethod("detectEquipmentUpdates");
        detect.setAccessible(true);
        detect.invoke(entity);
    }

    private static boolean close(float actual, float expected) {
        if (Math.abs(actual - expected) < 1e-3f) return true;
        System.out.println("[API SMOKE] expected " + expected + ", got " + actual);
        return false;
    }

    private static java.util.function.Consumer<ServerPlayer> area(String verb, int amount) {
        return NeoOriginsAPI.parseAction(JsonParser.parseString("""
            {"type":"origins:and","actions":[{"type":"origins:area_of_effect","radius":5,"bientity_action":
              {"type":"origins:target_action","action":{"type":"origins:%s","amount":%d}}}]}
            """.formatted(verb, amount)).getAsJsonObject(), "api_smoke");
    }

    /** The old shared list moves into the first inventory power once, and a real death keeps both storages. */
    private static void checkInventoryStorage(MinecraftServer server, ServerPlayer sink) {
        var profile = new GameProfile(UUID.randomUUID(), "storage_test");
        var info = net.minecraft.server.level.ClientInformation.createDefault();
        var original = new ServerPlayer(server, server.overworld(), profile, info);
        original.connection = sink.connection;
        giveOldSharedItems(original);
        NeoOriginsAPI.grantPower(original, id("rift_one"), SOURCE);
        NeoOriginsAPI.grantPower(original, id("rift_two"), SOURCE);
        require(stores(original, "rift_one", 3) && stores(original, "rift_two", 0),
            "the old shared items should move into the first inventory power only");

        var copy = new ServerPlayer(server, server.overworld(), profile, info);
        copy.connection = sink.connection;
        copy.restoreFrom(original, false);
        com.cyberday1.neoorigins.event.PlayerLifecycleEvents.onPlayerRespawn(
            new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent(copy, false));
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(copy);
        require(stores(copy, "rift_one", 3) && stores(copy, "rift_two", 0),
            "the saved items should survive a death and a relog without doubling");

        var drops = new ArrayList<net.minecraft.world.entity.item.ItemEntity>();
        copy.captureDrops(drops);
        NeoOriginsAPI.parseAction(JsonParser.parseString("""
            {"type":"origins:drop_inventory","inventory_type":"power","power":"api_smoke:rift_one"}
            """).getAsJsonObject(), "api_smoke").accept(copy);
        copy.captureDrops(null);
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(copy);
        require(drops.size() == 1 && drops.getFirst().getItem().getCount() == 3 && stores(copy, "rift_one", 0),
            "dropped items should leave the saved inventory");
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(copy);
    }

    /** Three diamonds in the list that inventory powers used to share. */
    private static void giveOldSharedItems(ServerPlayer player) {
        var stack = new net.minecraft.nbt.CompoundTag();
        stack.putString("id", "minecraft:diamond");
        stack.putInt("count", 3);
        stack.putByte("Slot", (byte) 2);
        var list = new net.minecraft.nbt.ListTag();
        list.add(stack);
        var old = new net.minecraft.nbt.CompoundTag();
        old.put("neoorigins:extra_inventory", list);
        player.getPersistentData().put("neoorigins", old);
    }

    /** A relog hands nothing out; choosing another origin does, once, through the real change and tick handlers. */
    private static void checkInventoryReturn(MinecraftServer server, ServerPlayer sink) {
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(UUID.randomUUID(), "return_test"),
            net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = sink.connection;
        giveOldSharedItems(player);
        var layer = ResourceLocation.parse("neoorigins:origin");
        var human = ResourceLocation.parse("neoorigins:human");
        NeoOriginsAPI.setOrigin(player, layer, id("rift_keeper"));
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(player);
        ActiveOriginService.allPowers(player).forEach(power -> power.onLogin(player));
        require(diamondsAfterTick(player) == 0 && stores(player, "rift_one", 3), "a relog should hand nothing out");
        NeoOriginsAPI.setOrigin(player, layer, human);
        require(diamondsAfterTick(player) == 3, "leaving the origin should return the stored items");
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(player);
        require(diamondsAfterTick(player) == 3, "a later relog should not return them again");
        NeoOriginsAPI.setOrigin(player, layer, id("rift_keeper"));
        require(diamondsAfterTick(player) == 3 && stores(player, "rift_one", 0), "the storage should be empty afterwards");
        com.cyberday1.neoorigins.power.builtin.ExtraInventoryPower.onPlayerLogout(player);
    }

    private static int diamondsAfterTick(ServerPlayer player) {
        com.cyberday1.neoorigins.event.PlayerLifecycleEvents.onPlayerTick(
            new net.neoforged.neoforge.event.tick.PlayerTickEvent.Pre(player));
        return player.getInventory().countItem(Items.DIAMOND);
    }

    private static boolean stores(ServerPlayer player, String power, int items) {
        return NeoOriginsAPI.parseCondition(JsonParser.parseString("""
            {"type":"origins:inventory","power":"api_smoke:%s","process_mode":"items","comparison":"==","compare_to":%d}
            """.formatted(power, items)).getAsJsonObject(), "api_smoke").test(player);
    }

    /** Old short-folder powers must still dispatch addon actions after a real server reload. */
    private static void checkImportedPowers(ServerPlayer player) {
        var predicate = NeoOriginsAPI.parseCondition(JsonParser.parseString("""
            {"type":"origins:predicate","predicate":"api_smoke:legacy_predicate"}
            """).getAsJsonObject(), "api_smoke:legacy_predicate");
        require(predicate.test(player), "named predicates must see the current player");
        var missing = NeoOriginsAPI.parseCondition(JsonParser.parseString("""
            {"type":"origins:predicate","predicate":"api_smoke:missing"}
            """).getAsJsonObject(), "api_smoke:missing");
        require(!missing.test(player), "missing named predicates must fail closed");

        checkLegacyTraits(player);
        checkFluidWalking(player);
        checkPowderSnowClimbing(player);

        int before = actionTotal;
        NeoOriginsAPI.grantPower(player, id("legacy_leap"), SOURCE);
        NeoOriginsAPI.grantPower(player, id("legacy_bundle"), SOURCE);
        require(ActiveOriginService.activePowerIds(player).contains(id("legacy_bundle_inner_group_charge")),
            "nested compatibility resource must be granted with its parent");
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.JUMP);
        require(actionTotal == before + 2, "standalone Apugli jump must run the addon action once");
        player.fallDistance = 3;
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.KILL);
        require(actionTotal == before + 5, "nested kill must run both addon actions and stop at the first match");
        player.fallDistance = 0;
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.KILL);
        require(actionTotal == before + 12, "the next kill must recheck the addon condition and use the fallback");
        NeoOriginsAPI.revokePower(player, id("legacy_leap"), SOURCE);
        NeoOriginsAPI.revokePower(player, id("legacy_bundle"), SOURCE);
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.JUMP);
        EventPowerIndex.dispatch(player, EventPowerIndex.Event.KILL);
        require(actionTotal == before + 12, "revoked legacy handlers must stop firing");
    }

    /** A legacy pack and a binary addon hold the same reloaded parent. */
    private static void checkLegacyActions(ServerPlayer player, float initialHealth) {
        var grant = NeoOriginsAPI.parseAction(JsonParser.parseString("""
            {"type":"origins:grant_power","power_id":"api_smoke:managed","source":"pack:old"}
            """).getAsJsonObject(), "api_smoke");
        var revoke = NeoOriginsAPI.parseAction(JsonParser.parseString("""
            {"type":"origins:revoke_power","power":"api_smoke:managed"}
            """).getAsJsonObject(), "api_smoke");

        grant.accept(player);
        grant.accept(player);
        require(player.getMaxHealth() == initialHealth + 10, "legacy grant must apply the reloaded child once");
        NeoOriginsAPI.grantPower(player, id("managed"), SOURCE);
        revoke.accept(player);
        require(player.getMaxHealth() == initialHealth + 10, "addon must keep the child after a pack revoke");
        grant.accept(player);
        NeoOriginsAPI.revokePower(player, id("managed"), SOURCE);
        require(player.getMaxHealth() == initialHealth + 10, "pack must keep the child after an addon revoke");
        revoke.accept(player);
        require(player.getMaxHealth() == initialHealth, "last pack revoke must remove the child modifier");
        require(!ActiveOriginService.activePowerIds(player).contains(id("managed/_embedded/child")),
            "last pack revoke must release the addon's child grant");
    }

    private static boolean ingredient(ServerPlayer player, String fields) {
        return NeoOriginsAPI.parseCondition(JsonParser.parseString(
            "{\"type\":\"neoorigins:has_ingredient\"," + fields + "}").getAsJsonObject(), "api_smoke").test(player);
    }
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("api_smoke", path); }
    private static PowerHolder<?> holder(String path) {
        PowerHolder<?> power = PowerDataManager.INSTANCE.getPower(id(path));
        require(power != null, "datapack power missing: " + path);
        return power;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    static void finish(MinecraftServer server, Throwable failure) {
        try {
            Files.writeString(Path.of("result.txt"), failure == null ? "PASS\n" : "FAIL: " + failure + "\n");
            if (failure != null) failure.printStackTrace();
            System.out.println("[API SMOKE] " + (failure == null ? "PASS" : "FAIL"));
        } catch (Exception e) { throw new IllegalStateException(e); }
        finally { server.halt(false); }
    }
}
