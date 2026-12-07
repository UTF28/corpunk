package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The one renderer for "what is this spec made of", shared by {@code /corpunk anatomy dump} and
 * {@code /corpunk debug data}.
 *
 * <p>Keeping it in one place matters more than it looks: the dump is what a pack author pastes into a bug
 * report, and two renderers drift until the two commands disagree about the same limb.
 *
 * <p>Shape lookup is injected rather than reaching for a registry, so this stays testable without a
 * server and usable for a spec that was never published (a procedural fallback has no file).
 */
public final class AnatomyText {

    private AnatomyText() {
    }

    public static String block(AnatomySpec spec, Function<String, LimbShape> shapes) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("anatomy ").append(spec.id()).append('\n');
        sb.append("  priority   = ").append(spec.priority())
                .append("   target = ").append(enumerated(spec.entityTypes()))
                .append(spec.tag() == null ? "" : " tag=" + spec.tag()).append('\n');
        sb.append("  fallback   = ").append(spec.fallback() == null || spec.fallback().isBlank()
                ? "(none)" : spec.fallback()).append('\n');
        sb.append("  cavity     = ").append(spec.cavityWidth()).append('x').append(spec.cavityHeight())
                .append('x').append(spec.cavityDepth()).append('\n');
        List<AnatomySpec.LimbSpec> parts = spec.parts();
        sb.append("  parts      = ").append(parts.size()).append('\n');
        for (int i = 0; i < parts.size(); i++) {
            sb.append("    ").append(i).append(' ').append(line(parts.get(i), spec, shapes)).append('\n');
        }
        return sb.toString().trim();
    }

    /**
     * The shape column is where the interesting failure lives: a referenced-but-unpublished shape
     * silently degrades to derived geometry, and {@code MISSING} is the only visible trace of it.
     */
    private static String line(AnatomySpec.LimbSpec part, AnatomySpec spec,
                               Function<String, LimbShape> shapes) {
        LimbShape shape = part.shapeRef().isEmpty() ? null : shapes.apply(part.shapeRef());
        String geometry;
        if (shape != null) {
            geometry = shape.id() + " " + shape.width() + "x" + shape.height() + "x" + shape.depth()
                    + " n=" + shape.cellCount() + " pins=" + shape.connectors().size()
                    + " digest=" + shape.digest();
        } else if (part.shapeRef().isEmpty()) {
            geometry = "(derived " + part.derive() + ")";
        } else {
            geometry = "MISSING " + part.shapeRef() + " -> derived " + part.derive();
        }
        BodySocket socket = part.socket();
        return socket.id() + " <- " + part.limb().asString() + "  shape=" + geometry
                + "  hit=" + centre(part) + "+" + radius(part)
                + "  mass=" + part.baseAttributes().getOrDefault("corpunk:mass", 0.0);
    }

    private static String centre(AnatomySpec.LimbSpec part) {
        return bracket(part.hitCenter());
    }

    /**
     * Sorted, because {@code entityTypes} arrives as an immutable set whose iteration order is a hash
     * detail. Dump text is diffed by CI and pasted between machines, so it cannot reshuffle itself.
     */
    private static String enumerated(Collection<String> ids) {
        return new TreeSet<>(ids).toString();
    }

    private static String radius(AnatomySpec.LimbSpec part) {
        return bracket(part.hitRadius());
    }

    private static String bracket(List<Double> v) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < v.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(String.format(Locale.ROOT, "%.2f", v.get(i)));
        }
        return sb.append(')').toString();
    }
}
