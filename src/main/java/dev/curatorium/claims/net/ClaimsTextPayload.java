package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** The server's texts (messages.properties), so menus show the server's wording. */
public record ClaimsTextPayload(Map<String, String> texts) implements CustomPacketPayload {
    public static final Type<ClaimsTextPayload> TYPE = new Type<>(CuratoriumClaims.id("texts"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClaimsTextPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.STRING_UTF8), ClaimsTextPayload::texts,
            ClaimsTextPayload::new);

    @Override
    public Type<ClaimsTextPayload> type() {
        return TYPE;
    }
}
