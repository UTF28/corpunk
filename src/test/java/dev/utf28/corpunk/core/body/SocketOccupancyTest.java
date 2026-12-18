package dev.utf28.corpunk.core.body;

import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 装配规则本身：谁占哪个插槽、拒绝掉的肢体去哪、拒绝掉的肢体还算不算属性。这是"坏存档不得静默改数据"
 * （数据格式 §4）在身体层的落点，所以整类跑在 L1.5——插槽顺序、首条获胜、ghost 记账都只依赖
 * {@code core}，不需要 NBT 也不需要 registry。
 *
 * <p>{@link SocketOccupancy#offer} 永不抛异常是这条纪律的前提：调用方是手改过 NBT 的存档，异常只能
 * 让整具身体读不出来，而这里要的是"哪一条被拒、为什么、它还剩下什么"。
 */
class SocketOccupancyTest {

    private static final List<BodySocket> HUMAN =
            List.of(BodySocket.HEAD, BodySocket.TORSO, BodySocket.ARM_L, BodySocket.ARM_R);

    private static LimbInstance limb(String path) {
        UUID id = LimbInstance.deterministicId("occupancy", List.of(path));
        return new LimbInstance(id, LimbId.parse("corpunk:" + path), "corpunk:" + path + "_shape",
                LimbAttributes.of(Map.of("corpunk:mass", 3.0)), 1.0, Origin.unknown(), 0L,
                Set.of("corpunk:limb"));
    }

    private static SocketOccupancy built(SocketOccupancy.Builder builder) {
        return builder.build();
    }

    @Test
    void declaredSocketsKeepTheirOrderAndStartEmpty() {
        SocketOccupancy occupancy = built(SocketOccupancy.builder(HUMAN));
        assertEquals(HUMAN, List.copyOf(occupancy.declared()));
        assertTrue(occupancy.placed().isEmpty());
        assertTrue(occupancy.rejected().isEmpty());
        assertTrue(occupancy.graftable().isEmpty());
        assertEquals(0, occupancy.size());
        assertFalse(occupancy.isOccupied(BodySocket.ARM_L));
        assertTrue(occupancy.isDeclared(BodySocket.ARM_L));
    }

    @Test
    void theFirstEntryForASocketWinsAndTheLoserIsKept() {
        LimbInstance first = limb("arm_first");
        LimbInstance second = limb("arm_second");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        assertTrue(builder.offer("arm_l", first));
        assertFalse(builder.offer("arm_l", second), "one socket holds one limb");

        SocketOccupancy occupancy = built(builder);
        assertSame(first, occupancy.at(BodySocket.ARM_L), "appending to a live player's NBT must not hijack");
        assertEquals(List.of(second), occupancy.rejected());
        assertEquals(List.of(SocketOccupancy.CODE_DUPLICATE),
                occupancy.rejections().stream().map(SocketOccupancy.Rejection::code).toList());
        assertTrue(occupancy.rejections().get(0).reason().contains("first entry wins"));
    }

    @Test
    void anUndeclaredSocketRefusesTheLimbWithoutDiscardingIt() {
        LimbInstance wing = limb("wing");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        assertFalse(builder.offer("wing_l", wing), "the anatomy no longer declares that socket");

        SocketOccupancy occupancy = built(builder);
        assertTrue(occupancy.placed().isEmpty());
        assertEquals(List.of(wing), occupancy.rejected());
        assertEquals(SocketOccupancy.CODE_UNKNOWN_SOCKET, occupancy.rejections().get(0).code());
        assertNull(occupancy.socketOf(wing));
        assertFalse(occupancy.isDeclared(BodySocket.of("wing_l")));
    }

    @Test
    void aSocketFieldThatIsMissingOrBlankReadsAsUnreadable() {
        LimbInstance orphan = limb("orphan");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        assertFalse(builder.offer("", orphan));
        assertFalse(builder.offer(null, orphan));

        SocketOccupancy occupancy = built(builder);
        assertEquals(List.of(orphan, orphan), occupancy.rejected());
        assertEquals(List.of(SocketOccupancy.CODE_UNREADABLE, SocketOccupancy.CODE_UNREADABLE),
                occupancy.rejections().stream().map(SocketOccupancy.Rejection::code).toList());
    }

    /** {@code BodyNbt} reports an entry it could not parse by offering a null limb; it must not invent one. */
    @Test
    void anUnparseableEntryIsRecordedButCarriesNoLimb() {
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        assertFalse(builder.offer("head", null));

        SocketOccupancy occupancy = built(builder);
        assertEquals(1, occupancy.rejections().size());
        assertNull(occupancy.rejections().get(0).limb());
        assertTrue(occupancy.rejected().isEmpty(), "nothing to credit, nothing to un-credit");
        assertTrue(occupancy.graftable().isEmpty());
    }

    @Test
    void aGhostOnlyCountsForGraftingWhenTheAuditListStillNamesIt() {
        LimbInstance arm = limb("grafted_arm");
        LimbInstance ghost = limb("stray_leg");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("arm_l", arm);
        builder.offer("leg_l", ghost);

        SocketOccupancy untagged = built(builder);
        assertEquals(List.of(arm.id().toString()), List.copyOf(untagged.graftable().keySet()),
                "an unlisted ghost was never credited, so it must not be un-credited either");

        SocketOccupancy.Builder taggedBuilder = SocketOccupancy.builder(HUMAN)
                .withTaggedIds(java.util.Arrays.asList(ghost.id().toString(), "  ", null));
        taggedBuilder.offer("arm_l", arm);
        taggedBuilder.offer("leg_l", ghost);
        SocketOccupancy tagged = built(taggedBuilder);
        assertEquals(List.of(arm.id().toString(), ghost.id().toString()),
                List.copyOf(tagged.graftable().keySet()),
                "the host is carrying this limb's attributes; forgetting it makes the body permanently stronger");
        assertEquals(List.of(arm, ghost), BodySnapshot.graftable(tagged));
    }

    /** The audit list is uuid text from a hand-editable tag, so blanks and case are its own problem. */
    @Test
    void auditIdsAreTrimmedLowerCasedAndBlanksIgnored() {
        LimbInstance ghost = limb("ghost");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN)
                .withTaggedIds(List.of("  " + ghost.id().toString().toUpperCase(java.util.Locale.ROOT) + " "));
        builder.offer("leg_l", ghost);
        SocketOccupancy occupancy = built(builder);
        assertEquals(List.of(ghost.id().toString()), occupancy.taggedIds(),
                "the audit column is rewritten in the order it was read, or a relog shuffles a save");
        assertTrue(occupancy.graftable().containsKey(ghost.id().toString()));
    }

    @Test
    void theSameLimbIdTwiceIsRefusedEvenOnDifferentSockets() {
        LimbInstance arm = limb("one_arm");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        assertTrue(builder.offer("arm_l", arm));
        LimbInstance sameId = new LimbInstance(arm.id(), arm.limbId(), arm.shapeId(), arm.attributes(),
                0.5, Origin.unknown(), 0L, Set.of());
        assertFalse(builder.offer("arm_r", sameId), "two sockets, one piece of meat");

        SocketOccupancy occupancy = built(builder);
        assertEquals(1, occupancy.size());
        assertEquals(SocketOccupancy.CODE_DUPLICATE, occupancy.rejections().get(0).code());
        assertEquals(List.of(arm), BodySnapshot.graftable(occupancy),
                "the duplicate must not be counted a second time");
    }

    @Test
    void socketOfAndLimbsAnswerFromTheMountedSideOnly() {
        LimbInstance head = limb("skull");
        LimbInstance stray = limb("stray");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN);
        builder.offer("head", head);
        builder.offer("tail", stray);

        SocketOccupancy occupancy = built(builder);
        assertEquals(BodySocket.HEAD, occupancy.socketOf(head));
        assertNull(occupancy.socketOf(stray));
        assertEquals(List.of(head), occupancy.limbs());
        assertTrue(occupancy.rejected().contains(stray));
    }

    /** A save that reuses a socket, then a real one, must still place the ones it can. */
    @Test
    void refusalsNeitherShiftNorDropTheEntriesThatDoFit() {
        LimbInstance head = limb("head");
        LimbInstance headCopy = limb("head_copy");
        LimbInstance torso = limb("torso");
        LimbInstance arm = limb("arm");
        SocketOccupancy.Builder crowded = SocketOccupancy.builder(HUMAN);
        crowded.offer("head", head);
        crowded.offer("head", headCopy);
        crowded.offer("torso", torso);
        crowded.offer("wing", arm);
        SocketOccupancy occupancy = built(crowded);

        assertEquals(List.of(head, torso), occupancy.limbs());
        assertEquals(List.of(headCopy, arm), occupancy.rejected());
        assertEquals(List.of(1, 3), occupancy.rejections().stream()
                .map(SocketOccupancy.Rejection::entry).toList(),
                "a refusal has to name the list index it came from, or the operator cannot find it");
        assertEquals(List.of(BodySocket.HEAD, BodySocket.TORSO, BodySocket.ARM_L, BodySocket.ARM_R),
                List.copyOf(occupancy.declared()), "a refusal never changes what the body declares");
    }

    /** An empty declared socket is native until something says otherwise - that default is what a version 1 save means. */
    @Test
    void everyEmptyDeclaredSocketIsNativeUntilItIsMarkedMissing() {
        SocketOccupancy untouched = built(SocketOccupancy.builder(HUMAN));

        assertEquals(Set.copyOf(HUMAN), untouched.nativeSockets());
        assertTrue(untouched.missing().isEmpty());
        assertTrue(untouched.isNative(BodySocket.TORSO));
        assertFalse(untouched.isMissing(BodySocket.TORSO));
        assertFalse(untouched.isNative(BodySocket.of("wing_l")), "an undeclared socket has no part to hold");
    }

    @Test
    void aMarkedSocketIsMissingAndStaysInDeclarationOrder() {
        SocketOccupancy occupancy = built(SocketOccupancy.builder(HUMAN)
                .markMissing("arm_r").markMissing("head"));

        assertEquals(List.of(BodySocket.HEAD, BodySocket.ARM_R), List.copyOf(occupancy.missing()));
        assertEquals(Set.of(BodySocket.TORSO, BodySocket.ARM_L), occupancy.nativeSockets());
        assertTrue(occupancy.isMissing(BodySocket.HEAD));
        assertFalse(occupancy.isNative(BodySocket.HEAD));
    }

    /** A mounted limb is a fact about the limb; "the host's own part is gone" must never outrank it. */
    @Test
    void mountingOnASocketMarkedMissingMakesItOccupied() {
        LimbInstance torso = limb("torso");
        SocketOccupancy.Builder builder = SocketOccupancy.builder(HUMAN).markMissing("torso");
        assertTrue(builder.offer("torso", torso));

        SocketOccupancy occupancy = built(builder);
        assertSame(torso, occupancy.at(BodySocket.TORSO));
        assertTrue(occupancy.missing().isEmpty(), "an occupied socket is occupied, not missing");
        assertFalse(occupancy.isNative(BodySocket.TORSO));
    }

    @Test
    void anUndeclaredOrBlankSocketCannotBeMissing() {
        SocketOccupancy occupancy = built(SocketOccupancy.builder(HUMAN)
                .markMissing("wing_l").markMissing(" ").markMissing(null));

        assertTrue(occupancy.missing().isEmpty(), "nothing this body declares was taken off");
    }
}
