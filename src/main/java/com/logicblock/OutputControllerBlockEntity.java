package com.logicblock;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Output controller: pulls the sixty four bit word a bound machine drives and re-emits it on every
 * face except the one pointing back at the source. It is the far end of a bus that cannot be
 * routed through a wall, and because it only reads, several controllers can share one source.
 */
public class OutputControllerBlockEntity extends ControllerBlockEntity {
    public static final int BUS_BITS = 64;
    public static final int MAX_SCREENS = 16;

    private BigInteger word = BigInteger.ZERO;

    /** The display side: this controller owns the segment list and hands each panel its slice. */
    private List<Segment> segments = List.of();
    private Framebuffer.Format format = Framebuffer.Format.INDEX4;
    private long frameBase;
    private int tilesWide = 1;
    private int tilesHigh = 1;
    private int textScale = 1;
    private int textColour = 15;
    private int refreshTicks = 4;
    private int refreshCountdown;
    private final List<BlockPos> screens = new ArrayList<>();
    private long framesPushed;

    public OutputControllerBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.OUTPUT_CONTROLLER_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
            OutputControllerBlockEntity controller) {
        controller.tick(level);
    }

    private void tick(Level level) {
        if (!isBound() && !isScanning()) {
            requestScan(target -> level.getBlockEntity(target) != null);
        }
        // A controller driving a wall pulls from shared storage rather than from a cable.
        if (!segments.isEmpty() && --refreshCountdown <= 0) {
            refreshCountdown = Math.max(1, refreshTicks);
            pushFrames(level);
        }
        BigInteger read = readSource(level);
        if (!read.equals(word)) {
            word = read;
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            CableNetwork.bump(level);
        }
    }

    private BigInteger readSource(Level level) {
        Direction towards = towardsBound();
        if (bound == null || towards == null) {
            return BigInteger.ZERO;
        }
        BlockEntity source = level.getBlockEntity(bound);
        BigInteger pushed = CableNetwork.valueFrom(source, towards.getOpposite().ordinal(), BUS_BITS);
        if (pushed != null) {
            return pushed;
        }
        // Nothing bus capable is there, so fall back to plain redstone from that block.
        int power = Math.max(level.getSignal(bound, towards.getOpposite()),
                level.getDirectSignal(bound, towards.getOpposite()));
        return BigInteger.valueOf(power);
    }

    /**
     * Materialise the wall and hand each bound panel its own slice. Panels keep their bus input,
     * so a controller that stops pushing simply leaves whatever the wiring was doing in place.
     */
    public void pushFrames(Level level) {
        for (BlockPos panel : screens) {
            if (!(level.getBlockEntity(panel) instanceof ScreenBlockEntity screen)) {
                continue;
            }
            int index = screens.indexOf(panel);
            int tileX = index % Math.max(1, tilesWide);
            int tileY = index / Math.max(1, tilesWide);
            if (tileY >= Math.max(1, tilesHigh)) {
                continue;
            }
            byte[] tile = Framebuffer.tile(segments, format, frameBase, tilesWide, tileX, tileY,
                    textScale, textColour);
            screen.pushTile(tile);
        }
        framesPushed++;
        setChanged();
    }

    /** Attach the panels this controller should drive, nearest first, within the bind range. */
    public int attachScreens() {
        screens.clear();
        bindNearest(target -> targetDistance(target) && isScreen(target));
        // The search stops at the first match, so walk the box deliberately to fill the wall.
        for (int dx = -(int) RANGE; dx <= (int) RANGE; dx++) {
            for (int dy = -(int) RANGE; dy <= (int) RANGE; dy++) {
                for (int dz = -(int) RANGE; dz <= (int) RANGE; dz++) {
                    if (screens.size() >= MAX_SCREENS) {
                        return screens.size();
                    }
                    BlockPos probe = worldPosition.offset(dx, dy, dz);
                    if (isScreen(probe) && !screens.contains(probe)) {
                        screens.add(probe);
                    }
                }
            }
        }
        setChanged();
        return screens.size();
    }

    private boolean isScreen(BlockPos pos) {
        return level != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof ScreenBlockEntity;
    }

    private boolean targetDistance(BlockPos pos) {
        return worldPosition.distSqr(pos) <= RANGE * RANGE;
    }

    public void bindDisplay(List<Segment> list, Framebuffer.Format chosen, long base,
            int wide, int high, int scale, int colour, int everyTicks) {
        segments = SegmentStore.normalise(list);
        format = chosen == null ? Framebuffer.Format.INDEX4 : chosen;
        frameBase = Math.max(0L, base);
        tilesWide = Math.max(1, wide);
        tilesHigh = Math.max(1, high);
        textScale = Math.max(1, scale);
        textColour = ScreenPalette.normalize(colour);
        refreshTicks = Math.max(1, everyTicks);
        refreshCountdown = 0;
        setChanged();
    }

    public void clearDisplay() {
        bindDisplay(List.of(), Framebuffer.Format.INDEX4, 0L, 1, 1, 1, 15, refreshTicks);
        screens.clear();
    }

    public boolean hasDisplay() {
        return !segments.isEmpty();
    }

    public List<BlockPos> screens() {
        return List.copyOf(screens);
    }

    public Framebuffer.Format format() {
        return format;
    }

    public int tilesWide() {
        return tilesWide;
    }

    public int tilesHigh() {
        return tilesHigh;
    }

    public int textScale() {
        return textScale;
    }

    public int textColour() {
        return textColour;
    }

    public long framesPushed() {
        return framesPushed;
    }

    public List<Segment> segments() {
        return segments;
    }

    @Override
    protected void saveDisplay(net.minecraft.nbt.CompoundTag tag) {
        tag.putInt("TilesWide", tilesWide);
        tag.putInt("TilesHigh", tilesHigh);
        tag.putLong("FrameBase", frameBase);
        tag.putString("Format", format.name());
        tag.putInt("TextScale", textScale);
        tag.putInt("TextColour", textColour);
        tag.putInt("RefreshTicks", refreshTicks);
        tag.putLong("FramesPushed", framesPushed);
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Segment segment : segments) {
            list.add(net.minecraft.nbt.StringTag.valueOf(segment.toString()));
        }
        tag.put("DisplaySegments", list);
        int[] flattened = new int[screens.size() * 3];
        for (int index = 0; index < screens.size(); index++) {
            BlockPos panel = screens.get(index);
            flattened[index * 3] = panel.getX();
            flattened[index * 3 + 1] = panel.getY();
            flattened[index * 3 + 2] = panel.getZ();
        }
        tag.putIntArray("Panels", flattened);
    }

    @Override
    protected void loadDisplay(net.minecraft.nbt.CompoundTag tag) {
        tilesWide = Math.max(1, tag.getInt("TilesWide"));
        tilesHigh = Math.max(1, tag.getInt("TilesHigh"));
        frameBase = Math.max(0L, tag.getLong("FrameBase"));
        format = Framebuffer.Format.byName(tag.getString("Format"));
        textScale = Math.max(1, tag.getInt("TextScale"));
        textColour = tag.contains("TextColour") ? ScreenPalette.normalize(tag.getInt("TextColour")) : 15;
        refreshTicks = Math.max(1, tag.getInt("RefreshTicks"));
        framesPushed = tag.getLong("FramesPushed");
        List<Segment> parsed = new ArrayList<>();
        for (net.minecraft.nbt.Tag raw : tag.getList("DisplaySegments", net.minecraft.nbt.Tag.TAG_STRING)) {
            Segment segment = SegmentStore.parse(((net.minecraft.nbt.StringTag) raw).getAsString());
            if (segment != null) {
                parsed.add(segment);
            }
        }
        segments = List.copyOf(parsed);
        screens.clear();
        int[] flattened = tag.getIntArray("Panels");
        for (int index = 0; index + 2 < flattened.length; index += 3) {
            screens.add(new BlockPos(flattened[index], flattened[index + 1], flattened[index + 2]));
        }
    }

    public BigInteger outputWord() {
        return word;
    }

    /** Faces the source on its own side only, so the controller never feeds itself. */
    @Nullable
    public BigInteger emittedValueForFace(int face, int cableBits) {
        Direction towards = towardsBound();
        if (towards != null && face == towards.ordinal()) {
            return null;
        }
        int bits = Math.min(BUS_BITS, cableBits);
        return word.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE));
    }

    public int getFaceStrength(int face) {
        BigInteger value = emittedValueForFace(face, 4);
        return value == null ? 0 : value.intValue() & 15;
    }

    /** Test seam: binds and reads in one step, without waiting for a world tick. */
    public BigInteger debugPull(BlockPos target) {
        if (!bind(target)) {
            return BigInteger.ZERO;
        }
        word = level == null ? BigInteger.ZERO : readSource(level);
        return word;
    }
}
