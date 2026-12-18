package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.registry.ModAttributes;
import dev.utf28.corpunk.util.LimbNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 身体的状态机：哪次调用改 revision、哪次置 dirty、只读时拒绝什么、重生时 ghost 怎么记账。
 * {@code BodyNbtTest} 钉文档，{@code SocketOccupancyTest} 钉装配规则，这里钉的是接口对调用方的承诺
 * ——C3 的手术台、C4 的同步和命令层只看这些返回值。
 *
 * <p>全程用 {@link UUID} 而不是实体：{@code LimbBody} 不持有实体是 ADR-0005 的一半（{@code
 * PlayerEvent.Clone} 之后继续用旧引用会把属性写进尸体），所以"嫁接 → 卸载 → 回到基础值"整条链能离线跑完。
 */
class LimbBodyTest {

    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final List<BodySocket> HUMAN = List.of(BodySocket.HEAD, BodySocket.TORSO,
            BodySocket.ARM_L, BodySocket.ARM_R);

    private final Attribute limbMass = new RangedAttribute(
            ModAttributes.descriptionId(ModAttributes.LIMB_MASS), 10.0, -1e6, 1e6).setSyncable(true);
    private final Attribute nerve = new RangedAttribute(
            ModAttributes.descriptionId(ModAttributes.NERVE_CONDUCTIVITY), 1.0, -1e6, 1e6).setSyncable(true);

    /** One {@code L} entry: a limb and the socket the tag says it hangs from. */
    private record Placed(String socket, LimbInstance limb) {
    }

    private static LimbInstance limb(String path, double mass, double vitality) {
        UUID id = LimbInstance.deterministicId("body", List.of(path));
        return new LimbInstance(id, LimbId.parse("corpunk:" + path), "corpunk:" + path + "_shape",
                LimbAttributes.of(Map.of("corpunk:mass", mass)), vitality, Origin.unknown(), 0L,
                Set.of("corpunk:limb"));
    }

    private static LimbBody body(BodySocket... sockets) {
        return LimbBody.fresh(HOST, "corpunk:human", List.of(sockets));
    }

