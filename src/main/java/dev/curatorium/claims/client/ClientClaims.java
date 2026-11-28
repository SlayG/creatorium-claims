package dev.curatorium.claims.client;

import dev.curatorium.claims.CuratoriumClaims;
import dev.curatorium.claims.net.ClaimsSync;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The client's copy of every claim's shape, as last sent by the server. Map integrations
 * (currently Diorama) read from here. Holds nothing about members or settings.
 */
@EventBusSubscriber(modid = CuratoriumClaims.MOD_ID, value = Dist.CLIENT)
public final class ClientClaims {
    private static List<ClaimsSync.Entry> claims = List.of();
    private static Boolean diorama;

    public static List<ClaimsSync.Entry> all() {
        return claims;
    }

    static boolean dioramaLoaded() {
        if (diorama == null) diorama = ModList.get().isLoaded("diorama");
        return diorama;
    }

    /** Called on the client thread when the server sends claim shapes. */
    public static void receive(ClaimsSync sync) {
        claims = List.copyOf(sync.claims());
        if (dioramaLoaded()) DioramaClaims.push(claims);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        // Diorama wipes its claim layer when the player joins, leaves or changes worlds;
        // put ours back if that happened after our last push.
        if (claims.isEmpty() || !dioramaLoaded()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.getGameTime() % 40 != 0) return;
        DioramaClaims.repairIfWiped(claims, mc.level.dimension());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        claims = List.of();
    }

    private ClientClaims() {}
}
