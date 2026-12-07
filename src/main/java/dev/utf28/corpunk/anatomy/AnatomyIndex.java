package dev.utf28.corpunk.anatomy;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.core.anatomy.ProvenanceKind;
import dev.utf28.corpunk.core.anatomy.RecognitionProvenance;
import dev.utf28.corpunk.core.anatomy.ResolutionLadder;
import dev.utf28.corpunk.data.CorpunkDataRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * The identification ladder wired to the loaded tables: explicit id, then tag, then inherited parts, and
 * a procedural body when nothing matched.
 *
 * <p>{@link #resolve(String, Collection, FallbackFactory.Box, Map, int)} takes the table and the box as
 * arguments so the whole rule set is testable without a level, a registry, or a player standing in the
 * world - {@code EntityAnatomyProbe} is the only thing that reads Minecraft to fill them in.
 */
public final class AnatomyIndex {

    /** Matches {@code CorpunkConfig}'s default grid limit; the cavity clamp has to pick one. */
    public static final int DEFAULT_MAX_EDGE = 16;

    /** The merged spec plus the reason it was chosen. Never null, never part-less without a note. */
    public record Result(String entityTypeId, AnatomySpec spec, RecognitionProvenance provenance) {

        public int partCount() {
            return spec.parts().size();
        }

        public boolean procedural() {
            return provenance.kind() == ProvenanceKind.PROCEDURAL;
        }
    }

    private AnatomyIndex() {
    }

    public static Result resolve(String entityTypeId, Collection<String> entityTypeTags,
                                 FallbackFactory.Box box) {
        return resolve(entityTypeId, entityTypeTags, box, CorpunkDataRegistry.anatomies(),
                DEFAULT_MAX_EDGE);
    }

    public static Result resolve(String entityTypeId, Collection<String> entityTypeTags,
                                 FallbackFactory.Box box, int maxEdge) {
        return resolve(entityTypeId, entityTypeTags, box, CorpunkDataRegistry.anatomies(), maxEdge);
    }

    public static Result resolve(String entityTypeId, Collection<String> entityTypeTags,
                                 FallbackFactory.Box box, Map<String, AnatomySpec> byId, int maxEdge) {
        FallbackFactory.Box body = box == null ? FallbackFactory.Box.of(1, 1, 1) : box;
        ResolutionLadder.Resolution hit = ResolutionLadder.resolve(entityTypeId, entityTypeTags, byId);
        if (hit == null) {
            AnatomySpec generated = FallbackFactory.procedural(entityTypeId, body, maxEdge);
            return new Result(entityTypeId, generated, RecognitionProvenance.procedural(
                    generated.id(), FallbackFactory.planFor(body),
                    "no anatomy spec covers " + entityTypeId, List.of()));
        }
        ResolutionLadder.Inheritance merged = hit.inherit(byId);
        List<String> notes = new ArrayList<>();
        if (merged.effective().parts().isEmpty()) {
            notes.add("the winning spec declares no parts and inherits none, so nothing on this body"
                    + " can be harvested");
        }
        String via = hit.kind() == ProvenanceKind.EXPLICIT ? entityTypeId : hit.spec().tag();
        return new Result(entityTypeId, merged.effective(),
                RecognitionProvenance.from(hit, merged, via, notes));
    }
}
