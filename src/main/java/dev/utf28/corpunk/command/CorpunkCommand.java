package dev.utf28.corpunk.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.utf28.corpunk.anatomy.AnatomyDump;
import dev.utf28.corpunk.anatomy.AnatomyIndex;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.anatomy.LimbInstanceFactory;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.LimbDisplay;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.item.LimbItem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Operator-facing readouts. Every subcommand prints what the server decided and on what evidence, because
 * the debug path for a wrong harvest is "which rule fired", not "which file is broken".
 *
 * <p>M1-B3 ships {@code anatomy}, {@code limb give} and {@code debug data}; {@code identify},
 * {@code shape bake}, {@code give_bag} and {@code selftest} join from B4, A4's follow-up and E3.
 * {@code limb give} exists so B3's in-game check runs against the loaded datapack instead of a hand-typed
 * {@code /give} blob.
 */
public final class CorpunkCommand {

    /** Data problems are operator material; so is a 200-entry table, hence the cap. */
    private static final int LINE_LIMIT = 80;

    private CorpunkCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("corpunk").requires(source -> source.hasPermission(2))
                .then(anatomyBranch())
                .then(limbBranch())
                .then(Commands.literal("debug")
                        .then(Commands.literal("data").executes(CorpunkCommand::debugData))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> anatomyBranch() {
        return Commands.literal("anatomy")
                .then(Commands.literal("list").executes(CorpunkCommand::list))
                .then(Commands.literal("dump")
                        .executes(CorpunkCommand::dumpExecutor)
                        .then(Commands.literal("entity").then(Commands.argument("target",
                                EntityArgument.entity()).executes(CorpunkCommand::dumpEntity)))
                        .then(Commands.literal("spec").then(Commands.argument("id",
                                StringArgumentType.word()).executes(CorpunkCommand::dumpSpec))));
    }

    /** {@code /corpunk limb give <player> <limb> [from <entity_type>]}. */
    private static LiteralArgumentBuilder<CommandSourceStack> limbBranch() {
        return Commands.literal("limb").then(Commands.literal("give")
                .then(Commands.argument("target", EntityArgument.player())
                        .executes(CorpunkCommand::needLimbId)
                        .then(Commands.argument("limb", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider
                                        .suggest(limbNames(), builder))
                                .executes(ctx -> giveLimb(ctx, "unknown"))
                                .then(Commands.literal("from")
                                        .then(Commands.argument("entity_type", StringArgumentType.word())
                                                .executes(ctx -> giveLimb(ctx,
                                                        StringArgumentType.getString(ctx, "entity_type"))))))));
    }

    /** Sorted so tab-completion order is stable, which is visible to the player typing the command. */
    private static List<String> limbNames() {
        List<String> out = new ArrayList<>();
        for (LimbId limb : LimbInstanceFactory.declared()) {
            out.add(limb.asString());
        }
        return out;
    }

    /**
     * A bare {@code /corpunk limb give <player>} prints the menu rather than failing on syntax, because
     * the operator's next question is always "which ids does the pack I just installed actually declare".
     */
    private static int needLimbId(CommandContext<CommandSourceStack> ctx) {
        List<String> limbs = limbNames();
        ctx.getSource().sendSuccess(() -> Component.literal(limbs.isEmpty()
                ? "no loaded datapack declares any limb; a given limb will carry no attributes"
                : "giveable limbs: " + String.join(", ", limbs)), false);
        return limbs.size();
    }

    /**
     * Forges one limb and hands it over. Deliberately not {@code /give} with an NBT blob: the point of
     * this subcommand is that the item, its name, its attributes and its vitality bar all come from the
     * loaded datapack, which is what an in-game check of B3 needs to prove.
     */
    private static int giveLimb(CommandContext<CommandSourceStack> ctx, String from)
            throws CommandSyntaxException {
        Player target = EntityArgument.getPlayer(ctx, "target");
        LimbId limb = LimbId.parse(StringArgumentType.getString(ctx, "limb"));
        long now = target.level().getGameTime();
        Origin origin = new Origin(from, null, target.level().dimension().location().toString(), now);

        AnatomySpec.LimbSpec part = LimbInstanceFactory.declare(limb);
        LimbInstance instance = (part == null ? LimbInstanceFactory.blank(limb) : LimbInstanceFactory.from(part, origin, now))
                .withOrigin(origin);

        ItemStack stack = LimbItem.stackFor(instance);
        if (!target.getInventory().add(stack)) {
            target.drop(stack, false);
        }
        String verdict = part == null ? "no loaded datapack declares " + limb.asString()
                + ", so it carries no attributes" : "attributes from the loaded datapack";
        ctx.getSource().sendSuccess(() -> Component.literal("gave " + target.getScoreboardName() + " "
                + limb.asString() + " (vitality " + LimbDisplay.percent(instance.vitality()) + ", quality "
                + LimbDisplay.number(instance.quality()) + "; " + verdict + ")"), true);
        return 1;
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
