package dev.utf28.corpunk.core.body;

import dev.utf28.corpunk.core.attr.AttributeBridge;
import dev.utf28.corpunk.core.attr.AttributeDef;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 快照的三条纪律：不做算术、顺序固定、ghost 也算一份。前两条保证 tooltip / 存档 / 宿主属性三个读者
 * 拿到的是同一份数（ADR-0005），第三条保证"卸载精确"到 pack 降级之后仍然成立。
 *
 * <p>数值本身全在 {@code GraftMathTest} 里钉过，这里只钉"快照没有偷偷加自己的规则"：类名里出现
 * {@code 1.7} 这种数字，是因为它等于 {@code 3.4 * 0.5} 这一条 vitality 规则，而不是快照自己乘了一遍。
 */
class BodySnapshotTest {

    private static final List<BodySocket> HUMAN =
            List.of(BodySocket.HEAD, BodySocket.TORSO, BodySocket.ARM_L, BodySocket.ARM_R);
    private static final String MASS = "corpunk:limb_mass";
    private static final String GRIP = "corpunk:grip_strength";

    /** mass 1:1、grip 2 倍、charm 只进 tooltip——和 {@code ModAttributesBridge} 同形但不碰 registry。 */
    private static final class StubBridge implements AttributeBridge {
        private final Map<String, AttributeDef> defs = new LinkedHashMap<>();

        StubBridge() {
            defs.put("corpunk:mass", AttributeDef.toForge("corpunk:mass", MASS, 1.0,
                    AttributeDef.ADD_VALUE).clamped(0.0, 4096.0));
            defs.put("corpunk:grip", AttributeDef.toForge("corpunk:grip", GRIP, 2.0,
                    AttributeDef.ADD_VALUE).clamped(-1024.0, 1024.0));
            defs.put("corpunk:charm", AttributeDef.flavour("corpunk:charm"));
        }

        @Override
        public Map<String, AttributeDef> definitions() {
            return defs;
        }

        @Override
        public List<String> forgeKeys() {
            return List.of(MASS, GRIP);
        }
    }

    private static final StubBridge BRIDGE = new StubBridge();

    private static LimbInstance limb(String path, Map<String, Double> attrs, double vitality) {
        UUID id = LimbInstance.deterministicId("snapshot", List.of(path));
        return new LimbInstance(id, LimbId.parse("corpunk:" + path), "corpunk:" + path + "_shape",
                LimbAttributes.of(attrs), vitality, Origin.unknown(), 0L, Set.of("corpunk:limb"));
    }

    private static BodySnapshot snapshotOf(SocketOccupancy occupancy, int revision) {
        return BodySnapshot.from(occupancy, BRIDGE, revision);
    }

    @Test
    void anEmptyBodyHasNoSumsAndStillReportsItsSockets() {
        SocketOccupancy occupancy = SocketOccupancy.builder(HUMAN).build();
        BodySnapshot snapshot = snapshotOf(occupancy, 0);

        assertTrue(snapshot.empty());
        assertEquals(0.0, snapshot.sum(MASS), 1e-9);
        assertEquals(AttributeDef.ADD_VALUE, snapshot.operation(MASS),
                "a write of nothing must not read back as some other operation");
        assertEquals(HUMAN, List.copyOf(snapshot.sockets()));
        assertTrue(snapshot.graftedIds().isEmpty());
    }

    @Test
    void contributionOrderIsSocketDeclarationOrderNotMapOrder() {
        LimbInstance right = limb("arm_right", Map.of("corpunk:mass", 2.1), 1.0);
        LimbInstance left = limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0);
        LimbInstance head = limb("skull", Map.of("corpunk:mass", 5.0), 1.0);
        // Written in the order a hand-edited tag would offer them: arm_r, arm_l, head.
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("arm_r", right);
        builder.offer("arm_l", left);
        builder.offer("head", head);

