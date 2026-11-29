package dev.curatorium.claims.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.simibubi.create.content.kinetics.base.ShaftRenderer;
import dev.curatorium.claims.siege.SiegeEngineBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Siege Engine visuals on top of Create's shaft: a red-tinted End Crystal floating above it, and
 * while attacking, a guardian-style beam from that crystal to the target stone's crystal.
 */
public class SiegeEngineRenderer extends ShaftRenderer<SiegeEngineBlockEntity> {
    private static final ResourceLocation BEAM = ResourceLocation.withDefaultNamespace("textures/entity/guardian_beam.png");
    private static final float CRYSTAL_Y = 1.05F, CRYSTAL_CENTRE = 1.45F;

    public SiegeEngineRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected void renderSafe(SiegeEngineBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        super.renderSafe(be, partialTick, pose, buffers, light, overlay); // shaft (when Flywheel isn't drawing it)
        Level level = be.getLevel();
        if (level == null) return;
        int time = (int) (level.getGameTime() % 1_000_000L);
        boolean attacking = be.clientTarget() != null;
        CrystalRender.draw(level, pose, buffers, 0.5F, CRYSTAL_Y, 0.5F, 0.45F, attacking ? time * 3 : time, partialTick,
                attacking ? 0xFF2A1E : 0xFF5A48); // deep red while attacking, red at rest
        if (attacking) {
            // The stone is in the world; if this engine rides a ship, its renderer draws in the ship's
            // own block space, so bring the stone's crystal into that space first.
            Vec3 stoneWorld = Vec3.atLowerCornerOf(be.clientTarget()).add(0.5, CRYSTAL_CENTRE, 0.5);
            Vec3 end = dev.curatorium.claims.compat.SableCompat.worldToShipLocal(be, stoneWorld, partialTick)
                    .subtract(Vec3.atLowerCornerOf(be.getBlockPos()));
            drawBeam(end, level.getGameTime() + partialTick, pose, buffers);
        }
    }

    /** Guardian-style beam (two crossed, scrolling quads) from this engine's crystal to the stone's. */
    private static void drawBeam(Vec3 end, float time, PoseStack pose, MultiBufferSource buffers) {
        Vec3 start = new Vec3(0.5, CRYSTAL_CENTRE, 0.5);
        Vec3 d = end.subtract(start);
        float len = (float) d.length();
        if (len < 0.5F) return;
        float yaw = (float) Math.atan2(d.x, d.z);
        float pitch = (float) Math.acos(d.y / len);

        pose.pushPose();
        pose.translate(start.x, start.y, start.z);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(pitch));
        Matrix4f m = pose.last().pose();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(BEAM));

        float w = 0.2F;
        float v0 = -time * 0.05F, v1 = v0 + len * 0.5F;
        // Pulse between red and orange like a charging guardian.
        float pulse = 0.5F + 0.5F * (float) Math.sin(time * 0.3);
        int r = 255, g = (int) (60 + 90 * pulse), b = 40;
        quad(vc, m, -w, 0, w, 0, len, v0, v1, r, g, b);   // XY plane
        quad(vc, m, 0, -w, 0, w, len, v0, v1, r, g, b);   // ZY plane
        pose.popPose();
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float z0, float x1, float z1, float len,
                             float v0, float v1, int r, int g, int b) {
        int light = LightTexture.FULL_BRIGHT, ov = OverlayTexture.NO_OVERLAY;
        vc.addVertex(m, x0, 0, z0).setColor(r, g, b, 255).setUv(0, v0).setOverlay(ov).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(m, x1, 0, z1).setColor(r, g, b, 255).setUv(1, v0).setOverlay(ov).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(m, x1, len, z1).setColor(r, g, b, 255).setUv(1, v1).setOverlay(ov).setLight(light).setNormal(0, 1, 0);
        vc.addVertex(m, x0, len, z0).setColor(r, g, b, 255).setUv(0, v1).setOverlay(ov).setLight(light).setNormal(0, 1, 0);
    }

    @Override
    public boolean shouldRenderOffScreen(SiegeEngineBlockEntity be) {
        return be.clientTarget() != null;
    }

    @Override
    public AABB getRenderBoundingBox(SiegeEngineBlockEntity be) {
        BlockPos t = be.clientTarget();
        AABB box = new AABB(be.getBlockPos()).expandTowards(0, 2.5, 0);
        return t == null ? box : box.minmax(new AABB(t).expandTowards(0, 2.5, 0));
    }

    @Override
    public int getViewDistance() {
        return 128;
    }
}
