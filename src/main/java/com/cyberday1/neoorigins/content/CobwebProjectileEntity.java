package com.cyberday1.neoorigins.content;

import com.cyberday1.neoorigins.service.BlockPlacementGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Arachnid cobweb projectile — throwable that places a cobweb block at the
 * impact point. Block hits place on the face the projectile struck; entity
 * hits place at the entity's current block position so vanilla cobweb
 * slowdown can apply. A player-thrown web is not placed where that player could
 * not build (BlockPlacementGuard).
 */
public class CobwebProjectileEntity extends ThrowableItemProjectile {

    public CobwebProjectileEntity(EntityType<? extends CobwebProjectileEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.COBWEB;
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (this.level().isClientSide()) return;
        BlockPos target = resolvePlacePos(result);
        if (target != null) {
            var state = this.level().getBlockState(target);
            if (state.canBeReplaced()) {
                if (this.getOwner() instanceof ServerPlayer owner && this.level() instanceof ServerLevel sl) {
                    BlockPlacementGuard.place(owner, sl, target, Blocks.COBWEB.defaultBlockState());
                } else {
                    this.level().setBlock(target, Blocks.COBWEB.defaultBlockState(), 3);
                }
            }
        }
        this.discard();
    }

    private BlockPos resolvePlacePos(HitResult result) {
        if (result instanceof BlockHitResult bhr) {
            return bhr.getBlockPos().relative(bhr.getDirection());
        }
        if (result instanceof EntityHitResult ehr) {
            return ehr.getEntity().blockPosition();
        }
        return null;
    }
}
