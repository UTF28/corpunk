package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.shape.Observation.Backend;
import dev.utf28.corpunk.shape.Observation.ContactPair;
import dev.utf28.corpunk.shape.Observation.MirrorPair;
import dev.utf28.corpunk.shape.Observation.PoseSource;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The claim under test is the one the whole segmentation plan rests on: pairing, clustering and
 * staleness can be read off geometry alone, with no bone name consulted. If any of these starts to
 * depend on a name, it stops working on the third-party models it exists for.
 */
class ObservationTest {

    private static BoneBox box(String path, float x0, float y0, float z0, float x1, float y1, float z1) {
        return new BoneBox(path, 0, x0, y0, z0, x1, y1, z1);
    }

    private static BoneSample bone(String path, BoneBox... boxes) {
        return BoneSample.of(path, List.of(boxes), true, false);
    }

    private static Observation of(BoneSample... bones) {
        return new Observation("test:fake", "dev.example.FakeModel", Backend.HIERARCHICAL,
                PoseSource.INITIAL_POSE, List.of(bones));
    }

    private static BoneSample mirroredCopy(BoneSample sample, String path) {
        BoneSample m = sample.mirroredX();
        return BoneSample.of(path, m.boxes(), m.visible(), m.skipDraw());
    }

    @Test
    void bonesAreOrderedByPathWhateverOrderTheyArriveIn() {
        Observation o = of(bone("torso"), bone("armL"), bone("head"));
        assertEquals(List.of("armL", "head", "torso"), o.bones().stream().map(BoneSample::path).toList(),
                "digests and command output must not depend on reflection field order");
    }

    @Test
    void mirroredBonesPairWithoutAnyoneReadingTheirNames() {
        BoneSample arm = bone("a", box("a", 0.25F, 0.0F, -0.125F, 1.25F, 0.25F, 0.125F));
        List<MirrorPair> pairs = of(arm, mirroredCopy(arm, "b")).mirrorPairs();
        assertEquals(1, pairs.size());
        assertEquals("a", pairs.get(0).a());
        assertEquals("b", pairs.get(0).b());
        assertEquals(1.0F, pairs.get(0).iou(), 1.0E-4F);
    }

    @Test
    void sameSideBonesNeverPairJustBecauseTheyLookAlike() {
        BoneSample front = bone("a", box("a", 0.25F, 0.0F, 0.0F, 1.25F, 1.0F, 1.0F));
        BoneSample behind = bone("b", box("b", 0.25F, 0.0F, 1.5F, 1.25F, 1.0F, 2.5F));
        assertTrue(of(front, behind).mirrorPairs().isEmpty(),
                "two bones on the same side are two bones, not a pair; a count of limbs would double");
    }

    @Test
    void nearMirrorsBelowTheThresholdStayUnpaired() {
        // Mirroring a gives [-1,0]x[0,1]x[0,1]; b covers half of that plus half again -> IoU ~ 1/3,
        // under the reporting floor as well as under MIRROR_IOU_MIN. The threshold is a hard line on
        // purpose: a fuzzy middle ground would report a leg pair on a tail.
        BoneSample a = bone("a", box("a", 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F));
        BoneSample b = bone("b", box("b", -1.0F, 0.0F, 0.5F, 0.0F, 1.0F, 1.5F));
        Observation o = of(a, b);
        assertTrue(o.mirrorPairs().isEmpty(), o.describe(8));
        assertTrue(o.nearMirrorPairs().isEmpty(), "1/3 overlap is not bilateral geometry: " + o.describe(8));
    }

    @Test
    void almostMirrorsAreReportedRatherThanVanishing() {
        // Same two boxes shifted by a quarter of a block instead of half: a real near miss. Reporting
        // it is what separates "this creature has one of these" from "my grid could not see it" —
        // which is exactly the question a third-party model leaves open.
        BoneSample a = bone("a", box("a", 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F));
        BoneSample b = bone("b", box("b", -1.0F, 0.0F, 0.25F, 0.0F, 1.0F, 1.25F));
        Observation o = of(a, b);
        assertTrue(o.mirrorPairs().isEmpty(), o.describe(8));
        assertEquals(1, o.nearMirrorPairs().size(), o.describe(8));
        assertEquals(0.6F, o.nearMirrorPairs().get(0).iou(), 0.05F);
    }

