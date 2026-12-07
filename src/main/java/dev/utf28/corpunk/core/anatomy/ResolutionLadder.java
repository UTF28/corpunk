package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The identification ladder, as a pure function so resolution order is unit testable without a
 * running server:
 *
 * <ol>
 *   <li>explicit entity type id; lowest {@code priority} number wins, ties broken by id</li>
 *   <li>entity type tag; same tie-break</li>
 *   <li>the winner <b>inherits</b> parts it does not declare from its {@code fallback} chain</li>
 *   <li>nothing matched: return {@code null}, meaning "go procedural" (the caller owns that step)</li>
 * </ol>
 *
 * Step 3 is inheritance, not substitution: a spec that matches {@code minecraft:zombie} stays the
 * answer even though it points at a generic fallback. Replacing the match with its fallback would
 * throw away the whole point of declaring it.
 */
public final class ResolutionLadder {

    /** A matched spec plus how it was found and how far its inheritance chain reaches. */
    public record Resolution(AnatomySpec spec, ProvenanceKind kind, int hops) {

        /** The matched spec followed by each ancestor, cycle-guarded. Never empty. */
        public List<AnatomySpec> chain(Map<String, AnatomySpec> byId) {
            List<AnatomySpec> chain = new ArrayList<>();
            Set<String> visited = new HashSet<>();
            AnatomySpec current = spec;
            while (current != null && visited.add(current.id())) {
                chain.add(current);
                String fallback = current.fallback();
                current = fallback == null || fallback.isBlank() ? null : byId.get(fallback);
            }
            return chain;
        }

        /**
         * The spec the rest of the system should use: this one's declarations win, ancestors only
         * fill gaps. {@code partOrigin} records which tier each socket came from so
         * {@code /corpunk anatomy dump} can tell a pack author why a limb looks generic.
         */
        public Inheritance inherit(Map<String, AnatomySpec> byId) {
            List<AnatomySpec> chain = chain(byId);
            Map<BodySocket, AnatomySpec.LimbSpec> parts = new LinkedHashMap<>();
            Map<BodySocket, ProvenanceKind> origin = new LinkedHashMap<>();
            for (AnatomySpec tier : chain) {
                for (AnatomySpec.LimbSpec part : tier.parts()) {
                    if (parts.containsKey(part.socket())) continue;
                    parts.put(part.socket(), part);
                    origin.put(part.socket(), tier == chain.get(0) ? kind : ProvenanceKind.INHERITED);
                }
            }
            AnatomySpec head = chain.get(0);
            List<Integer> cavity = firstDeclaredCavity(chain);
            AnatomySpec effective = new AnatomySpec(head.schemaVersion(), head.id(), head.priority(),
                    head.entityTypes(), head.tag(), head.fallback(), cavity, head.cavityConnectors(),
                    List.copyOf(parts.values()));
            return new Inheritance(effective, chain, Map.copyOf(origin));
        }

        private static List<Integer> firstDeclaredCavity(List<AnatomySpec> chain) {
            for (AnatomySpec tier : chain) {
                if (tier.cavityWidth() > 0 && tier.cavityHeight() > 0 && tier.cavityDepth() > 0) {
                    return tier.cavity();
                }
            }
            return chain.get(0).cavity();
        }
    }

    /** Merged view of an inheritance chain. */
    public record Inheritance(AnatomySpec effective,
                              List<AnatomySpec> chain,
                              Map<BodySocket, ProvenanceKind> partOrigin) {

        public int depth() {
            return chain.size();
        }

        public ProvenanceKind originOf(BodySocket socket) {
            return partOrigin.getOrDefault(socket, ProvenanceKind.PROCEDURAL);
        }
    }

    private ResolutionLadder() {
    }

    public static Resolution resolve(String entityTypeId,
                                     Collection<String> entityTypeTags,
                                     Map<String, AnatomySpec> byId) {
        if (byId == null || byId.isEmpty()) return null;
        List<AnatomySpec> candidates = new ArrayList<>(byId.values());
        candidates.sort(Comparator.comparingInt(AnatomySpec::priority).thenComparing(AnatomySpec::id));

        for (AnatomySpec s : candidates) {
            if (entityTypeId != null && s.entityTypes().contains(entityTypeId)) {
                return new Resolution(s, ProvenanceKind.EXPLICIT, chainDepth(s, byId));
            }
        }
        if (entityTypeTags != null && !entityTypeTags.isEmpty()) {
            Set<String> tags = new HashSet<>(entityTypeTags);
            for (AnatomySpec s : candidates) {
                if (s.tag() != null && tags.contains(s.tag())) {
                    return new Resolution(s, ProvenanceKind.TAG, chainDepth(s, byId));
                }
            }
        }
        return null;
    }

    /** Number of fallback ancestors reachable from {@code spec}, cycle-guarded. */
    public static int chainDepth(AnatomySpec spec, Map<String, AnatomySpec> byId) {
        if (spec == null || byId == null) return 0;
        Set<String> visited = new HashSet<>();
        visited.add(spec.id());
        int hops = 0;
        AnatomySpec current = spec;
        while (current != null) {
            String fallback = current.fallback();
            if (fallback == null || fallback.isBlank()) break;
            AnatomySpec next = byId.get(fallback);
            if (next == null || !visited.add(next.id())) break;
            current = next;
            hops++;
        }
        return hops;
    }
}
