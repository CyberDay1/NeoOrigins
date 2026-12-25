package com.cyberday1.neoorigins.mixin.client;

import com.cyberday1.neoorigins.client.ClientPlayerPowers;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Test each tracking player's active feature flags without changing the shared renderer. */
@Mixin(LivingEntityRenderer.class)
abstract class PlayerFeatureRenderMixin {
    @WrapWithCondition(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private boolean neoorigins$showFeature(RenderLayer<?, ?> layer, PoseStack pose, MultiBufferSource buffers,
                                          int light, Entity entity, float swing, float amount, float partial,
                                          float age, float yaw, float pitch) {
        if (!(entity instanceof Player player)) return true;
        String flag = layer instanceof CapeLayer ? "hide_feature_cape"
            : layer instanceof ElytraLayer<?, ?> ? "hide_feature_elytra"
            : layer instanceof ItemInHandLayer<?, ?> ? "hide_feature_held_item"
            : layer instanceof CustomHeadLayer<?, ?> ? "hide_feature_head"
            : layer instanceof HumanoidArmorLayer<?, ?, ?> ? "hide_feature_armor" : null;
        return flag == null || !ClientPlayerPowers.hasCapability(player.getUUID(), flag);
    }
}
