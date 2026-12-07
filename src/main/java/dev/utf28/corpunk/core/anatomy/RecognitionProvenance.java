package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Why this spec, said in a way a resource-pack author can act on.
 *
 * <p>Plan §6.4 makes provenance part of the contract rather than a debug nicety: "the zombie's arms look
 * generic" is unanswerable from the merged spec alone, because inheritance erases where a part came
 * from. Keeping {@code matchedVia} (the id or tag that fired) plus a per-socket origin turns that into
 * one line of {@code /corpunk anatomy dump}.
 *
 * @param kind        which rung fired
 * @param specId      the spec that answered, generated id included
 * @param hops        how many {@code fallback} ancestors were walked to fill the gaps
 * @param matchedVia  the entity id, the tag string, or a description of the guess
 * @param partOrigin  socket -> where that limb came from; absent sockets are procedural
 * @param notes       anything the merged spec cannot show, e.g. a dangling shape reference
 */
public record RecognitionProvenance(ProvenanceKind kind,
                                    String specId,
                                    int hops,
                                    String matchedVia,
                                    Map<BodySocket, ProvenanceKind> partOrigin,
                                    List<String> notes) {

    public RecognitionProvenance {
        partOrigin = partOrigin == null ? Map.of() : Map.copyOf(partOrigin);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    /** A ladder hit: the head tier is this rung, everything above it in the chain is inherited. */
    public static RecognitionProvenance from(ResolutionLadder.Resolution resolution,
                                             ResolutionLadder.Inheritance inheritance, String matchedVia,
                                             List<String> notes) {
        return new RecognitionProvenance(resolution.kind(), resolution.spec().id(), resolution.hops(),
                matchedVia, inheritance.partOrigin(), notes);
    }

    public static RecognitionProvenance procedural(String specId, String plan, String matchedVia,
                                                   List<String> notes) {
        return new RecognitionProvenance(ProvenanceKind.PROCEDURAL, specId, 0, matchedVia,
                Map.of(), concat(List.of("body plan " + plan + " from the collision box"), notes));
    }

    public boolean isProcedural() {
        return kind == ProvenanceKind.PROCEDURAL;
    }

    /** Printed one per line by {@code /corpunk anatomy dump}; the first line is the headline. */
    public List<String> describe() {
        List<String> out = new ArrayList<>();
        out.add("source     = " + kind + " via " + (matchedVia == null || matchedVia.isBlank()
                ? "(nothing matched)" : matchedVia));
        out.add("spec       = " + specId + (hops > 0 ? "  (inherits " + hops + " fallback tier(s))" : ""));
        if (!partOrigin.isEmpty()) {
            // Sorted, not insertion order: the map arrives through Map.copyOf, and dump text that
            // reorders itself between runs cannot be diffed by CI or compared between two players.
            List<String> inherited = new ArrayList<>();
            for (BodySocket socket : new TreeSet<>(partOrigin.keySet())) {
                if (partOrigin.get(socket) != kind) inherited.add(socket.id() + "=" + partOrigin.get(socket));
            }
            out.add("parts from = " + (inherited.isEmpty() ? "this spec only"
                    : String.join(", ", inherited)));
        }
        out.addAll(notes);
        return List.copyOf(out);
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b == null ? List.of() : b);
        return List.copyOf(out);
    }
}
