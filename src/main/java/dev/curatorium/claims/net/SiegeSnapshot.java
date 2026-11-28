package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> client: what a Siege Engine would attack, what it needs, and how a running attack is going. */
public record SiegeSnapshot(
        boolean open, BlockPos engine,
        boolean hasTarget, String targetOwner, BlockPos stone, int radius, int hits, int hitsToDisable,
        long cost, int seconds, int rpm, float stress, float speed,
        boolean attacking, int progress, int required, String attacker,
        /** Why an attack can't start right now ("" = it can). */
        String problem,
        long wallet, boolean youAreAttacker,
        /** 0 = no warrant, 1 = waiting for a defender, 2 = armed (counting down). */
        int warrant,
        /** Armed: seconds until the attack starts. Waiting: seconds until it lapses. */
        int warrantSeconds, boolean warrantIsYours, String warrantBy,
        /** Nobody's online, but a warrant could be placed. */
        boolean canWarrant,
        boolean paused, int pauseLeft) implements CustomPacketPayload {

    public static final Type<SiegeSnapshot> TYPE = new Type<>(CuratoriumClaims.id("siege"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SiegeSnapshot> STREAM_CODEC = StreamCodec.of(
            (buf, s) -> {
                buf.writeBoolean(s.open);
                buf.writeBlockPos(s.engine);
                buf.writeBoolean(s.hasTarget);
                buf.writeUtf(s.targetOwner);
                buf.writeBlockPos(s.stone);
                buf.writeVarInt(s.radius);
                buf.writeVarInt(s.hits);
                buf.writeVarInt(s.hitsToDisable);
                buf.writeVarLong(s.cost);
                buf.writeVarInt(s.seconds);
                buf.writeVarInt(s.rpm);
                buf.writeFloat(s.stress);
                buf.writeFloat(s.speed);
                buf.writeBoolean(s.attacking);
                buf.writeVarInt(s.progress);
                buf.writeVarInt(s.required);
                buf.writeUtf(s.attacker);
                buf.writeUtf(s.problem);
                buf.writeVarLong(s.wallet);
                buf.writeBoolean(s.youAreAttacker);
                buf.writeVarInt(s.warrant);
                buf.writeVarInt(s.warrantSeconds);
                buf.writeBoolean(s.warrantIsYours);
                buf.writeUtf(s.warrantBy);
                buf.writeBoolean(s.canWarrant);
                buf.writeBoolean(s.paused);
                buf.writeVarInt(s.pauseLeft);
            },
            buf -> new SiegeSnapshot(buf.readBoolean(), buf.readBlockPos(), buf.readBoolean(), buf.readUtf(), buf.readBlockPos(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong(), buf.readVarInt(), buf.readVarInt(),
                    buf.readFloat(), buf.readFloat(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readUtf(),
                    buf.readUtf(), buf.readVarLong(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readUtf(),
                    buf.readBoolean(), buf.readBoolean(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
