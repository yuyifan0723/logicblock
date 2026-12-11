package com.logicblock;

import java.io.IOException;
import java.util.UUID;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The design's third trophy: run a test assembly program and get the right answer. The instruction set is
 * written by this mod because the document leaves it open, so these legs are also what pins it down - the
 * program bytes, the answer, and the rule that a program which never halts earns nothing.
 */
@GameTestHolder(LogicBlockMod.MODID)
@PrefixGameTestTemplate(false)
public class AssemblyGameTests {
    private static final BlockPos HERE = new BlockPos(2, 1, 2);

    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 200)
    public static void theTestProgramAddsOneToTen(GameTestHelper helper) {
        byte[] program = AssemblyMachine.testProgram();
        helper.assertTrue(program.length % AssemblyMachine.INSTRUCTION_BYTES == 0,
                "a program is whole instructions, got " + program.length + " bytes");
        AssemblyMachine machine = AssemblyMachine.run(program);
        helper.assertTrue(machine.halted(), "the test program must halt, faulted=" + machine.faulted());
        helper.assertTrue(machine.at(AssemblyMachine.DATA_START)
                        == AssemblyMachine.testProgramAnswer(),
                "and leave 55 behind, got " + machine.at(AssemblyMachine.DATA_START));
        helper.assertTrue(machine.registerValue(0) == 55 && machine.registerValue(1) == 0,
                "the accumulator holds the sum and the counter ran out, got r0="
                        + machine.registerValue(0) + " r1=" + machine.registerValue(1));

        AssemblyMachine loop = AssemblyMachine.run(new byte[] {
                AssemblyMachine.JMP, 0, 0,
        });
        helper.assertTrue(!loop.halted() && loop.faulted(),
                "a program that never returns has to be refused rather than run forever");
        helper.assertTrue(loop.steps() <= AssemblyMachine.MAX_STEPS + 1,
                "and the step budget is what stops it, got " + loop.steps());

        AssemblyMachine unknown = AssemblyMachine.run(new byte[] { 99, 0, 0 });
        helper.assertTrue(!unknown.halted() && unknown.faulted(), "an unknown opcode is a fault");
        helper.succeed();
    }

    /** The trophy path: a program the player stored in their own memory, run through the command. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aStoredProgramEarnsTheTrophy(GameTestHelper helper)
            throws IOException, CommandSyntaxException {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var console = helper.getLevel().getServer().createCommandSourceStack();
        UUID store = UUID.randomUUID();
        byte[] program = AssemblyMachine.testProgram();
        try {
            try (MemoryStore memory = MemoryStore.open(store, 64 * 1024)) {
                for (int index = 0; index < program.length; index++) {
                    memory.writeByte(index, program[index] & 0xFF);
                }
                memory.flush();
            }
            if (net.neoforged.fml.ModList.get().isLoaded("create")) {
                // While Create is loaded no in-level mock player can exist, so the console contract is what
                // this variant can check: running needs a player, and says so.
                helper.assertTrue(dispatcher.execute(dispatcher.parse(
                                "logicblock computer run " + store, console)) == 0,
                        "a run from the console has to report that it needs a player");
                helper.succeed();
                return;
            }
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            try {
                var source = console.withEntity(player);
                int result = dispatcher.execute(dispatcher.parse(
                        "logicblock computer run " + store, source));
                helper.assertTrue(result == 1, "the stored program must run and answer, got " + result);
                var trophy = helper.getLevel().getServer().getAdvancements().get(
                        ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "general_purpose"));
                helper.assertTrue(trophy != null, "the trophy must load from its json file");
                helper.assertTrue(trophy != null && player.getAdvancements()
                                .getOrStartProgress(trophy).isDone(),
                        "and running the program correctly has to earn it");
                helper.assertTrue(dispatcher.execute(dispatcher.parse(
                        "logicblock computer program", console)) == program.length,
                        "the same program is what the printout offers players");
            } finally {
                player.disconnect();
            }
        } finally {
            MemoryStore.delete(store);
        }
        helper.succeed();
    }

    /** A wrong answer is a working program that earns nothing. */
    @GameTest(template = "empty", templateNamespace = LogicBlockMod.MODID, timeoutTicks = 300)
    public static void aWrongAnswerEarnsNothing(GameTestHelper helper)
            throws IOException, CommandSyntaxException {
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var console = helper.getLevel().getServer().createCommandSourceStack();
        UUID store = UUID.randomUUID();
        // The same loop, but starting from nine, which sums to 45.
        byte[] program = AssemblyMachine.testProgram().clone();
        program[1 * AssemblyMachine.INSTRUCTION_BYTES + 2] = 9;
        try {
            try (MemoryStore memory = MemoryStore.open(store, 64 * 1024)) {
                for (int index = 0; index < program.length; index++) {
                    memory.writeByte(index, program[index] & 0xFF);
                }
                memory.flush();
            }
            if (net.neoforged.fml.ModList.get().isLoaded("create")) {
                helper.succeed();
                return;
            }
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            try {
                int result = dispatcher.execute(dispatcher.parse("logicblock computer run " + store,
                        console.withEntity(player)));
                helper.assertTrue(result == 2, "a halting program with the wrong answer reports that, got "
                        + result);
                var trophy = helper.getLevel().getServer().getAdvancements().get(
                        ResourceLocation.fromNamespaceAndPath(LogicBlockMod.MODID, "general_purpose"));
                helper.assertTrue(trophy != null && !player.getAdvancements()
                                .getOrStartProgress(trophy).isDone(),
                        "and it must not carry the trophy");
            } finally {
                player.disconnect();
            }
        } finally {
            MemoryStore.delete(store);
        }
        helper.succeed();
    }
}
