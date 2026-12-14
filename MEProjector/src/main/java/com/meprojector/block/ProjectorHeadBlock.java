package com.meprojector.block;

import static com.meprojector.block.MeProjectorBlock.ACTIVE;
import static com.meprojector.block.MeProjectorBlock.FACING;
import static com.meprojector.block.MeProjectorBlock.SCREEN;
import static com.meprojector.block.MeProjectorBlock.boxAlong;

import com.meprojector.init.ModBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ProjectorHeadBlock extends Block {
    private static final VoxelShape[] SHAPES = new VoxelShape[Direction.values().length];

    static {
        for (Direction facing : Direction.values()) {
            SHAPES[facing.ordinal()] = Shapes.or(boxAlong(facing, 0, 0, 0, 16, 14, 16),
                    boxAlong(facing, 1, 14, 1, 15, 14.5, 15), boxAlong(facing, 3, 14.5, 3, 13, 16, 13),
                    boxAlong(facing, 1, 14.5, 1, 3, 15.5, 3), boxAlong(facing, 13, 14.5, 1, 15, 15.5, 3),
                    boxAlong(facing, 1, 14.5, 13, 3, 15.5, 15), boxAlong(facing, 13, 14.5, 13, 15, 15.5, 15));
        }
    }

    public ProjectorHeadBlock() {
        // 机头被拆除时由邻居更新触发底座的掉落，避免第二份设备和网络节点。
        super(MeProjectorBlock.projectorProperties().noLootTable());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SCREEN, ACTIVE);
    }

    private static boolean isBase(BlockState base, Direction facing) {
        return base.is(ModBlocks.ME_PROJECTOR.get()) && base.getValue(FACING) == facing;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor, LevelAccessor level,
            BlockPos pos, BlockPos neighborPos) {
        Direction facing = state.getValue(FACING);
        if (side != facing.getOpposite()) return state;
        if (!isBase(neighbor, facing)) return Blocks.AIR.defaultBlockState();
        return state.setValue(ACTIVE, neighbor.getValue(ACTIVE)).setValue(SCREEN, neighbor.getValue(SCREEN));
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative()) {
            Direction facing = state.getValue(FACING);
            BlockPos base = pos.relative(facing.getOpposite());
            if (isBase(level.getBlockState(base), facing)) {
                level.setBlock(base, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(ModBlocks.ME_PROJECTOR_ITEM.get());
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(FACING).ordinal()];
    }
}
