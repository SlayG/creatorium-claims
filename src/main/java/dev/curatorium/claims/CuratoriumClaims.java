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
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
