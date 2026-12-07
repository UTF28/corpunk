package dev.utf28.corpunk.client.render;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * A dotted path to a rendered body part, e.g. {@code root.left_arm} for vanilla models or a
 * GeckoLib bone name. Anatomy JSON stores these as strings, so a resource pack can point at a
 * modded model's bone without corpunk knowing that model exists.
 */
public final class PartPath {

    private final List<String> segments;

    private PartPath(List<String> segments) {
        this.segments = List.copyOf(segments);
    }

    public static PartPath parse(String dotted) {
        if (dotted == null || dotted.isBlank()) return new PartPath(List.of());
        List<String> out = new ArrayList<>();
        for (String s : dotted.split("\\.")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        // Vanilla models name the root part "root"; walking through it is a no-op.
        if (!out.isEmpty() && "root".equals(out.get(0))) out.remove(0);
        return new PartPath(out);
    }

    public List<String> segments() {
        return Collections.unmodifiableList(segments);
    }

    public boolean isEmpty() {
        return segments.isEmpty();
    }

    /**
     * Walks the model from its root. Empty when the model exposes no accessible root or a segment
     * is missing; callers treat that as "this limb has nothing to hide" rather than an error.
     */
    public Optional<ModelPart> resolve(EntityModel<?> model) {
        if (model == null) return Optional.empty();
        ModelPart root = model instanceof HierarchicalModel hm ? hm.root() : null;
        return resolve(root);
    }

    public Optional<ModelPart> resolve(ModelPart root) {
        ModelPart current = root;
        for (String segment : segments) {
            if (current == null) return Optional.empty();
            current = current.getChild(segment);
        }
        return Optional.ofNullable(current);
    }

    @Override
    public String toString() {
        return String.join(".", segments);
    }
}
