package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client -> server: start / stop / refresh at a Siege Engine. Validated on the server. */
public record SiegeAction(Kind kind, BlockPos engine) implements CustomPacketPayload {
    public enum Kind { REFRESH, START, STOP, WARRANT, CANCEL_WARRANT }

    public static final Type<SiegeAction> TYPE = new Type<>(CuratoriumClaims.id("siege_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SiegeAction> STREAM_CODEC = StreamCodec.of(
            (buf, a) -> { buf.writeEnum(a.kind); buf.writeBlockPos(a.engine); },
            buf -> new SiegeAction(buf.readEnum(Kind.class), buf.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
