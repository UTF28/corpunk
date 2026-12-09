package dev.utf28.corpunk.command;

import dev.utf28.corpunk.core.net.WireKind;
import dev.utf28.corpunk.net.C2SRequestSnapshot;
import dev.utf28.corpunk.net.CorpunkChannel;
import dev.utf28.corpunk.net.LimbStatePackets;
import dev.utf28.corpunk.net.S2CDataSync;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.anatomy.AnatomyDump;
import dev.utf28.corpunk.anatomy.AnatomyIndex;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.anatomy.LimbInstanceFactory;
import dev.utf28.corpunk.body.BodyCaps;
import dev.utf28.corpunk.body.GraftService;
import dev.utf28.corpunk.body.HostAttributeSink;
import dev.utf28.corpunk.body.ILimbBody;
import dev.utf28.corpunk.body.LimbBody;
import dev.utf28.corpunk.body.ModAttributesBridge;
import dev.utf28.corpunk.corpse.CorpseLedger;
import dev.utf28.corpunk.corpse.DecayService;
import dev.utf28.corpunk.client.render.ShapeBaker;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.attr.GraftMath;
import dev.utf28.corpunk.core.attr.ModifierPlan;
import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbDisplay;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.LimbIdentificationService;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.identify.LimbDataStore;
import dev.utf28.corpunk.item.LimbItem;
import dev.utf28.corpunk.shape.BakeOutcome;
import dev.utf28.corpunk.shape.LimbTemplates;
import dev.utf28.corpunk.shape.ShapeComposer;
import dev.utf28.corpunk.shape.ShapeDumpWriter;
import dev.utf28.corpunk.shape.ShapeProvider;
import dev.utf28.corpunk.shape.ShapeProviders;
import dev.utf28.corpunk.util.LimbNbt;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import javax.annotation.Nullable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Operator-facing readouts. Every subcommand prints what the server decided and on what evidence, because
 * the debug path for a wrong harvest is "which rule fired", not "which file is broken".
 *
 * <p>M1-B3 ships {@code anatomy}, {@code limb give} and {@code debug data}; M1-B4 adds {@code shape list}
 * and {@code shape bake}. {@code identify}, {@code give_bag} and {@code selftest} join from A4's follow-up
 * and E3. {@code limb give} exists so B3's in-game check runs against the loaded datapack instead of a
 * hand-typed {@code /give} blob.
 */
public final class CorpunkCommand {

    /** Data problems are operator material; so is a 200-entry table, hence the cap. */
    private static final int LINE_LIMIT = 80;

    /**
     * High half of every uuid {@code debug decay seed} files, and the only thing {@code decay clear} matches
     * on. A constant rather than a random base so the probe rows of two runs collide instead of piling up.
     */
    private static final long PROBE_UUID_HIGH = 0xC0FFEE5E_0000_0001L;

    /** Sources {@code shape bake} accepts, spelled against {@link BakeOutcome} so the two cannot drift. */
    private static final List<String> BAKE_SOURCES =
            List.of(BakeOutcome.VIA_COLLISION, BakeOutcome.VIA_MODEL);

    private static final SimpleCommandExceptionType BAD_ROTATION = new SimpleCommandExceptionType(
            Component.literal("rot needs three comma-separated degrees, e.g. rot \"20,0,-10\""));

