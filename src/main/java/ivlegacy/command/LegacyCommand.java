package ivlegacy.command;

import com.mojang.brigadier.CommandDispatcher;
import ivlegacy.pack.LegacyPack;
import ivlegacy.pack.LegacyPackRegistry;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

public final class LegacyCommand {
    private LegacyCommand() {
    }

    public static void register(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ivlegacy")
                .then(Commands.literal("list").executes(LegacyCommand::list))
                .then(Commands.literal("report").executes(LegacyCommand::report))
                .then(Commands.literal("rescan")
                        .requires(source -> source.hasPermission(2))
                        .executes(LegacyCommand::rescan)));
    }

    private static int list(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context) {
        List<LegacyPack> packs = LegacyPackRegistry.packs();
        if (packs.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal("No legacy Immersive Vehicles packs detected."), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Legacy Immersive Vehicles packs:"), false);
        for (LegacyPack pack : packs) {
            String line = "  " + pack.packId() + " [" + pack.version().displayName + "] " + pack.sourceName();
            context.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return packs.size();
    }

    private static int report(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context) {
        LegacyPackRegistry.writeReport();
        Path path = LegacyPackRegistry.reportPath();
        context.getSource().sendSuccess(() -> Component.literal("Wrote legacy pack report to " + path), false);
        return 1;
    }

    private static int rescan(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context) {
        LegacyPackRegistry.rescan();
        int count = LegacyPackRegistry.packs().size();
        context.getSource().sendSuccess(() -> Component.literal("Rescanned legacy packs: " + count + " detected. Restart the game for newly added packs to appear."), false);
        return count;
    }
}
