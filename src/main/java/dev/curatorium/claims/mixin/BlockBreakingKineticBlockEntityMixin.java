package dev.curatorium.claims.mixin;

import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import dev.curatorium.claims.ClaimManager;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stationary drills/saws can't break into a claim from outside it.
 *
 * <p>The block a breaker works on is {@code breakingPos}, which {@code tick()} fills in just before it
 * asks {@code canBreak}. Calling {@code getBreakingPos()} ourselves isn't enough: on a Sable ship
 * (an Aeronautics sub-level) the drill sits in the ship's own block space, and Sable swaps the target
 * for the world block the drill actually touches at {@code tick()}'s call - ours would still get the
 * ship-space block in front of it (air), so the drill would grind straight through claims.
 * The block entity's own position stays in ship space, which is how {@code mayModify} knows the
 * machine is on a ship and judges it by the ship's owner.
 */
@Mixin(value = BlockBreakingKineticBlockEntity.class, remap = false)
public abstract class BlockBreakingKineticBlockEntityMixin {
    @Shadow
    protected BlockPos breakingPos;

    @Shadow
    protected abstract BlockPos getBreakingPos();

    @Inject(method = "canBreak", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardClaims(BlockState state, float speed, CallbackInfoReturnable<Boolean> cir) {
        BlockPos target = breakingPos != null ? breakingPos : getBreakingPos();
        if (!curatorium$mayBreak(target)) cir.setReturnValue(false);
    }

    /** The last word, as the block goes: whatever picked the target, a claimed block stays. */
    @Inject(method = "onBlockBroken", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardBreak(BlockState state, CallbackInfo ci) {
        if (!curatorium$mayBreak(breakingPos)) ci.cancel();
    }

    @Unique
    private boolean curatorium$mayBreak(@Nullable BlockPos target) {
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        if (target == null || level == null || level.isClientSide) return true;
        ClaimManager m = ClaimManager.current();
        return m == null || m.mayModify(level, target, null, Vec3.atCenterOf(self.getBlockPos()));
    }
}
