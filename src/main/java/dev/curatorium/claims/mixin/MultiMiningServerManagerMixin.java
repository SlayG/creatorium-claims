package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import dev.ryanhcode.offroad.handlers.server.MultiMiningServerManager;
import dev.ryanhcode.offroad.handlers.server.MultiMiningSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Create Offroad's Rock Cutting Wheels (on Borehead Bearings) don't break blocks through Create's
 * drill code: every wheel registers the blocks it is grinding with this shared mining manager.
 * Refuse claimed blocks unless the bearing doing the mining sits in the same claim.
 */
@Mixin(value = MultiMiningServerManager.class, remap = false)
public abstract class MultiMiningServerManagerMixin {
    @Inject(method = "addOrRefreshPos", at = @At("HEAD"), cancellable = true)
    private static void curatorium$guard(Level level, BlockPos pos, MultiMiningSupplier supplier, CallbackInfoReturnable<Boolean> cir) {
        if (level == null || level.isClientSide || supplier == null) return;
        ClaimManager m = ClaimManager.current();
        BlockPos from = supplier.getLocation();
        if (m != null && !m.mayModify(level, pos, null, from == null ? null : Vec3.atCenterOf(from))) cir.setReturnValue(false);
    }
}
