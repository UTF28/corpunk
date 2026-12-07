package dev.utf28.corpunk.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.volume.ShapeParser;
import dev.utf28.corpunk.shape.BoneSample;
import dev.utf28.corpunk.shape.ModelProbe;
import dev.utf28.corpunk.shape.Observation;
import dev.utf28.corpunk.shape.BoneBaker;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.api.distmarker.Dist;

import java.util.List;

/**
 * {@code /corpunk probe|bake} — the only way to see the segmentation layer's raw numbers.
 *
 * <p>Registered as a <em>client</em> command on purpose. {@code ModelProbe} needs
 * {@code Minecraft.getInstance()} and a baked model layer, both of which are client state; the
 * server dispatcher would run this on the server thread and find nothing to read. Forge posts
 * {@link RegisterClientCommandsEvent} on the game bus from {@code ClientCommandHandler}, so this
 * handler lives there rather than beside {@link CorpunkCommand}.
 *
 * <p>Sharing the {@code corpunk} literal with {@link CorpunkCommand} is deliberate, not an accident of two
 * authors: Brigadier merges the server tree into the client dispatcher ({@code CommandNode#merge} combines
 * same-named children instead of rejecting them), so {@code /corpunk stats} arrives from the server and
 * {@code /corpunk probe} from the client and neither sees the other's failure. Both roots carry the same
 * permission requirement, which is what keeps the merged node from exposing the read-only probes to a
 * player the server would not let run {@code /corpunk graft}.
 */
public final class CorpunkProbeCommand {

    /**
     * Client only, and guarded rather than merely documented: a {@code @Mod.EventBusSubscriber} with
     * {@code value = Dist.CLIENT} is filtered by the loader, a manual {@code register} is not, so without the
     * dist check the dedicated server keeps a handler whose event type it can never fire.
     */
    public static void register(IEventBus gameBus) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        gameBus.register(CorpunkProbeCommand.class);
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("corpunk").requires(source -> source.hasPermission(2))
                .then(Commands.literal("probe")
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(CorpunkProbeCommand::probe)))
                .then(Commands.literal("bones")
                        .then(Commands.argument("target", EntityArgument.entity())
                                .executes(CorpunkProbeCommand::bones)))
                .then(Commands.literal("bake")
                        .then(Commands.argument("target", EntityArgument.entity())
                                .then(boneArgument()
                                        .then(Commands.argument("vpb", IntegerArgumentType.integer(1, 64))
                                                .executes(CorpunkProbeCommand::bakeWithPitch))
                                        .executes(CorpunkProbeCommand::bake)))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> boneArgument() {
        return Commands.argument("bone", StringArgumentType.string())
                .suggests((ctx, builder) -> {
                    try {
                        return SharedSuggestionProvider.suggest(bonePaths(EntityArgument.getEntity(ctx, "target")), builder);
                    } catch (CommandSyntaxException e) {
                        return builder.buildFuture();
                    }
                });
    }

    private static List<String> bonePaths(net.minecraft.world.entity.Entity target) {
        Observation observation = ModelProbe.probe(target);
        return observation.bones().stream().map(BoneSample::path).toList();
    }

    private static int probe(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Observation observation = ModelProbe.probe(EntityArgument.getEntity(ctx, "target"));
        report(ctx, observation.describe(CP.DEFAULT_VOXELS_PER_BLOCK));
        return observation.cubeCount();
    }

    /** Just the bone list, for a model with more cubes than fit in chat. */
    private static int bones(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        Observation observation = ModelProbe.probe(EntityArgument.getEntity(ctx, "target"));
        StringBuilder sb = new StringBuilder();
        sb.append("backend=").append(observation.backend())
                .append(" pose_source=").append(observation.poseSource()).append('\n');
        sb.append("geometry_digest=").append(observation.geometryDigest()).append('\n');
        for (BoneSample b : observation.bones()) {
            sb.append(b.path());
            if (b.hidden()) sb.append(" [hidden]");
            sb.append(" cubes=").append(b.cubeCount());
            var bounds = b.bounds();
            if (bounds != null) {
                sb.append(String.format(java.util.Locale.ROOT, " size=[%.4f,%.4f,%.4f]",
                        bounds.width(), bounds.height(), bounds.depth()));
            }
            sb.append('\n');
        }
        report(ctx, sb.toString());
        return observation.bones().size();
    }

    private static int bake(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return bake(ctx, CP.DEFAULT_VOXELS_PER_BLOCK);
    }

    private static int bakeWithPitch(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return bake(ctx, IntegerArgumentType.getInteger(ctx, "vpb"));
    }

    private static int bake(CommandContext<CommandSourceStack> ctx, int voxelsPerBlock)
            throws CommandSyntaxException {
        net.minecraft.world.entity.Entity target = EntityArgument.getEntity(ctx, "target");
        String bone = StringArgumentType.getString(ctx, "bone");
        Observation observation = ModelProbe.probe(target);
        CommandSourceStack src = ctx.getSource();
        if (observation.bone(bone) == null) {
            src.sendFailure(Component.literal("corpunk: no bone '" + bone + "' on " + observation.modelClass()
                    + ". Known: " + String.join(", ", bonePaths(target))));
            return 0;
        }
        String id = "probe:" + observation.entityType() + "/" + bone;
        try {
            BoneBaker.Baked baked = BoneBaker.bakeFromBone(id, observation, bone, voxelsPerBlock);
            report(ctx, baked.describe(voxelsPerBlock) + '\n' + layerMap(baked));
            return baked.shape().cellCount();
        } catch (IllegalArgumentException e) {
            src.sendFailure(Component.literal("corpunk: cannot bake " + bone + " — " + e.getMessage()));
            return 0;
        }
    }

    private static String layerMap(BoneBaker.Baked baked) {
        StringBuilder sb = new StringBuilder("layers (z high to low, canonical form):\n");
        List<List<String>> layers = ShapeParser.toLayers(baked.shape());
        for (int z = layers.size() - 1; z >= 0; z--) {
            sb.append("  z=").append(z).append('\n');
            for (String row : layers.get(z)) sb.append("    ").append(row).append('\n');
        }
        return sb.toString();
    }

    /** One line per message: chat wraps a single long component unpredictably, and the log copy must match. */
    private static void report(CommandContext<CommandSourceStack> ctx, String text) {
        CommandSourceStack src = ctx.getSource();
        for (String line : text.split("\n")) {
            src.sendSystemMessage(Component.literal(line));
            CP.log().info("probe| {}", line);
        }
    }

    private CorpunkProbeCommand() {
    }
}
