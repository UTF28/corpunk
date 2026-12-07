package dev.utf28.corpunk.anatomy;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.AnatomyText;
import dev.utf28.corpunk.data.CorpunkDataRegistry;

import java.util.ArrayList;
import java.util.List;

/**
 * The text behind {@code /corpunk anatomy dump}.
 *
 * <p>Kept as a pure function over an {@link AnatomyIndex.Result} so an L2 test can assert the exact
 * wording: this is the surface pack authors paste into bug reports, and the B2 acceptance criterion is a
 * printed provenance, not an internal enum.
 */
public final class AnatomyDump {

    private AnatomyDump() {
    }

    public static List<String> lines(AnatomyIndex.Result result) {
        List<String> out = new ArrayList<>();
        out.add("anatomy for " + result.entityTypeId() + "  (table digest "
                + CorpunkDataRegistry.digest() + ")");
        out.addAll(result.provenance().describe());
        AnatomySpec spec = result.spec();
        for (String line : AnatomyText.block(spec, CorpunkDataRegistry::shape).split("\n")) {
            out.add("  " + line);
        }
        return List.copyOf(out);
    }

    public static String text(AnatomyIndex.Result result) {
        return String.join("\n", lines(result));
    }
}
