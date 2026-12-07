package dev.utf28.corpunk.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.utf28.corpunk.anatomy.AnatomyDump;
import dev.utf28.corpunk.anatomy.AnatomyIndex;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import dev.utf28.corpunk.data.ValidationIssue;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * Operator-facing readouts. Every subcommand prints what the server decided and on what evidence, because
 * the debug path for a wrong harvest is "which rule fired", not "which file is broken".
 *
 * <p>M1-B2 ships {@code anatomy} and {@code debug data}; {@code identify}, {@code shape bake},
 * {@code give_bag} and {@code selftest} join from B4, A4's follow-up and E3.
 */
public final class CorpunkCommand {

    /** Data problems are operator material; so is a 200-entry table, hence the cap. */
    private static final int LINE_LIMIT = 80;

    private CorpunkCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("corpunk").requires(source -> source.hasPermission(2))
                .then(Commands.literal("anatomy")
                        .then(Commands.literal("list").executes(CorpunkCommand::list))
                        .then(Commands.literal("dump")
                                .executes(CorpunkCommand::dumpExecutor)
                                .then(Commands.literal("entity").then(Commands.argument("target",
                                        EntityArgument.entity()).executes(CorpunkCommand::dumpEntity)))
                                .then(Commands.literal("spec").then(Commands.argument("id",
                                        StringArgumentType.word()).executes(CorpunkCommand::dumpSpec)))))
                .then(Commands.literal("debug")
                        .then(Commands.literal("data").executes(CorpunkCommand::debugData))));
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        List<String> lines = CorpunkDataRegistry.describe();
        print(ctx.getSource(), "corpunk tables: " + CorpunkDataRegistry.shapeCount() + " limb_shape,"
                + " " + CorpunkDataRegistry.anatomyCount() + " anatomy, digest "
                + CorpunkDataRegistry.digest(), lines);
        return lines.size();
    }

    /** {@code /corpunk anatomy dump} on the executor's own type - a player sees their own anatomy. */
    private static int dumpExecutor(CommandContext<CommandSourceStack> ctx) {
        Entity self = ctx.getSource().getEntity();
        if (self == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "no entity to identify from the server console; use anatomy dump entity <target>"));
            return 0;
        }
        return dump(ctx.getSource(), EntityAnatomyProbe.detect(self));
    }

    private static int dumpEntity(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        Entity target = EntityArgument.getEntity(ctx, "target");
        return dump(ctx.getSource(), EntityAnatomyProbe.detect(target));
    }

    /** A spec id instead of an entity: the file's own view, with no ladder and no inheritance. */
    private static int dumpSpec(CommandContext<CommandSourceStack> ctx) {
        String id = StringArgumentType.getString(ctx, "id");
        print(ctx.getSource(), "anatomy " + id, List.of(CorpunkDataRegistry.describe(id).split("\n")));
        return 1;
    }

    private static int debugData(CommandContext<CommandSourceStack> ctx) {
        List<ValidationIssue> issues = CorpunkDataRegistry.issues();
        int shown = 0;
        for (ValidationIssue issue : issues) {
            if (shown++ >= LINE_LIMIT) break;
            ctx.getSource().sendSystemMessage(Component.literal(issue.formatted()));
        }
        ctx.getSource().sendSystemMessage(Component.literal("[corpunk] " + issues.size() + " issue(s), "
                + CorpunkDataRegistry.errors().size() + " rejected file(s); digest "
                + CorpunkDataRegistry.digest()));
        return issues.isEmpty() ? 1 : Math.min(shown, issues.size());
    }

    private static int dump(CommandSourceStack source, AnatomyIndex.Result result) {
        List<String> lines = AnatomyDump.lines(result);
        print(source, result.procedural() ? "no datapack covers this mob, so this is a guess"
                : "anatomy resolved", lines);
        return lines.size();
    }

    private static void print(CommandSourceStack source, String headline, List<String> lines) {
        source.sendSystemMessage(Component.literal(headline));
        for (int i = 0; i < Math.min(LINE_LIMIT, lines.size()); i++) {
            source.sendSystemMessage(Component.literal(lines.get(i)));
        }
        if (lines.size() > LINE_LIMIT) {
            source.sendSystemMessage(Component.literal("... " + (lines.size() - LINE_LIMIT)
                    + " more line(s), see the server log"));
        }
    }
}
