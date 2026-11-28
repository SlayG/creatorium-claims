package dev.curatorium.claims.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;

/**
 * Draws the floating End Crystal used by Claim Stones and Siege Engines. It's a client-side
 * stand-in drawn with the vanilla crystal renderer - never a real entity - optionally tinted.
 */
final class CrystalRender {
    private static EndCrystal crystal;

    /**
     * @param time  animation time (ticks); pass a constant to freeze it
     * @param tint  0xRRGGBB multiplied into the crystal's colours (0xFFFFFF = normal)
     */
    static void draw(Level level, PoseStack pose, MultiBufferSource buffers, float x, float y, float z, float scale,
                     int time, float partialTick, int tint) {
        // Only in the real client world - not in Ponder scenes or other preview worlds.
        if (!(level instanceof net.minecraft.client.multiplayer.ClientLevel)) return;
        if (crystal == null || crystal.level() != level) {
            crystal = new EndCrystal(EntityType.END_CRYSTAL, level);
            crystal.setShowBottom(false);
        }
        crystal.time = time;
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(scale, scale, scale);
        MultiBufferSource out = tint == 0xFFFFFF ? buffers : new Tinted(buffers, tint);
        Minecraft.getInstance().getEntityRenderDispatcher().render(crystal, 0, 0, 0, 0F, partialTick, pose, out, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    /** Buffer source whose vertex colours are multiplied by a fixed tint. */
    private record Tinted(MultiBufferSource inner, int tint) implements MultiBufferSource {
        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return new TintedConsumer(inner.getBuffer(type), (tint >> 16 & 0xFF) / 255F, (tint >> 8 & 0xFF) / 255F, (tint & 0xFF) / 255F);
        }
    }

    private record TintedConsumer(VertexConsumer d, float r, float g, float b) implements VertexConsumer {
        @Override public VertexConsumer addVertex(float x, float y, float z) { d.addVertex(x, y, z); return this; }
        @Override public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            d.setColor((int) (red * r), (int) (green * g), (int) (blue * b), alpha);
            return this;
        }
        @Override public VertexConsumer setUv(float u, float v) { d.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { d.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { d.setUv2(u, v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { d.setNormal(x, y, z); return this; }
    }

    private CrystalRender() {}
}
