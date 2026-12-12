package com.logicblock;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * What the portable microscope reports about the machine the player is looking at.
 *
 * Everything here is a pure function of a machine's state, because the useful part of a debugging
 * tool is the reading rather than the rendering: the HUD draws whatever these return, and the tests
 * can assert on it without a client. The warnings are the reason to bother. A bus that is wider
 * than the cable, a lossy run that has already eaten the signal, a disk with bad pages, a register
 * whose DMA never drained. Those are what cost an afternoon to find by hand.
 */
public final class DiagnosticView {
    /** How loud the microscope should be about a cable: silent, a note, or a spark. */
    public static final int SEVERITY_NONE = 0;
    public static final int SEVERITY_WARN = 1;
    public static final int SEVERITY_FATAL = 2;

    /**
     * One number that decides both the HUD line and whether to throw particles at the cable, so the
     * rendering can never disagree with the reading.
     */
    public static int severity(CableType type, int sourceBits, int hops, int blocksPerLoss) {
        if (!fits(type, sourceBits)) {
            return SEVERITY_FATAL;
        }
        if (!type.lossy) {
            return SEVERITY_NONE;
        }
        int lost = hops / Math.max(1, blocksPerLoss);
        if (lost >= LANE_CEILING) {
            return SEVERITY_FATAL;
        }
        return lost > 0 ? SEVERITY_WARN : SEVERITY_NONE;
    }

    /** The highest level a lane holds, which is also the loss that kills it. */
    public static final int LANE_CEILING = 15;

    private DiagnosticView() {
    }

    /** How far a lossy run carries a full strength lane before it dies. */
    public static int reachBlocks(CableType type, int blocksPerLoss) {
        return type.lossy ? LANE_CEILING * Math.max(1, blocksPerLoss) : Integer.MAX_VALUE;
    }

    /** True when the signal still fits the cable, which only fails when it is wider than it. */
    public static boolean fits(CableType type, int signalBits) {
        return signalBits <= type.bits;
    }

    /**
     * Warnings about running a {@code signalBits} wide signal this far along a cable of this type.
     * A narrower signal on a wider cable is deliberately not a warning: the width decides what fits,
     * and the lane strength alone decides how far it goes.
     */
    public static List<Component> cableWarnings(CableType type, int signalBits, int distance,
            int blocksPerLoss) {
        List<Component> warnings = new ArrayList<>();
        if (!fits(type, signalBits)) {
            warnings.add(Component.translatable("gui.logicblock.diag.truncated", signalBits, type.bits));
        }
        if (type.lossy) {
            int lost = distance / Math.max(1, blocksPerLoss);
            if (lost >= LANE_CEILING) {
                warnings.add(Component.translatable("gui.logicblock.diag.dead_run", distance,
                        reachBlocks(type, blocksPerLoss)));
            } else if (lost > 0) {
                warnings.add(Component.translatable("gui.logicblock.diag.losing_levels", lost));
            }
        }
        return warnings;
    }