        BodySnapshot snapshot = snapshotOf(builder.build(), 7);
        assertEquals(List.of(head.id().toString(), left.id().toString(), right.id().toString()),
                snapshot.graftedIds(), "the audit column order is the socket order, on every JVM");
        assertEquals(List.of(head, left, right), snapshot.limbs());
        assertEquals(10.5, snapshot.sum(MASS), 1e-9);
        assertEquals(7, snapshot.revision());
    }

    /** Repeating the derivation is the idempotence the write side relies on when it diffs two snapshots. */
    @Test
    void twoDerivationsOfTheSameBodyAgreeDownToTheRenderedString() {
        LimbInstance arm = limb("arm_left", Map.of("corpunk:mass", 3.4, "corpunk:grip", 1.25), 0.5);
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("arm_l", arm);
        SocketOccupancy occupancy = builder.build();

        BodySnapshot first = snapshotOf(occupancy, 3);
        BodySnapshot second = snapshotOf(occupancy, 3);
        assertEquals(first.describe(), second.describe());
        assertEquals(1.7, first.sum(MASS), 1e-9, "vitality is AttributeDef's rule, applied once");
        assertEquals(1.25, first.sum(GRIP), 1e-9, "1.25 stored x 2.0 scale x 0.5 vitality");
        assertEquals(2, first.sums().size());
        assertTrue(first.describe().contains(GRIP + "=1.25"),
                "describe() is what a log line and a diff compare, so it prints every sum: "
                        + first.describe());
    }

    @Test
    void anAuditListedGhostIsCreditedExactlyOnce() {
        LimbInstance mounted = limb("mounted_arm", Map.of("corpunk:mass", 3.0), 1.0);
        LimbInstance stray = limb("stray_leg", Map.of("corpunk:mass", 8.0), 1.0);
        SocketOccupancy.Builder untagged = SocketOccupancy.builder(HUMAN);
        untagged.offer("arm_l", mounted);
        untagged.offer("leg_l", stray);
        assertEquals(3.0, snapshotOf(untagged.build(), 2).sum(MASS), 1e-9,
                "a limb that never mounted and was never credited must not be counted");

        SocketOccupancy.Builder tagged = SocketOccupancy.builder(HUMAN)
                .withTaggedIds(List.of(stray.id().toString()));
        tagged.offer("arm_l", mounted);
        tagged.offer("leg_l", stray);
        BodySnapshot snapshot = snapshotOf(tagged.build(), 2);
        assertEquals(11.0, snapshot.sum(MASS), 1e-9);
        assertEquals(2, snapshot.plans().size(), "one plan per (limb, attribute), not per socket");
        assertEquals(8.0, snapshot.from(stray, MASS), 1e-9);
        assertEquals(3.0, snapshot.from(mounted, MASS), 1e-9);
    }

    /** A limb that both mounted and stayed on the audit list is still one piece of meat. */
    @Test
    void aMountedLimbNamedByTheAuditListDoesNotDoubleUp() {
        LimbInstance arm = limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0);
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN)
                .withTaggedIds(List.of(arm.id().toString()));
        builder.offer("arm_l", arm);

        BodySnapshot snapshot = snapshotOf(builder.build(), 1);
        assertEquals(3.4, snapshot.sum(MASS), 1e-9);
        assertEquals(List.of(arm), snapshot.limbs());
    }

    /** Clamping is {@code AttributeDef}'s job; a snapshot that re-derived it would round differently. */
    @Test
    void absurdNumbersReachTheAggregateAlreadyClamped() {
        LimbInstance heavy = limb("heavy", Map.of("corpunk:mass", 9.0e9), 1.0);
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("torso", heavy);

        BodySnapshot snapshot = snapshotOf(builder.build(), 1);
        assertEquals(4096.0, snapshot.sum(MASS), 1e-9);
        assertFalse(snapshot.empty());
    }

    @Test
    void flavourKeysNeverReachTheHostAttributeList() {
        LimbInstance pretty = limb("pretty", Map.of("corpunk:charm", 7.0, "corpunk:mass", 1.0), 1.0);
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("head", pretty);

        BodySnapshot snapshot = snapshotOf(builder.build(), 1);
        assertEquals(1, snapshot.plans().size(), "a flavour row has no host attribute to write to");
        assertEquals(MASS, snapshot.plans().get(0).forgeKey());
        assertEquals(1, snapshot.sums().size(), "charm reaches tooltips, never an attribute map");
        assertEquals(1.0, snapshot.sum(MASS), 1e-9);
    }

    /** {@code Locale.ROOT} formatting is what keeps a committed dump diff-free across machines. */
    @Test
    void describeUsesADecimalPointRegardlessOfTheDefaultLocale() {
        LimbInstance arm = limb("arm_left", Map.of("corpunk:mass", 1.5), 1.0);
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("arm_l", arm);
        String described = snapshotOf(builder.build(), 1).describe();

        assertTrue(described.contains(MASS + "=" + String.format(Locale.ROOT, "%.2f", 1.5)), described);
        assertTrue(described.startsWith("BodySnapshot rev=1 limbs=1"), described);
    }
}
