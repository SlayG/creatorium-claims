package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lava doesn't set claimed blocks on fire unless the claim allows fire spread. */
@Mixin(value = LavaFluid.class, remap = false)
public abstract class LavaFluidMixin {
    @Inject(method = "isFlammable(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at = @At("HEAD"), cancellable = true)
    private void curatorium$noIgnite(LevelReader reader, BlockPos pos, Direction face, CallbackInfoReturnable<Boolean> cir) {
        if (!(reader instanceof Level level) || level.isClientSide) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && m.fireBlocked(level, pos)) cir.setReturnValue(false);
    }
}
