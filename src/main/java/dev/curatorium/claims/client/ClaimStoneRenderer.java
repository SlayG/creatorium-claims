package dev.curatorium.claims.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.curatorium.claims.ClaimStoneBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * A spinning End Crystal above each Claim Stone. A disabled (sieged) stone's crystal turns dark
 * red and stops moving. Purely visual - it can't be hit or explode and costs the server nothing.
 */
public class ClaimStoneRenderer implements BlockEntityRenderer<ClaimStoneBlockEntity> {
    private static final int DISABLED_TINT = 0x8A1C1C;

    @Override
    public void render(ClaimStoneBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        Level level = be.getLevel();
        if (level == null) return;
        // Offset each stone's animation so neighbouring crystals don't spin in lockstep.
        int phase = (int) (be.getBlockPos().asLong() & 0xFF);
        if (be.isDisabled()) {
            CrystalRender.draw(level, pose, buffers, 0.5F, 1.05F, 0.5F, 0.55F, phase, 0F, DISABLED_TINT);
        } else {
            CrystalRender.draw(level, pose, buffers, 0.5F, 1.05F, 0.5F, 0.55F,
                    (int) (level.getGameTime() % 1_000_000L) + phase, partialTick, 0xFFFFFF);
        }
    }

    @Override
    public AABB getRenderBoundingBox(ClaimStoneBlockEntity be) {
        return new AABB(be.getBlockPos()).expandTowards(0, 2.5, 0);
    }

    @Override
    public int getViewDistance() {
        return 96;
    }
}