    private CorpunkCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("corpunk").requires(source -> source.hasPermission(2))
                .then(anatomyBranch())
                .then(limbBranch())
                .then(shapeBranch())
                .then(statsBranch())
                .then(graftBranch())
                .then(identifyBranch())
                .then(Commands.literal("debug")
                        .then(Commands.literal("data").executes(CorpunkCommand::debugData))
                        .then(Commands.literal("net")
                                .executes(CorpunkCommand::debugNet)
                                .then(Commands.literal("sync")
                                        .then(Commands.argument("target", EntityArgument.entity())
                                                .executes(CorpunkCommand::debugNetSync))))
                        .then(Commands.literal("decay")
                                .executes(CorpunkCommand::debugDecay)
                                .then(Commands.literal("seed")
                                        .executes(CorpunkCommand::debugDecaySeed)
                                        .then(Commands.argument("count",
                                                IntegerArgumentType.integer(1, 5_000))
                                                .executes(CorpunkCommand::debugDecaySeed)))
                                .then(Commands.literal("clear").executes(CorpunkCommand::debugDecayClear))
                                .then(Commands.literal("prune")
                                        .executes(CorpunkCommand::debugDecayPrune)))));
    }

    /**
     * {@code /corpunk stats [<target>]} - read-only by design: base value, total, and every modifier with
     * corpunk's own marked. The write side lives in {@code graft}, which is a demonstration of the sink
     * until C2's graft service owns a real limb inventory.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> statsBranch() {
        return Commands.literal("stats")
                .executes(CorpunkCommand::statsSelf)
                .then(Commands.argument("target", EntityArgument.entity())
                        .executes(CorpunkCommand::statsTarget));
    }

    /**
     * {@code /corpunk graft hand <target>} installs the limb in that hand, {@code graft clear <target>}
     * takes everything corpunk owns off. Both are one-call wrappers over {@code HostAttributeSink}, so what
     * an operator sees here is exactly what C2 will call per tick of a real body.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> graftBranch() {
        return Commands.literal("graft")
                .then(Commands.literal("hand").then(Commands.argument("target", EntityArgument.entity())
                        .executes(CorpunkCommand::graftHand)))
                .then(Commands.literal("clear").then(Commands.argument("target", EntityArgument.entity())
                        .executes(CorpunkCommand::graftClear)));
    }

    /**
     * {@code /corpunk identify [1|2]} - the whole identification mechanism, driven by a command until the
     * surgery content arrives. It acts on the limb in the caller's hand and refuses anything that would
     * skip a step: level 2 reads the volume level 1 measured.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> identifyBranch() {
        return Commands.literal("identify")
                .executes(ctx -> identify(ctx, LimbIdentificationService.LEVEL_1))
                .then(Commands.argument("level", IntegerArgumentType.integer(1, 2))
                        .executes(ctx -> identify(ctx, IntegerArgumentType.getInteger(ctx, "level"))));
    }

    private static int identify(CommandContext<CommandSourceStack> ctx, int level)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        Player player = source.getPlayerOrException();
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof LimbItem)) {
            source.sendFailure(Component.translatable("corpunk.command.identify.needs_limb"));
            return 0;
        }
        LimbInstance limb = LimbItem.ofStack(stack);
        if (limb == null) {
            source.sendFailure(Component.translatable("corpunk.command.identify.unreadable"));
            return 0;
        }
        LimbShape preset = CorpunkDataRegistry.shape(LimbTemplates.presetShapeId(limb.limbId().asString(),
                limb.shapeId()));
        if (preset == null) {
            source.sendFailure(Component.translatable("corpunk.command.identify.unknown_shape"));
            return 0;
        }
        long seed = limb.id().getLeastSignificantBits();
        LimbInstance identified = level == LimbIdentificationService.LEVEL_2
                ? LimbIdentificationService.identifyLevel2(limb,
                        ShapeComposer.compose(preset, limb.generation()), seed)
                : LimbIdentificationService.identifyLevel1(limb, preset, seed);
        if (identified == null) {
            source.sendFailure(Component.translatable("corpunk.command.identify.refused"));
            return 0;
        }
        stack.setTag(LimbNbt.wrap(identified));
        LimbShape volume = ShapeComposer.compose(preset, identified.generation());
        byte[] snapshot = LimbIdentificationService.snapshot(volume);
        if (snapshot != null) {
            LimbDataStore.file(identified.generation().snapshotKey(), snapshot);
        }
        source.sendSuccess(() -> Component.translatable("corpunk.command.identify.done",
                limb.limbId().asString(), identified.generation().state().name()), true);
        return 1;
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
                        .then(Commands.argument("limb", StringArgumentType.string())
                                .suggests((ctx, builder) -> SharedSuggestionProvider
                                        .suggest(limbNames(), builder))
                                .executes(ctx -> giveLimb(ctx, "unknown"))
                                .then(Commands.literal("from")
                                        .then(Commands.argument("entity_type", StringArgumentType.word())
                                                .executes(ctx -> giveLimb(ctx,
                                                        StringArgumentType.getString(ctx, "entity_type"))))))));
    }

    /**
     * {@code /corpunk shape list} and
     * {@code shape bake <target> <limb> [via <source>] [rot "<x,y,z>"] [write <overwrite>]}.
     *
     * <p>The optional tail is repeated at every depth rather than chained once: brigadier is a tree, so a
     * node reachable only through {@code via} would make {@code shape bake <mob> <limb> write true}
     * untypeable. Each prefix also executes, so an incomplete command explains itself.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> shapeBranch() {
        return Commands.literal("shape")
                .then(Commands.literal("list").executes(CorpunkCommand::listShapes))
                .then(Commands.literal("bake").then(Commands.argument("target", EntityArgument.entity())
                        .executes(CorpunkCommand::explainBake)
                        .then(Commands.argument("limb", StringArgumentType.string())
                                .suggests(CorpunkCommand::suggestBakeable)
                                .executes(CorpunkCommand::explainBake)
                                .then(Commands.literal("via").then(Commands.argument("source",
                                        StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider
                                                .suggest(BAKE_SOURCES, builder))
                                        .executes(CorpunkCommand::explainBake)
                                        .then(rotTail())
                                        .then(writeTail())))
                                .then(rotTail())
                                .then(writeTail()))));
    }

    /** Degrees applied to the part before its cubes are read, so a bent arm bakes bent. */
    private static LiteralArgumentBuilder<CommandSourceStack> rotTail() {
        return Commands.literal("rot").then(Commands.argument("rot", StringArgumentType.string())
                .executes(CorpunkCommand::explainBake).then(writeTail()));
    }

    /** Writing is opt-in, and its argument says whether an existing file may be replaced. */
    private static LiteralArgumentBuilder<CommandSourceStack> writeTail() {
        return Commands.literal("write").then(Commands.argument("overwrite", BoolArgumentType.bool())
                .executes(CorpunkCommand::bakeShape));
    }

    private static int listShapes(CommandContext<CommandSourceStack> ctx) {
        List<String> lines = new ArrayList<>();
        for (LimbShape shape : CorpunkDataRegistry.shapes().values()) {
            lines.add(String.format(Locale.ROOT, "%s  %dx%dx%d  %d cells  %s", shape.id(), shape.width(),
                    shape.height(), shape.depth(), shape.cellCount(), shape.digest()));
        }
        lines.add(providers());
        print(ctx.getSource(), "limb shapes trusted by this server: " + CorpunkDataRegistry.shapeCount(),
                lines);
        return lines.size();
    }

    /**
     * Shapes may arrive from a file or from code, and the second route is invisible unless it is printed -
     * which is the whole reason an imported shape that looks wrong is hard to debug.
     */
    private static String providers() {
        if (ShapeProviders.size() == 0) return "no shape providers registered in code";
        List<String> out = new ArrayList<>();
        for (ShapeProvider provider : ShapeProviders.all()) {
            out.add(provider.source() + " @" + provider.priority());
        }
        return ShapeProviders.size() + " shape provider(s): " + String.join(", ", out);
    }

    /**
     * Every prefix of {@code shape bake} answers the operator's actual question - which limb, which source,
     * which flags - with the usage line and the target's real limb list.
     */
    private static int explainBake(CommandContext<CommandSourceStack> ctx) {
        List<String> limbs = bakeable(ctx);
        ctx.getSource().sendSuccess(() -> Component.literal("usage: /corpunk shape bake <target> <limb>"
                + " [via collision|render_model] [rot \"x,y,z\"] [write <overwrite>]"), false);
        ctx.getSource().sendSuccess(() -> Component.literal(limbs.isEmpty()
                ? "this target declares no limb to bake" : "bakeable: " + String.join(", ", limbs)), false);
        return limbs.size();
    }

    private static CompletableFuture<Suggestions> suggestBakeable(CommandContext<CommandSourceStack> ctx,
                                                                  SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(bakeable(ctx), builder);
    }

    /** Sorted by the anatomy's own order, which is the order a dump prints them in. */
    private static List<String> bakeable(CommandContext<CommandSourceStack> ctx) {
        Entity target;
        try {
            target = EntityArgument.getEntity(ctx, "target");
        } catch (CommandSyntaxException e) {
            return List.of();
        }
        return limbNamesOf(EntityAnatomyProbe.detect(target));
    }

    private static List<String> limbNamesOf(AnatomyIndex.Result found) {
        List<String> out = new ArrayList<>();
        for (AnatomySpec.LimbSpec part : found.spec().parts()) {
            out.add(part.limb().asString());
        }
        return out;
    }

    private static int bakeShape(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        Entity target = EntityArgument.getEntity(ctx, "target");
        LimbId limb = LimbId.parse(StringArgumentType.getString(ctx, "limb"));
        AnatomyIndex.Result found = EntityAnatomyProbe.detect(target);
        AnatomySpec.LimbSpec spec = findPart(found, limb);
        if (spec == null) {
            source.sendFailure(Component.literal(found.entityTypeId() + " declares no limb "
                    + limb.asString() + "; bakeable: " + String.join(", ", limbNamesOf(found))));
            return 0;
        }
        String via = given(ctx, "source") ? StringArgumentType.getString(ctx, "source") : null;
        BakeOutcome outcome = bake(source, target, spec, via, rotation(ctx));
        for (String note : outcome.notes()) {
            source.sendSystemMessage(Component.literal("note: " + note));
        }
        if (!outcome.ok()) {
            source.sendFailure(Component.literal(outcome.summary()));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(outcome.summary()), true);
        CP.log().info("baked {}:\n{}", outcome.shape().id(),
                ShapeDumpWriter.json(outcome.shape(), outcome.from()));
        return given(ctx, "overwrite") ? commit(ctx, outcome) : 1;
    }

    private static AnatomySpec.LimbSpec findPart(AnatomyIndex.Result found, LimbId limb) {
        for (AnatomySpec.LimbSpec part : found.spec().parts()) {
            if (part.limb().equals(limb)) return part;
        }
        return null;
    }

    /**
     * A dedicated server has no renderers, and {@code isDedicatedServer} is the side test common code is
     * allowed to make. The hit box still gives a shape there, so the command works on either side and says
     * plainly which evidence it used.
     */
    private static BakeOutcome bake(CommandSourceStack source, Entity target, AnatomySpec.LimbSpec spec,
                                    String via, double[] rot) {
        if (!source.getServer().isDedicatedServer()) {
            return ShapeBaker.bake(target, spec, via, rot);
        }
        if (via == null || BakeOutcome.VIA_COLLISION.equals(via.trim())) {
            return BakeOutcome.fromHitBox(spec, EntityAnatomyProbe.idOf(target.getType()));
        }
        return BakeOutcome.failed("render_model needs a client and this is a dedicated server, so "
                + "bake the shape in singleplayer and ship the file it writes");
    }

    /** Part rotations in degrees, or null to bake at the definition pose. */
    private static double[] rotation(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!given(ctx, "rot")) return null;
        String[] parts = StringArgumentType.getString(ctx, "rot").split(",");
        if (parts.length != 3) throw BAD_ROTATION.create();
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            try {
                out[i] = Double.parseDouble(parts[i].trim());
            } catch (NumberFormatException e) {
                throw BAD_ROTATION.create();
            }
        }
        return out;
    }

    /**
     * Commits the bake where a reload will read it back. The world's {@code datapacks} folder is the one
     * path common code can always ask for, and its parent is the world directory - which is deep enough
     * that the dev checkout has to be recognised by walking up rather than by assuming a fixed depth
     * ({@code <project>/run/saves/<world>} has two more levels in it than {@code <server>/<world>}).
     */
    private static int commit(CommandContext<CommandSourceStack> ctx, BakeOutcome outcome) {
        CommandSourceStack source = ctx.getSource();
        Path datapacks = source.getServer().getWorldPath(LevelResource.DATAPACK_DIR);
        Path root = ShapeDumpWriter.suggestRoot(datapacks == null ? null : datapacks.getParent(), datapacks);
        if (root == null) {
            source.sendFailure(Component.literal("this server has no writable data directory I can find"));
            return 0;
        }
        try {
            ShapeDumpWriter.Dump dump = ShapeDumpWriter.write(root, outcome.shape(), outcome.from(),
                    BoolArgumentType.getBool(ctx, "overwrite"));
            String file = show(root, dump.path());
            if (!dump.written()) {
                source.sendFailure(Component.literal("kept the existing " + file + " (digest " + dump.digest()
                        + "); pass write true to replace it)"));
                return 0;
            }
            source.sendSuccess(() -> Component.literal("wrote " + file + " (" + dump.bytes()
                    + " bytes, digest " + dump.digest() + ") under " + root + " - run /reload to read it back"),
                    true);
            return 1;
        } catch (IOException | RuntimeException e) {
            source.sendFailure(Component.literal("could not write the bake: " + e.getMessage()));
            return 0;
        }
    }

    /**
     * Brigadier 1.1 has no {@code hasArgument}, so the only probe for an optional tail is the lookup that
     * reports a missing name with {@code IllegalArgumentException}. The {@code Object.class} target matches
     * every argument type, so a present argument never fails the type check.
     */
    private static boolean given(CommandContext<CommandSourceStack> ctx, String name) {
        try {
            ctx.getArgument(name, Object.class);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** A path the operator can act on: relative to the pack root when that is possible. */
    private static String show(Path root, Path file) {
        try {
            return root.relativize(file).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return file.toString().replace('\\', '/');
        }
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

    /** {@code /corpunk stats} with no argument reads the executor's own body. */
    private static int statsSelf(CommandContext<CommandSourceStack> ctx) {
        Entity self = ctx.getSource().getEntity();
        if (self == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "the server console has no body; name a target: /corpunk stats <target>"));
            return 0;
        }
        return stats(ctx.getSource(), self);
    }

    private static int statsTarget(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        return stats(ctx.getSource(), EntityArgument.getEntity(ctx, "target"));
    }

    /**
     * The host attributes corpunk can write, each with its base value, its total, and the modifiers that
     * got it there. Corpunk's own aggregate is marked with {@code *} so an operator can tell "my mod is
     * wrong" from "another mod is fighting me" - the second case is the reason {@link HostAttributeSink}
     * matches on uuid rather than deleting anything that looks like ours.
     */
    private static int stats(CommandSourceStack source, Entity target) {
        if (!(target instanceof LivingEntity living)) {
            source.sendFailure(Component.literal(EntityAnatomyProbe.idOf(target.getType())
                    + " is not a living entity, so it has no attribute map to read"));
            return 0;
        }
        List<HostAttributeSink.Reading> rows = HostAttributeSink.read(living.getAttributes(),
                living.getUUID(), ModAttributesBridge.INSTANCE.forgeKeys(), HostAttributeSink.REGISTRY);
        List<String> lines = new ArrayList<>();
        ILimbBody body = BodyCaps.of(living);
        lines.add(bodySummary(body));
        int ours = 0;
        for (HostAttributeSink.Reading row : rows) {
            lines.add(row.forgeKey() + (row.attached() ? "" : "  (not attached to this entity type)")
                    + "  base " + LimbDisplay.number(row.base()) + "  total "
                    + LimbDisplay.number(row.total()));
            for (HostAttributeSink.Modifier m : row.modifiers()) {
                if (m.corpunk()) ours++;
                lines.add("  " + (m.corpunk() ? "* " : "  ") + m.name() + " "
                        + LimbDisplay.number(m.amount()) + " op" + m.operation() + " " + m.uuid());
            }
        }
        print(source, living.getName().getString() + " ("
                + EntityAnatomyProbe.idOf(living.getType()) + "): " + rows.size() + " attribute(s), "
                + ours + " corpunk modifier(s)", lines);
        return lines.size();
    }

    /**
     * Mounts the limb in the target's main hand onto the socket its anatomy declares for that limb type, then
     * recomputes the host from the whole body. That turns this command into a check of the storage path rather
     * than only of the sink: running it twice with the same item is idempotent, a second limb replaces the one
     * on its socket, the result survives a relog and a respawn, and {@code graft clear} takes limbs off instead
     * of only deleting modifiers.
     *
     * <p>The item stays in the hand. Moving inventory is M2's rule (warn first, enforce later), and a command
     * that silently ate an item would make the storage test destructive.
     */
    private static int graftHand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        LivingEntity living = livingTarget(ctx);
        if (living == null) return 0;
        LimbInstance held = LimbItem.ofStack(living.getItemBySlot(EquipmentSlot.MAINHAND));
        if (held == null) {
            source.sendFailure(Component.literal(living.getName().getString() + "'s main hand carries no"
                    + " readable limb; try /corpunk limb give " + living.getScoreboardName() + " <limb>"));
            return 0;
        }
        LimbBody body = BodyCaps.mutable(living);
        if (body == null) {
            source.sendFailure(Component.literal("this build could not read " + living.getName().getString()
                    + "'s limb body; /corpunk stats " + living.getScoreboardName() + " says why"));
            return 0;
        }
        AnatomyIndex.Result anatomy = EntityAnatomyProbe.detect(living);
        BodySocket socket = anatomy.spec() == null ? null : anatomy.spec().socketFor(held.limbId());
        if (socket == null) {
            source.sendFailure(Component.literal(anatomy.entityTypeId() + " declares no socket for limb "
                    + held.limbId().asString() + "; its sockets are " + socketNames(body.sockets())));
            return 0;
        }
        if (!body.install(held, socket)) {
            source.sendFailure(Component.literal(body.anatomyId() + " refused to mount " + socket + " - "
                    + (body.isReadOnly() ? rejection(body) : "socket not declared")));
            return 0;
        }
        List<HostAttributeSink.Applied> applied = GraftService.recompute(living, body);
        List<String> lines = new ArrayList<>();
        for (ModifierPlan plan : GraftMath.planFor(held, ModAttributesBridge.INSTANCE)) {
            lines.add(held.limbId().asString() + " " + plan.sourceKey() + " "
                    + LimbDisplay.number(held.attributes().get(plan.sourceKey(), 0.0)) + " -> "
                    + LimbDisplay.number(plan.value()) + " on " + plan.forgeKey());
        }
        for (HostAttributeSink.Applied a : applied) {
            lines.add("wrote " + a.name() + " " + LimbDisplay.number(a.amount()) + " op" + a.operation()
                    + " uuid " + a.uuid());
        }
        print(source, "grafted " + held.limbId().asString() + " onto " + socket + " of "
                + living.getName().getString() + " (vitality " + LimbDisplay.percent(held.vitality())
                + ", body rev " + body.revision() + "): " + applied.size() + " modifier(s), stored in"
                + " corpunk_body so a relog keeps them", lines);
        return applied.size();
    }

    /**
     * Limbs first, modifiers second. Detaching is the path the surgery menu will use, and clearing only the
     * attributes would leave a body whose tooltip still lists grafts with no numbers behind them.
     */
    private static int graftClear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        LivingEntity living = livingTarget(ctx);
        if (living == null) return 0;
        LimbBody body = BodyCaps.mutable(living);
        int detached = body == null ? 0 : body.detachAll();
        int removed = GraftService.clear(living);
        source.sendSuccess(() -> Component.literal("detached " + detached + " limb(s) and removed " + removed
                + " corpunk modifier(s) from " + living.getName().getString()
                + "; every attribute is back to its base value"), true);
        return removed;
    }

    /**
     * The storage half of {@code /corpunk stats}: which anatomy the body came from, how many accepted edits it
     * has seen, and what is mounted where. This is how the relog test is readable - a graft lost to a reload
     * shows up as "rev 0, 0 of n socket(s) filled" while the attribute rows still show the modifier this tick
     * wrote, and a body frozen by an unreadable tag says so instead of looking empty.
     */
    private static String bodySummary(@Nullable ILimbBody body) {
        if (body == null) return "no limb body attached (only living entities carry one)";
        List<String> mounted = new ArrayList<>();
        for (BodySocket socket : body.sockets()) {
            LimbInstance limb = body.at(socket);
            if (limb != null) {
                mounted.add(socket.id() + "=" + limb.limbId().asString() + " "
                        + LimbDisplay.percent(limb.vitality()));
            }
        }
        int credited = body.graftLimbs().size() - body.limbs().size();
        return "body " + body.anatomyId() + " rev " + body.revision() + ", " + mounted.size() + " of "
                + body.sockets().size() + " socket(s) filled: "
                + (mounted.isEmpty() ? "(none)" : String.join(", ", mounted))
                + (credited > 0 ? " | " + credited + " refused limb(s) still credited (N0009/N0005)" : "")
                + (body.isReadOnly() ? " [READ-ONLY: " + rejection(body) + "]" : "")
                + (body.issues().isEmpty() || body.isReadOnly() ? ""
                : " | " + body.issues().size() + " issue(s), see the log");
    }

    private static String socketNames(Collection<BodySocket> sockets) {
        List<String> out = new ArrayList<>();
        for (BodySocket socket : sockets) out.add(socket.id());
        return out.isEmpty() ? "(none)" : String.join(", ", out);
    }

    private static String rejection(ILimbBody body) {
        ValidationIssue reject = body.rejectReason();
        return reject == null ? "corpunk_body is unreadable" : reject.formatted();
    }

    /** null, with the failure already sent, when the named entity cannot carry limbs. */
    @Nullable
    private static LivingEntity livingTarget(CommandContext<CommandSourceStack> ctx)
            throws CommandSyntaxException {
        Entity target = EntityArgument.getEntity(ctx, "target");
        if (target instanceof LivingEntity living) return living;
        ctx.getSource().sendFailure(Component.literal(EntityAnatomyProbe.idOf(target.getType())
                + " is not a living entity, so there is nothing to graft onto"));
        return null;
    }

    private static int dump(CommandSourceStack source, AnatomyIndex.Result result) {
        List<String> lines = AnatomyDump.lines(result);
        print(source, result.procedural() ? "no datapack covers this mob, so this is a guess"
                : "anatomy resolved", lines);
        return lines.size();
    }

    /**
     * {@code /corpunk debug decay} - the corpse book as the tick sees it: rows, the last slice's cost, stage
     * counts, and which rows the ledger could not price. The {@code millis_last_tick_batch} line is the M1
     * acceptance gate for ADR-0003, so it is printed before the rows rather than after a 200-line dump.
     */
    private static int debugDecay(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        print(ctx.getSource(), "[corpunk] corpse ledger",
                List.of(DecayService.report(server, LINE_LIMIT).split("\n", -1)));
        return DecayService.ledgerOf(server).size();
    }

    /**
     * {@code /corpunk debug decay seed [count]} - files probe rows so the 200-corpse budget check from the
     * plan is runnable in a fresh world, before C3b's death handler exists.
     *
     * <p>Deaths are spread backwards over the flesh half-life, so one seed produces corpses in every stage
     * instead of two hundred identical ones. The uuids are derived from the index, not random: running the
     * command twice reaches the same rows and reports "0 new", and {@code decay clear} can find them again
     * without a list of ids saved somewhere.
     */
    private static int debugDecaySeed(CommandContext<CommandSourceStack> ctx) {
        int count = IntegerArgumentType.getInteger(ctx, "count");
        MinecraftServer server = ctx.getSource().getServer();
        CorpseLedger ledger = DecayService.ledgerOf(server);
        long now = server.overworld().getGameTime();
        int added = 0;
        for (int i = 0; i < count; i++) {
            UUID probe = probeId(i);
            if (!ledger.knows(probe)) added++;
            ledger.record(probe, now - (long) i * 3_000L, List.of("corpunk:arm_left"), DecayCurves.ZOMBIE);
        }
        print(ctx.getSource(), "[corpunk] seeded " + count + " probe corpse(s), " + added + " new; ledger holds "
                + ledger.size() + " row(s); deaths spaced 3000 ticks apart from " + now + " back to "
                + (now - (long) Math.max(0, count - 1) * 3_000L) + ", so one seed spans every decay stage. "
                + "Run /corpunk debug decay in a second for the tick cost, then /corpunk debug decay clear"
                + " to undo this.", List.of());
        return added;
    }

    /** Only rows this command filed, matched by the uuid half {@link #probeId} fixes. */
    private static int debugDecayClear(CommandContext<CommandSourceStack> ctx) {
        CorpseLedger ledger = DecayService.ledgerOf(ctx.getSource().getServer());
        int dropped = ledger.forgetWhere(entry ->
                entry.corpseId().getMostSignificantBits() == PROBE_UUID_HIGH);
        print(ctx.getSource(), "[corpunk] dropped " + dropped + " probe row(s); ledger holds "
                + ledger.size() + " row(s). Rows a real corpse filed are untouched.", List.of());
        return dropped;
    }

    /**
     * {@code /corpunk debug decay prune} - the only eviction that acts on stale rows, and the reason the
     * sweep is allowed to merely <em>report</em> them. Rows past the grace period with no loaded body go; a
     * body that was merely out of render distance re-files itself when its chunk loads, so a wrong call here
     * costs a missed reading rather than a corpse.
     */
    private static int debugDecayPrune(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        CorpseLedger ledger = DecayService.ledgerOf(server);
        int stale = DecayService.staleCandidates(server);
        int dropped = DecayService.prune(server);
        print(ctx.getSource(), "[corpunk] pruned " + dropped + " of " + stale + " stale row(s); ledger holds "
                + ledger.size() + " row(s), " + DecayService.loadedCorpseIds(server).size()
                + " body(bodies) loaded.", List.of());
        return dropped;
    }

    /**
     * The channel table: every declared message, whether this build has a codec for it, what a sample costs on
     * the wire, and whether it survives encode-decode-encode. Runs with no connection, so it answers "is the
     * protocol intact" from a dedicated server console as well as from inside a world.
     */
    private static int debugNet(CommandContext<CommandSourceStack> ctx) {
        List<String> lines = new java.util.ArrayList<>();
        int wired = 0;
        int stable = 0;
        for (CorpunkChannel.Probe probe : CorpunkChannel.probe()) {
            if (!probe.registered()) {
                lines.add(String.format("  %-22s id=%-2d %-4s %6s  codec pending", probe.kind().label(),
                        probe.kind().id(), probe.kind().side(), "-"));
                continue;
            }
            wired++;
            if (probe.roundTripOk()) stable++;
            lines.add(String.format("  %-22s id=%-2d %-4s %5dB  %s", probe.kind().label(), probe.kind().id(),
                    probe.kind().side(), probe.bytes(),
                    probe.roundTripOk() ? "round-trip ok" : "MISMATCH: " + probe.note()));
        }
        print(ctx.getSource(), "[corpunk] corpunk:" + CorpunkChannel.NAME + " v" + CorpunkChannel.VERSION
                + " ready=" + CorpunkChannel.isReady() + "; wired " + wired + "/" + WireKind.values().length
                + ", stable " + stable + "/" + wired + "; sent=" + CorpunkChannel.sentCount()
                + " received=" + CorpunkChannel.receivedCount(), lines);
        return stable;
    }

    /** Re-push a body document to everyone tracking that entity, which is how the second-client test is run. */
    private static int debugNetSync(CommandContext<CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.world.entity.Entity target = EntityArgument.getEntity(ctx, "target");
        int revision = LimbStatePackets.push(target);
        if (target instanceof net.minecraft.server.level.ServerPlayer player) {
            CorpunkChannel.sendToPlayer(S2CDataSync.ofServer(), player);
        }
        print(ctx.getSource(), "[corpunk] pushed limb revision " + revision + " for " + target.getUUID()
                + (revision < 0 ? " (no body to describe)" : "")
                + "; channel sent=" + CorpunkChannel.sentCount(), List.of());
        return revision;
    }

    private static UUID probeId(int index) {
        return new UUID(PROBE_UUID_HIGH, index);
    }

    private static void print(CommandSourceStack source, String headline, List<String> lines) {        source.sendSystemMessage(Component.literal(headline));
        for (int i = 0; i < Math.min(LINE_LIMIT, lines.size()); i++) {
            source.sendSystemMessage(Component.literal(lines.get(i)));
        }
        if (lines.size() > LINE_LIMIT) {
            source.sendSystemMessage(Component.literal("... " + (lines.size() - LINE_LIMIT)
                    + " more line(s), see the server log"));
        }
    }
}
