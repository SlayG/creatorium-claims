package dev.curatorium.claims.mixin;

import com.simibubi.create.content.contraptions.actors.roller.RollerMovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mechanical Rollers on contraptions that came from outside a claim can neither flatten
 * (break) nor pave (replace/fill) claimed blocks. Rollers override the generic drill/saw
 * breaking, so they need their own guard.
 */
@Mixin(value = RollerMovementBehaviour.class, remap = false)
public abstract class RollerMovementBehaviourMixin {
    /** {@code PaveResult.PASS} - "nothing to do here, carry on". The enum is package-private, so look it up once. */
    @org.spongepowered.asm.mixin.Unique
    private static Object curatorium$pass;

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardBreak(MovementContext context, BlockPos pos, CallbackInfo ci) {
        if (curatorium$blocked(context, pos)) ci.cancel();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Inject(method = "tryFill", at = @At("HEAD"), cancellable = true)
    private void curatorium$guardPave(MovementContext context, BlockPos pos, BlockState state, CallbackInfoReturnable cir) {
        if (!curatorium$blocked(context, pos)) return;
        if (curatorium$pass == null) {
            try {
                Class<? extends Enum> type = (Class<? extends Enum>) Class.forName(
                        "com.simibubi.create.content.contraptions.actors.roller.RollerMovementBehaviour$PaveResult");
                curatorium$pass = Enum.valueOf(type, "PASS");
            } catch (ReflectiveOperationException | IllegalArgumentException e) {
                return;
            }
        }
        cir.setReturnValue(curatorium$pass);
    }

    @org.spongepowered.asm.mixin.Unique
    private static boolean curatorium$blocked(MovementContext context, BlockPos pos) {
        if (context.world == null || context.world.isClientSide) return false;
        ClaimManager m = ClaimManager.current();
        return m != null && !m.mayModify(context.world, pos, null, dev.curatorium.claims.compat.CreateCompat.actorSource(context));
    }
}
