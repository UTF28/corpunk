package dev.utf28.corpunk.data.shape;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.ValidationIssue;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The datapack channel: {@code data/<ns>/limb_shape/<ns>/<name>.json} turned into shapes.
 *
 * <p>Every file is guarded on its own. One typo must cost one shape, not the reload: an exception
 * escaping here fails the whole {@code ResourceManager} pass and puts the player on the datapack
 * error screen, which {@code docs/dev/数据格式.md} §4 forbids. The document/type/compile guards are
 * {@link ShapeFileReader}'s; this class keeps only what it is the only one to see, which is the stream.
 */
public final class JsonShapeProvider implements ShapeProvider {

    /** Root folder under {@code data/<namespace>/}; the same tree every pack may contribute to. */
    public static final String FOLDER = "limb_shape";

    /** Highest priority wins, so a mod that wants to override committed shapes must use a negative one. */
    public static final int PRIORITY = 0;

    @Override
    public int priority() {
        return PRIORITY;
    }

    @Override
    public String source() {
        return "corpunk:datapack";
    }

    @Override
    public Map<String, LimbShape> provide(ResourceManager rm, LoadContext ctx) {
        Map<String, LimbShape> out = new HashMap<>();
        Set<String> seen = new HashSet<>();
        Map<ResourceLocation, Resource> files = rm.listResources(FOLDER,
                path -> path.getPath().endsWith(".json"));
        // listResources already collapses pack overrides, but its iteration order is pack order and
        // therefore not something two installs may rely on; sort by id so a duplicate-id warning is.
        List<ResourceLocation> ordered = new ArrayList<>(files.keySet());
        ordered.sort(ResourceLocation::compareNamespaced);

        for (ResourceLocation file : ordered) {
            Resource resource = files.get(file);
            JsonElement parsed;
            try (BufferedReader reader = resource.openAsReader()) {
                parsed = JsonParser.parseReader(reader);
            } catch (JsonParseException | IllegalStateException e) {
                // parseReader turns malformed text into JsonSyntaxException, which is unchecked: not
                // catching it here would let one typo cost the whole reload instead of one shape.
                ctx.report(ValidationIssue.error("S0015", file.toString(), null,
                        "malformed JSON: " + e.getMessage()));
                continue;
            } catch (IOException e) {
                ctx.report(ValidationIssue.error("S0016", file.toString(), null,
                        "could not be read: " + e.getMessage()));
                continue;
            }

            Optional<LimbShape> shape =
                    ShapeFileReader.fromJson(file.toString(), parsed, ctx.maxEdge(), ctx);
            if (shape.isEmpty()) continue;

            String id = shape.get().id();
            if (!seen.add(id)) {
                ctx.report(ValidationIssue.error("S0018", id, null,
                        "two files in " + FOLDER + " declare the same shape id; the later one is dropped"));
                continue;
            }
            out.put(id, shape.get());
        }
        return out;
    }
}
