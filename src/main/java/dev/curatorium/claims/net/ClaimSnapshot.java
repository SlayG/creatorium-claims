package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server -> client: the claim management screen's contents. */
public record ClaimSnapshot(
        boolean open,
        UUID claimId,
        String ownerName,
        /** 0 = owner, 1 = manager, 2 = admin (operator who isn't owner or manager), 3 = regular member. */
        int viewer,
        List<Member> members,
        List<Stone> stones,
        BlockPos focusedStone,
        boolean fireSpread,
        boolean endermanGriefing,
        boolean protectPassives,
        int borderSeconds,
        int maxBorderSeconds,
        long wallet,
        int maxStones,
        int hitsToDisable,
        int unreadMail,
        /** Map colour, -1 = automatic. */
        int color,
        /** Non-members may use doors, buttons, levers. */
        boolean publicUse,
        String message) implements CustomPacketPayload {

    public static final int OWNER = 0, MANAGER = 1, ADMIN = 2, MEMBER = 3;

    public boolean viewerCanManage() {
        return viewer != MEMBER;
    }

    public boolean viewerIsOwnerOrAdmin() {
        return viewer == OWNER || viewer == ADMIN;
    }

    public record Member(UUID id, String name, boolean manager) {
        static final StreamCodec<RegistryFriendlyByteBuf, Member> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Member::id, ByteBufCodecs.STRING_UTF8, Member::name, ByteBufCodecs.BOOL, Member::manager,
                Member::new);
    }

    public record Stone(BlockPos pos, int radius, int nextRadius, boolean canExpand, long cost, int hits, boolean disabled, long repairCost) {
        static final StreamCodec<RegistryFriendlyByteBuf, Stone> CODEC = StreamCodec.of(
                (buf, s) -> {
                    buf.writeBlockPos(s.pos);
                    buf.writeVarInt(s.radius);
                    buf.writeVarInt(s.nextRadius);
                    buf.writeBoolean(s.canExpand);
                    buf.writeVarLong(s.cost);
                    buf.writeVarInt(s.hits);
                    buf.writeBoolean(s.disabled);
                    buf.writeVarLong(s.repairCost);
                },
                buf -> new Stone(buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readVarLong(),
                        buf.readVarInt(), buf.readBoolean(), buf.readVarLong()));
    }

    public static final Type<ClaimSnapshot> TYPE = new Type<>(CuratoriumClaims.id("snapshot"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimSnapshot> STREAM_CODEC = StreamCodec.of(
            (buf, s) -> {
                buf.writeBoolean(s.open);
                buf.writeUUID(s.claimId);
                buf.writeUtf(s.ownerName);
                buf.writeVarInt(s.viewer);
                Member.CODEC.apply(ByteBufCodecs.list()).encode(buf, s.members);
                Stone.CODEC.apply(ByteBufCodecs.list()).encode(buf, s.stones);
                buf.writeBlockPos(s.focusedStone);
                buf.writeBoolean(s.fireSpread);
                buf.writeBoolean(s.endermanGriefing);
                buf.writeBoolean(s.protectPassives);
                buf.writeVarInt(s.borderSeconds);
                buf.writeVarInt(s.maxBorderSeconds);
                buf.writeVarLong(s.wallet);
                buf.writeVarInt(s.maxStones);
                buf.writeVarInt(s.hitsToDisable);
                buf.writeVarInt(s.unreadMail);
                buf.writeInt(s.color);
                buf.writeBoolean(s.publicUse);
                buf.writeUtf(s.message);
            },
            buf -> new ClaimSnapshot(buf.readBoolean(), buf.readUUID(), buf.readUtf(), buf.readVarInt(),
                    Member.CODEC.apply(ByteBufCodecs.list()).decode(buf), Stone.CODEC.apply(ByteBufCodecs.list()).decode(buf),
                    buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readInt(), buf.readBoolean(), buf.readUtf()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
