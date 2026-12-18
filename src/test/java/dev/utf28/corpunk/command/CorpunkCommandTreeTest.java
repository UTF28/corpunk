package dev.utf28.corpunk.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The command line an operator types has to parse, and the ids the completion list prints have to be
 * typeable exactly as printed.
 *
 * <p>Both failures this class guards were found in game, not in review. Brigadier's {@code word()} and the
 * unquoted half of {@code string()} stop at the first character outside {@code [0-9A-Za-z_.+]}, so a
 * namespaced id typed unquoted leaves the reader mid-token and the dispatcher answers "expected whitespace
 * to end one argument" with the caret just before the colon - a message that names neither the argument nor
 * the quotes it wanted. And a player-only target argument refuses a uuid at parse time, before anyone asks
 * whether that uuid happens to be a player, which made the suggestion {@code graft} prints unfollowable.
 */
class CorpunkCommandTreeTest {

    private static CommandDispatcher<CommandSourceStack> dispatcher;

    @BeforeAll
    static void buildTheTree() {
        dispatcher = new CommandDispatcher<>();
        CorpunkCommand.register(dispatcher);
    }

    @Test
    void aLimbIdNeedsNoQuotes() throws CommandSyntaxException {
        assertFalse(leavesInput("limb give target limb", "corpunk:torso"),
                "the completion list prints corpunk:torso, so corpunk:torso has to parse");
    }

    @Test
    void anEntityTypeNeedsNoQuotes() throws CommandSyntaxException {
        assertFalse(leavesInput("limb give target limb from entity_type", "minecraft:zombie"),
                "from <entity_type> is a resource id too");
    }

    @Test
    void theLimbBakedFromAnEntityNeedsNoQuotes() throws CommandSyntaxException {
        assertFalse(leavesInput("shape bake target limb", "corpunk:left_arm"));
    }

    @Test
    void anAnatomySpecIdNeedsNoQuotes() throws CommandSyntaxException {
        assertFalse(leavesInput("anatomy dump spec id", "corpunk:zombie"));
    }

    @Test
    void aLimbCanBeGivenToAnEntityThatIsNotAPlayer() {
        assertDoesNotThrow(() -> typeOf("limb give target")
                        .parse(new StringReader("e50acda5-f3c7-47fc-9898-58ab29bc35fa")),
                "a player-only argument refuses every uuid, including a player's");
    }

    @Test
    void aSocketIdStaysAPlainWord() {
        assertFalse(typeOf("graft socket target socket") instanceof ResourceLocationArgument,
                "a socket id is not a resource location; ResourceLocation would invent a namespace for it");
    }

    /** Whether the argument at {@code path} leaves anything unread after {@code typed}. */
    private static boolean leavesInput(String path, String typed) throws CommandSyntaxException {
        StringReader reader = new StringReader(typed);
        typeOf(path).parse(reader);
        return reader.canRead();
    }

    private static ArgumentType<?> typeOf(String path) {
        CommandNode<CommandSourceStack> node =
                assertInstanceOf(CommandNode.class, dispatcher.getRoot().getChild("corpunk"),
                        "the corpunk root is missing");
        for (String segment : path.split(" ")) {
            node = node.getChild(segment);
            assertInstanceOf(CommandNode.class, node, "no node named " + segment + " in " + path);
        }
        return assertInstanceOf(ArgumentCommandNode.class, node, path + " is not an argument").getType();
    }
}
