package dev.curatorium.claims;

import net.minecraft.resources.ResourceLocation;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ClaimsRegistry {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CuratoriumClaims.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CuratoriumClaims.MOD_ID);

    public static final DeferredBlock<ClaimStoneBlock> CLAIM_STONE = BLOCKS.register("claim_stone",
            () -> new ClaimStoneBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                    .strength(5.0F, 3600000.0F).requiresCorrectToolForDrops().lightLevel(s -> 7).sound(SoundType.LODESTONE)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> CLAIM_STONE_ITEM = ITEMS.registerSimpleBlockItem(CLAIM_STONE);

    /**
     * What a Claim Stone becomes when sieged to 3 hits. It has no item and drops nothing, so a
     * disabled stone can't be broken and re-placed as a fresh one: repairing is the only way back.
     */
    public static final DeferredBlock<ClaimStoneBlock> DISABLED_CLAIM_STONE = BLOCKS.register("disabled_claim_stone",
            () -> new ClaimStoneBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED)
                    .strength(5.0F, 3600000.0F).requiresCorrectToolForDrops().lightLevel(s -> 2).sound(SoundType.LODESTONE)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));

    /** Either form of Claim Stone. */
    public static boolean isClaimStone(net.minecraft.world.level.block.state.BlockState state) {
        return state.getBlock() instanceof ClaimStoneBlock;
    }

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, CuratoriumClaims.MOD_ID);
    @SuppressWarnings("DataFlowIssue")
    public static final Supplier<BlockEntityType<ClaimStoneBlockEntity>> CLAIM_STONE_BE = BLOCK_ENTITIES.register("claim_stone",
            () -> BlockEntityType.Builder.of(ClaimStoneBlockEntity::new, CLAIM_STONE.get(), DISABLED_CLAIM_STONE.get()).build(null));

    public static final DeferredBlock<dev.curatorium.claims.siege.SiegeEngineBlock> SIEGE_ENGINE = BLOCKS.register("siege_engine",
            () -> new dev.curatorium.claims.siege.SiegeEngineBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL)
                    .strength(4.0F, 6.0F).requiresCorrectToolForDrops().sound(SoundType.NETHERITE_BLOCK).noOcclusion()));
    public static final DeferredItem<BlockItem> SIEGE_ENGINE_ITEM = ITEMS.registerSimpleBlockItem(SIEGE_ENGINE);
    @SuppressWarnings("DataFlowIssue")
    public static final Supplier<BlockEntityType<dev.curatorium.claims.siege.SiegeEngineBlockEntity>> SIEGE_ENGINE_BE =
            BLOCK_ENTITIES.register("siege_engine", () -> BlockEntityType.Builder.of(
                    (pos, state) -> new dev.curatorium.claims.siege.SiegeEngineBlockEntity(ClaimsRegistry.SIEGE_ENGINE_BE.get(), pos, state),
                    SIEGE_ENGINE.get()).build(null));

    static void register(IEventBus modBus) {
        aliasOldIds(BLOCKS);
        aliasOldIds(ITEMS);
        aliasOldIds(BLOCK_ENTITIES);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
    }

    /** Before 1.4.0 the mod ID was curatorium_claims; old worlds and items resolve to the new IDs. */
    private static void aliasOldIds(DeferredRegister<?> register) {
        for (var entry : register.getEntries()) {
            register.addAlias(ResourceLocation.fromNamespaceAndPath("curatorium_claims", entry.getId().getPath()), entry.getId());
        }
    }

    private ClaimsRegistry() {}
}
