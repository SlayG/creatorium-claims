package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client -> server: a change requested from the claim screen. Permission-checked on the server. */
public record ClaimAction(Kind kind, UUID claimId, String name, UUID target, BlockPos pos) implements CustomPacketPayload {
    public enum Kind {
        ADD_MEMBER, REMOVE_MEMBER,
        /** Owner only; the client asks for confirmation first. */
        PROMOTE, DEMOTE,
        /** Expand the stone at {@code pos}. */
        EXPAND_STONE,
        /** Pay to bring the disabled stone at {@code pos} back into operation (any member). */
        REPAIR_STONE,
        TOGGLE_FIRE, TOGGLE_ENDERMAN, TOGGLE_PASSIVES, TOGGLE_USE,
        /** One second more / less for the border display. */
        BORDER_LONGER, BORDER_SHORTER,
        SHOW_BORDER,
        /** Owner only: hand the claim to member {@code target} (the client confirms first). */
        TRANSFER,
        /** Next map colour. */
        CYCLE_COLOR
    }

    private static final UUID NONE = new UUID(0, 0);

    public static ClaimAction of(Kind kind, UUID claim) {
        return new ClaimAction(kind, claim, "", NONE, BlockPos.ZERO);
    }

    public static ClaimAction member(Kind kind, UUID claim, UUID target) {
        return new ClaimAction(kind, claim, "", target, BlockPos.ZERO);
    }

    public static ClaimAction stone(Kind kind, UUID claim, BlockPos pos) {
        return new ClaimAction(kind, claim, "", NONE, pos);
    }

    public static final Type<ClaimAction> TYPE = new Type<>(CuratoriumClaims.id("action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimAction> STREAM_CODEC = StreamCodec.of(
            (buf, a) -> {
                buf.writeEnum(a.kind);
                buf.writeUUID(a.claimId);
                buf.writeUtf(a.name, 64);
                buf.writeUUID(a.target);
                buf.writeBlockPos(a.pos);
            },
            buf -> new ClaimAction(buf.readEnum(Kind.class), buf.readUUID(), buf.readUtf(64), buf.readUUID(), buf.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
