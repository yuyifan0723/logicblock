package com.logicblock;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.UUID;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
public class OutputControllerBlockEntity extends ControllerBlockEntity implements Clocked {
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
    private final ClockLine clockLine = new ClockLine();
    private final List<BlockPos> screens = new ArrayList<>();
    private long framesPushed;

    /**
     * The resource side: what the panels may read, found by walking the wide bus. A disk is only ever
     * offered as a page, memory and registers as an address range, because a disk is a file cabinet and
     * not video RAM.
     */
    private static final int MAX_SOURCES = 32;
    private static final int MAX_PAGES_PER_DISK = 16;

    private List<ResourceSource> available = List.of();
    @Nullable
    private ResourceSource boundSource;
    private MediaFormat.Parsed media = MediaFormat.detect(null);
    private boolean mediaStale;
    /** The operator's say so over the guess, plus how text bytes become characters. */
    @Nullable
    private MediaFormat.Kind kindOverride;
    @Nullable
    private Framebuffer.Format pixelOverride;
    private boolean textUtf8 = true;
    private long frameIndex;
    private long scanCount;

    /**
     * The face this manager takes its refresh clock from, or null when no clock line is plugged in. The panel
     * still has its own refresh cadence for the frames it pushes, but the decision to step comes from here.
     */
    @javax.annotation.Nullable
    private net.minecraft.core.Direction clockFace;

    @Override
    @javax.annotation.Nullable
    public net.minecraft.core.Direction clockFace() {
        return clockFace;
    }

    @Override
    public boolean isClockFace(net.minecraft.core.Direction face) {
        return clockFace == face;
    }

    @Override
    public void setClockFace(@javax.annotation.Nullable net.minecraft.core.Direction face) {
        this.clockFace = face;
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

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
        boolean clocked = clockFace() != null;
        boolean due = clocked
                ? clockLine.step(level, worldPosition, clockFace())
                : --refreshCountdown <= 0;
        if ((boundSource != null || !segments.isEmpty()) && due) {
            refreshCountdown = Math.max(1, refreshTicks);
            MediaFormat.Parsed playing = effectiveMedia();
            if (playing.kind() == MediaFormat.Kind.VIDEO && playing.frames() > 1) {
                frameIndex = (frameIndex + 1) % playing.frames();
            }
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
        byte[] stream = boundSource == null ? null : readSourceBytes(level, boundSource);
        if (stream != null && mediaStale) {
            media = MediaFormat.detect(stream);
            mediaStale = false;
        }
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
            byte[] tile = stream == null
                    ? Framebuffer.tile(segments, format, frameBase, tilesWide, tileX, tileY,
                            textScale, textColour)
                    : Framebuffer.tileOf(stream, effectiveMedia(), frameIndex, tilesWide, tilesHigh,
                            tileX, tileY, textScale, textColour, textUtf8);
            screen.pushTile(tile);
        }
        framesPushed++;
        setChanged();
    }

    /**
     * Walk the wide bus and list what may be displayed. This is deliberately done when the panel is
     * opened rather than every tick: the discovery itself is a cable flood fill, and the answer only
     * changes when somebody rewires.
     */
    public int scanResources(Level level) {
        scanCount++;
        List<ResourceSource> found = new ArrayList<>();
        if (level instanceof ServerLevel server) {
            for (StorageBus.DeviceRef device : StorageBus.devices(server, worldPosition)) {
                if (device.kind() == Segment.KIND_DISK) {
                    int pages = (int) Math.max(1L, Math.min((long) MAX_PAGES_PER_DISK,
                            Math.max(1L, device.sizeBytes() / DiskStore.PAGE_SIZE)));
                    for (int page = 0; page < pages && found.size() < MAX_SOURCES; page++) {
                        found.add(ResourceSource.diskPage(device.id(), page));
                    }
                    continue;
                }
                long span = Math.min(Math.max(1L, device.sizeBytes()), (long) ResourceSource.MAX_RANGE);
                found.add(ResourceSource.range(ResourceSource.KIND_MEMORY, device.id(), 0L, span,
                        ResourceSource.ORDER_LITTLE));
                if (found.size() >= MAX_SOURCES) {
                    break;
                }
            }
        }
        // A register touching this block is the common video memory case, and it answers from the
        // block rather than from a file, so its identity is derived from where it stands.
        for (Direction direction : Direction.values()) {
            if (found.size() >= MAX_SOURCES) {
                break;
            }
            BlockEntity neighbour = level.getBlockEntity(worldPosition.relative(direction));
            if (neighbour instanceof ShiftRegisterBlockEntity register) {
                found.add(ResourceSource.range(ResourceSource.KIND_REGISTER,
                        machineIdentity(register.getBlockPos()), 0L, register.storageBytes().length,
                        ResourceSource.ORDER_LITTLE));
            } else if (neighbour instanceof TerminalBlockEntity terminal
                    && terminal.uploadId() != null && terminal.uploadBytes() > 0L) {
                // The other input source the design names: a file the operator chose to keep.
                found.add(ResourceSource.upload(machineIdentity(terminal.getBlockPos()),
                        terminal.uploadBytes()));
            }
        }
        available = List.copyOf(found);
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        return available.size();
    }

