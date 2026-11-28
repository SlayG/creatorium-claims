package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A dispenser outside a claim can't act on the block in front of it if that block is claimed
 * (buckets, fire charges, flint and steel, placing blocks, shooting in...). It clicks as if
 * empty instead. Dispensers inside the claim work normally. Droppers aren't affected.
 */
@Mixin(value = DispenserBlock.class, remap = false)
public abstract class DispenserBlockMixin {
    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardClaims(ServerLevel level, BlockState state, BlockPos pos, CallbackInfo ci) {
        if (!state.hasProperty(DispenserBlock.FACING)) return;
        ClaimManager m = ClaimManager.current();
        if (m == null) return;
        BlockPos target = pos.relative(state.getValue(DispenserBlock.FACING));
        if (!m.mayModify(level, target, null, Vec3.atCenterOf(pos))) {
            level.levelEvent(1001, pos, 0); // the "dispenser failed" click
            ci.cancel();
        }
    }
}
