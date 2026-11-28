package dev.curatorium.claims.mixin;

import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A stationary saw fells the whole tree in its own {@code onBlockBroken}, before it reaches the
 * base breaker's (guarded in {@link BlockBreakingKineticBlockEntityMixin}). Refuse it there too, for
 * a claimed trunk - from outside the claim, or from a ship whose owner isn't trusted in it.
 */
@Mixin(value = SawBlockEntity.class, remap = false)
public abstract class SawBlockEntityMixin extends BlockBreakingKineticBlockEntity {
    private SawBlockEntityMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "onBlockBroken", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardFelling(BlockState state, CallbackInfo ci) {
        Level level = getLevel();
        if (breakingPos == null || level == null || level.isClientSide) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && !m.mayModify(level, breakingPos, null, Vec3.atCenterOf(getBlockPos()))) ci.cancel();
    }
}