    /** The microscope's readout for one machine. */
    public static List<Component> inspect(BlockEntity entity) {
        List<Component> lines = new ArrayList<>();
        if (entity instanceof CircuitBlockEntity chip) {
            CircuitDef circuit = chip.getCircuit();
            lines.add(Component.translatable("gui.logicblock.diag.circuit",
                    circuit.name, shortIdentity(circuit.identity()),
                    circuit.nodes.size(), circuit.wires.size()));
            for (Direction face : Direction.values()) {
                if (chip.hasPaintedFace(face.ordinal())) {
                    lines.add(Component.translatable("gui.logicblock.diag.face",
                            face.getName(), colourName(chip.getFaceColor(face.ordinal())),
                            chip.getFaceValue(face.ordinal())));
                }
            }
        } else if (entity instanceof CableBlockEntity cable) {
            CableType type = cable.getCableType();
            lines.add(Component.translatable("gui.logicblock.diag.cable",
                    type.bits, type.lossy ? 1 : 0, cable.getValue().bitLength(), type.maxLaneValue()));
            // The driver's own width, not this cable's: a masked reading could never be too wide.
            int signal = Math.max(cable.sourceBits(), cable.getValue().bitLength());
            int blocksPerLoss = CableSettings.blocksPerLossPoint();
            lines.addAll(cableWarnings(type, signal, cable.hopsFromSource(), blocksPerLoss));
            lines.add(Component.translatable("gui.logicblock.diag.severity."
                    + switch (severity(type, signal, cable.hopsFromSource(), blocksPerLoss)) {
                        case SEVERITY_FATAL -> "fatal";
                        case SEVERITY_WARN -> "warn";
                        default -> "ok";
                    }));
        } else if (entity instanceof ShiftRegisterBlockEntity register) {
            lines.add(Component.translatable("gui.logicblock.diag.register",
                    register.capacityBytes() * 8, register.dmaQueueDepth(), register.dmaInFlightDepth(),
                    register.clock().divider(), register.currentTick()));
            if (register.dmaQueueDepth() + register.dmaInFlightDepth() > 0) {
                lines.add(Component.translatable("gui.logicblock.diag.dma_busy"));
            }
            if (register.droppedResponseCount() > 0) {
                lines.add(Component.translatable("gui.logicblock.diag.dropped",
                        register.droppedResponseCount()));
            }
        } else if (entity instanceof MemoryBankBlockEntity bank) {
            lines.add(Component.translatable("gui.logicblock.diag.bank",
                    bank.capacityBytes() / 1024, bank.sticks().size(), bank.operationsPerformed(),
                    bank.refreshCount()));
            if (bank.awaitingWriteData()) {
                lines.add(Component.translatable("gui.logicblock.diag.awaiting_data"));
            }
        } else if (entity instanceof DiskRackBlockEntity rack) {
            int disks = 0;
            int damaged = 0;
            for (ItemStack disk : rack.disks()) {
                if (!disk.isEmpty()) {
                    disks++;
                    damaged += SolidStateDiskItem.damageMap(disk).size();
                }
            }
            lines.add(Component.translatable("gui.logicblock.diag.rack", disks,
                    DiskRackBlockEntity.MAX_DISKS, damaged, rack.totalWrites()));
            if (damaged > 0) {
                lines.add(Component.translatable("gui.logicblock.diag.bad_pages", damaged));
            }
        } else if (entity instanceof ScreenBlockEntity screen) {
            lines.add(Component.translatable("gui.logicblock.diag.screen",
                    ScreenBlockEntity.SIDE, screen.framesPainted(),
                    screen.inputFace().getName(), screen.displayFace().getName()));
        } else if (entity instanceof TerminalBlockEntity terminal) {
            // Ahead of the controller branch: a terminal extends it and would otherwise never be described.
            lines.add(Component.translatable("gui.logicblock.diag.terminal",
                    terminal.receivedBytes(), terminal.declaredBytes(), terminal.streamingLabel(),
                    terminal.targetDescription(), terminal.failureCount(), terminal.retainedLabel()));
        } else if (entity instanceof ControllerBlockEntity controller) {
            lines.add(Component.translatable("gui.logicblock.diag.controller",
                    format(controller.bound()), String.format("%.1f", Math.sqrt(controller.boundDistance()))));
            if (controller instanceof InputControllerBlockEntity input) {
                lines.add(Component.translatable("gui.logicblock.diag.input_controller",
                        input.sourceLabel(controller.getLevel()), input.wordsDelivered(),
                        input.lastWord().toString(16)));
            }
        } else if (entity instanceof KeyboardBlockEntity keyboard) {
            lines.add(Component.translatable("gui.logicblock.diag.keyboard",
                    keyboard.isHeld() ? keyboard.lastCode() : -1, keyboard.keysSent(),
                    keyboard.outputFace().getName()));
        } else if (entity instanceof OscillatorBlockEntity oscillator) {
            lines.add(Component.translatable("gui.logicblock.diag.oscillator",
                    oscillator.getPeriod(), oscillator.phase(), oscillator.getOutputStrength(),
                    oscillator.isRunning() ? 1 : 0));
            if (!oscillator.isRunning()) {
                lines.add(Component.translatable("gui.logicblock.diag.not_kicked"));
            }
        } else if (entity instanceof MouseBlockEntity mouse) {
            lines.add(Component.translatable("gui.logicblock.diag.mouse",
                    mouse.isHeld() ? mouse.lastCode() : -1, mouse.keysSent(),
                    mouse.outputFace().getName()));
        } else if (entity instanceof TerminalBlockEntity terminal) {
            lines.add(Component.translatable("gui.logicblock.diag.terminal",
                    terminal.receivedBytes(), terminal.declaredBytes(), terminal.streamingLabel(),
                    terminal.targetDescription(), terminal.failureCount(), terminal.retainedLabel()));
        } else if (entity instanceof CableBoxBlockEntity box) {
            // One readable line per face. The old readout packed role and colour into a single integer,
            // and an unset colour of -1 shifted left four swallowed the role bits, so a fresh box printed
            // "-16 8/-16 8/..." for ever.
            for (Direction face : Direction.values()) {
                lines.add(Component.translatable("gui.logicblock.diag.box_face",
                        face.getName(), roleName(box.getRole(face.ordinal())),
                        colourName(box.getColor(face.ordinal())),
                        box.getWidth(face.ordinal()), box.getOffset(face.ordinal())));
            }
            lines.add(Component.translatable("gui.logicblock.diag.box",
                    box.busValue().bitLength()));
        } else if (entity instanceof RepeaterBlockEntity repeater) {
            lines.add(Component.translatable("gui.logicblock.diag.repeater",
                    repeater.getTargetBits(), repeater.getActiveWidth(), repeater.getValue()));
        } else if (entity != null) {
            lines.add(Component.translatable("gui.logicblock.diag.unknown",
                    entity.getBlockState().getBlock().getDescriptionId()));
        }
        return lines;
    }

