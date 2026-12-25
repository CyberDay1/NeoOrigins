package com.cyberday1.neoorigins.mixin.client;

import com.cyberday1.neoorigins.client.ClientPlayerPowers;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.*;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Test each tracking player's active feature flags without changing the shared renderer. */
@Mixin(LivingEntityRenderer.class)
abstract class PlayerFeatureRenderMixin {
    @WrapWithCondition(method = "submit", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/EntityRenderState;FF)V"))
    private boolean neoorigins$showFeature(RenderLayer<?, ?> layer, PoseStack pose, SubmitNodeCollector nodes,
                                          int light, EntityRenderState state, float yaw, float pitch) {
        if (!(state instanceof AvatarRenderState avatar)) return true;
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(avatar.id) instanceof Player player)) return true;
        String flag = layer instanceof CapeLayer ? "hide_feature_cape"
            : layer instanceof WingsLayer<?, ?> ? "hide_feature_elytra"
            : layer instanceof ItemInHandLayer<?, ?> ? "hide_feature_held_item"
            : layer instanceof CustomHeadLayer<?, ?> ? "hide_feature_head"
            : layer instanceof HumanoidArmorLayer<?, ?, ?> ? "hide_feature_armor" : null;
        return flag == null || !ClientPlayerPowers.hasCapability(player.getUUID(), flag);
    }
}
