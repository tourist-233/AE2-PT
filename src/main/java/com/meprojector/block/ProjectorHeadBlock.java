package com.meprojector.block;

import static com.meprojector.block.MeProjectorBlock.ACTIVE;
import static com.meprojector.block.MeProjectorBlock.FACING;
import static com.meprojector.block.MeProjectorBlock.SCREEN;

import com.meprojector.init.ModBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ProjectorHeadBlock extends Block {
    public ProjectorHeadBlock() {
        // 仅作为上方全息终端的占位方块：外观和碰撞都不再由静态模型提供。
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
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }
}
