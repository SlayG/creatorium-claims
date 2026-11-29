package dev.curatorium.claims.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.minecraft.ChatFormatting;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MsgTest {
    @AfterEach
    void reset() {
        Msg.reset();
    }

    @Test
    void defaultsLoadAndPlaceholdersFill() {
        assertTrue(Msg.defaults().size() > 300);
        assertEquals("This land is claimed by Bob.", Msg.get("claim.protected", "owner", "Bob"));
        assertEquals("Can't add Ann: Bob is a member of Cy's claim, and so are they.",
                Msg.get("member.shared", "member", "Ann", "owner", "Bob", "other", "Cy"));
    }

    @Test
    void leadingSpacesSurvive() {
        assertEquals("  (admin)", Msg.get("ui.claim.role.admin"));
        assertEquals(" (with items)", Msg.raw("mail.with_items"));
    }

    @Test
    void unknownKeyShowsItself() {
        assertEquals("no.such.key", Msg.get("no.such.key"));
    }

    @Test
    void serverTextsOverrideAndResetRestores() {
        Msg.use(Map.of("claim.protected", "&cKeep out, {owner} lives here!"));
        assertEquals("Keep out, Bob lives here!", Msg.get("claim.protected", "owner", "Bob"));
        assertEquals("That's the owner.", Msg.get("member.is_owner")); // untouched keys keep their default
        Msg.reset();
        assertEquals("This land is claimed by Bob.", Msg.get("claim.protected", "owner", "Bob"));
    }

    @Test
    void colourCodesBecomeStyles() {
        var c = Msg.format("&aGreen &lbold&r plain &#FF8800orange");
        assertEquals("Green bold plain orange", c.getString());
        assertEquals(ChatFormatting.GREEN.getColor(), c.getSiblings().get(0).getStyle().getColor().getValue());
        assertTrue(c.getSiblings().get(1).getStyle().isBold());
        assertEquals(0xFF8800, c.getSiblings().get(3).getStyle().getColor().getValue());
        assertEquals("a & b", Msg.strip("a & b")); // a lone & is just text
    }
}
