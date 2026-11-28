package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Unless the claim allows fire spread, fire can't spread into or burn away blocks in a claim. */
@Mixin(value = FireBlock.class, remap = false)
public abstract class FireBlockMixin {
    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void curatorium$noBurn(Level level, BlockPos pos, int chance, RandomSource random, int age, Direction face, CallbackInfo ci) {
        if (level.isClientSide) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && m.fireBlocked(level, pos)) ci.cancel();
    }

    @Inject(method = "getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I", at = @At("HEAD"), cancellable = true)
    private void curatorium$noSpread(LevelReader reader, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if (!(reader instanceof Level level) || level.isClientSide) return;
        ClaimManager m = ClaimManager.current();
        if (m != null && m.fireBlocked(level, pos)) cir.setReturnValue(0);
    }
}
