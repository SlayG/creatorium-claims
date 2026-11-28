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

/**
 * Server -> every client: the shape of every claim (owner name, stones and radii - never
 * members or settings), so client-side maps can draw them. Sent on login and whenever a
 * claim's shape changes.
 */
public record ClaimsSync(List<Entry> claims) implements CustomPacketPayload {
    public record Stone(BlockPos pos, int radius) {
        static final StreamCodec<RegistryFriendlyByteBuf, Stone> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Stone::pos, ByteBufCodecs.VAR_INT, Stone::radius, Stone::new);
    }

    /** {@code color}: 0xRRGGBB chosen by the owner, or -1 for automatic. */
    public record Entry(UUID id, String dimension, UUID owner, String ownerName, List<Stone> stones, int color) {
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Entry::id,
                ByteBufCodecs.STRING_UTF8, Entry::dimension,
                UUIDUtil.STREAM_CODEC, Entry::owner,
                ByteBufCodecs.STRING_UTF8, Entry::ownerName,
                Stone.CODEC.apply(ByteBufCodecs.list()), Entry::stones,
                ByteBufCodecs.INT, Entry::color,
                Entry::new);
    }

    public static final Type<ClaimsSync> TYPE = new Type<>(CuratoriumClaims.id("sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimsSync> STREAM_CODEC =
            Entry.CODEC.apply(ByteBufCodecs.list()).map(ClaimsSync::new, ClaimsSync::claims);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
