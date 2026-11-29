package dev.curatorium.claims;

import dev.curatorium.claims.text.Msg;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.curatorium.claims.data.Claim;
import dev.curatorium.claims.siege.SiegeEngineBlockEntity;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

/**
 * {@code /claims} - operator tools (permission level 2).
 * <pre>
 * /claims bypass                          toggle ignoring claims (off by default, resets on logout)
 * /claims list [page]                     every claim, with clickable teleports
 * /claims info [owner]                    the claim you're standing in, or someone's
 * /claims tp &lt;owner&gt;                      to the claim's first stone
 * /claims transfer &lt;owner&gt; &lt;player&gt;       hand a claim to someone else
 * /claims member add|remove &lt;owner&gt; &lt;player&gt;
 * /claims repair &lt;owner&gt;                  clear every stone's siege hits
 * /claims siege stop &lt;owner&gt;              call off attacks (refunded) and warrants on a claim
 * /claims delete &lt;owner&gt; [confirm]        remove a claim, its stones and mailbox
 * /claims ship                            who owns the ship(s) you're on or next to
 * /claims ship setowner &lt;player&gt;          change who a ship you're on belongs to
 * </pre>
 */
public final class ClaimsCommands {
    private static final int PAGE = 8;
    private static final SimpleCommandExceptionType NO_CLAIM = new SimpleCommandExceptionType(Msg.component("command.no_claim"));

    private static final SuggestionProvider<CommandSourceStack> OWNERS = (ctx, b) -> SharedSuggestionProvider.suggest(
            ClaimManager.get(ctx.getSource().getServer()).allClaims().stream().map(c -> c.ownerName).toList(), b);

