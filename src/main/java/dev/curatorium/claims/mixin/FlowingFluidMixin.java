package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Water and lava can't flow into a claim from outside it. Flow inside a claim is unchanged. */
@Mixin(value = FlowingFluid.class, remap = false)
public abstract class FlowingFluidMixin {
    @Inject(method = "canSpreadTo", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardClaims(BlockGetter getter, BlockPos fromPos, BlockState fromState, Direction direction, BlockPos toPos,
                                        BlockState toState, FluidState toFluid, Fluid fluid, CallbackInfoReturnable<Boolean> cir) {
        if (!(getter instanceof Level level) || level.isClientSide) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && !m.fluidMayFlow(level, fromPos, toPos)) cir.setReturnValue(false);
    }
}
