package com.logicblock;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Glittering redstone dust: a magical conductor. It carries a signal like dust but always
 * glows - brightness 10 at rest, 14 when it carries full strength. The brewing stand turns
 * it together with a strong healing potion into a liquid crystal bottle.
 */
public class GlitteringRedstoneBlock extends Block {
    public static final IntegerProperty POWER = BlockStateProperties.POWER;
    private static final VoxelShape SHAPE = box(0.0F, 0.0F, 0.0F, 16.0F, 0.25F, 16.0F);

    /**
     * Vanilla's own dust colours, recomputed rather than reached for, so a glittering line and a redstone line
     * throw the same red puffs and only the glow tells them apart.
     */
    private static final Vec3[] COLORS = Util.make(new Vec3[16], colours -> {
        for (int level = 0; level <= 15; level++) {
            float ratio = (float) level / 15.0F;
            float red = ratio * 0.6F + (ratio > 0.0F ? 0.4F : 0.3F);
            float green = Mth.clamp(ratio * ratio * 0.7F - 0.5F, 0.0F, 1.0F);
            float blue = Mth.clamp(ratio * ratio * 0.6F - 0.7F, 0.0F, 1.0F);
            colours[level] = new Vec3(red, green, blue);
        }
    });

    public GlitteringRedstoneBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(POWER, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWER);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return state.getValue(POWER) > 0;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        // Conducts to every neighbour except the block it rests on.
        return direction == Direction.DOWN ? 0 : state.getValue(POWER);
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        // Glittering dust only powers weakly, so a chain of it loses one point per block.
        return 0;
    }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(POWER) >= 15 ? 14 : 10;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        if (!level.isClientSide && !state.is(oldState.getBlock())) {
            level.scheduleTick(pos, this, 2);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbourBlock,
            BlockPos neighbourPos, boolean moving) {
        if (!level.isClientSide) {
            level.scheduleTick(pos, this, 2);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        int strongest = 0;
        for (Direction direction : Direction.values()) {
            BlockPos source = pos.relative(direction);
            int incoming = level.getSignal(source, direction);
            if (incoming <= 0) {
                continue;
            }
            // Real sources drive the dust at full strength; dust chains lose one point per block.
            boolean fromDust = level.getBlockState(source).is(this);
            strongest = Math.max(strongest, fromDust ? incoming - 1 : incoming);
        }
        strongest = Math.max(0, Math.min(15, strongest));

        if (state.getValue(POWER) != strongest) {
            level.setBlock(pos, state.setValue(POWER, strongest), Block.UPDATE_ALL);
        }
    }

    /**
     * Called periodically client side. The dust puffs are what ordinary redstone wire already throws, coloured
     * by the strength of the line; the glow is the tell that this dust is magical, and it shows even at zero,
     * because the stuff never goes fully dark.
     */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int power = state.getValue(POWER);
        Vec3 colour = COLORS[power];
        // Vanilla throws its dust puffs only from a powered line, and so do we: the sparkle that never stops
        // was the tell that this block ignored the strength it carries.
        int puffs = power == 0 ? 0 : 1 + random.nextInt(3);
        for (int puff = 0; puff < puffs; puff++) {
            level.addParticle(new DustParticleOptions(colour.toVector3f(), 1.0F),
                    pos.getX() + random.nextFloat(), pos.getY() + 0.25F + random.nextFloat() * 0.1F,
                    pos.getZ() + random.nextFloat(), 0.0, 0.0, 0.0);
        }
        if (random.nextInt(4) == 0) {
            level.addParticle(ParticleTypes.GLOW,
                    pos.getX() + random.nextFloat(), pos.getY() + 0.3F + random.nextFloat() * 0.2F,
                    pos.getZ() + random.nextFloat(), 0.0, 0.005, 0.0);
        }
    }
}
