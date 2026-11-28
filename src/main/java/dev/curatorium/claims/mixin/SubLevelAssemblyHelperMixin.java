package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * When a ship is assembled (Aeronautics / Sable), claimed blocks that don't belong to the
 * assembler's own claim are left behind instead of being carried off, and the new ship is
 * recorded as belonging to whoever assembled it.
 */
@Mixin(value = SubLevelAssemblyHelper.class, remap = false)
public abstract class SubLevelAssemblyHelperMixin {
    @Unique
    private static boolean curatorium$reentry;

    /** Credit the new ship to whoever assembled it (see {@link ClaimManager#recordShipAssembled}). */
    @Inject(method = "assembleBlocks", at = @At("RETURN"))
    private static void curatorium$recordOwner(ServerLevel level, BlockPos anchor, Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                               CallbackInfoReturnable<ServerSubLevel> cir) {
        ClaimManager m = ClaimManager.current();
        ServerSubLevel ship = cir.getReturnValue();
        if (m != null && ship != null) m.recordShipAssembled(level, anchor, ship.getUniqueId());
    }

    @Inject(method = "assembleBlocks", at = @At("HEAD"), cancellable = true)
    private static void curatorium$guardClaims(ServerLevel level, BlockPos anchor, Iterable<BlockPos> blocks, BoundingBox3ic bounds,
                                               CallbackInfoReturnable<ServerSubLevel> cir) {
        if (curatorium$reentry) return;
        ClaimManager m = ClaimManager.current();
        if (m == null) return;
        Vec3 source = Vec3.atCenterOf(anchor);
        List<BlockPos> kept = new ArrayList<>();
        boolean removed = false;
        for (BlockPos p : blocks) {
            if (p.equals(anchor) || m.mayModify(level, p, null, source)) kept.add(p);
            else removed = true;
        }
        if (!removed) return;
        curatorium$reentry = true;
        try {
            cir.setReturnValue(SubLevelAssemblyHelper.assembleBlocks(level, anchor, kept, bounds));
        } finally {
            curatorium$reentry = false;
        }
    }
}
