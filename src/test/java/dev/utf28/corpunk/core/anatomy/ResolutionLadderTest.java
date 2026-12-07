package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ladder decides which anatomy a creature gets, and both ends of a multiplayer session must
 * reach the same answer from the same pack. These tests pin the ordering and the inheritance rules.
 */
class ResolutionLadderTest {

    private static AnatomySpec.LimbSpec part(BodySocket socket, String limbPath, String shapeRef) {
        return new AnatomySpec.LimbSpec(LimbId.parse("corpunk:" + limbPath), socket, shapeRef,
                List.of("collision", "render_model"), 8, List.of("root." + limbPath), null,
                List.of(0.0, 1.0, 0.0), List.of(0.2, 0.4, 0.2),
                Map.of("corpunk:mass", 1.0), Set.of("corpunk:limb"), AnatomySpec.RollSpec.fixed());
    }

    private static AnatomySpec spec(String id, int priority, Set<String> types, String tag,
                                    String fallback, List<Integer> cavity,
                                    AnatomySpec.LimbSpec... parts) {
        return new AnatomySpec(AnatomySpec.CURRENT_SCHEMA, id, priority, types, tag, fallback,
                cavity, List.of(), List.of(parts));
    }

    /** zombie declares an arm; the generic ancestor declares torso and head. */
    private static Map<String, AnatomySpec> pack() {
        AnatomySpec generic = spec("corpunk:generic_humanoid", 100, Set.of(), null, null,
                List.of(5, 15, 5),
                part(BodySocket.TORSO, "torso", "corpunk:torso"),
                part(BodySocket.HEAD, "head", "corpunk:head"));
        AnatomySpec zombie = spec("corpunk:zombie", 10,
                Set.of("minecraft:zombie", "minecraft:husk"), "#corpunk:undead_humanoid",
                "corpunk:generic_humanoid", List.of(5, 8, 4),
                part(BodySocket.ARM_L, "left_arm", "corpunk:arm_left"));
        return Map.of(generic.id(), generic, zombie.id(), zombie);
    }

    @Test
    void anExplicitMatchIsNotReplacedByItsOwnFallback() {
        Map<String, AnatomySpec> byId = pack();
        ResolutionLadder.Resolution r =
                ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId);

