package dev.utf28.corpunk.data.shape;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.shape.ShapeDoc;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reloads every {@link ShapeProvider} with the resource pack stack, then publishes one frozen
 * {@link LimbShapeRegistry}.
 *
 * <p>Reading happens in {@link #prepare} and the swap in {@link #apply}: the prepare phase runs off
 * the main thread, so nothing there may touch game state, and the apply phase is the only moment the
 * visible shape set changes.
 */
public final class CorpunkShapeLoader extends SimplePreparableReloadListener<List<LimbShapeRegistry.Batch>> {

    /** Datagen and the bake command reuse this instance so pretty-printed files stay identical. */
    public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    @Override
    protected List<LimbShapeRegistry.Batch> prepare(ResourceManager rm, ProfilerFiller profiler) {
        LoadContext ctx = new LoadContext(ShapeDoc.MAX_EDGE, GSON);
        List<LimbShapeRegistry.Batch> batches = new ArrayList<>();
        for (ShapeProvider provider : CorpunkShapes.providers()) {
            Map<String, LimbShape> shapes;
            try {
                shapes = provider.provide(rm, ctx);
            } catch (RuntimeException e) {
                // A provider is a system boundary: foreign code may throw, but it may not take the
                // reload with it. Only its own shapes disappear.
                CP.log().warn("corpunk shape provider {} threw {}", provider.source(), e.toString(), e);
                ctx.report(ValidationIssue.error("S0019", provider.source(), null,
                        "provider threw " + e.getClass().getSimpleName() + ": " + e.getMessage()));
                shapes = Map.of();
            }
            batches.add(new LimbShapeRegistry.Batch(provider.source(), provider.priority(), shapes, ctx.drain()));
        }
        return batches;
    }

    @Override
    protected void apply(List<LimbShapeRegistry.Batch> batches, ResourceManager rm, ProfilerFiller profiler) {
        LimbShapeRegistry registry = LimbShapeRegistry.from(batches);
        CorpunkShapes.publish(registry);

        for (ValidationIssue issue : registry.issues()) {
            CP.log().warn("{}", issue.formatted());
        }
        CP.log().info("corpunk limb shapes: {} loaded, {} issues, {} blocking",
                registry.size(), registry.issues().size(), registry.blockingIssues().size());
    }

    @Override
    public String getName() {
        return "corpunk:limb_shapes";
    }

    /**
     * Self-registration, so no other package has to know the loader exists. One instance per reload
     * cycle is fine: it holds no state between them, the snapshot lives in {@link CorpunkShapes}.
     */
    public static void register(IEventBus gameBus) {
        gameBus.register(CorpunkShapeLoader.class);
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new CorpunkShapeLoader());
    }
}