    /**
     * Point the wall at one of the scanned sources. The first read doubles as the media check, which
     * is why a bind needs no separate format dropdown: a tagged stream says what it is.
     */
    public boolean bindSource(@Nullable ResourceSource source) {
        byte[] sample = source == null || level == null ? null : readSourceBytes(level, source);
        if (sample == null || sample.length == 0) {
            media = MediaFormat.detect(null);
            return false;
        }
        boundSource = source;
        media = MediaFormat.detect(sample);
        mediaStale = false;
        if (media.tagged()) {
            tilesWide = Math.max(1, media.tilesWide());
            tilesHigh = Math.max(1, media.tilesHigh());
        }
        frameIndex = 0;
        refreshCountdown = 0;
        setChanged();
        return true;
    }

    public void clearSource() {
        bindSource(null);
        boundSource = null;
    }

    /** Bytes behind a source, in the order the source declared. */
    @Nullable
    private byte[] readSourceBytes(Level level, ResourceSource source) {
        ShiftRegisterBlockEntity register = null;
        TerminalBlockEntity terminal = null;
        if (source.kind() == ResourceSource.KIND_REGISTER) {
            register = neighbourOfType(level, source.deviceId(), ShiftRegisterBlockEntity.class);
        } else if (source.isUpload()) {
            terminal = neighbourOfType(level, source.deviceId(), TerminalBlockEntity.class);
        }
        return source.ordered(source.read(register, terminal));
    }

    /** The machine of this type answering {@code identity}, if one is still touching this block. */
    @Nullable
    private <T extends BlockEntity> T neighbourOfType(Level level, UUID identity, Class<T> type) {
        for (Direction direction : Direction.values()) {
            BlockEntity neighbour = level.getBlockEntity(worldPosition.relative(direction));
            if (type.isInstance(neighbour) && identity.equals(machineIdentity(neighbour.getBlockPos()))) {
                return type.cast(neighbour);
            }
        }
        return null;
    }

