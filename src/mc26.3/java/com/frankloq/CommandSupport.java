package com.frankloq;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;

import java.util.function.Predicate;

/** Building blocks for commands on Minecraft 26.3. Each supported version has its own copy of this class. */
final class CommandSupport {
    private CommandSupport() {}

    static Predicate<CommandSourceStack> rule(Predicate<CommandSourceStack> rule) {
        return rule;
    }

    static ArgumentType<Integer> positiveInteger() { return IntegerArgumentType.integer(1); }

    static ArgumentType<Boolean> trueOrFalse() { return BoolArgumentType.bool(); }

    /** The rest of the command, spaces included. */
    static ArgumentType<String> text() { return StringArgumentType.greedyString(); }
}
