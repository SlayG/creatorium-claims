package dev.curatorium.claims.siege;

import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import dev.curatorium.claims.ClaimsRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Placed outside a claim and driven by Create rotation through a shaft along its axis.
 * Right-click to see its target and start an attack.
 */
public class SiegeEngineBlock extends RotatedPillarKineticBlock implements IBE<SiegeEngineBlockEntity> {
    public SiegeEngineBlock(Properties props) {
        super(props);
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return face.getAxis() == state.getValue(AXIS);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(AXIS);
    }

    @Override
    public Class<SiegeEngineBlockEntity> getBlockEntityClass() {
        return SiegeEngineBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends SiegeEngineBlockEntity> getBlockEntityType() {
        return ClaimsRegistry.SIEGE_ENGINE_BE.get();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof SiegeEngineBlockEntity be) be.openFor(sp, true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
