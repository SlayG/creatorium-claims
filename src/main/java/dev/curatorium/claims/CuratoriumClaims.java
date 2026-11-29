package dev.curatorium.claims;

import dev.curatorium.claims.net.ClaimsNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

@Mod(CuratoriumClaims.MOD_ID)
public final class CuratoriumClaims {
    public static final String MOD_ID = "creatorium_claims";

    public CuratoriumClaims(IEventBus modBus, ModContainer container) {
        ClaimsRegistry.register(modBus);
        container.registerConfig(ModConfig.Type.SERVER, ClaimsConfig.SPEC);
        modBus.addListener(ClaimsNetwork::register);
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, e -> {
            if (e.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                e.accept(ClaimsRegistry.CLAIM_STONE_ITEM.get());
                e.accept(ClaimsRegistry.SIEGE_ENGINE_ITEM.get());
            }
        });
        ProtectionEvents.register(NeoForge.EVENT_BUS);
        // Texts: the server's messages.properties, loaded at start and sent to each player who joins.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.server.ServerAboutToStartEvent.class, e -> {
            int changed = dev.curatorium.claims.text.MessagesFile.load();
            if (changed > 0) org.slf4j.LoggerFactory.getLogger("Creatorium Claims").info("Creatorium Claims: {} text(s) changed in messages.properties", changed);
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) dev.curatorium.claims.text.MessagesFile.send(sp);
        });
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
