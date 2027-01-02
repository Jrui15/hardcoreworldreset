package com.frankloq;

import com.mojang.brigadier.arguments.ArgumentType;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;

import java.util.function.Predicate;

/**
 * Building blocks for commands on Minecraft 26.4, which refuses to start if a command uses a plain predicate
 * or one of Brigadier's own argument types. Each supported version has its own copy of this class.
 */
final class CommandSupport {
    private CommandSupport() {}

    static Predicate<CommandSourceStack> rule(Predicate<CommandSourceStack> rule) {
        return PermissionPredicates.custom(context -> {
            CommandSourceStack source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
            return source != null && rule.test(source);
        }, false);
    }

    static ArgumentType<Integer> positiveInteger() { return IntegerArgument.integer(1); }

    static ArgumentType<Boolean> trueOrFalse() { return BooleanArgument.bool(); }

    /** The rest of the command, spaces included. */
    static ArgumentType<String> text() { return StringArgument.greedyString(); }
}
