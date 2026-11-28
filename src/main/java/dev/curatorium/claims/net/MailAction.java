package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server: something done in a claim's mailbox. Checked on the server.
 *
 * @param stone the Claim Stone the mailbox was opened at (players must stay near it)
 * @param mail  the message acted on (TAKE / DELETE / READ)
 * @param to    recipient for SEND; {@link #EVERYONE} for the whole claim
 * @param slots main-inventory slot indices (0-35) whose stacks to attach, for SEND
 */
public record MailAction(Kind kind, UUID claimId, BlockPos stone, UUID mail, UUID to, String subject, String body, List<Integer> slots)
        implements CustomPacketPayload {
    public enum Kind { OPEN_INBOX, SEND, TAKE, DELETE, READ }

    public static final UUID EVERYONE = new UUID(0, 0);
    public static final int MAX_SUBJECT = 40;
    /** Hard network cap; the configured limit is enforced on the server. */
    public static final int MAX_BODY = 2000;

    public static MailAction simple(Kind kind, UUID claim, BlockPos stone, UUID mail) {
        return new MailAction(kind, claim, stone, mail, EVERYONE, "", "", List.of());
    }

    public static final Type<MailAction> TYPE = new Type<>(CuratoriumClaims.id("mail_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MailAction> STREAM_CODEC = StreamCodec.of(
            (buf, a) -> {
                buf.writeEnum(a.kind);
                buf.writeUUID(a.claimId);
                buf.writeBlockPos(a.stone);
                buf.writeUUID(a.mail);
                buf.writeUUID(a.to);
                buf.writeUtf(a.subject, MAX_SUBJECT * 4);
                buf.writeUtf(a.body, MAX_BODY * 4);
                buf.writeVarInt(Math.min(3, a.slots.size()));
                for (int i = 0; i < Math.min(3, a.slots.size()); i++) buf.writeVarInt(a.slots.get(i));
            },
            buf -> {
                Kind kind = buf.readEnum(Kind.class);
                UUID claim = buf.readUUID();
                BlockPos stone = buf.readBlockPos();
                UUID mail = buf.readUUID();
                UUID to = buf.readUUID();
                String subject = buf.readUtf(MAX_SUBJECT * 4);
                String body = buf.readUtf(MAX_BODY * 4);
                int n = Math.min(3, buf.readVarInt());
                List<Integer> slots = new ArrayList<>();
                for (int i = 0; i < n; i++) slots.add(buf.readVarInt());
                return new MailAction(kind, claim, stone, mail, to, subject, body, slots);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
