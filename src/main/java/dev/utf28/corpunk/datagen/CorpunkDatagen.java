package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.CP;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.concurrent.CompletableFuture;

/**
 * Registers the shipped data with {@code runData}. Everything under {@code src/generated/resources} comes
 * from a provider listed here, because that folder is datagen-owned: a file no provider emits is a file
 * the next run has no reason to keep, and the only way to tell "deleted on purpose" from "forgot to commit"
 * is to know that nothing lives there which is not reproducible.
 *
 * <p>Splitting by {@code includeServer}/{@code includeClient} keeps a server-only datagen run from writing
 * the lang files, which matters for CI more than for us: it lets the data half be checked without the
 * asset half existing.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CorpunkDatagen {

    private CorpunkDatagen() {
    }

    @SubscribeEvent
    public static void gather(GatherDataEvent event) {
        DataGenerator gen = event.getGenerator();
        PackOutput out = gen.getPackOutput();
        CompletableFuture<HolderLookup.Provider> lookup = event.getLookupProvider();

        gen.addProvider(event.includeServer(), new CorpunkAnatomyProvider(out));
        gen.addProvider(event.includeServer(), new CorpunkShapeProvider(out));
        gen.addProvider(event.includeServer(),
                new CorpunkEntityTagProvider(out, lookup, event.getExistingFileHelper()));
        gen.addProvider(event.includeServer(),
                new CorpunkItemTagProvider(out, lookup, event.getExistingFileHelper()));
        gen.addProvider(event.includeClient(), new CorpunkLangProvider(out));
    }
}
