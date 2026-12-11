package com.logicblock;

import com.mojang.serialization.MapCodec;

import java.util.Map;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * The screen block: a panel two pixels thick that points somewhere.
 *
 * <p>The direction lives in the block state, not only on the block entity, because that is the only thing the
 * model can read: with the facing on the entity alone, the picture turned to the way the player aimed it while
 * the plate stayed nailed to the north side of the block, so every screen looked sideways. The entity keeps a
 * copy of it, which is what the wrench cycles and the renderer asks for.
 */
public class ScreenBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    /** The panel occupies the two pixels nearest the face it looks out of. */
    private static final Map<Direction, VoxelShape> SHAPES = Util.make(() -> {
        Map<Direction, VoxelShape> byFace = new java.util.EnumMap<>(Direction.class);
        byFace.put(Direction.NORTH, box(0, 0, 0, 16, 16, 2));
        byFace.put(Direction.SOUTH, box(0, 0, 14, 16, 16, 16));
        byFace.put(Direction.WEST, box(0, 0, 0, 2, 16, 16));
        byFace.put(Direction.EAST, box(14, 0, 0, 16, 16, 16));
        byFace.put(Direction.UP, box(0, 14, 0, 16, 16, 16));
        byFace.put(Direction.DOWN, box(0, 0, 0, 16, 2, 16));
        return byFace;
    });

    public ScreenBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block,
            BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // The panel looks the way the player is looking, like a torch or a furnace.
        return this.defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape shape = SHAPES.get(state.getValue(FACING));
        return shape == null ? Shapes.block() : shape;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return simpleCodec(ScreenBlock::new);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ScreenBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (tickLevel, pos, tickState, blockEntity) -> {
            if (blockEntity instanceof ScreenBlockEntity screen) {
                ScreenBlockEntity.serverTick(tickLevel, pos, tickState, screen);
            }
        };
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        // A comparater reading the back of the panel can tell whether anything is displayed.
        return level.getBlockEntity(pos) instanceof ScreenBlockEntity screen && screen.isLit() ? 15 : 0;
    }
}