    private static UUID machineIdentity(BlockPos pos) {
        return UUID.nameUUIDFromBytes(("machine:" + pos.asLong())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public List<ResourceSource> availableSources() {
        return available;
    }

    @Nullable
    public ResourceSource boundSource() {
        return boundSource;
    }

    /**
     * Bind a source a player picked. Only what the last scan actually found is accepted, and a range
     * has to sit inside the window that scan advertised, so a hand written packet cannot reach a drive
     * in somebody else's base.
     */
    public boolean bindResource(ResourceSource requested) {
        if (requested == null || !offers(requested)) {
            return false;
        }
        ResourceSource clamped = requested.isDisk()
                ? ResourceSource.diskPage(requested.deviceId(), requested.page())
                : ResourceSource.range(requested.kind(), requested.deviceId(), requested.start(),
                        requested.end(), requested.order());
        return bindSource(clamped);
    }

    /** Whether this controller is willing to read that region, which is a question about the scan. */
    public boolean offers(ResourceSource candidate) {
        if (candidate == null) {
            return false;
        }
        for (ResourceSource source : available) {
            if (source.kind() != candidate.kind() || !source.deviceId().equals(candidate.deviceId())) {
                continue;
            }
            if (source.isDisk()) {
                if (source.page() == candidate.page()) {
                    return true;
                }
            } else if (candidate.start() >= source.start() && candidate.end() <= source.end()) {
                return true;
            }
        }
        return false;
    }

    /** A hex window of a source, for the picker. At most one hex page, and only if it is offered. */
    public byte[] peek(ResourceSource source, long from) {
        if (!offers(source) || level == null) {
            return new byte[0];
        }
        byte[] all = readSourceBytes(level, source);
        if (all == null || all.length == 0) {
            return new byte[0];
        }
        int start = (int) Math.max(0L, Math.min(from, all.length));
        int length = Math.min(HexView.PAGE_BYTES, all.length - start);
        byte[] out = new byte[length];
        System.arraycopy(all, start, out, 0, length);
        return out;
    }

    /** A line longer than this is a binary region rather than a message, so it is cut. */
    private static final int MAX_LINE_CHARS = 64;

    public MediaFormat.Kind mediaKind() {
        return media.kind();
    }

    /**
     * The decoded text of whatever is bound, as plain lines. The wall paints these through the frame
     * buffer; an external display block - Create's linker, say - wants the same characters without a
     * framebuffer in the way, so the reading lives here where the encoding switch already applies.
     * Anything that is not text answers with nothing, because a picture shown as letters is noise.
     */
    public java.util.List<String> decodedLines(Level level, int maxLines) {
        if (boundSource == null || effectiveMedia().kind() != MediaFormat.Kind.TEXT) {
            return java.util.List.of();
        }
        byte[] raw = readSourceBytes(level, boundSource);
        if (raw == null || raw.length == 0) {
            return java.util.List.of();
        }
        int stop = 0;
        while (stop < raw.length && raw[stop] != 0) {
            stop++;
        }
        byte[] used = java.util.Arrays.copyOf(raw, stop);
        String text = new String(used, textUtf8
                ? java.nio.charset.StandardCharsets.UTF_8
                : java.nio.charset.StandardCharsets.ISO_8859_1);
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String line : text.split("\n")) {
            String trimmed = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            if (!trimmed.isBlank()) {
                lines.add(trimmed.length() > MAX_LINE_CHARS
                        ? trimmed.substring(0, MAX_LINE_CHARS)
                        : trimmed);
            }
            if (lines.size() >= Math.max(1, maxLines)) {
                break;
            }
        }
        return java.util.List.copyOf(lines);
    }

    /** What the wall is actually being drawn as, which is the override if there is one. */
    public MediaFormat.Parsed effectiveMedia() {
        MediaFormat.Parsed chosen = media.asKind(kindOverride);
        if (pixelOverride == null || chosen.kind() == MediaFormat.Kind.TEXT) {
            return chosen;
        }
        return new MediaFormat.Parsed(chosen.kind(), chosen.tilesWide(), chosen.tilesHigh(),
                chosen.frames(), chosen.frameStride(), chosen.tagged(), pixelOverride);
    }

    /**
     * Step how a picture is read: detected, then true colour, then indexed. An untagged RGB565 frame is
     * indistinguishable from indexed data by looking at it, so without this switch a cluster that packed
     * two bytes per pixel could never be shown, and the design asks the manager to choose the format.
     */
    public Framebuffer.Format cyclePixelFormat() {
        if (pixelOverride == null) {
            pixelOverride = Framebuffer.Format.RGB565;
        } else if (pixelOverride == Framebuffer.Format.RGB565) {
            pixelOverride = Framebuffer.Format.INDEX4;
        } else {
            pixelOverride = null;
        }
        refreshCountdown = 0;
        setChanged();
        return pixelOverride;
    }

    @Nullable
    public Framebuffer.Format pixelFormat() {
        return pixelOverride;
    }

    public MediaFormat.Kind shownKind() {
        return effectiveMedia().kind();
    }

    @Nullable
    public MediaFormat.Kind kindOverride() {
        return kindOverride;
    }

    /** auto, text, picture, video: the choice the output manager is supposed to offer. */
    public MediaFormat.Kind cycleKind() {
        kindOverride = switch (kindOverride == null ? MediaFormat.Kind.UNKNOWN : kindOverride) {
            case TEXT -> MediaFormat.Kind.IMAGE;
            case IMAGE -> MediaFormat.Kind.VIDEO;
            case VIDEO -> null;
            default -> MediaFormat.Kind.TEXT;
        };
        frameIndex = 0;
        refreshCountdown = 0;
        setChanged();
        return kindOverride;
    }

    public boolean textUtf8() {
        return textUtf8;
    }

    /** Two byte modes only, because those are the two the panel can actually draw. */
    public boolean toggleTextEncoding() {
        textUtf8 = !textUtf8;
        refreshCountdown = 0;
        setChanged();
        return textUtf8;
    }

    public MediaFormat.Parsed media() {
        return media;
    }

    public long frameIndex() {
        return frameIndex;
    }

    public long scanCount() {
        return scanCount;
    }

    /** A short line for the panel: what is bound, what it turned out to be, and which frame. */
    public String sourceSummary() {
        if (boundSource == null) {
            return "none";
        }
        return boundSource.label() + " " + media.kind()
                + (media.frames() > 1 ? " frame " + (frameIndex % media.frames()) + "/" + media.frames() : "");
    }

    /** Attach the panels this controller should drive, nearest first, and no more than the wall holds. */
    public int attachScreens() {
        screens.clear();
        bindNearest(target -> withinRadius(target) && isScreen(target));
        List<BlockPos> candidates = new ArrayList<>();
        for (int dx = -(int) RANGE; dx <= (int) RANGE; dx++) {
            for (int dy = -(int) RANGE; dy <= (int) RANGE; dy++) {
                for (int dz = -(int) RANGE; dz <= (int) RANGE; dz++) {
                    BlockPos probe = worldPosition.offset(dx, dy, dz);
                    // The binding radius is Euclidean, as the design says. A cube of ten would reach
                    // seventeen blocks along a diagonal and claim a wall that belongs to another controller.
                    if (withinRadius(probe) && isScreen(probe)) {
                        candidates.add(probe);
                    }
                }
            }
        }
        // Distance order matters twice over: the wall takes only as many panels as it has tiles, and a
        // panel further away than that belongs to somebody else's controller rather than to this one.
        candidates.sort(java.util.Comparator.comparingDouble(this::worldDistance)
                .thenComparing(pos -> pos.getX())
                .thenComparing(pos -> pos.getZ()));
        int slots = Math.max(1, tilesWide) * Math.max(1, tilesHigh);
        for (BlockPos panel : candidates) {
            if (screens.size() >= Math.min(MAX_SCREENS, slots)) {
                break;
            }
            screens.add(panel);
        }
        setChanged();
        return screens.size();
    }

    private double worldDistance(BlockPos pos) {
        return worldPosition.distSqr(pos);
    }

    private boolean isScreen(BlockPos pos) {
        return level != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof ScreenBlockEntity;
    }

    /** Ten blocks, measured the way the design says: straight line, not a box. */
    public boolean withinRadius(BlockPos pos) {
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
        boundSource = null;
        screens.clear();
    }

    public boolean hasDisplay() {
        return !segments.isEmpty() || boundSource != null;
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
        ClockFaceTag.write(tag, clockFace);
        tag.putLong("FramesPushed", framesPushed);
        tag.putString("Source", boundSource == null ? "" : boundSource.describe());
        tag.putString("MediaKind", kindOverride == null ? "" : kindOverride.name());
        tag.putString("PixelKind", pixelOverride == null ? "" : pixelOverride.name());
        tag.putBoolean("TextUtf8", textUtf8);
        tag.putLong("FrameIndex", frameIndex);
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (Segment segment : segments) {
            list.add(net.minecraft.nbt.StringTag.valueOf(segment.toString()));
        }
        tag.put("DisplaySegments", list);
        net.minecraft.nbt.ListTag windows = new net.minecraft.nbt.ListTag();
        for (ResourceSource source : available) {
            windows.add(net.minecraft.nbt.StringTag.valueOf(source.describe()));
        }
        tag.put("Sources", windows);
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
        clockFace = ClockFaceTag.read(tag);
        framesPushed = tag.getLong("FramesPushed");
        String source = tag.getString("Source");
        boundSource = source.isEmpty() ? null : ResourceSource.parse(source);
        mediaStale = boundSource != null;
        String pixels = tag.getString("PixelKind");
        pixelOverride = switch (pixels) {
            case "RGB565" -> Framebuffer.Format.RGB565;
            case "INDEX4" -> Framebuffer.Format.INDEX4;
            default -> null;
        };
        String kind = tag.getString("MediaKind");
        kindOverride = switch (kind) {
            case "TEXT" -> MediaFormat.Kind.TEXT;
            case "IMAGE" -> MediaFormat.Kind.IMAGE;
            case "VIDEO" -> MediaFormat.Kind.VIDEO;
            default -> null;
        };
        textUtf8 = !tag.contains("TextUtf8") || tag.getBoolean("TextUtf8");
        media = MediaFormat.detect(null);
        frameIndex = Math.max(0L, tag.getLong("FrameIndex"));
        List<Segment> parsed = new ArrayList<>();
        for (net.minecraft.nbt.Tag raw : tag.getList("DisplaySegments", net.minecraft.nbt.Tag.TAG_STRING)) {
            Segment segment = SegmentStore.parse(((net.minecraft.nbt.StringTag) raw).getAsString());
            if (segment != null) {
                parsed.add(segment);
            }
        }
        segments = List.copyOf(parsed);
        List<ResourceSource> windows = new ArrayList<>();
        for (net.minecraft.nbt.Tag raw : tag.getList("Sources", net.minecraft.nbt.Tag.TAG_STRING)) {
            ResourceSource window = ResourceSource.parse(((net.minecraft.nbt.StringTag) raw).getAsString());
            if (window != null) {
                windows.add(window);
            }
        }
        available = List.copyOf(windows);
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
