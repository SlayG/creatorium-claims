package dev.curatorium.claims;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server config: serverconfig/creatorium_claims-server.toml in the world folder. */
public final class ClaimsConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue BASE_RADIUS, RADIUS_STEP, MAX_RADIUS, MAX_STONES_PER_CLAIM, MIN_GAP;
    public static final ModConfigSpec.IntValue SIEGE_RANGE, SIEGE_BASE_COST, SIEGE_BASE_SECONDS, SIEGE_BASE_RPM, SIEGE_RPM_PER_EXPANSION,
            SIEGE_STRESS_PER_RPM, HITS_TO_DISABLE, HIT_DECAY_HOURS, REPAIR_BASE_COST, RECONNECT_GRACE, WARRANT_WARNING, WARRANT_EXPIRY_HOURS, DISABLED_BREAK_HOURS;
    public static final ModConfigSpec.IntValue MAIL_MAX_MESSAGES, MAIL_MAX_FROM_OUTSIDER, MAIL_MAX_LENGTH, MAIL_POSTAGE;
    public static final ModConfigSpec.IntValue UPGRADE_BASE_COST, BORDER_SECONDS;
    public static final ModConfigSpec.BooleanValue OPS_BYPASS, PROTECT_ANIMALS, BLOCK_EXPLOSIONS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> USABLE_BLOCKS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("size");
        BASE_RADIUS = b.comment("Radius in blocks of a new claim (each stone protects a full-height circle).")
                .defineInRange("baseRadius", 8, 1, 512);
        RADIUS_STEP = b.comment("Blocks added to the radius per purchased expansion.").defineInRange("radiusStep", 4, 1, 128);
        MAX_RADIUS = b.comment("Largest radius any one Claim Stone can be expanded to.").defineInRange("maxRadius", 20, 1, 1024);
        MAX_STONES_PER_CLAIM = b.comment("Most Claim Stones one connected claim may contain.").defineInRange("maxStonesPerClaim", 16, 1, 1000);
        MIN_GAP = b.comment("Claims must stay at least this many blocks apart, edge to edge (48 = 3 chunks).",
                        "Applies to new stones and expansions; claims that already break it are left alone.")
                .defineInRange("minGapBlocks", 48, 0, 4096);
        b.pop().push("cost");
        UPGRADE_BASE_COST = b.comment("Cost in spurs of a stone's first radius expansion. Its n-th expansion costs baseCost * n.",
                        "Reference: 1 cog = 64 spurs, 1 crown = 512 spurs.")
                .defineInRange("upgradeBaseCost", 64, 0, Integer.MAX_VALUE);
        b.pop().push("siege");
        SIEGE_RANGE = b.comment("A Siege Engine must be within this many blocks of the edge of the stone it attacks (and outside every claim).")
                .defineInRange("engineRange", 24, 1, 256);
        SIEGE_BASE_COST = b.comment("Coins (spurs) to start one attack on an unexpanded stone. Each expansion of the target adds the same again.")
                .defineInRange("attackBaseCost", 256, 0, Integer.MAX_VALUE);
        SIEGE_BASE_SECONDS = b.comment("Seconds one attack on an unexpanded stone takes. Each expansion of the target adds half again.")
                .defineInRange("attackBaseSeconds", 300, 10, 86400);
        SIEGE_BASE_RPM = b.comment("Rotation speed (RPM) the engine needs against an unexpanded stone.")
                .defineInRange("attackBaseRpm", 32, 1, 256);
        SIEGE_RPM_PER_EXPANSION = b.comment("Extra RPM needed per expansion of the target stone (capped at 256).")
                .defineInRange("attackRpmPerExpansion", 16, 0, 256);
        SIEGE_STRESS_PER_RPM = b.comment("Stress impact (SU per RPM) of a running engine against an unexpanded stone. Each expansion adds half again.")
                .defineInRange("attackStressPerRpm", 8, 0, 1024);
        HITS_TO_DISABLE = b.comment("Successful attacks needed to disable a stone.").defineInRange("hitsToDisable", 3, 1, 100);
        HIT_DECAY_HOURS = b.comment("Real-time hours for one hit on a (not disabled) stone to wear off. 0 = never.")
                .defineInRange("hitDecayHours", 24, 0, 8760);
        REPAIR_BASE_COST = b.comment("Coins (spurs) for members to repair a disabled unexpanded stone. Each expansion adds the same again.")
                .defineInRange("repairBaseCost", 512, 0, Integer.MAX_VALUE);
        DISABLED_BREAK_HOURS = b.comment("Real-time hours a disabled Claim Stone waits for repair before it breaks for good.")
                .defineInRange("disabledBreakHours", 24, 1, 720);
        RECONNECT_GRACE = b.comment("If every defender goes offline during an attack, it pauses for up to this many seconds (in total, per attack)",
                        "while they reconnect. After that it carries on without them. 0 = never pause.")
                .defineInRange("reconnectGraceSeconds", 120, 0, 3600);
        WARRANT_WARNING = b.comment("Seconds of warning defenders get before a siege warrant's attack starts.")
                .defineInRange("warrantWarningSeconds", 60, 5, 600);
        WARRANT_EXPIRY_HOURS = b.comment("Real-time hours a siege warrant waits for a defender to come online before it lapses (coins refunded).")
                .defineInRange("warrantExpiryHours", 24, 1, 720);
        b.pop().push("mail");
        MAIL_MAX_MESSAGES = b.comment("Most messages one claim's mailbox can hold.").defineInRange("maxMessages", 64, 1, 1000);
        MAIL_MAX_FROM_OUTSIDER = b.comment("Most messages one non-member can have waiting in the same claim's mailbox.")
                .defineInRange("maxFromOutsider", 3, 1, 100);
        MAIL_MAX_LENGTH = b.comment("Longest message body, in characters.").defineInRange("maxLength", 400, 16, 2000);
        MAIL_POSTAGE = b.comment("Coins (spurs) a non-member pays to leave a message. 0 = free.")
                .defineInRange("outsiderPostage", 0, 0, Integer.MAX_VALUE);
        b.pop().push("display");
        BORDER_SECONDS = b.comment("Longest time (seconds) an owner can set for the 'Show border' particles. New claims use 5.")
                .defineInRange("maxBorderSeconds", 20, 1, 300);
        b.pop().push("protection");
        OPS_BYPASS = b.comment("Operators (permission level 2+) may use /claims bypass to ignore claims. Bypass is off until they",
                "switch it on and resets when they log out, so operators can otherwise play (and siege) normally.").define("opsBypass", true);
        PROTECT_ANIMALS = b.comment("Default for new claims: non-members can't hurt passive mobs inside them.",
                "Each claim's owner can change it in the claim's Settings tab.").define("protectAnimals", true);
        BLOCK_EXPLOSIONS = b.comment("Explosions (creepers, TNT, ...) can't destroy claimed blocks.").define("blockExplosions", true);
        USABLE_BLOCKS = b.comment("Blocks anyone may right-click inside any claim (block ids or #tags), whatever the claim's settings.",
                        "Doors, trapdoors, fence gates, buttons and levers needn't be listed: each claim's Doors & switches setting covers them.")
                .defineListAllowEmpty("usableBlocks", List.of("creatorium_exchange:exchange_terminal", "creatorium_claims:claim_stone"),
                        () -> "", o -> o instanceof String);
        b.pop();
        SPEC = b.build();
    }

    private ClaimsConfig() {}
}
