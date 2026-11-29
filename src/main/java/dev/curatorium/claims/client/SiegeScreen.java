package dev.curatorium.claims.client;

import dev.curatorium.claims.text.Msg;
import dev.curatorium.claims.net.SiegeAction;
import dev.curatorium.claims.net.SiegeSnapshot;
import dev.ithundxr.createnumismatics.content.backend.Coin;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Siege Engine panel: target, requirements (scaled to the target stone), and attack progress. */
public class SiegeScreen extends Screen {
    private static final int W = 240, H = 190;
    private static final int BG = 0xF0201C24, PANEL = 0xFF2C2733, TEXT = 0xFFE8E2D0, DIM = 0xFF9A9282, GOLD = 0xFFE2B64A,
            GOOD = 0xFF8BD17C, BAD = 0xFFE06050;

    private SiegeSnapshot data;
    private int left, top, ticks;
    private Button start, stop;

    public static void onSnapshot(SiegeSnapshot s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof SiegeScreen screen && screen.data.engine().equals(s.engine())) screen.update(s);
        else if (s.open()) mc.setScreen(new SiegeScreen(s));
    }

    public SiegeScreen(SiegeSnapshot data) {
        super(Component.translatable("block.creatorium_claims.siege_engine"));
        this.data = data;
    }

    private void update(SiegeSnapshot s) {
        data = s;
        rebuildWidgets();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void send(SiegeAction.Kind kind) {
        PacketDistributor.sendToServer(new SiegeAction(kind, data.engine()));
    }

    /** Right edge of the action button, so the wallet goes after it. */
    private int buttonRight;

    private Button action(String label, int min, Button.OnPress press) {
        int w = UiText.buttonWidth(font, label, min);
        buttonRight = left + 8 + w;
        return addRenderableWidget(Button.builder(Component.literal(label), press).bounds(left + 8, top + H - 26, w, 18).build());
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        buttonRight = left + 8;
        if (data.warrant() != 0) {
            if (data.warrantIsYours() && data.warrant() == 1) {
                action(Msg.get("ui.siege.cancel_warrant"), 110, b -> send(SiegeAction.Kind.CANCEL_WARRANT));
            }
        } else if (!data.attacking() && data.canWarrant()) {
            // Nobody from the claim is online: queue the attack instead.
            action(Msg.get("ui.siege.place_warrant"), 110, b -> send(SiegeAction.Kind.WARRANT));
        } else if (!data.attacking()) {
            start = action(Msg.get("ui.siege.start"), 110, b -> send(SiegeAction.Kind.START));
            start.active = data.problem().isEmpty();
        } else if (data.youAreAttacker()) {
            stop = action(Msg.get("ui.siege.call_off"), 110, b -> send(SiegeAction.Kind.STOP));
        }
    }

    @Override
    public void tick() {
        // Live speed and progress.
        if (++ticks % 20 == 0) send(SiegeAction.Kind.REFRESH);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        g.fill(left, top, left + W, top + H, BG);
        g.renderOutline(left, top, W, H, 0xFF7A3A2A);
        g.fill(left + 6, top + 22, left + W - 6, top + 88, PANEL);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        int x = left + 10;
        g.drawString(font, Msg.get("ui.siege.title"), x, top + 8, BAD, false);

        if (!data.hasTarget()) {
            para(g, data.problem().isEmpty() ? Msg.get("ui.siege.no_target") : data.problem(), x, top + 28, DIM);
            renderWallet(g);
            return;
        }
        UiText.line(g, font, Msg.get("ui.siege.target", "owner", data.targetOwner()), x, top + 26, W - 20, GOLD);
        UiText.line(g, font, Msg.get("ui.siege.target_at", "x", data.stone().getX(), "z", data.stone().getZ(), "radius", data.radius()), x, top + 37, W - 20, DIM);
        UiText.line(g, font, Msg.get("ui.siege.hits", "hits", data.hits(), "needed", data.hitsToDisable()), x, top + 48, W - 20, data.hits() > 0 ? BAD : TEXT);

        boolean fast = data.speed() >= data.rpm();
        String needs = Msg.get("ui.siege.needs", "rpm", data.rpm());
        g.drawString(font, needs, x, top + 61, TEXT, false);
        int nowX = x + Math.max(80, font.width(needs) + 6);
        UiText.line(g, font, Msg.get("ui.siege.now", "speed", (int) data.speed()), nowX, top + 61, left + W - 10 - nowX, fast ? GOOD : BAD);
        UiText.line(g, font, Msg.get("ui.siege.draws", "stress", (int) data.stress()), x, top + 72, W - 20, TEXT);

        if (data.warrant() != 0) {
            int t = data.warrantSeconds();
            if (data.warrant() == 2) {
                UiText.line(g, font, Msg.get("ui.siege.warrant_armed", "attacker", data.warrantBy(), "seconds", t), x, top + 96, W - 20, BAD);
                para(g, Msg.get("ui.siege.warrant_armed_note"), x, top + 110, DIM);
            } else {
                UiText.line(g, font, Msg.get("ui.siege.warrant_waiting", "attacker", data.warrantBy()), x, top + 96, W - 20, GOLD);
                para(g, Msg.get("ui.siege.warrant_waiting_note", "hours", t / 3600, "minutes", t % 3600 / 60), x, top + 110, DIM);
            }
        } else if (data.attacking()) {
            float f = data.required() == 0 ? 0 : data.progress() / (float) data.required();
            int secsLeft = Math.max(0, (data.required() - data.progress()) / 20);
            UiText.line(g, font, Msg.get("ui.siege.attacking", "attacker", data.attacker(), "minutes", secsLeft / 60, "seconds", secsLeft % 60), x, top + 96, W - 20, BAD);
            g.fill(x, top + 108, x + W - 20, top + 116, 0xFF17141B);
            g.fill(x, top + 108, x + (int) ((W - 20) * f), top + 116, BAD);
            if (data.paused()) {
                para(g, Msg.get("ui.siege.paused", "seconds", data.pauseLeft()), x, top + 122, GOLD);
            } else {
                para(g, Msg.get("ui.siege.keep_powered"), x, top + 122, DIM);
            }
        } else {
            UiText.line(g, font, Msg.get("ui.siege.takes", "minutes", data.seconds() / 60, "seconds", data.seconds() % 60), x, top + 96, W - 20, TEXT);
            g.drawString(font, Msg.get("ui.siege.costs"), x, top + 110, TEXT, false);
            renderPrice(g, x + Math.max(34, font.width(Msg.get("ui.siege.costs")) + 6), top + 106, data.cost());
            if (data.canWarrant()) {
                para(g, Msg.get("ui.siege.warrant_hint", "owner", data.targetOwner()), x, top + 124, GOLD);
            } else if (!data.problem().isEmpty()) para(g, data.problem(), x, top + 126, BAD);
        }
        renderWallet(g);
    }

    /** A paragraph, wrapped, stopping above the button row (the last line ends in "…" if it doesn't fit). */
    private void para(GuiGraphics g, String text, int x, int y, int color) {
        int lines = Math.max(1, (top + H - 30 - y) / font.lineHeight);
        UiText.wrap(g, font, text, x, y, W - 20, color, lines);
    }

    private void renderWallet(GuiGraphics g) {
        int wx = Math.max(left + 128, buttonRight + 8);
        g.drawString(font, Msg.get("ui.wallet"), wx, top + H - 20, DIM, false);
        renderPrice(g, wx + font.width(Msg.get("ui.wallet")) + 6, top + H - 24, data.wallet());
    }

    private void renderPrice(GuiGraphics g, int x, int y, long spurs) {
        if (spurs <= 0) { g.drawString(font, "0", x, y + 4, TEXT, false); return; }
        int amount = (int) Math.min(Integer.MAX_VALUE, spurs);
        for (Map.Entry<Coin, Integer> e : Coin.getCoinsFromSpurAmount(amount)) {
            if (e.getValue() <= 0) continue;
            ItemStack icon = e.getKey().asStack(1);
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(0.75F, 0.75F, 1F);
            g.renderItem(icon, 0, 0);
            g.renderItemDecorations(font, icon, 0, 0, String.valueOf(e.getValue()));
            g.pose().popPose();
            x += 14;
        }
    }
}
