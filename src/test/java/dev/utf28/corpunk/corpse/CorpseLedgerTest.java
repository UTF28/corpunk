package dev.utf28.corpunk.corpse;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.corpse.CorpseEntry;
import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.corpse.DecayLedger;
import dev.utf28.corpunk.util.NbtAssert;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 台账存档（{@code data/corpunk_corpses.dat}）的字段表：{@code V} + {@code C}，每行 {@code U}/{@code T}/
 * {@code L}/{@code K}。断言分三件事——往返等值、同一份数据存两次字节一致、坏行只丢那一行而不是整个文件。
 *
 * <p>读侧样本手搭（{@link #file}）而不是让 {@link CorpseLedger#save} 自己生成：读写两侧同时把字段名写错
 * 是可能的，那样测试会一起改掉、照样绿——这正是这条纪律要防的假绿。
 */
class CorpseLedgerTest {

    private static final UUID A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-4000-8000-0000000000b0");
    private static final UUID C = UUID.fromString("11111111-0000-4000-8000-00000000000c");

    private static CorpseLedger book() {
        CorpseLedger ledger = new CorpseLedger();
        // Deliberately out of uuid order: the file must not inherit the order deaths happened to arrive in.
        ledger.record(C, 9_000L, List.of("corpunk:arm_left", "corpunk:hand_left"), DecayCurves.ZOMBIE);
        ledger.record(A, 1_000L, List.of(), DecayCurves.IMMORTAL);
        ledger.record(B, 5_000L, List.of("corpunk:torso"), DecayCurves.ZOMBIE);
        return ledger;
    }

    private static CompoundTag file(int version, ListTag rows) {
        CompoundTag tag = new CompoundTag();
        if (version > 0) tag.putInt(CorpseLedger.F_VERSION, version);
        tag.put(CorpseLedger.F_ROWS, rows);
        return tag;
    }

    private static CompoundTag row(UUID uuid, long at, String curve) {
        return row(uuid, at, curve, limbs("corpunk:arm_left"));
    }

    private static CompoundTag row(UUID uuid, long at, String curve, ListTag limbs) {
        CompoundTag tag = new CompoundTag();
        tag.putString(CorpseLedger.F_ID, uuid.toString());
        tag.putLong(CorpseLedger.F_AT, at);
        tag.putString(CorpseLedger.F_CURVE, curve);
        tag.put(CorpseLedger.F_LIMBS, limbs);
        return tag;
    }

    private static ListTag limbs(String... ids) {
        ListTag out = new ListTag();
        for (String id : ids) out.add(StringTag.valueOf(id));
        return out;
    }

    @Test
    void aSavedBookReadsBackTheSameRowsInUuidOrder() {
        CorpseLedger original = book();
        CorpseLedger reloaded = CorpseLedger.load(original.save(new CompoundTag()));
        assertEquals(3, reloaded.size());
        List<UUID> order = reloaded.entries().stream().map(CorpseEntry::corpseId).toList();
        assertEquals(List.of(A, B, C), order, "arrival order would make the saved file depend on play history");
        assertEquals(List.of("corpunk:arm_left", "corpunk:hand_left"), reloaded.find(C).limbIds());
        assertEquals(9_000L, reloaded.find(C).harvestGameTime());
        assertEquals(DecayCurves.IMMORTAL, reloaded.find(A).paramsKey());
        assertTrue(reloaded.knows(B));
        assertFalse(reloaded.knows(UUID.randomUUID()));
    }

    @Test
    void theSameBookSavedTwiceIsTheSameBytes() {
        CompoundTag first = book().save(new CompoundTag());
        CompoundTag second = CorpseLedger.load(first).save(new CompoundTag());
        NbtAssert.assertBytesIdentical(first, second, "a reloaded ledger must not reshuffle the file");
        // Literal field names, not the constants: a rename on both sides of the codec is exactly the false
        // green this assertion exists to catch, and docs/dev/数据格式.md owns the letters.
        assertEquals(List.of("C", "V"), NbtAssert.sortedKeys(first));
        CompoundTag entry = first.getList(CorpseLedger.F_ROWS, Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(List.of("K", "L", "T", "U"), NbtAssert.sortedKeys(entry));
    }

    @Test
    void theFileStoresNoPosition() {
        CompoundTag tag = book().save(new CompoundTag());
        String snbt = tag.toString();
        for (String forbidden : List.of("Pos", "BlockPos", "Dimension", "X", "Y", "Z", "vitality")) {
            assertFalse(snbt.contains(forbidden),
                    "the corpse's own NBT owns the position and the clock owns vitality: " + forbidden);
        }
    }

    @Test
    void aNewerFormatVersionIsIgnoredWithoutRewritingTheFile() {
        CompoundTag tag = file(CP.CORPSE_FORMAT_VERSION + 1,
                rowsOf(row(A, 1_000L, DecayCurves.ZOMBIE)));
        CorpseLedger ledger = CorpseLedger.load(tag);
        assertEquals(0, ledger.size(), "this build may not guess at a layout it has never seen");
        assertFalse(ledger.isDirty(),
                "DimensionDataStorage registers a book it had to create, and a dirty one is written at the"
                        + " next autosave - a refusal must leave the newer file on disk");
    }

    @Test
    void aRowListOfTheWrongTypeRefusesTheFileWithoutThrowing() {
        CompoundTag tag = new CompoundTag();
        tag.putInt(CorpseLedger.F_VERSION, CP.CORPSE_FORMAT_VERSION);
        tag.put(CorpseLedger.F_ROWS, StringTag.valueOf("not a list"));
        CorpseLedger ledger = CorpseLedger.load(tag);
        assertEquals(0, ledger.size());
        assertFalse(ledger.isDirty(), "load() throwing would make vanilla fall back to a fresh, dirty book");
    }

    private static ListTag rowsOf(Tag... rows) {
        ListTag out = new ListTag();
        for (Tag row : rows) out.add(row);
        return out;
    }

    @Test
    void aTagWrittenByHandWithoutAVersionStillReads() {
        ListTag rows = rowsOf(row(B, 2_500L, DecayCurves.IMMORTAL));
        CompoundTag tag = new CompoundTag();
        tag.put(CorpseLedger.F_ROWS, rows);
        CorpseLedger ledger = CorpseLedger.load(tag);
        assertEquals(1, ledger.size());
        assertEquals(2_500L, ledger.find(B).harvestGameTime());
        // The version is stamped on the way out, so the next save says which layout it actually holds.
        assertEquals(CP.CORPSE_FORMAT_VERSION,
            ledger.save(new CompoundTag()).getInt(CorpseLedger.F_VERSION));
    }

    @Test
    void aBrokenRowIsDroppedAndTheRestOfTheBookSurvives() {
        ListTag rows = rowsOf(
                row(A, 1_000L, DecayCurves.ZOMBIE),
                rowWithoutUuid(2_000L),
                rowWithGarbageUuid(),
                row(C, 3_000L, DecayCurves.ZOMBIE));
        // A non-compound element cannot be put in the list at all: 1.20.1's ListTag.add rejects a mixed list,
        // so readRows()'s instanceof guard is for data that predates that rule, not for a fixture.
        CorpseLedger ledger = CorpseLedger.load(file(CP.CORPSE_FORMAT_VERSION, rows));
        assertEquals(List.of(A, C),
                ledger.entries().stream().map(CorpseEntry::corpseId).toList(),
                "one bad row must not rot the whole book: the limbs are safe in the specimen bag anyway");
        assertEquals(3_000L, ledger.find(C).harvestGameTime());
    }

    private static CompoundTag rowWithoutUuid(long at) {
        CompoundTag tag = new CompoundTag();
        tag.putLong(CorpseLedger.F_AT, at);
        return tag;
    }

    private static CompoundTag rowWithGarbageUuid() {
        CompoundTag tag = new CompoundTag();
        tag.putString(CorpseLedger.F_ID, "steve");
        tag.putLong(CorpseLedger.F_AT, 1L);
        return tag;
    }

    @Test
    void aRowWithoutACurveFieldGetsTheDefault() {
        CompoundTag sparse = new CompoundTag();
        sparse.putString(CorpseLedger.F_ID, A.toString());
        sparse.putLong(CorpseLedger.F_AT, 100L);
        CorpseLedger ledger = CorpseLedger.load(file(CP.CORPSE_FORMAT_VERSION, rowsOf(sparse)));
        CorpseEntry entry = ledger.find(A);
        assertNotNull(entry);
        assertEquals(DecayCurves.DEFAULT, entry.paramsKey());
        assertEquals(List.of(), entry.limbIds());
    }

    @Test
    void anUnknownCurveIsSweptAsUnpricedRatherThanImmortal() {
        ListTag rows = rowsOf(row(A, 0L, "corpunk:gone_pack"), row(B, 0L, DecayCurves.ZOMBIE));
        CorpseLedger ledger = CorpseLedger.load(file(CP.CORPSE_FORMAT_VERSION, rows));
        DecayLedger.Sweep sweep = ledger.sweep(400_000L, ledger.size(), 0);
        assertEquals(List.of(A), sweep.unpriced());
        assertEquals(1, sweep.total());
        assertEquals(List.of(B), sweep.stale(), "an unresolvable curve must not make the row evictable either");
        assertTrue(ledger.report(400_000L, 5).contains("unpriced"), ledger.report(400_000L, 5));
    }

    @Test
    void graceDecidesWhichRowsAreReportedAsStale() {
        CorpseLedger ledger = new CorpseLedger();
        long now = 100_000L;
        ledger.record(A, now - CorpseLedger.STALE_GRACE_TICKS, List.of(), DecayCurves.ZOMBIE);
        ledger.record(B, now - CorpseLedger.STALE_GRACE_TICKS - 1, List.of(), DecayCurves.ZOMBIE);
        assertEquals(List.of(B), ledger.sweep(now, ledger.size(), 0).stale(),
                "the boundary tick is still inside grace");
    }

    @Test
    void recordingTwiceForOneCorpseDoesNotDoubleTheBook() {
        CorpseLedger ledger = new CorpseLedger();
        ledger.record(A, 1_000L, List.of("corpunk:arm_left"), DecayCurves.ZOMBIE);
        ledger.record(A, 1_000L, List.of("corpunk:arm_left"), DecayCurves.ZOMBIE);
        assertEquals(1, ledger.size());
        ledger.record(A, 2_000L, List.of(), DecayCurves.IMMORTAL);
        assertEquals(2_000L, ledger.find(A).harvestGameTime());
        assertTrue(ledger.forget(A));
        assertFalse(ledger.forget(A));
        assertEquals(0, ledger.size());
    }

    @Test
    void aDeathNamedOnAnUnknownCurveIsFiledUnderTheFleshDefault() {
        CorpseLedger ledger = new CorpseLedger();
        ledger.record(A, 1_000L, List.of(), "corpunk:not_in_this_build");
        assertEquals(DecayCurves.DEFAULT, ledger.find(A).paramsKey(),
                "a fresh death has no data to protect, but it must still age");
        CorpseLedger reloaded = CorpseLedger.load(file(CP.CORPSE_FORMAT_VERSION,
                rowsOf(row(B, 1_000L, "corpunk:not_in_this_build"))));
        assertEquals("corpunk:not_in_this_build", reloaded.find(B).paramsKey(),
                "a stored row keeps the name it was written with so the missing pack stays visible");
    }

    @Test
    void editingMarksTheBookDirtyAndReadingDoesNot() {
        CorpseLedger ledger = new CorpseLedger();
        assertFalse(ledger.isDirty());
        ledger.record(A, 1L, List.of(), DecayCurves.ZOMBIE);
        assertTrue(ledger.isDirty(), "a death that never reaches disk is a corpse that stops aging");
        ledger.find(A);
        ledger.sweep(500L, 16, 0);
        ledger.entries();
        assertTrue(ledger.isDirty());
        CorpseLedger reloaded = CorpseLedger.load(ledger.save(new CompoundTag()));
        assertFalse(reloaded.isDirty(), "loading a file must not schedule a write of itself");
    }

    @Test
    void aRowWhoseUuidFieldIsTheWrongTypeIsDropped() {
        CompoundTag bad = row(A, 1_000L, DecayCurves.ZOMBIE);
        bad.put(CorpseLedger.F_ID, IntTag.valueOf(7));
        ListTag rows = rowsOf(row(B, 0L, DecayCurves.ZOMBIE), bad);
        CorpseLedger ledger = CorpseLedger.load(file(CP.CORPSE_FORMAT_VERSION, rows));
        assertEquals(1, ledger.size(), "a number where a uuid belongs is not a corpse the server may track");
        assertEquals(List.of(B), ledger.entries().stream().map(CorpseEntry::corpseId).toList());
    }
}