    private ClaimsCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("claims").requires(s -> s.hasPermission(2))
                .then(Commands.literal("bypass").executes(ClaimsCommands::bypass))
                .then(Commands.literal("reload").executes(ClaimsCommands::reload))
                .then(Commands.literal("list").executes(c -> list(c, 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1)).executes(c -> list(c, IntegerArgumentType.getInteger(c, "page")))))
                .then(Commands.literal("info").executes(ClaimsCommands::infoHere)
                        .then(owner().executes(c -> info(c.getSource(), claim(c)))))
                .then(Commands.literal("tp").then(owner().executes(ClaimsCommands::tp)))
                .then(Commands.literal("transfer").then(owner()
                        .then(Commands.argument("player", GameProfileArgument.gameProfile()).executes(ClaimsCommands::transfer))))
                .then(Commands.literal("member")
                        .then(Commands.literal("add").then(owner()
                                .then(Commands.argument("player", GameProfileArgument.gameProfile()).executes(ClaimsCommands::memberAdd))))
                        .then(Commands.literal("remove").then(owner()
                                .then(Commands.argument("player", StringArgumentType.word()).suggests((ctx, b) -> {
                                    Claim c = ClaimManager.get(ctx.getSource().getServer()).claimOwnedBy(StringArgumentType.getString(ctx, "owner"));
                                    return SharedSuggestionProvider.suggest(c == null ? List.of() : c.members.values().stream().map(m -> m.name).toList(), b);
                                }).executes(ClaimsCommands::memberRemove)))))
                .then(Commands.literal("repair").then(owner().executes(ClaimsCommands::repair)))
                .then(Commands.literal("siege").then(Commands.literal("stop").then(owner().executes(ClaimsCommands::siegeStop))))
                .then(Commands.literal("ship").executes(c -> ship(c, null))
                        .then(Commands.literal("setowner").then(Commands.argument("player", GameProfileArgument.gameProfile())
                                .executes(c -> ship(c, single(GameProfileArgument.getGameProfiles(c, "player")))))))
                .then(Commands.literal("delete").then(owner().executes(c -> delete(c, false))
                        .then(Commands.literal("confirm").executes(c -> delete(c, true))))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> owner() {
        return Commands.argument("owner", StringArgumentType.word()).suggests(OWNERS);
    }

    private static ClaimManager manager(CommandContext<CommandSourceStack> c) {
        return ClaimManager.get(c.getSource().getServer());
    }

    private static Claim claim(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Claim claim = manager(c).claimOwnedBy(StringArgumentType.getString(c, "owner"));
        if (claim == null) throw NO_CLAIM.create();
        return claim;
    }

    private static void ok(CommandSourceStack src, String text) {
        src.sendSuccess(() -> Msg.format(text), true);
    }

    /** /claims reload: re-reads messages.properties and sends it to everyone online. */
    private static int reload(CommandContext<CommandSourceStack> c) {
        int changed = dev.curatorium.claims.text.MessagesFile.load();
        dev.curatorium.claims.text.MessagesFile.sendAll(c.getSource().getServer());
        c.getSource().sendSuccess(() -> Msg.chat("command.reload", "changed", changed), true);
        return 1;
    }

    private static MutableComponent tpLink(Claim c) {
        return Msg.component("command.tp_link").withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/claims tp " + c.ownerName))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Msg.component("command.tp_hover"))));
    }

    private static MutableComponent infoLink(Claim c) {
        return Component.literal(c.ownerName).withStyle(Style.EMPTY.withColor(ChatFormatting.GOLD)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/claims info " + c.ownerName))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Msg.component("command.info_hover"))));
    }

    // ------------------------------------------------------------------ commands

    private static int bypass(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        if (!ClaimsConfig.OPS_BYPASS.get()) {
            c.getSource().sendFailure(Msg.chat("command.bypass_disabled"));
            return 0;
        }
        boolean on = manager(c).toggleBypass(p);
        c.getSource().sendSuccess(() -> Msg.chat(on ? "command.bypass_on" : "command.bypass_off"), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c, int page) {
        List<Claim> all = new ArrayList<>(manager(c).allClaims());
        all.sort((a, b) -> a.ownerName.compareToIgnoreCase(b.ownerName));
        int pages = Math.max(1, (all.size() + PAGE - 1) / PAGE);
        int p = Mth.clamp(page, 1, pages);
        CommandSourceStack src = c.getSource();
        src.sendSuccess(() -> Msg.chat("command.list.header", "count", all.size(), "page", p, "pages", pages).withStyle(ChatFormatting.YELLOW), false);
        for (Claim claim : all.subList((p - 1) * PAGE, Math.min(all.size(), p * PAGE))) {
            BlockPos at = claim.stones.isEmpty() ? BlockPos.ZERO : claim.stones.get(0).pos;
            long disabled = claim.stones.stream().filter(s -> s.disabled).count();
            int stones = claim.stones.size(), members = claim.members.size();
            MutableComponent line = Component.literal(" ").append(infoLink(claim)).append(Msg.chat("command.list.line",
                    "dimension", claim.dimension.location().getPath(), "x", at.getX(), "z", at.getZ(),
                    "stones", Msg.raw(stones == 1 ? "command.list.stones_one" : "command.list.stones_many", "count", stones),
                    "disabled", disabled > 0 ? Msg.raw("command.list.disabled", "count", disabled) : "",
                    "members", Msg.raw(members == 1 ? "command.list.members_one" : "command.list.members_many", "count", members))
                    .withStyle(ChatFormatting.GRAY))
                    .append(tpLink(claim));
            src.sendSuccess(() -> line, false);
        }
        if (p < pages) src.sendSuccess(() -> Component.literal(" ").append(Msg.chat("command.list.next", "page", p + 1)).withStyle(ChatFormatting.DARK_GRAY), false);
        return all.size();
    }

    private static int infoHere(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        ServerLevel level = src.getLevel();
        Claim claim = manager(c).claimAt(level.dimension(), Mth.floor(src.getPosition().x), Mth.floor(src.getPosition().z));
        if (claim == null) {
            src.sendFailure(Msg.chat("command.info.not_in_claim"));
            return 0;
        }
        return info(src, claim);
    }

    private static int info(CommandSourceStack src, Claim c) {
        ClaimManager m = ClaimManager.get(src.getServer());
        List<Component> lines = new ArrayList<>();
        lines.add(Msg.chat("command.info.title", "owner", c.ownerName).withStyle(ChatFormatting.YELLOW).append(tpLink(c)));
        lines.add(Msg.chat("command.info.dimension", "dimension", c.dimension.location(), "id", c.id).withStyle(ChatFormatting.GRAY));
        StringBuilder mem = new StringBuilder();
        c.members.values().forEach(x -> mem.append(mem.isEmpty() ? "" : ", ").append(x.name).append(x.role == Claim.Role.MANAGER ? Msg.get("command.info.manager_suffix") : ""));
        lines.add(Msg.chat("command.info.members", "members", mem.isEmpty() ? Msg.get("command.info.none") : mem).withStyle(ChatFormatting.GRAY));
        lines.add(Msg.chat("command.info.settings",
                "passives", Msg.get(c.protectPassives ? "command.info.protected" : "command.info.open"),
                "fire", Msg.get(c.fireSpread ? "command.info.on" : "command.info.off"),
                "endermen", Msg.get(c.endermanGriefing ? "command.info.on" : "command.info.off"),
                "doors", Msg.get(c.publicUse ? "command.info.anyone" : "command.info.members_only")).withStyle(ChatFormatting.GRAY));
        for (Claim.Stone s : c.stones) {
            lines.add(Msg.chat("command.info.stone", "x", s.pos.getX(), "y", s.pos.getY(), "z", s.pos.getZ(), "radius", s.radius(),
                    "hits", s.hits, "needed", ClaimsConfig.HITS_TO_DISABLE.get(), "disabled", s.disabled ? Msg.raw("command.info.disabled") : "")
                    .withStyle(s.disabled ? ChatFormatting.RED : ChatFormatting.GRAY));
        }
        int attacks = SiegeEngineBlockEntity.attacksOn(c.id).size();
        long warrants = m.warrantsOn(c.id);
        lines.add(Msg.chat("command.info.mailbox", "messages", m.mail().count(c), "attacks", attacks, "warrants", warrants)
                .withStyle(ChatFormatting.GRAY));
        for (Component l : lines) src.sendSuccess(() -> l, false);
        return 1;
    }

    private static int tp(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Claim claim = claim(c);
        ServerLevel level = c.getSource().getServer().getLevel(claim.dimension);
        if (level == null || claim.stones.isEmpty()) throw NO_CLAIM.create();
        BlockPos s = claim.stones.get(0).pos;
        p.teleportTo(level, s.getX() + 0.5, s.getY() + 1, s.getZ() + 1.5, p.getYRot(), p.getXRot());
        ok(c.getSource(), Msg.raw("command.tp", "owner", claim.ownerName));
        return 1;
    }

    private static int transfer(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Claim claim = claim(c);
        GameProfile to = single(GameProfileArgument.getGameProfiles(c, "player"));
        String why = manager(c).transfer(claim, to.getId(), to.getName());
        if (why != null) { c.getSource().sendFailure(Component.literal(why)); return 0; }
        ok(c.getSource(), Msg.raw("command.transfer", "player", to.getName()));
        return 1;
    }

    private static int memberAdd(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Claim claim = claim(c);
        GameProfile who = single(GameProfileArgument.getGameProfiles(c, "player"));
        if (claim.owner.equals(who.getId()) || claim.members.containsKey(who.getId())) {
            c.getSource().sendFailure(Msg.chat("command.member.already", "player", who.getName()));
            return 0;
        }
        claim.members.put(who.getId(), new Claim.Member(who.getName(), Claim.Role.MEMBER));
        manager(c).changed();
        ok(c.getSource(), Msg.raw("command.member.added", "player", who.getName(), "owner", claim.ownerName));
        return 1;
    }

    private static int memberRemove(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Claim claim = claim(c);
        String name = StringArgumentType.getString(c, "player");
        UUID id = null;
        for (var e : claim.members.entrySet()) if (e.getValue().name.equalsIgnoreCase(name)) id = e.getKey();
        if (id == null) { c.getSource().sendFailure(Msg.chat("command.member.not_member", "player", name)); return 0; }
        claim.members.remove(id);
        manager(c).mail().onMemberRemoved(claim, id);
        manager(c).changed();
        ok(c.getSource(), Msg.raw("command.member.removed", "player", name, "owner", claim.ownerName));
        return 1;
    }

    private static int repair(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Claim claim = claim(c);
        int n = manager(c).repairAll(claim);
        ok(c.getSource(), Msg.raw(n == 1 ? "command.repair_one" : "command.repair_many", "count", n, "owner", claim.ownerName));
        return n;
    }

    private static int siegeStop(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Claim claim = claim(c);
        int attacks = 0;
        for (SiegeEngineBlockEntity be : SiegeEngineBlockEntity.attacksOn(claim.id)) {
            be.adminStop();
            attacks++;
        }
        int warrants = manager(c).cancelWarrantsOn(claim.id, Msg.get("warrant.reason.admin_stop"));
        ok(c.getSource(), Msg.raw("command.siege_stop", "attacks", attacks, "warrants", warrants, "owner", claim.ownerName));
        return attacks + warrants;
    }

    private static int delete(CommandContext<CommandSourceStack> c, boolean confirmed) throws CommandSyntaxException {
        Claim claim = claim(c);
        if (!confirmed) {
            c.getSource().sendSuccess(() -> Msg.chat("command.delete.confirm", "owner", claim.ownerName, "count", claim.stones.size())
                    .append(Component.literal("/claims delete " + claim.ownerName + " confirm").withStyle(Style.EMPTY.withColor(ChatFormatting.RED)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/claims delete " + claim.ownerName + " confirm"))))
                    .append(Msg.chat("command.delete.after")), false);
            return 0;
        }
        String name = claim.ownerName;
        for (SiegeEngineBlockEntity be : SiegeEngineBlockEntity.attacksOn(claim.id)) be.adminStop();
        manager(c).deleteClaim(claim);
        ok(c.getSource(), Msg.raw("command.delete.done", "owner", name));
        return 1;
    }

    private static int ship(CommandContext<CommandSourceStack> c, @javax.annotation.Nullable GameProfile newOwner) {
        CommandSourceStack src = c.getSource();
        ClaimManager m = manager(c);
        List<UUID> ships = dev.curatorium.claims.compat.SableCompat.shipsAt(src.getLevel(), src.getPosition());
        if (ships.isEmpty()) { src.sendFailure(Msg.chat("command.ship.none")); return 0; }
        if (newOwner != null && ships.size() > 1) { src.sendFailure(Msg.chat("command.ship.several")); return 0; }
        for (UUID ship : ships) {
            if (newOwner != null) {
                m.setShipOwner(ship, newOwner.getId(), newOwner.getName());
                ok(src, Msg.raw("command.ship.set", "player", newOwner.getName()));
            } else {
                var o = m.shipOwner(ship);
                src.sendSuccess(() -> Msg.chat("command.ship.info", "ship", ship.toString().substring(0, 8),
                        "owner", o == null ? Msg.raw("command.ship.no_owner") : Msg.raw("command.ship.owner", "player", o.name())), false);
            }
        }
        return ships.size();
    }

    private static GameProfile single(Collection<GameProfile> profiles) throws CommandSyntaxException {
        if (profiles.size() != 1) throw new SimpleCommandExceptionType(Msg.component("command.one_player")).create();
        return profiles.iterator().next();
    }
}
