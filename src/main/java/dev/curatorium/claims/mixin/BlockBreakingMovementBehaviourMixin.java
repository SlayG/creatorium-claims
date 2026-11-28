package dev.curatorium.claims.mixin;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.kinetics.base.BlockBreakingMovementBehaviour;
import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Drills/saws on moving contraptions can't break claimed blocks unless the contraption was assembled inside that claim. */
@Mixin(value = BlockBreakingMovementBehaviour.class, remap = false)
public abstract class BlockBreakingMovementBehaviourMixin {
    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardClaims(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (context.world == null || context.world.isClientSide) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && !m.mayModify(context.world, pos, null, dev.curatorium.claims.compat.CreateCompat.actorSource(context))) ci.cancel();
    }
}
