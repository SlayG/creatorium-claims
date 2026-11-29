package dev.curatorium.claims.net;

import dev.curatorium.claims.ClaimManager;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ClaimsNetwork {
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("9");
        r.playToServer(ClaimAction.TYPE, ClaimAction.STREAM_CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) ClaimManager.get(sp.server).handle(sp, payload);
        });
        r.playToServer(SiegeAction.TYPE, SiegeAction.STREAM_CODEC, (payload, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            // Must be standing near the engine (it may be on a ship, so measure in world space).
            var level = sp.serverLevel();
            if (!level.isLoaded(payload.engine())) return;
            var enginePos = dev.curatorium.claims.compat.SableCompat.toWorld(level, net.minecraft.world.phys.Vec3.atCenterOf(payload.engine()));
            if (enginePos.distanceToSqr(sp.position()) > 10 * 10) return;
            if (!(level.getBlockEntity(payload.engine()) instanceof dev.curatorium.claims.siege.SiegeEngineBlockEntity be)) return;
            switch (payload.kind()) {
                case START -> be.start(sp);
                case STOP -> be.stop(sp);
                case WARRANT -> be.placeWarrant(sp);
                case CANCEL_WARRANT -> be.cancelWarrant(sp);
                case REFRESH -> be.openFor(sp, false);
            }
        });
        r.playToServer(MailAction.TYPE, MailAction.STREAM_CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) ClaimManager.get(sp.server).mail().handle(sp, payload);
        });
        r.playToClient(MailSnapshot.TYPE, MailSnapshot.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.claims.client.MailScreen.onSnapshot(payload));
        r.playToClient(SiegeSnapshot.TYPE, SiegeSnapshot.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.claims.client.SiegeScreen.onSnapshot(payload));
        r.playToClient(ClaimsSync.TYPE, ClaimsSync.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.claims.client.ClientClaims.receive(payload));
        r.playToClient(ClaimsTextPayload.TYPE, ClaimsTextPayload.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.claims.text.Msg.use(payload.texts()));
        r.playToClient(ClaimSnapshot.TYPE, ClaimSnapshot.STREAM_CODEC,
                (payload, ctx) -> dev.curatorium.claims.client.ClaimScreen.onSnapshot(payload));
    }

    private ClaimsNetwork() {}
}
