package com.logicblock;

/**
 * The instruction set behind the general purpose computer trophy.
 *
 * The design asks for a trophy when a test assembly program runs and produces the right answer, and leaves
 * the instruction set to whoever builds the mod. This one is deliberately small and deliberately written in
 * the mod's own units: three bytes an instruction, eight bit registers, and a program that lives as ordinary
 * bytes in the same memory a chip, a rack or a terminal upload already writes to. Nothing here emulates a
 * chip - the point is that a player can put a program into storage, run it, and see the arithmetic come out
 * of storage the same way it went in.
 *
 * Opcodes, each an {@code op, a, b} triple:
 * <ul>
 *   <li>{@code 0 HLT} - stop, and the only way to finish cleanly.</li>
 *   <li>{@code 1 LOADI r, imm} - r = imm.</li>
 *   <li>{@code 2 MOV r, s} - r = s.</li>
 *   <li>{@code 3 ADD r, s} - r = r + s, wrapped to eight bits.</li>
 *   <li>{@code 4 SUB r, s} - r = r - s, wrapped to eight bits.</li>
 *   <li>{@code 5 JZ r, target} - jump if r is zero.</li>
 *   <li>{@code 6 JMP target} - unconditional jump.</li>
 *   <li>{@code 7 LOAD r, addr} - r = ram[addr].</li>
 *   <li>{@code 8 STORE addr, r} - ram[addr] = r.</li>
 * </ul>
 *
 * Programs and data share one region: instructions are read from the start, and the eight bit address
 * reaches 256 bytes of it, so a program that grows past {@link #DATA_START} walks on its own data. That is
 * a real machine's problem, not a guard this class adds.
 */
public final class AssemblyMachine {
    public static final int INSTRUCTION_BYTES = 3;
    public static final int REGISTERS = 4;
    /** Where the data space begins, which is also where the test program leaves its answer. */
    public static final int DATA_START = 64;
    public static final int MEMORY_BYTES = 256;
    /** A program that has not halted by now is looping, and a looping program earns nothing. */
    public static final int MAX_STEPS = 4096;

    public static final int HLT = 0;
    public static final int LOADI = 1;
    public static final int MOV = 2;
    public static final int ADD = 3;
    public static final int SUB = 4;
    public static final int JZ = 5;
    public static final int JMP = 6;
    public static final int LOAD = 7;
    public static final int STORE = 8;

    private final int[] registers = new int[REGISTERS];
    private final byte[] memory = new byte[MEMORY_BYTES];
    private int pc;
    private int steps;
    private boolean halted;
    private boolean faulted;

    private AssemblyMachine() {
        for (int index = 0; index < REGISTERS; index++) {
            registers[index] = 0;
        }
    }

    /**
     * Run the machine over {@code program}, which is the whole region: code at the front, data wherever the
     * program addresses. A program that never halts faults at the step budget rather than hanging the caller.
     */
    public static AssemblyMachine run(byte[] program) {
        AssemblyMachine machine = new AssemblyMachine();
        if (program == null || program.length < INSTRUCTION_BYTES) {
            machine.faulted = true;
            return machine;
        }
        System.arraycopy(program, 0, machine.memory, 0,
                Math.min(program.length, machine.memory.length));
        // The whole region is addressable, exactly as a real machine fetches wherever the counter points.
        // Zero is a meaningful byte here - it is the halt opcode and half the operands - so the length of
        // the code is not something the shape of the data can tell, and stopping is the program's job.
        machine.execute(machine.memory.length);
        return machine;
    }

    private void execute(int codeEnd) {
        while (!halted && !faulted) {
            if (pc + INSTRUCTION_BYTES > codeEnd) {
                // Running off the last instruction is a bug in the program, not a stop.
                faulted = true;
                break;
            }
            if (++steps > MAX_STEPS) {
                faulted = true;
                break;
            }
            int op = memory[pc] & 0xFF;
            int a = memory[pc + 1] & 0xFF;
            int b = memory[pc + 2] & 0xFF;
            int next = pc + INSTRUCTION_BYTES;
            switch (op) {
                case HLT -> halted = true;
                case LOADI -> set(a, b);
                case MOV -> set(a, reg(b));
                case ADD -> set(a, reg(a) + reg(b));
                case SUB -> set(a, reg(a) - reg(b));
                case JZ -> next = reg(a) == 0 ? b : next;
                case JMP -> next = a;
                case LOAD -> set(a, memory[b % MEMORY_BYTES] & 0xFF);
                case STORE -> memory[a % MEMORY_BYTES] = (byte) reg(b);
                default -> {
                    faulted = true;
                    break;
                }
            }
            pc = next;
        }
    }

    private int reg(int index) {
        return index >= 0 && index < REGISTERS ? registers[index] : 0;
    }

    private void set(int index, int value) {
        if (index >= 0 && index < REGISTERS) {
            registers[index] = value & 0xFF;
        }
    }

    public boolean halted() {
        return halted && !faulted;
    }

    public boolean faulted() {
        return faulted;
    }

    public int steps() {
        return steps;
    }

    /** The byte at a data address, which is where a program writes the answer it is judged on. */
    public int at(int address) {
        return memory[Math.floorMod(address, MEMORY_BYTES)] & 0xFF;
    }

    public int registerValue(int index) {
        return reg(index);
    }

    /**
     * The program the trophy tests: the sum of one through ten written to {@link #DATA_START}. Written as
     * bytes here rather than in a file so the instructions, the trophy and the test cannot drift apart.
     */
    public static byte[] testProgram() {
        // Jump targets are byte addresses, so 9 is the top of the loop and 21 is the store.
        return new byte[] {
                LOADI, 0, 0,        // byte 0:  acc = 0
                LOADI, 1, 10,       // byte 3:  n = 10
                LOADI, 2, 1,        // byte 6:  one = 1
                ADD, 0, 1,          // byte 9:  acc += n
                SUB, 1, 2,          // byte 12: n -= one
                JZ, 1, 21,          // byte 15: leave the loop once n is zero
                JMP, 9, 0,          // byte 18: around again
                STORE, DATA_START, 0, // byte 21: ram[64] = acc
                HLT, 0, 0,          // byte 24
        };
    }

    /** What the test program has to leave behind for the trophy to count. */
    public static int testProgramAnswer() {
        return 55;
    }
}