        assertNotNull(r);
        assertEquals(ProvenanceKind.EXPLICIT, r.kind());
        assertEquals("corpunk:zombie", r.spec().id(),
                "the fallback chain is for inheritance; matching a spec must remain the answer");
        assertEquals(1, r.hops(), "one reachable ancestor");
    }

    @Test
    void inheritanceFillsGapsWithoutOverridingTheMatch() {
        Map<String, AnatomySpec> byId = pack();
        ResolutionLadder.Inheritance merged =
                ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId).inherit(byId);

        assertEquals(2, merged.depth());
        assertEquals(3, merged.effective().parts().size(), "arm from zombie, torso and head from generic");

        BodySocket arm = byId.get("corpunk:zombie").parts().get(0).socket();
        assertEquals(arm, BodySocket.ARM_L);
        assertEquals(ProvenanceKind.EXPLICIT, merged.originOf(BodySocket.ARM_L));
        assertEquals(ProvenanceKind.INHERITED, merged.originOf(BodySocket.TORSO));
        assertEquals(ProvenanceKind.INHERITED, merged.originOf(BodySocket.HEAD));
    }

    @Test
    void theDeclaredCavityWinsAndZeroDimsInherit() {
        Map<String, AnatomySpec> byId = pack();
        ResolutionLadder.Inheritance merged =
                ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId).inherit(byId);
        assertEquals(5, merged.effective().cavityWidth());
        assertEquals(8, merged.effective().cavityHeight(), "zombie's own cavity, not the ancestor's 15");

        AnatomySpec blind = spec("corpunk:child", 5, Set.of("minecraft:child"), null,
                "corpunk:generic_humanoid", List.of(0, 0, 0));
        ResolutionLadder.Inheritance inherited =
                new ResolutionLadder.Resolution(blind, ProvenanceKind.EXPLICIT, 1).inherit(byId);
        assertEquals(15, inherited.effective().cavityHeight(),
                "an unauthoried cavity should fall back to the ancestor's");
    }

    @Test
    void tagRulesApplyOnlyWhenNoExplicitSpecMatches() {
        Map<String, AnatomySpec> byId = pack();
        ResolutionLadder.Resolution byTag =
                ResolutionLadder.resolve("mymod:ghoul", Set.of("#corpunk:undead_humanoid"), byId);

        assertNotNull(byTag);
        assertEquals(ProvenanceKind.TAG, byTag.kind());
        assertEquals("corpunk:zombie", byTag.spec().id());

        // An explicit hit still beats a tag hit even when the tag also applies.
        ResolutionLadder.Resolution both = ResolutionLadder.resolve(
                "minecraft:zombie", Set.of("#corpunk:undead_humanoid"), byId);
        assertEquals(ProvenanceKind.EXPLICIT, both.kind());
    }

    @Test
    void lowestPriorityNumberWinsAndTiesBreakOnId() {
        AnatomySpec base = spec("corpunk:base", 50, Set.of("minecraft:zombie"), null, null,
                List.of(4, 4, 4), part(BodySocket.TORSO, "torso", "corpunk:torso"));
        AnatomySpec override = spec("corpunk:pack_override", 10, Set.of("minecraft:zombie"), null, null,
                List.of(6, 6, 6), part(BodySocket.TORSO, "torso", "corpunk:torso_override"));
        Map<String, AnatomySpec> byId = Map.of(base.id(), base, override.id(), override);

        assertEquals("corpunk:pack_override",
                ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId).spec().id(),
                "a pack must be able to win by using a lower number");

        AnatomySpec tieA = spec("corpunk:aaa", 10, Set.of("minecraft:zombie"), null, null, List.of(4, 4, 4));
        AnatomySpec tieB = spec("corpunk:bbb", 10, Set.of("minecraft:zombie"), null, null, List.of(4, 4, 4));
        assertEquals("corpunk:aaa",
                ResolutionLadder.resolve("minecraft:zombie", Set.of(),
                        Map.of(tieA.id(), tieA, tieB.id(), tieB)).spec().id(),
                "ties must resolve identically on both ends, so id order is part of the contract");
    }

    @Test
    void nothingMatchedMeansTheCallerGoesProcedural() {
        Map<String, AnatomySpec> byId = pack();
        assertNull(ResolutionLadder.resolve("minecraft:creeper", Set.of("#corpunk:arithropods"), byId));
        assertNull(ResolutionLadder.resolve(null, null, byId));
        assertNull(ResolutionLadder.resolve("minecraft:zombie", Set.of(), Map.of()));
    }

    @Test
    void fallbackCyclesTerminate() {
        AnatomySpec a = spec("corpunk:a", 10, Set.of("minecraft:zombie"), null, "corpunk:b",
                List.of(4, 4, 4), part(BodySocket.HEAD, "head", "corpunk:head"));
        AnatomySpec b = spec("corpunk:b", 20, Set.of(), null, "corpunk:a",
                List.of(6, 6, 6), part(BodySocket.TORSO, "torso", "corpunk:torso"));
        Map<String, AnatomySpec> byId = Map.of(a.id(), a, b.id(), b);

        ResolutionLadder.Resolution r = ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId);
        assertEquals(1, r.hops(), "the cycle must stop after one hop, not spin");
        ResolutionLadder.Inheritance merged = r.inherit(byId);
        assertEquals(2, merged.depth());
        assertEquals(2, merged.effective().parts().size());
        assertEquals(4, merged.effective().cavityWidth(), "own cavity still wins");
    }

    @Test
    void danglingFallbackIsIgnoredRatherThanFatal() {
        AnatomySpec orphan = spec("corpunk:orphan", 10, Set.of("minecraft:zombie"), null,
                "corpunk:does_not_exist", List.of(3, 3, 3),
                part(BodySocket.LEG_L, "left_leg", "corpunk:leg_left"));
        Map<String, AnatomySpec> byId = Map.of(orphan.id(), orphan);

        ResolutionLadder.Resolution r = ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId);
        assertEquals(0, r.hops());
        ResolutionLadder.Inheritance merged = r.inherit(byId);
        assertEquals(1, merged.depth());
        assertEquals(1, merged.effective().parts().size());
        assertEquals(ProvenanceKind.EXPLICIT, merged.originOf(BodySocket.LEG_L));
    }

    @Test
    void socketLookupFindsTheMergedPart() {
        Map<String, AnatomySpec> byId = pack();
        AnatomySpec merged = ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId)
                .inherit(byId).effective();

        assertNotNull(merged.bySocket(BodySocket.ARM_L));
        assertNotNull(merged.bySocket(BodySocket.TORSO), "came from the ancestor");
        assertNull(merged.bySocket(BodySocket.LEG_R), "nobody declared a right leg");
        assertEquals("corpunk:arm_left", merged.bySocket(BodySocket.ARM_L).effectiveShapeId());
    }

    @Test
    void partOrderIsStableAcrossCalls() {
        Map<String, AnatomySpec> byId = pack();
        List<BodySocket> first = sockets(byId);
        List<BodySocket> second = sockets(byId);
        assertEquals(first, second,
                "iteration order feeds GUI layer layout and network indices; it cannot drift");
        assertTrue(first.contains(BodySocket.ARM_L));
    }

    private static List<BodySocket> sockets(Map<String, AnatomySpec> byId) {
        return ResolutionLadder.resolve("minecraft:zombie", Set.of(), byId).inherit(byId)
                .effective().parts().stream().map(AnatomySpec.LimbSpec::socket).toList();
    }
}
