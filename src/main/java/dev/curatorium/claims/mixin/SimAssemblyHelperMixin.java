package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A ship placed back into the world no longer exists: forget who owned it. */
@Mixin(value = SimAssemblyHelper.class, remap = false)
public abstract class SimAssemblyHelperMixin {
    @Inject(method = "disassembleSubLevel", at = @At("HEAD"))
    private static void curatorium$forgetOwner(Level level, SubLevel subLevel, BlockPos a, BlockPos b, Rotation rotation, boolean flag,
                                               CallbackInfo ci) {
        if (level.isClientSide || subLevel == null) return;
        ClaimManager m = ClaimManager.current();
        if (m != null) m.forgetShip(subLevel.getUniqueId());
    }
}