    /** Eight characters of the design's UUID is enough to tell two circuits apart on a HUD. */
    public static String shortIdentity(String uuid) {
        return uuid == null || uuid.length() < 8 ? String.valueOf(uuid) : uuid.substring(0, 8);
    }

    private static String format(BlockPos pos) {
        return pos == null ? "none" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    /** True when the microscope has something to say about this machine at all. */
    /** A colour as words, because the index means nothing to a player looking through a lens. */
    private static Component colourName(int index) {
        if (index < 0 || index >= CircuitColors.NAMES.length) {
            return Component.translatable("gui.logicblock.color.none");
        }
        return Component.translatable("gui.logicblock.color." + CircuitColors.NAMES[index]);
    }

    private static Component roleName(int role) {
        return Component.translatable(switch (role) {
            case CableBoxBlockEntity.ROLE_IN -> "gui.logicblock.role.in";
            case CableBoxBlockEntity.ROLE_OUT -> "gui.logicblock.role.out";
            default -> "gui.logicblock.role.off";
        });
    }

    public static boolean isReadable(BlockEntity entity) {
        return entity instanceof CircuitBlockEntity || entity instanceof CableBlockEntity
                || entity instanceof ShiftRegisterBlockEntity || entity instanceof MemoryBankBlockEntity
                || entity instanceof DiskRackBlockEntity || entity instanceof ScreenBlockEntity
                || entity instanceof ControllerBlockEntity || entity instanceof CableBoxBlockEntity
                || entity instanceof RepeaterBlockEntity || entity instanceof KeyboardBlockEntity
                || entity instanceof MouseBlockEntity || entity instanceof TerminalBlockEntity
                || entity instanceof OscillatorBlockEntity;
    }
}
