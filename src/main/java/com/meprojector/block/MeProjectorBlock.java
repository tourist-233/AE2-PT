package com.meprojector.block;

import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.init.ModBlocks;

import appeng.api.util.AEColor;
import appeng.api.orientation.IOrientationStrategy;
import appeng.api.orientation.OrientationStrategies;
import appeng.block.AEBaseEntityBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class MeProjectorBlock extends AEBaseEntityBlock<MeProjectorBlockEntity> {
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final DirectionProperty SCREEN = DirectionProperty.create("screen", Direction.Plane.HORIZONTAL);
    /** 最近一条有色线缆的颜色；Fluix 透明线缆/未接入时保持默认的 Fluix 投影色。 */
    public static final EnumProperty<AEColor> CABLE_COLOR = EnumProperty.create("cable_color", AEColor.class);

    private static final VoxelShape[] SHAPES = new VoxelShape[Direction.values().length];

    static {
        for (Direction facing : Direction.values()) SHAPES[facing.ordinal()] = createShape(facing);
    }

    public MeProjectorBlock() {
        super(projectorProperties());
        registerDefaultState(defaultBlockState().setValue(ACTIVE, false).setValue(SCREEN, Direction.SOUTH)
                .setValue(CABLE_COLOR, AEColor.TRANSPARENT));
    }

    static BlockBehaviour.Properties projectorProperties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2.5f, 6.0f)
                .pushReaction(PushReaction.BLOCK).noOcclusion();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(ACTIVE, SCREEN, CABLE_COLOR);
    }

    @Override
    public IOrientationStrategy getOrientationStrategy() {
        // 扳手只会旋转一格，不能让底座单独转向另一台投影仪的机头。
        return OrientationStrategies.facingNoPlayerRotation();
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        Direction facing = state.getValue(FACING);
        if (facing.getAxis().isVertical()) state = state.setValue(SCREEN, context.getHorizontalDirection().getOpposite());
        Level level = context.getLevel();
        BlockPos head = context.getClickedPos().relative(facing);
        if (!level.isInWorldBounds(head) || !level.getWorldBorder().isWithinBounds(head)
                || !level.getBlockState(head).canBeReplaced(context)) return null;
        var player = context.getPlayer();
        if (player != null && (!level.mayInteract(player, head)
                || !player.mayUseItemAt(head, facing, context.getItemInHand()))) return null;
        var collision = player == null ? CollisionContext.empty() : CollisionContext.of(player);
        return level.isUnobstructed(headState(state), head, collision) ? state : null;
    }

    private static BlockState headState(BlockState base) {
        return ModBlocks.ME_PROJECTOR_HEAD.get().defaultBlockState().setValue(FACING, base.getValue(FACING))
                .setValue(SCREEN, base.getValue(SCREEN)).setValue(ACTIVE, base.getValue(ACTIVE));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        BlockPos head = pos.relative(state.getValue(FACING));
        if (!level.getBlockState(head).canBeReplaced() || !level.setBlock(head, headState(state), UPDATE_ALL)) {
            level.destroyBlock(pos, placer == null || !placer.hasInfiniteMaterials());
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor, LevelAccessor level,
            BlockPos pos, BlockPos neighborPos) {
        if (side == state.getValue(FACING) && (!neighbor.is(ModBlocks.ME_PROJECTOR_HEAD.get())
                || neighbor.getValue(FACING) != side)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, side, neighbor, level, pos, neighborPos);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(FACING).ordinal()];
    }

    private static VoxelShape createShape(Direction facing) {
        // 四个斜肩用上下两段十字形近似，不把空出的四角算入碰撞。
        return Shapes.or(boxAlong(facing, 5, 0, 5, 11, 1, 11),
                boxAlong(facing, 3.5, 1, 3.5, 12.5, 3.5, 12.5),
                boxAlong(facing, 5, 3.5, 5, 11, 7, 11),
                boxAlong(facing, 3.75, 3.5, 6, 12.25, 5, 10),
                boxAlong(facing, 6, 3.5, 3.75, 10, 5, 12.25),
                boxAlong(facing, 4.5, 5, 6, 11.5, 6.5, 10),
                boxAlong(facing, 6, 5, 4.5, 10, 6.5, 11.5),
                boxAlong(facing, 4.75, 7, 4.75, 11.25, 7.75, 11.25),
                boxAlong(facing, 5, 7.75, 5, 11, 9, 11));
    }

    static VoxelShape boxAlong(Direction facing, double x, double y, double z, double x2, double y2, double z2) {
        return switch (facing) {
            case UP -> Block.box(x, y, z, x2, y2, z2);
            case DOWN -> Block.box(x, 16 - y2, 16 - z2, x2, 16 - y, 16 - z);
            case NORTH -> Block.box(x, z, 16 - y2, x2, z2, 16 - y);
            case SOUTH -> Block.box(16 - x2, z, y, 16 - x, z2, y2);
            case WEST -> Block.box(16 - y2, z, 16 - x2, 16 - y, z2, 16 - x);
            case EAST -> Block.box(y, z, x, y2, z2, x2);
        };
    }
}
