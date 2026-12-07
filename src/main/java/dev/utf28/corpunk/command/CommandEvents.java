package dev.utf28.corpunk.command;

import dev.utf28.corpunk.CP;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Hooks the debug commands onto the game bus so the command package owns its own registration - the
 * plan's rule is that nothing gets appended to a shared events class.
 *
 * <p>The bus is spelled out instead of relying on the annotation default: {@code RegisterCommandsEvent}
 * is a game-bus event, and a subscriber registered on the mod bus simply never fires, which looks like a
 * broken command rather than a missing registration.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CommandEvents {

    private CommandEvents() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CorpunkCommand.register(event.getDispatcher());
    }
}
