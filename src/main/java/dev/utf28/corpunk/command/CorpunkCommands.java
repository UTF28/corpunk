package dev.utf28.corpunk.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.SharedSuggestionProvider;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.ShapeParser;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.data.shape.CorpunkShapes;
import dev.utf28.corpunk.data.shape.LimbShapeRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.List;

/**
 * {@code /corpunk shape list|show|layers}.
 *
 * <p>The read side has no in-game behaviour of its own, so this is how it is checked: {@code digest}
 * printed here is what the server will place against, and comparing it between two installs is the
 * only quick answer to "are our shape files out of sync" (see {@code docs/adr/0004}).
 * {@code layers} re-emits the canonical layer map so a pack author can diff it against the file they
 * wrote — the direction convention is the documented blind spot in {@code docs/test/测试规范.md} §7.
 */
public final class CorpunkCommands {

    public static void register(IEventBus gameBus) {
        gameBus.register(CorpunkCommands.class);
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("corpunk")
                .requires(src -> src.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("shape")
                        .then(Commands.literal("list").executes(CorpunkCommands::list))
                        .then(Commands.literal("issues").executes(CorpunkCommands::issues))
                        .then(Commands.literal("show").then(idArgument().executes(CorpunkCommands::show)))
                        .then(Commands.literal("layers")
                                .then(idArgument().executes(CorpunkCommands::layers)))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> idArgument() {
        return Commands.argument("shape_id", StringArgumentType.string())
                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(CorpunkShapes.current().ids(), builder));
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        LimbShapeRegistry registry = CorpunkShapes.current();
        CommandSourceStack src = ctx.getSource();
        if (registry.size() == 0) {
            src.sendFailure(Component.literal("corpunk: no limb shapes loaded. Check /corpunk shape issues."));
            return 0;
        }
        src.sendSystemMessage(Component.literal("corpunk shapes (" + registry.size() + "):"));
        for (String id : registry.ids()) {
            LimbShape shape = registry.get(id);
            src.sendSystemMessage(Component.literal(String.format(
                    "  %s  %dx%dx%d  n=%d  vpb=%d  %s  [%s]",
                    id, shape.width(), shape.height(), shape.depth(), shape.cellCount(),
                    shape.voxelsPerBlock(), shape.digest(), registry.origin(id))));
        }
        return registry.size();
    }

    private static int issues(CommandContext<CommandSourceStack> ctx) {
        List<ValidationIssue> issues = CorpunkShapes.current().issues();
        if (issues.isEmpty()) {
            ctx.getSource().sendSystemMessage(Component.literal("corpunk: no data issues."));
            return 0;
        }
        for (ValidationIssue issue : issues) {
            ctx.getSource().sendSystemMessage(Component.literal(issue.formatted()));
        }
        return issues.size();
    }

    private static int show(CommandContext<CommandSourceStack> ctx) {
        LimbShape shape = lookup(ctx);
        if (shape == null) return 0;
        CommandSourceStack src = ctx.getSource();
        src.sendSystemMessage(Component.literal(shape.id() + "  digest=" + shape.digest()
                + "  origin=" + CorpunkShapes.current().origin(shape.id())));
        src.sendSystemMessage(Component.literal("  grid " + shape.width() + "x" + shape.height() + "x"
                + shape.depth() + ", cells=" + shape.cellCount() + ", vpb=" + shape.voxelsPerBlock()
                + ", contiguous=" + shape.isContiguous()));
        src.sendSystemMessage(Component.literal("  anchor=" + shape.anchor()
                + ", forbidden_orientations=" + shape.forbiddenOrientations()));
        for (ConnectorCell c : shape.connectors()) {
            src.sendSystemMessage(Component.literal("  pin " + c.id() + " at " + c.local()
                    + " normal=" + c.normal() + " bus=" + c.bus() + " pin=" + c.pin()
                    + " gauge=" + c.gauge() + " channels=" + c.channels()));
        }
        return 1;
    }

    /** Canonical write form: what a committed JSON file for this shape should look like. */
    private static int layers(CommandContext<CommandSourceStack> ctx) {
        LimbShape shape = lookup(ctx);
        if (shape == null) return 0;
        CommandSourceStack src = ctx.getSource();
        List<List<String>> layers = ShapeParser.toLayers(shape);
        // Printed top layer first, matching how the file reads, so a diff against the JSON is visual.
        for (int z = layers.size() - 1; z >= 0; z--) {
            List<String> rows = layers.get(z);
            src.sendSystemMessage(Component.literal("  z=" + z));
            for (String row : rows) {
                src.sendSystemMessage(Component.literal("    " + row));
            }
        }
        return layers.size();
    }

    private static LimbShape lookup(CommandContext<CommandSourceStack> ctx) {
        String requested = StringArgumentType.getString(ctx, "shape_id");
        LimbShape shape = CorpunkShapes.get(requested);
        if (shape == null) {
            ctx.getSource().sendFailure(Component.literal("corpunk: unknown shape " + requested));
        }
        return shape;
    }

    private CorpunkCommands() {
    }
}