    /** A hand-writable {@code corpunk_body}, so the read side is tested against data rather than against itself. */
    private static CompoundTag document(List<String> sockets, List<Placed> limbs, List<String> audit,
                                        int revision) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(BodyNbt.F_VERSION, CP.BODY_FORMAT_VERSION);
        tag.putString(BodyNbt.F_ANATOMY, "corpunk:human");
        tag.putInt(BodyNbt.F_REVISION, revision);
        ListTag socketList = new ListTag();
        for (String socket : sockets) socketList.add(StringTag.valueOf(socket));
        tag.put(BodyNbt.F_SOCKETS, socketList);
        ListTag limbList = new ListTag();
        for (Placed placed : limbs) {
            CompoundTag entry = LimbNbt.toNbt(placed.limb());
            entry.putString(BodyNbt.F_SOCKET, placed.socket());
            limbList.add(entry);
        }
        tag.put(BodyNbt.F_LIMBS, limbList);
        ListTag auditList = new ListTag();
        for (String id : audit) auditList.add(StringTag.valueOf(id));
        tag.put(BodyNbt.F_MOD_IDS, auditList);
        return tag;
    }

    /** The document as {@code Entity#saveWithoutId} keeps it: under the capability name inside {@code ForgeCaps}. */
    private static CompoundTag wrap(CompoundTag body) {
        CompoundTag root = new CompoundTag();
        root.put(BodyNbt.KEY, body);
        return root;
    }

    /** Only two of the bridge's keys are attached to this host, which is the point: the rest are skipped. */
    private HostAttributeSink.Resolver byKey() {
        Map<String, Attribute> byKey = Map.of(
                ModAttributes.id(ModAttributes.LIMB_MASS), limbMass,
                ModAttributes.id(ModAttributes.NERVE_CONDUCTIVITY), nerve);
        return byKey::get;
    }

    private static AttributeInstance instance(AttributeMap map, Attribute attribute) {
        AttributeInstance out = map.getInstance(attribute);
        assertNotNull(out, "the test supplier is missing an attribute");
        return out;
    }

    @Test
    void aFreshBodyDeclaresItsSocketsWithoutBeingDirty() {
        LimbBody fresh = body(BodySocket.ARM_L, BodySocket.ARM_R);

        assertEquals(HOST, fresh.hostId());
        assertEquals(List.of(BodySocket.ARM_L, BodySocket.ARM_R), List.copyOf(fresh.sockets()));
        assertEquals(0, fresh.revision());
        assertFalse(fresh.isDirty());
        assertFalse(fresh.isReadOnly());
        assertTrue(fresh.limbs().isEmpty());
        assertTrue(fresh.graftLimbs().isEmpty());
        assertTrue(fresh.snapshot().empty());
        assertTrue(fresh.issues().isEmpty());
    }

    @Test
    void installReplacesTheOccupantAndMovesTheRevisionOncePerAcceptedEdit() {
        LimbBody fresh = body(BodySocket.ARM_L);
        int[] edits = {0};
        fresh.onChanged(() -> edits[0]++);
        LimbInstance first = limb("arm_first", 3.4, 1.0);
        LimbInstance second = limb("arm_second", 2.1, 1.0);

        MountResult firstAnswer = fresh.install(first, BodySocket.ARM_L);
        assertTrue(firstAnswer.mounted());
        assertFalse(firstAnswer.replaced(), "an empty socket pushes nothing off");
        assertNull(firstAnswer.displaced());
        assertEquals(1, fresh.revision());
        MountResult secondAnswer = fresh.install(second, BodySocket.ARM_L);
        assertTrue(secondAnswer.mounted(), "a replacement is an accepted edit");
        assertEquals(2, fresh.revision());
        assertEquals(2, edits[0]);
        assertEquals(List.of(second), fresh.limbs(), "one socket, one limb");
        assertSame(first, secondAnswer.displaced(), "the displaced limb comes back to the caller");
        assertTrue(secondAnswer.replaced());
        assertEquals(BodySocket.ARM_L, fresh.socketOf(second));
        assertNull(fresh.socketOf(first));
        assertTrue(fresh.isDirty());
    }

    @Test
    void aRefusedInstallLeavesRevisionAndDirtyFlagAlone() {
        LimbBody fresh = body(BodySocket.ARM_L);
        LimbInstance wing = limb("wing", 4.0, 1.0);

        assertFalse(fresh.install(wing, BodySocket.of("wing_l")).mounted(), "undeclared socket");
        assertFalse(fresh.install(null, BodySocket.ARM_L).mounted());
        assertFalse(fresh.install(wing, null).mounted());
        assertFalse(fresh.isMountable(BodySocket.of("wing_l")));
        assertTrue(fresh.isMountable(BodySocket.ARM_L));

        assertEquals(0, fresh.revision());
        assertFalse(fresh.isDirty());
        assertTrue(fresh.limbs().isEmpty());
        assertTrue(fresh.graftLimbs().isEmpty(),
                "a limb this body never mounted was never credited, so it must not be listed either");
    }

    @Test
    void detachAnswersWithWhatItActuallyRemoved() {
        LimbBody fresh = body(BodySocket.ARM_L, BodySocket.ARM_R);
        LimbInstance left = limb("arm_left", 3.4, 1.0);
        LimbInstance right = limb("arm_right", 2.1, 1.0);
        fresh.install(left, BodySocket.ARM_L);
        fresh.install(right, BodySocket.ARM_R);
        int rev = fresh.revision();

        assertTrue(fresh.detach(left));
        assertTrue(fresh.detach(BodySocket.ARM_R));
        assertFalse(fresh.detach(BodySocket.ARM_R), "already empty");
        assertFalse(fresh.detach(limb("never_mounted", 1.0, 1.0)));
        assertEquals(rev + 2, fresh.revision());
        assertEquals(0, fresh.detachAll());
        assertTrue(fresh.limbs().isEmpty());
        assertTrue(fresh.graftLimbs().isEmpty());
    }

    @Test
    void aReadOnlyBodyRefusesEveryEditAndRefusesToOverwriteItsOwnSave() {
        LimbBody fresh = body(BodySocket.ARM_L);
        fresh.install(limb("arm_left", 3.4, 1.0), BodySocket.ARM_L);
        int rev = fresh.revision();
        fresh.markReadOnly(null);

        assertTrue(fresh.isReadOnly());
        assertNull(fresh.rejectReason(), "a freeze need not carry a code, e.g. a debug command's own");
        assertFalse(fresh.install(limb("other", 1.0, 1.0), BodySocket.ARM_L).mounted());
        assertFalse(fresh.detach(BodySocket.ARM_L));
        assertEquals(0, fresh.detachAll());
        assertEquals(rev, fresh.revision());
        assertFalse(fresh.isMountable(BodySocket.ARM_L));

        CompoundTag root = new CompoundTag();
        fresh.write(root);
        assertFalse(root.contains(BodyNbt.KEY),
                "overwriting the stored document with the shape this build fell back to is the data loss "
                        + "the read side exists to prevent");
    }

    @Test
    void socketOrderFollowsThePackThenWhateverTheSaveStillRemembers() {
        LimbInstance arm = limb("arm_left", 3.4, 1.0);
        CompoundTag stored = document(List.of("arm_l", "head"), List.of(new Placed("arm_l", arm)),
                List.of(), 4);

        LimbBody loaded = LimbBody.load(HOST, "corpunk:human", List.of(BodySocket.TORSO, BodySocket.HEAD),
                wrap(stored));

        assertEquals(List.of(BodySocket.TORSO, BodySocket.HEAD, BodySocket.ARM_L),
                List.copyOf(loaded.sockets()),
                "the pack's own order wins, and a pack removal keeps the save explainable");
        assertEquals(4, loaded.revision());
        assertFalse(loaded.isDirty(), "a body that only arrived from the save has nothing to write back");
        assertEquals("corpunk:human", loaded.anatomyId());
        assertEquals(List.of(arm), loaded.limbs());
    }

    @Test
    void anUnreadableTagFreezesTheBodyInsteadOfProducingAnEmptyOne() {
        CompoundTag broken = new CompoundTag();
        broken.putInt(BodyNbt.F_VERSION, CP.BODY_FORMAT_VERSION);
        broken.putInt(BodyNbt.F_REVISION, 3);
        broken.put(BodyNbt.F_LIMBS, new ListTag());

        LimbBody loaded = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(broken));

        assertTrue(loaded.isReadOnly());
        assertNotNull(loaded.rejectReason());
        assertEquals("N0001", loaded.rejectReason().code());
        assertTrue(loaded.rejectReason().pointer().endsWith("/" + BodyNbt.F_SOCKETS),
                "the message has to name the field the operator mistyped: " + loaded.rejectReason());
        assertEquals(0, loaded.revision());
        assertTrue(loaded.limbs().isEmpty());
        assertTrue(loaded.issues().contains(loaded.rejectReason()));

        CompoundTag written = new CompoundTag();
        loaded.write(written);
        assertFalse(written.contains(BodyNbt.KEY), "a frozen body never writes itself back");
    }

    @Test
    void reloadKeepsIdentityAndUnfreezesOnceTheTagParsesAgain() {
        LimbBody loaded = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(brokenRevision()));
        assertTrue(loaded.isReadOnly());

        loaded.reload(wrap(document(List.of("arm_l", "head"),
                List.of(new Placed("arm_l", limb("arm_left", 3.4, 1.0)),
                        new Placed("head", limb("skull", 5.0, 1.0))), List.of(), 5)));

        assertFalse(loaded.isReadOnly());
        assertNull(loaded.rejectReason());
        assertEquals(5, loaded.revision());
        assertEquals(2, loaded.limbs().size());
        assertFalse(loaded.issues().stream().anyMatch(issue -> issue.blocks()),
                "the complaints about the old tag must not survive a tag that parses");
        assertFalse(loaded.isDirty(), "the save is what the body now is, so there is nothing to write back");
    }

    /** {@code R} too small for the limbs it claims: revision < placed count. */
    private static CompoundTag brokenRevision() {
        return document(List.of("arm_l"), List.of(new Placed("arm_l", limb("arm_left", 3.4, 1.0))),
                List.of(), 0);
    }

    @Test
    void copyFromInheritsTheRevisionAndTurnsShrunkenSocketsIntoCreditedGhosts() {
        LimbInstance head = limb("skull", 5.0, 1.0);
        LimbInstance arm = limb("arm_left", 3.4, 1.0);
        LimbBody source = LimbBody.fresh(HOST, "corpunk:human", List.of(BodySocket.HEAD, BodySocket.ARM_L));
        source.install(head, BodySocket.HEAD);
        source.install(arm, BodySocket.ARM_L);
        source.setAuditIds(List.of(arm.id().toString()));

        // Respawn into an anatomy that lost the arm socket: the arm must not vanish from the numbers.
        LimbBody revived = LimbBody.fresh(HOST, "corpunk:human", List.of(BodySocket.HEAD));
        int[] edits = {0};
        revived.onChanged(() -> edits[0]++);
        revived.copyFrom(source);

        assertEquals(source.revision(), revived.revision(), "a clone is not an edit");
        assertEquals(1, edits[0], "one edit means one listener call, not one per limb");
        assertEquals(List.of(head), revived.limbs());
        assertEquals(List.of(head, arm), revived.graftLimbs(),
                "the host still carries the arm's attributes, so the arm still has to be unloadable");
        assertEquals(List.of(arm.id().toString()), revived.auditIds());
        assertTrue(revived.isDirty());
    }

    @Test
    void copyFromOntoAReadOnlyBodyDoesNothing() {
        LimbBody source = body(BodySocket.HEAD);
        source.install(limb("skull", 5.0, 1.0), BodySocket.HEAD);
        LimbBody target = body(BodySocket.HEAD);
        target.markReadOnly(null);

        target.copyFrom(source);

        assertEquals(0, target.revision());
        assertTrue(target.limbs().isEmpty());
        assertFalse(target.isDirty());
    }

    /** The invariant C2 exists for: through the body, unloading is exact. */
    @Test
    void mountingAndDetachingThroughTheBodyReturnsEveryBaseValue() {
        AttributeMap map = new AttributeMap(AttributeSupplier.builder().add(limbMass).add(nerve).build());
        HostAttributeSink.Resolver resolver = byKey();
        LimbBody fresh = body(BodySocket.ARM_L, BodySocket.ARM_R);
        fresh.install(limb("arm_left", 3.4, 1.0), BodySocket.ARM_L);
        fresh.install(limb("arm_right", 2.1, 0.5), BodySocket.ARM_R);

        List<HostAttributeSink.Applied> applied = HostAttributeSink.apply(map, HOST,
                ModAttributesBridge.INSTANCE, fresh.graftLimbs(), resolver);
        assertEquals(1, applied.size(), "two arms, one aggregate modifier");
        assertEquals(14.45, instance(map, limbMass).getValue(), 1e-9, "base 10 + 3.4 + 1.05");

        fresh.detachAll();
        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE, fresh.graftLimbs(), resolver);
        assertEquals(10.0, instance(map, limbMass).getValue(), 1e-9);
        assertTrue(instance(map, limbMass).getModifiers().isEmpty());
        assertEquals(0, HostAttributeSink.clear(map, HOST, ModAttributesBridge.INSTANCE.forgeKeys(), resolver),
                "a clean host must not be dirtied by a redundant clear");
    }

    /** A credited ghost has to survive the body's own re-derivation, or the save loses the un-credit. */
    @Test
    void occupancyCarriesGhostsAsEmptyEntriesSoTheAuditListStillMeansSomething() {
        LimbInstance mounted = limb("arm_left", 3.4, 1.0);
        LimbInstance stray = limb("stray_leg", 8.0, 1.0);
        // The save still remembers the leg limb but the stored body no longer declares the socket it hung on.
        LimbBody withGhost = LimbBody.load(HOST, "corpunk:human", List.of(BodySocket.ARM_L), wrap(
                document(List.of("arm_l"),
                        List.of(new Placed("arm_l", mounted), new Placed("leg_l", stray)),
                        List.of(stray.id().toString()), 3)));

        assertEquals(List.of(mounted), withGhost.limbs());
        assertEquals(List.of(mounted, stray), withGhost.graftLimbs());
        assertEquals(List.of(stray.id().toString()), withGhost.auditIds());

        LimbBody again = LimbBody.read(HOST, withGhost.anatomyId(), withGhost.occupancy());
        assertEquals(withGhost.graftLimbs(), again.graftLimbs());
        assertEquals(withGhost.auditIds(), again.auditIds());
        assertSame(withGhost.graftLimbs().get(1), again.graftLimbs().get(1),
                "re-deriving the occupancy must not mint a limb, or the un-credit points at nothing");
        assertFalse(withGhost.isDirty(), "a load never dirties, whatever it had to refuse");
    }

    /** The refusal is reported with the list index it came from, which is how a player quotes it to an operator. */
    @Test
    void aRefusedSocketIsReportedAgainstItsOwnEntryNotAgainstTheWholeBody() {
        LimbInstance stray = limb("stray_leg", 8.0, 1.0);
        LimbBody loaded = LimbBody.load(HOST, "corpunk:human", List.of(BodySocket.ARM_L), wrap(
                document(List.of("arm_l"), List.of(new Placed("leg_l", stray)), List.of(), 1)));

        assertTrue(loaded.graftLimbs().isEmpty(),
                "an unlisted refusal was never credited, so the audit list must not invent a credit for it");
        assertEquals(List.of(stray), loaded.occupancy().rejected(), "the limb is still the save's to keep");
        assertEquals(1, loaded.issues().size());
        assertEquals("N0009", loaded.issues().get(0).code());
        assertEquals("/" + BodyNbt.F_LIMBS + "/0", String.valueOf(loaded.issues().get(0).pointer()));
        assertFalse(loaded.issues().get(0).blocks());
        assertFalse(loaded.isDirty(), "nothing about a load is an edit");
    }

    @Test
    void aFreshBodyHoldsItsOwnPartOnEverySocket() {
        LimbBody fresh = body(BodySocket.ARM_L, BodySocket.ARM_R);

        assertTrue(fresh.isNative(BodySocket.ARM_L));
        assertTrue(fresh.isNative(BodySocket.ARM_R));
        assertFalse(fresh.isMissing(BodySocket.ARM_L));
        assertFalse(fresh.isNative(BodySocket.of("wing_l")));
    }

    /** Taking the host's own part off is an edit, happens once, and leaves the socket empty for good. */
    @Test
    void removingTheOwnPartLeavesASocketMissingForGood() {
        LimbBody fresh = body(BodySocket.ARM_L);
        int[] edits = {0};
        fresh.onChanged(() -> edits[0]++);

        assertTrue(fresh.removeNative(BodySocket.ARM_L));
        assertEquals(1, fresh.revision());
        assertEquals(1, edits[0]);
        assertTrue(fresh.isMissing(BodySocket.ARM_L));
        assertFalse(fresh.isNative(BodySocket.ARM_L));
        assertFalse(fresh.removeNative(BodySocket.ARM_L), "the part was already gone");
        assertEquals(1, fresh.revision(), "a refused edit neither moves the revision nor dirties the body");
        assertFalse(fresh.removeNative(BodySocket.of("wing_l")));
        assertTrue(fresh.isDirty());
    }

    @Test
    void aMountedLimbMakesTheSocketOccupiedAndDetachingItLeavesItMissing() {
        LimbBody fresh = body(BodySocket.ARM_L);
        LimbInstance arm = limb("arm_left", 3.4, 1.0);

        assertTrue(fresh.install(arm, BodySocket.ARM_L).mounted());
        assertFalse(fresh.isNative(BodySocket.ARM_L), "something else is there now");
        assertFalse(fresh.isMissing(BodySocket.ARM_L));
        assertFalse(fresh.removeNative(BodySocket.ARM_L), "there is no own part left to take");

        assertTrue(fresh.detach(BodySocket.ARM_L));
        assertTrue(fresh.isMissing(BodySocket.ARM_L),
                "whatever the host was born with did not come back with the limb");
    }

    @Test
    void aReadOnlyBodyRefusesToGiveUpItsOwnPart() {
        LimbBody fresh = body(BodySocket.ARM_L);
        fresh.markReadOnly(null);

        assertFalse(fresh.removeNative(BodySocket.ARM_L));
        assertTrue(fresh.isNative(BodySocket.ARM_L));
    }

    @Test
    void copyFromCarriesWhichSocketsLostTheirOwnPart() {
        LimbBody source = body(BodySocket.HEAD, BodySocket.ARM_L);
        source.removeNative(BodySocket.ARM_L);

        LimbBody revived = body(BodySocket.HEAD, BodySocket.ARM_L, BodySocket.ARM_R);
        revived.copyFrom(source);

        assertTrue(revived.isMissing(BodySocket.ARM_L));
        assertTrue(revived.isNative(BodySocket.HEAD));
        assertTrue(revived.isNative(BodySocket.ARM_R), "a socket the old body never declared stays as it was");
    }
}
