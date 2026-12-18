package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.body.BodySnapshot;
import dev.utf28.corpunk.core.body.SocketOccupancy;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.registry.ModAttributes;
import dev.utf28.corpunk.util.LimbNbt;
import dev.utf28.corpunk.util.NbtAssert;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code corpunk_body} 的字段表（数据格式 §3.4）。断言分两半：往返必须等值，坏数据必须<strong>指出字段</strong>
 * 并留下可写回的原文——"坏存档不得静默改数据"这条纪律在身体层的落点。
 *
 * <p>写侧样本是手搭的（{@link #document}）而不是 {@code BodyNbt.write} 自己生成的，否则"字段丢了"这种 bug
 * 会被读写两侧同时改掉、测试照样绿。
 */
class BodyNbtTest {

    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000b3");
    private static final List<BodySocket> HUMAN = List.of(BodySocket.HEAD, BodySocket.TORSO,
            BodySocket.ARM_L, BodySocket.ARM_R);

    private record Placed(String socket, LimbInstance limb) {
    }

    private static LimbInstance limb(String path, double mass, double vitality) {
        UUID id = LimbInstance.deterministicId("bodynbt", List.of(path));
        return new LimbInstance(id, LimbId.parse("corpunk:" + path), "corpunk:" + path + "_shape",
                LimbAttributes.of(Map.of("corpunk:mass", mass, "corpunk:grip", 1.5)), vitality,
                new Origin("minecraft:zombie", null, "minecraft:overworld", 1200L), 42L,
                Set.of("corpunk:limb", "corpunk:mechanical"));
    }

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

    private static CompoundTag wrap(CompoundTag body) {
        CompoundTag root = new CompoundTag();
        root.put(BodyNbt.KEY, body);
        return root;
    }

    private static LimbInstance arm() {
        return limb("arm_left", 3.4, 0.8);
    }

    private static LimbInstance head() {
        return limb("skull", 5.0, 1.0);
    }

    @Test
    void absentOrEmptyRootsAreNotAnError() {
        assertNull(BodyNbt.read(null));
        assertNull(BodyNbt.read(new CompoundTag()), "an entity that has never been grafted simply has no body");
        assertNull(BodyNbt.readSync(null));
    }

    @Test
    void theLayoutCarriesExactlyTheDocumentedFields() {
        LimbBody body = LimbBody.fresh(HOST, "corpunk:human", HUMAN);
        body.install(head(), BodySocket.HEAD);
        body.install(arm(), BodySocket.ARM_L);

        CompoundTag tag = BodyNbt.write(body);
        assertEquals(List.of(BodyNbt.F_ANATOMY, BodyNbt.F_LIMBS, BodyNbt.F_MISSING, BodyNbt.F_MOD_IDS,
                BodyNbt.F_REVISION, BodyNbt.F_SOCKETS, BodyNbt.F_VERSION), NbtAssert.sortedKeys(tag));
        assertEquals(CP.BODY_FORMAT_VERSION, tag.getInt(BodyNbt.F_VERSION));
        assertEquals("corpunk:human", tag.getString(BodyNbt.F_ANATOMY));
        assertEquals(2, tag.getInt(BodyNbt.F_REVISION));
        assertEquals(List.of("head", "torso", "arm_l", "arm_r"), strings(tag.getList(BodyNbt.F_SOCKETS,
                Tag.TAG_STRING)));
        assertTrue(tag.getList(BodyNbt.F_MISSING, Tag.TAG_STRING).isEmpty(),
                "a body nobody operated on has every empty socket still holding its own part");
        ListTag limbs = tag.getList(BodyNbt.F_LIMBS, Tag.TAG_COMPOUND);
        assertEquals(2, limbs.size());
        assertEquals("head", limbs.getCompound(0).getString(BodyNbt.F_SOCKET));
        assertEquals(List.of(LimbNbt.KEY_ATTRIBUTES, LimbNbt.KEY_CREATED, BodyNbt.F_SOCKET,
                LimbNbt.KEY_ORIGIN, LimbNbt.KEY_SHAPE, LimbNbt.KEY_LIMB, LimbNbt.KEY_TAGS, LimbNbt.KEY_ID,
                LimbNbt.KEY_VITALITY), NbtAssert.sortedKeys(limbs.getCompound(0)));
    }

    /** The round trip that answers "存盘退出重进,身体还是那个身体". */
    @Test
    void aBodyReadsBackWithTheSameLimbsSocketsRevisionAndAuditList() {
        LimbBody body = LimbBody.fresh(HOST, "corpunk:human", HUMAN);
        body.install(head(), BodySocket.HEAD);
        body.install(arm(), BodySocket.ARM_L);
        body.setAuditIds(body.snapshot().graftedIds());

        LimbBody again = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(BodyNbt.write(body)));

        assertEquals(body.anatomyId(), again.anatomyId());
        assertEquals(body.revision(), again.revision());
        assertEquals(body.limbs(), again.limbs());
        assertEquals(body.graftLimbs(), again.graftLimbs());
        assertEquals(body.auditIds(), again.auditIds());
        // {@code Vit} is a FloatTag on the wire, so a relog recomputes the sums from float vitality: equal to
        // float precision, never bit-for-bit. Pinning bit equality here would pin the storage type instead.
        assertEquals(body.snapshot().sums().keySet(), again.snapshot().sums().keySet());
        for (String key : body.snapshot().sums().keySet()) {
            assertEquals(body.snapshot().sum(key), again.snapshot().sum(key), 1e-6, key);
        }
        assertFalse(again.isDirty());
        assertTrue(again.issues().isEmpty(), "a tag this build wrote must not come back complaining: "
                + again.issues());
    }

    /**
     * Mounting a limb must not quietly demote it: the body stores whatever the player handed over, so an
     * identified limb stays identified across a relog, and the snapshot it points at is still reachable.
     */
    @Test
    void anIdentifiedLimbKeepsItsGenerationWhenItIsMounted() {
        UUID snapshot = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        LimbGeneration generation = LimbGeneration.level1(
                List.of(new LimbModification(LimbModification.Kind.CUT, Precision.CUBE, new int[]{5}, 1L)),
                snapshot);
        LimbInstance identified = arm().withGeneration(generation);

        LimbBody body = LimbBody.fresh(HOST, "corpunk:human", HUMAN);
        body.install(identified, BodySocket.ARM_L);
        LimbBody again = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(BodyNbt.write(body)));

        LimbInstance mounted = again.at(BodySocket.ARM_L);
        assertNotNull(mounted);
        assertEquals(generation, mounted.generation());
        assertEquals(snapshot, mounted.generation().snapshotKey());
        assertEquals(identified.generation().deltaDigest(), mounted.generation().deltaDigest(),
                "the derived shape id is named by this digest, so losing it renames the limb's volume");
    }

    /** Datagen and the save-diff promise: the same body, written twice, is the same bytes. */
    @Test
    void writingTwiceWithoutAnEditWritesIdenticalBytes() {
        LimbBody body = LimbBody.fresh(HOST, "corpunk:human", HUMAN);
        body.install(head(), BodySocket.HEAD);
        body.install(arm(), BodySocket.ARM_L);
        body.setAuditIds(List.of("not-a-uuid", arm().id().toString()));
        LimbBody clean = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(BodyNbt.write(body)));

        NbtAssert.assertBytesIdentical(BodyNbt.write(clean), BodyNbt.write(clean),
                "a body that nobody edited must not shuffle its own save");
        NbtAssert.assertBytesIdentical(BodyNbt.write(clean), BodyNbt.write(LimbBody.load(HOST,
                "corpunk:human", HUMAN, wrap(BodyNbt.write(clean)))), "read-write-read-write");
    }

    /**
     * The downgrade case: the pack stopped declaring {@code leg_l}, so the limb no longer mounts, but the host
     * is still credited for it. It is stored with an empty {@code K} so the audit list can still find it.
     */
    @Test
    void aGhostIsStoredAsAnEmptySocketAndComesBackRefusedButStillCredited() {
        LimbInstance stray = limb("stray_leg", 8.0, 1.0);
        LimbBody loaded = LimbBody.load(HOST, "corpunk:human", List.of(BodySocket.ARM_L), wrap(document(
                List.of("arm_l"),
                List.of(new Placed("arm_l", arm()), new Placed("", stray)),
                List.of(stray.id().toString()), 3)));

        assertEquals(List.of(arm(), stray), loaded.graftLimbs(),
                "the socket is gone, the attribute credit is not");
        assertFalse(loaded.isReadOnly());

        CompoundTag tag = BodyNbt.write(loaded);
        ListTag limbs = tag.getList(BodyNbt.F_LIMBS, Tag.TAG_COMPOUND);
        assertEquals(2, limbs.size());
        assertEquals("", limbs.getCompound(1).getString(BodyNbt.F_SOCKET),
                "a refused limb keeps its data but loses its socket, which is what the read side looks for");
        assertEquals(List.of(stray.id().toString()), strings(tag.getList(BodyNbt.F_MOD_IDS, Tag.TAG_STRING)));

        LimbBody again = LimbBody.load(HOST, "corpunk:human", List.of(BodySocket.ARM_L), wrap(tag));
        assertEquals(loaded.graftLimbs(), again.graftLimbs(),
                "the limb the host is still credited for must still be there after a relog");
        assertEquals(loaded.auditIds(), again.auditIds());
        assertEquals(3, again.revision());
        assertFalse(again.isReadOnly());
    }

    @Test
    void aMissingSocketLimbOrRevisionFieldFreezesRatherThanGuesses() {
        List<String> missing = List.of(BodyNbt.F_SOCKETS, BodyNbt.F_LIMBS, BodyNbt.F_REVISION);
        for (String field : missing) {
            CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
            tag.remove(field);
            BodyNbt.BodyDataException thrown = assertThrows(BodyNbt.BodyDataException.class,
                    () -> BodyNbt.read(wrap(tag)), field + " must not default");
            assertTrue(thrown.pointer().endsWith("/" + field),
                    field + " reported the wrong pointer: " + thrown.getMessage());
        }
    }

    @Test
    void aBlankSocketEntryIsFatalBecauseItIsAmbiguous() {
        CompoundTag tag = document(List.of("head", ""), List.of(), List.of(), 0);
        BodyNbt.BodyDataException thrown = assertThrows(BodyNbt.BodyDataException.class,
                () -> BodyNbt.read(wrap(tag)));
        assertTrue(thrown.pointer().endsWith("/" + BodyNbt.F_SOCKETS + "/1"), thrown.getMessage());
    }

    /** {@code V} newer than this build: refusing is the whole point of writing the number at all. */
    @Test
    void aNewerFormatVersionIsRefusedInsteadOfHalfRead() {
        CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
        tag.putInt(BodyNbt.F_VERSION, CP.BODY_FORMAT_VERSION + 1);

        BodyNbt.BodyDataException thrown = assertThrows(BodyNbt.BodyDataException.class,
                () -> BodyNbt.read(wrap(tag)));
        assertTrue(thrown.pointer().endsWith("/" + BodyNbt.F_VERSION), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("newer"), thrown.getMessage());
    }

    /** The one legacy case: a tag written before {@code V} existed still has to load. */
    @Test
    void aTagWithoutAVersionFieldReadsAsLegacyAndSaysSo() {        CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
        tag.remove(BodyNbt.F_VERSION);
        List<ValidationIssue> issues = new ArrayList<>();

        BodyNbt.Parsed parsed = BodyNbt.read(wrap(tag), issues);

        assertNotNull(parsed);
        assertEquals(1, parsed.version());
        assertEquals(List.of("N0002"), issues.stream().map(ValidationIssue::code).toList());
        assertTrue(issues.get(0).pointer().endsWith("/" + BodyNbt.F_VERSION), issues.get(0).toString());
        assertFalse(issues.get(0).blocks());
    }

    @Test
    void aRevisionThatCannotDescribeItsLimbsIsFatal() {
        CompoundTag tag = document(List.of("head", "arm_l"),
                List.of(new Placed("head", head()), new Placed("arm_l", arm())), List.of(), 1);

        BodyNbt.BodyDataException thrown = assertThrows(BodyNbt.BodyDataException.class,
                () -> BodyNbt.read(wrap(tag)));
        assertTrue(thrown.pointer().endsWith("/" + BodyNbt.F_REVISION), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("2 mounted limbs"), thrown.getMessage());
    }

    @Test
    void aSocketDeclaredTwiceWarnsAndTheFirstDeclarationOrdersTheGraft() {
        CompoundTag tag = document(List.of("head", "head", "arm_l"),
                List.of(new Placed("arm_l", arm())), List.of(), 1);
        List<ValidationIssue> issues = new ArrayList<>();

        BodyNbt.Parsed parsed = BodyNbt.read(wrap(tag), issues);

        assertNotNull(parsed);
        assertEquals(List.of("N0005"), issues.stream().map(ValidationIssue::code).toList());
        assertTrue(issues.get(0).pointer().endsWith("/" + BodyNbt.F_SOCKETS + "/1"), issues.get(0).toString());
        assertEquals(List.of(BodySocket.HEAD, BodySocket.ARM_L), List.copyOf(parsed.occupancy().declared()));
    }

    /** The audit list is the only handle for un-mounting a limb, so a bad row has to be visible. */
    @Test
    void auditEntriesThatAreNotUuidsAreIgnoredWithAWarning() {
        CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())),
                List.of("head", arm().id().toString()), 1);
        List<ValidationIssue> issues = new ArrayList<>();

        BodyNbt.Parsed parsed = BodyNbt.read(wrap(tag), issues);

        assertNotNull(parsed);
        assertEquals(List.of("N0006"), issues.stream().map(ValidationIssue::code).toList());
        assertTrue(issues.get(0).pointer().endsWith("/" + BodyNbt.F_MOD_IDS + "/0"), issues.get(0).toString());
        assertEquals(List.of(arm().id().toString()), parsed.occupancy().taggedIds());
    }

    @Test
    void aBodyWithoutAnAuditListWarnsBecauseUnloadingCanBeInexact() {
        CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
        tag.remove(BodyNbt.F_MOD_IDS);
        List<ValidationIssue> issues = new ArrayList<>();

        assertNotNull(BodyNbt.read(wrap(tag), issues));

        assertEquals(List.of("N0001"), issues.stream().map(ValidationIssue::code).toList());
        assertFalse(issues.get(0).blocks());
    }

    /** One unreadable limb entry is that entry's problem; the body still loads and still writes. */
    @Test
    void anUnparseableLimbEntryIsRefusedWithoutFreezingTheBody() {
        CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
        ListTag limbs = tag.getList(BodyNbt.F_LIMBS, Tag.TAG_COMPOUND);
        CompoundTag mangled = LimbNbt.toNbt(arm());
        mangled.put(LimbNbt.KEY_ATTRIBUTES, IntTag.valueOf(3));
        limbs.add(mangled);
        List<ValidationIssue> issues = new ArrayList<>();

        BodyNbt.Parsed parsed = BodyNbt.read(wrap(tag), issues);

        assertNotNull(parsed);
        assertTrue(issues.isEmpty(), "a bad row is a refusal, not a document complaint: " + issues);
        assertFalse(parsed.occupancy().graftable().containsKey(arm().id().toString()),
                "a limb this build cannot read has no numbers to credit or remove");
        assertEquals(List.of(head().id()), parsed.occupancy().placed().values().stream()
                .map(LimbInstance::id).toList(), "the entry that did parse still mounted");
        assertEquals(1, parsed.occupancy().rejections().size());
        SocketOccupancy.Rejection rejection = parsed.occupancy().rejections().get(0);
        assertEquals("N0001", rejection.code());
        assertNull(rejection.limb(), "an entry that never parsed has no limb to hand back");
        assertEquals(1, rejection.entry(), "the index is how /L/1 gets reported");
        assertTrue(parsed.occupancy().rejected().isEmpty(), "nothing was credited, so nothing is a ghost");
    }

    /** An absent {@code Attr} is a limb with no numbers, not a limb that failed to read. */
    @Test
    void aLimbWithoutAnAttributeCompoundReadsAsWorthNothing() {
        LimbInstance hollow = limb("arm_hollow", 0.0, 0.8);
        CompoundTag tag = document(List.of("head"), List.of(), List.of(), 1);
        CompoundTag entry = LimbNbt.toNbt(hollow);
        entry.remove(LimbNbt.KEY_ATTRIBUTES);
        entry.putString(BodyNbt.F_SOCKET, "head");
        tag.getList(BodyNbt.F_LIMBS, Tag.TAG_COMPOUND).add(entry);

        BodyNbt.Parsed parsed = BodyNbt.read(wrap(tag));

        LimbInstance read = parsed.occupancy().at(BodySocket.HEAD);
        assertEquals(hollow.id(), read.id());
        assertTrue(read.attributes().asMap().isEmpty(), "no numbers, but still the same limb");
        assertEquals(0.8, read.vitality(), 1e-6);
        assertTrue(parsed.occupancy().rejections().isEmpty(), "an absent optional field is not a refusal");
        assertEquals(0.0, BodySnapshot.from(parsed.occupancy(), ModAttributesBridge.INSTANCE,
                parsed.revision()).sum(ModAttributes.id(ModAttributes.LIMB_MASS)), 1e-9,
                "an absent Attr means the limb is worth nothing, which is what makes unloading it exact");
    }

    /** A field with the right name and the wrong NBT type is the same failure as a missing one. */
    @Test
    void aWrongTypedFieldFreezesTheBodyInsteadOfEscapingAsACrash() {
        Map<String, Tag> wrong = Map.of(BodyNbt.F_VERSION, StringTag.valueOf("fourteen"),
                BodyNbt.F_REVISION, StringTag.valueOf("banana"),
                BodyNbt.F_ANATOMY, IntTag.valueOf(7));
        for (Map.Entry<String, Tag> field : wrong.entrySet()) {
            CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
            tag.put(field.getKey(), field.getValue());

            BodyNbt.BodyDataException thrown = assertThrows(BodyNbt.BodyDataException.class,
                    () -> BodyNbt.read(wrap(tag)),
                    field.getKey() + " of the wrong type must freeze the body, not crash entity load");
            assertTrue(thrown.pointer().endsWith("/" + field.getKey()), field + ": " + thrown.getMessage());
        }
    }

    /** {@code LimbBody.load} is what a save actually goes through, and it never throws. */
    @Test
    void aFrozenDocumentComesBackAsAReadOnlyBodyThatNamesTheField() {
        CompoundTag tag = document(List.of("head"), List.of(new Placed("head", head())), List.of(), 1);
        tag.put(BodyNbt.F_REVISION, StringTag.valueOf("banana"));

        LimbBody body = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(tag));

        assertTrue(body.isReadOnly());
        assertNotNull(body.rejectReason());
        assertEquals("N0001", body.rejectReason().code());
        assertTrue(body.rejectReason().pointer().endsWith("/" + BodyNbt.F_REVISION),
                String.valueOf(body.rejectReason()));
    }

    /** A limb entry in the wrong NBT type is structural, not one bad row. */
    @Test
    void aNonCompoundLimbEntryIsFatal() {
        CompoundTag tag = document(List.of("head"), List.of(), List.of(), 0);
        ListTag limbs = new ListTag();
        limbs.add(StringTag.valueOf("i am not a limb"));
        tag.put(BodyNbt.F_LIMBS, limbs);

        BodyNbt.BodyDataException thrown = assertThrows(BodyNbt.BodyDataException.class,
                () -> BodyNbt.read(wrap(tag)));
        assertTrue(thrown.pointer().endsWith("/" + BodyNbt.F_LIMBS + "/0"), thrown.getMessage());
    }

    @Test
    void writingAnEmptyBodyStillProducesADocumentTheReaderAccepts() {
        LimbBody body = LimbBody.fresh(HOST, LimbBody.UNKNOWN_ANATOMY, List.of());

        CompoundTag tag = BodyNbt.write(body);
        LimbBody again = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(tag));

        assertEquals(0, again.revision());
        assertTrue(again.limbs().isEmpty());
        assertFalse(again.isReadOnly());
        assertEquals(HUMAN, List.copyOf(again.sockets()),
                "an unknown anatomy in the save does not erase what the pack declares now");
        assertEquals(LimbBody.UNKNOWN_ANATOMY, again.anatomyId(), "the stored id wins over the guess");
        assertTrue(again.graftLimbs().isEmpty(), "nothing was ever credited, so nothing is unloaded");
    }

    /** A socket whose own part was taken off has to survive a relog, or the host grows its limb back. */
    @Test
    void aSocketWhoseOwnPartIsGoneSurvivesTheRoundTrip() {
        LimbBody body = LimbBody.fresh(HOST, "corpunk:human", HUMAN);
        body.install(arm(), BodySocket.ARM_L);
        assertTrue(body.removeNative(BodySocket.TORSO));

        CompoundTag tag = BodyNbt.write(body);
        assertEquals(List.of("torso"), strings(tag.getList(BodyNbt.F_MISSING, Tag.TAG_STRING)));

        LimbBody again = LimbBody.load(HOST, "corpunk:human", HUMAN, wrap(tag));
        assertTrue(again.isMissing(BodySocket.TORSO), "an empty socket that was native is a different thing");
        assertFalse(again.isNative(BodySocket.TORSO));
        assertTrue(again.isNative(BodySocket.HEAD), "the sockets nobody touched still hold their own part");
        assertEquals(List.of(arm()), again.limbs());
        assertTrue(again.issues().isEmpty(), "a tag this build wrote must not come back complaining");
    }

    /** Version 1 could not tell an operated socket from an untouched one, so it means the latter. */
    @Test
    void aVersionOneDocumentReadsEveryEmptySocketAsNative() {
        CompoundTag tag = document(List.of("head", "torso", "arm_l"),
                List.of(new Placed("arm_l", arm())), List.of(), 1);
        tag.putInt(BodyNbt.F_VERSION, 1);
        List<ValidationIssue> issues = new ArrayList<>();

        BodyNbt.Parsed parsed = BodyNbt.read(wrap(tag), issues);

        assertNotNull(parsed);
        assertEquals(1, parsed.version());
        assertTrue(parsed.occupancy().missing().isEmpty());
        assertTrue(parsed.occupancy().isNative(BodySocket.HEAD));
        assertTrue(parsed.occupancy().isNative(BodySocket.TORSO));
        assertFalse(parsed.occupancy().isNative(BodySocket.ARM_L), "the mounted limb is what is there now");
        assertTrue(issues.isEmpty(), "an old save is not a broken save: " + issues);
    }

    private static List<String> strings(ListTag list) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) out.add(list.get(i).getAsString());
        return out;
    }
}