    @Test
    void authoredOffsetOfOneModelUnitStillPairs() {
        // GoatModel's horns, copied out of the L2 dump of the baked rest pose: identical y and z,
        // and one model unit (1/16 block) off in x because that is where the vanilla author put
        // them. An author being sloppy must not read as a goat with a single horn, so the pairing
        // pitch has to be finer than the units the models are built from.
        BoneSample left = bone("head//left_horn",
                box("head//left_horn", 0.0619F, -0.1250F, -0.6250F, 0.1869F, 0.3125F, -0.5000F));
        BoneSample right = bone("head//right_horn",
                box("head//right_horn", -0.1244F, -0.1250F, -0.6250F, 0.0006F, 0.3125F, -0.5000F));
        Observation o = of(left, right);
        List<MirrorPair> pairs = o.mirrorPairs();
        assertEquals(1, pairs.size(), () -> o.describe(8));
        assertEquals(1.0F, pairs.get(0).iou(), 1.0E-4F);
    }

    @Test
    void renamingABoneMovesOnlyThePathDigest() {
        BoneSample arm = bone("left_arm", box("left_arm", 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F));
        BoneSample torso = bone("body", box("body", -0.25F, 0.0F, -0.25F, 0.25F, 1.5F, 0.25F));
        Observation authored = of(arm, torso);
        Observation renamed = of(bone("armL", box("armL", 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F)),
                bone("torso", box("torso", -0.25F, 0.0F, -0.25F, 0.25F, 1.5F, 0.25F)));
        assertEquals(authored.geometryDigest(), renamed.geometryDigest(),
                "a rename is not shape drift; specs must not all go stale at once");
        assertTrue(!authored.pathDigest().equals(renamed.pathDigest()),
                "but the hierarchy did change, and that has to be visible somewhere");
    }

    @Test
    void realShapeDriftMovesTheGeometryDigest() {
        Observation before = of(bone("a", box("a", 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F)));
        Observation after = of(bone("a", box("a", 0.0F, 0.0F, 0.0F, 1.0F, 1.25F, 1.0F)));
        assertTrue(!before.geometryDigest().equals(after.geometryDigest()));
    }

    @Test
    void digestsAreSixteenHexDigitsAndIndependentOfInputOrder() {
        List<BoneSample> bones = new ArrayList<>(List.of(
                bone("head", box("head", -0.25F, 0.0F, -0.25F, 0.25F, 0.5F, 0.25F)),
                bone("legL", box("legL", 0.125F, 1.75F, -0.125F, 0.375F, 2.75F, 0.125F)),
                bone("body", box("body", -0.25F, 0.5F, -0.125F, 0.25F, 1.75F, 0.125F))));
        Observation forward = of(bones.toArray(new BoneSample[0]));
        List<BoneSample> reversed = new ArrayList<>(bones);
        java.util.Collections.reverse(reversed);
        Observation backward = of(reversed.toArray(new BoneSample[0]));
        assertEquals(forward.geometryDigest(), backward.geometryDigest());
        assertEquals(forward.pathDigest(), backward.pathDigest());
        assertTrue(forward.geometryDigest().matches("[0-9a-f]{16}"), forward.geometryDigest());
        assertTrue(forward.pathDigest().matches("[0-9a-f]{16}"), forward.pathDigest());
    }

    @Test
    void hiddenBonesStayInTheGeometryBecauseVisibilityIsRuntimeState() {
        // Recorded, not assumed: skipDraw/visible are toggled per frame by renderers, so folding them
        // into a digest would make the digest of a model change between two probes of the same entity.
        BoneSample drawn = bone("arm", box("arm", 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F));
        BoneSample hidden = BoneSample.of("arm",
                List.of(box("arm", 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F)), false, false);
        assertTrue(hidden.hidden());
        assertNotNull(hidden.bounds());
        assertEquals(of(drawn).geometryDigest(), of(hidden).geometryDigest());
        assertEquals(of(drawn).pathDigest(), of(hidden).pathDigest());
        assertEquals(List.of(drawn.solidBoxes().get(0).geometryKey()),
                hidden.solidBoxes().stream().map(BoneBox::geometryKey).toList());
    }

