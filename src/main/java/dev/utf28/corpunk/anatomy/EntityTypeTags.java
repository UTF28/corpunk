package dev.utf28.corpunk.anatomy;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * The single place the identification path touches Minecraft's tag system.
 *
 * <p>It asks {@link EntityType#is(TagKey)} about the tags the loaded table references, rather than asking
 * what tags a type has: a spec can only match a tag somebody wrote down, and vanilla's own entity types
 * carry enough tags of their own that enumerating them would dwarf the handful of corpunk ones.
 *
 * <p>The candidate list arrives in the JSON spelling ({@code #corpunk:humanoid}). A malformed one can
 * never match, so it is dropped here instead of throwing - {@code AnatomyJson} is what should have caught
 * it, and a command must not crash over a typo in a compat pack.
 */
public final class EntityTypeTags {

    private EntityTypeTags() {
    }

    /** Sorted, so {@code /corpunk anatomy dump} prints the same text on every machine. */
    public static List<String> matching(EntityType<?> type, Collection<String> candidates) {
        if (type == null || candidates == null || candidates.isEmpty()) return List.of();
        List<String> out = new ArrayList<>();
        for (String raw : new TreeSet<>(candidates)) {
            TagKey<EntityType<?>> tag = parse(raw);
            if (tag != null && type.is(tag)) out.add(raw);
        }
        return List.copyOf(out);
    }

    /** Every tag the loaded specs reference, which is the only set worth asking about. */
    public static List<String> referenced(Iterable<AnatomySpec> specs) {
        TreeSet<String> out = new TreeSet<>();
        for (AnatomySpec spec : specs) {
            String tag = spec.tag();
            if (tag != null && !tag.isBlank() && parse(tag) != null) out.add(tag);
        }
        return List.copyOf(out);
    }

    private static TagKey<EntityType<?>> parse(String spelled) {
        if (spelled == null || spelled.length() < 2 || spelled.charAt(0) != '#') return null;
        // tryParse, not the constructor: 1.20.1 marks both ResourceLocation ctors deprecated for removal,
        // and null for a malformed id is exactly the "drop it" behaviour a typo'd compat tag needs.
        ResourceLocation id = ResourceLocation.tryParse(spelled.substring(1));
        return id == null ? null : TagKey.create(Registries.ENTITY_TYPE, id);
    }
}
