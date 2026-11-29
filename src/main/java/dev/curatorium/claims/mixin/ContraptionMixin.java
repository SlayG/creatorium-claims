package dev.curatorium.claims.mixin;

import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.Contraption;
import dev.curatorium.claims.ClaimManager;
import java.util.Queue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Pistons, bearings, gantries etc. can't pick up claimed blocks unless the contraption's
 * anchor is in the same claim. Assembly fails with Create's normal error message.
 */
@Mixin(value = Contraption.class, remap = false)
public abstract class ContraptionMixin {
    @Shadow
    public BlockPos anchor;

    @Inject(method = "moveBlock", at = @At("HEAD"))
    private void curatorium$guardClaims(Level world, Direction forcedDirection, Queue<BlockPos> frontier, Set<BlockPos> visited,
                                        CallbackInfoReturnable<Boolean> cir) throws AssemblyException {
        if (world == null || world.isClientSide || anchor == null) return;
        BlockPos pos = frontier.peek();
        if (pos == null) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && !m.mayModify(world, pos, null, Vec3.atCenterOf(anchor))) {
            throw new AssemblyException(dev.curatorium.claims.text.Msg.chat("claim.contraption_blocked", "pos", pos.toShortString()));
        }
    }
}