    @Test
    void contactChainClustersAndIsolatedBonesDoNot() {
        Observation o = of(
                bone("a", box("a", 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F)),
                bone("b", box("b", 1.0F, 0.0F, 0.0F, 2.0F, 1.0F, 1.0F)),
                bone("c", box("c", 2.0F, 0.0F, 0.0F, 3.0F, 1.0F, 1.0F)),
                bone("d", box("d", 10.0F, 10.0F, 10.0F, 11.0F, 11.0F, 11.0F)));
        List<List<String>> clusters = o.clusters();
        assertEquals(2, clusters.size());
        assertEquals(List.of("a", "b", "c"), clusters.get(0));
        assertEquals(List.of("d"), clusters.get(1), "a floating accessory is its own cluster, not an error");

        List<ContactPair> contacts = o.contactPairs();
        assertEquals(2, contacts.size());
        assertEquals("a", contacts.get(0).a());
        assertEquals("b", contacts.get(0).b());
        assertTrue(contacts.get(0).overlap() > 0.0F);
    }

    @Test
    void fullyDisconnectedModelClustersOneBoneAtATime() {
        Observation o = of(
                bone("a", box("a", 0.0F, 0.0F, 0.0F, 0.5F, 0.5F, 0.5F)),
                bone("b", box("b", 4.0F, 0.0F, 0.0F, 4.5F, 0.5F, 0.5F)),
                bone("c", box("c", 8.0F, 0.0F, 0.0F, 8.5F, 0.5F, 0.5F)));
        assertEquals(3, o.clusters().size());
        assertTrue(o.contactPairs().isEmpty());
    }

    @Test
    void lookupsAndCountsSpanEveryBone() {
        Observation o = of(
                bone("body", box("body", -0.25F, 0.5F, -0.125F, 0.25F, 1.75F, 0.125F),
                        box("body", -0.25F, 1.75F, -0.25F, 0.25F, 2.0F, 0.25F)),
                bone("head", box("head", -0.25F, 0.0F, -0.25F, 0.25F, 0.5F, 0.25F)));
        assertEquals(3, o.cubeCount());
        assertNotNull(o.bone("head"));
        assertNull(o.bone("nope"));
        BoneBox bounds = o.bounds();
        assertNotNull(bounds);
        assertEquals(-0.25F, bounds.minX());
        assertEquals(0.0F, bounds.minY(), "+Y is down in model space, so the head is the minimum");
        assertEquals(2.0F, bounds.maxY());
    }

    @Test
    void describePrintsEveryCubeInsteadOfASummary() {
        BoneSample arm = BoneSample.of("arm", List.of(
                new BoneBox("arm", 0, 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F),
                new BoneBox("arm", 1, 0.25F, 1.0F, 0.0F, 0.5F, 1.5F, 0.25F)), true, false);
        String dump = of(arm).describe(8);
        assertTrue(dump.contains("backend=HIERARCHICAL pose_source=INITIAL_POSE"), dump);
        assertTrue(dump.contains("bones=1 cubes=2"), dump);
        assertTrue(dump.contains("cube 0 ["), dump);
        assertTrue(dump.contains("cube 1 ["), "both cubes must be readable, not just a bounding box");
        assertTrue(dump.contains("geometry_digest=") && dump.contains("path_digest="), dump);
        assertTrue(dump.contains("size=0.2500 x 1.5000 x 0.2500 blocks"),
                "the block units are the convention question, so print them: " + dump);
    }

    @Test
    void emptyObservationIsAFactRatherThanAFailure() {
        Observation o = Observation.empty("test:none", "dev.example.GeoModel", Backend.NONE);
        assertEquals(0, o.cubeCount());
        assertNull(o.bounds());
        assertEquals(PoseSource.NOT_SAMPLED, o.poseSource());
        assertTrue(o.mirrorPairs().isEmpty());
        assertTrue(o.clusters().isEmpty());
        assertTrue(o.describe(8).contains("bounds=none"), o.describe(8));
    }
}
