package dev.curatorium.claims.client;

import dev.curatorium.claims.ClaimsRegistry;
import dev.curatorium.claims.CuratoriumClaims;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = CuratoriumClaims.MOD_ID, value = Dist.CLIENT)
public final class ClaimsClient {
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ClaimsRegistry.CLAIM_STONE_BE.get(), ctx -> new ClaimStoneRenderer());
        // Spinning shaft through the Siege Engine: vanilla renderer when Flywheel is off...
        event.registerBlockEntityRenderer(ClaimsRegistry.SIEGE_ENGINE_BE.get(), SiegeEngineRenderer::new);
    }

    @SubscribeEvent
    public static void clientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        // ...and an instanced Flywheel visual when it's on (Create's default).
        // Ponder scenes (Create bundles Ponder, so it's always there alongside Create).
        if (net.neoforged.fml.ModList.get().isLoaded("ponder")) {
            event.enqueueWork(() -> net.createmod.ponder.foundation.PonderIndex.addPlugin(new ClaimsPonder()));
        }
        event.enqueueWork(() -> dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer
                .builder(ClaimsRegistry.SIEGE_ENGINE_BE.get())
                .factory(com.simibubi.create.content.kinetics.base.SingleAxisRotatingVisual::shaft)
                .skipVanillaRender(be -> false)
                .apply());
        // A server's texts (messages.properties) shouldn't carry over to the next server or singleplayer.
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut.class, e -> dev.curatorium.claims.text.Msg.reset());
    }

    private ClaimsClient() {}
}
