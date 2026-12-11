package com.logicblock;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class CircuitBlockEntity extends BlockEntity {
    public static final int FACES = 6;

    private CircuitDef circuit = CircuitDef.blank("Circuit");
    private final int[] faceColors = {-1, -1, -1, -1, -1, -1};
    private final int[] inputs = new int[FACES];
    private final int[] outputs = new int[FACES];
    private Map<Integer, Map<String, int[]>> nodeValues = Map.of();

    public CircuitBlockEntity(BlockPos pos, BlockState state) {
        super(LogicBlockMod.CIRCUIT_BLOCK_ENTITY.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, CircuitBlockEntity blockEntity) {
        blockEntity.tick();
    }

    private void tick() {
        if (level == null || level.isClientSide) {
            return;
        }
        int changed = compute();
        if ((changed & Changed.OUTPUTS) != 0) {
            setChanged();
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            CableNetwork.bump(level);
        }
        if (changed != 0) {
            if ((changed & Changed.PERSIST) != 0) {
                setChanged();
            }
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static final class Changed {
        static final int NONE = 0;
        static final int INPUTS = 1;
        static final int OUTPUTS = 2;
        static final int PERSIST = 4;
    }

    private int compute() {
        int changed = Changed.NONE;

        int[] newInputs = new int[FACES];
        Map<Integer, int[]> nodeInputs = new HashMap<>();
        for (CircuitDef.Node node : circuit.nodes) {
            if (!"INPUT".equals(node.type)) {
                continue;
            }
            int color = CircuitColors.indexOf(node.color);
            int raw = 0;
            int cableValue = -1;
            if (color >= 0) {
                for (int face = 0; face < FACES; face++) {
                    if (faceColors[face] == color) {
                        Direction direction = Direction.values()[face];
                        BlockPos neighbourPos = worldPosition.relative(direction);
                        raw = Math.max(raw, level.getSignal(neighbourPos, direction));
                        if (level.getBlockEntity(neighbourPos) instanceof CableBlockEntity cable) {
                            int mask = CircuitSimulator.maskOf(node.bits);
                            cableValue = Math.max(cableValue, cable.getValue().intValue() & mask);
                        }
                    }
                }
                for (int face = 0; face < FACES; face++) {
                    if (faceColors[face] == color) {
                        newInputs[face] = cableValue >= 0
                                ? CircuitSimulator.valueToRaw(cableValue, node.bits)
                                : raw;
                    }
                }
            }
            nodeInputs.put(node.id, cableValue >= 0
                    ? CircuitSimulator.valueToBits(cableValue, node.bits)
                    : CircuitSimulator.rawToBits(raw, node.bits));
        }

        Map<Integer, Map<String, int[]>> values = CircuitSimulator.evaluateStep(circuit, nodeInputs);
        nodeValues = values;

        int[] newOutputs = new int[FACES];
        for (CircuitDef.Node node : circuit.nodes) {
            if (!"OUTPUT".equals(node.type)) {
                continue;
            }
            int[] bits = values.getOrDefault(node.id, Map.of()).getOrDefault("a", new int[Math.max(1, node.bits)]);
            int raw = CircuitSimulator.valueToRaw(CircuitSimulator.bitsToValue(bits), node.bits);
            int color = CircuitColors.indexOf(node.color);
            if (color < 0) {
                continue;
            }
            for (int face = 0; face < FACES; face++) {
                if (faceColors[face] == color) {
                    newOutputs[face] = Math.max(newOutputs[face], raw);
                }
            }
        }

        if (!Arrays.equals(newInputs, inputs)) {
            System.arraycopy(newInputs, 0, inputs, 0, FACES);
            changed |= Changed.INPUTS;
        }
        if (!Arrays.equals(newOutputs, outputs)) {
            System.arraycopy(newOutputs, 0, outputs, 0, FACES);
            changed |= Changed.OUTPUTS | Changed.PERSIST;
        }
        return changed;
    }

    public int getOutput(Direction direction) {
        return outputs[direction.ordinal()];
    }

    public int getFaceValue(int face) {
        return Math.max(inputs[face], outputs[face]);
    }

    public int getFaceColor(int face) {
        return faceColors[face];
    }

    public boolean hasPaintedFace(int face) {
        return faceColors[face] >= 0;
    }

    /**
     * Value this block drives onto a cable touching {@code face}. Multiple output ports may
     * share a colour; they are OR-ed, matching how several gates can feed one bus.
     */
    public java.math.BigInteger emittedValueForFace(int face, int cableBits) {
        int color = faceColors[face];
        if (color < 0) {
            return null;
        }
        int result = 0;
        for (CircuitDef.Node node : circuit.nodes) {
            if (!"OUTPUT".equals(node.type) || CircuitColors.indexOf(node.color) != color) {
                continue;
            }
            int[] bitsArray = nodeValues.getOrDefault(node.id, Map.of())
                    .getOrDefault("a", new int[Math.max(1, node.bits)]);
            result |= CircuitSimulator.bitsToValue(bitsArray);
        }
        if (result == 0) {
            return java.math.BigInteger.ZERO;
        }
        int mask = cableBits >= 31 ? Integer.MAX_VALUE : (1 << Math.min(31, cableBits)) - 1;
        return java.math.BigInteger.valueOf(result & mask);
    }

    public void setFaceColor(int face, int color) {
        if (faceColors[face] != color) {
            faceColors[face] = color;
            onConfigurationChanged();
        }
    }

    /** Client-side prediction: repaint and rebuild the chunk mesh without touching server state. */
    public void paintFaceClient(int face, int color) {
        if (faceColors[face] != color) {
            faceColors[face] = color;
            markRenderDirty();
        }
    }

    /**
     * Tint colors are baked into the chunk mesh, so a block entity update alone does not
     * refresh them. Mark the section dirty whenever new data reaches the client.
     */
    @Override
    public void onDataPacket(net.minecraft.network.Connection connection,
            ClientboundBlockEntityDataPacket packet, HolderLookup.Provider registries) {
        this.loadWithComponents(packet.getTag(), registries);
        markRenderDirty();
    }

    private void markRenderDirty() {
        if (level instanceof net.minecraft.client.multiplayer.ClientLevel clientLevel) {
            int sx = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getX());
            int sy = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getY());
            int sz = net.minecraft.core.SectionPos.blockToSectionCoord(worldPosition.getZ());
            clientLevel.setSectionDirtyWithNeighbors(sx, sy, sz);
        }
    }

    public CircuitDef getCircuit() {
        return circuit;
    }

    /** The identity a programmed design carries, printed by the wrench and the commands. */
    public String identity() {
        circuit.ensureIdentity();
        return circuit.identity();
    }

    /** Contents of the built-in memory cell, for inspection. */
    public int memoryCell() {
        int value = 0;
        for (CircuitDef.Node node : circuit.nodes) {
            if (CircuitDef.MEMORY_TYPE.equals(node.type)) {
                int[] bits = node.cellBits();
                for (int i = 0; i < bits.length; i++) {
                    if (bits[i] != 0) {
                        value |= 1 << i;
                    }
                }
            }
        }
        return value;
    }

    public void setCircuit(CircuitDef circuit) {
        this.circuit = circuit == null ? CircuitDef.blank("Circuit") : circuit;
        Arrays.fill(inputs, 0);
        Arrays.fill(outputs, 0);
        onConfigurationChanged();
    }

    public void setFromItem(ItemStack stack) {
        CircuitDef def = CircuitItem.getCircuit(stack);
        int[] faces = CircuitItem.getFaces(stack);
        circuit = def;
        System.arraycopy(faces, 0, faceColors, 0, Math.min(faces.length, FACES));
        Arrays.fill(inputs, 0);
        Arrays.fill(outputs, 0);
        onConfigurationChanged();
    }

    public ItemStack createItem() {
        return CircuitItem.create(circuit.copy(), faceColors.clone());
    }

    private void onConfigurationChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            // A placed chip is a thing a command can be pointed at, so it takes its identity here - unlike a
            // design sitting in the packaging table, which stays anonymous until the player saves it.
            ChipRegistry.touch(identity(), circuit.name, level, worldPosition,
                    circuit.nodes.size(), circuit.wires.size());
            int changed = compute();
            if ((changed & Changed.OUTPUTS) != 0) {
                level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            }
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        circuit.writeNbt(tag, "Circuit");
        tag.putIntArray("Faces", faceColors);
        tag.putIntArray("Inputs", inputs);
        tag.putIntArray("Outputs", outputs);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        CircuitDef loaded = CircuitDef.fromNbt(tag, "Circuit");
        circuit = loaded == null ? CircuitDef.blank("Circuit") : loaded;
        Arrays.fill(faceColors, -1);
        int[] faces = tag.getIntArray("Faces");
        for (int i = 0; i < Math.min(faces.length, FACES); i++) {
            faceColors[i] = faces[i] >= 0 && faces[i] < CircuitColors.HEX.length ? faces[i] : -1;
        }
        Arrays.fill(inputs, 0);
        Arrays.fill(outputs, 0);
        int[] storedInputs = tag.getIntArray("Inputs");
        for (int i = 0; i < Math.min(storedInputs.length, FACES); i++) {
            inputs[i] = storedInputs[i];
        }
        int[] storedOutputs = tag.getIntArray("Outputs");
        for (int i = 0; i < Math.min(storedOutputs.length, FACES); i++) {
            outputs[i] = storedOutputs[i];
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
