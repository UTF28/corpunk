package dev.utf28.corpunk.corpse;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.corpse.CorpseEntry;
import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.corpse.DecayLedger;
import dev.utf28.corpunk.util.NbtJsonBridge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The corpse book (ADR-0003): one {@link DecayLedger} of "who died when", persisted as a single world-global
 * {@code data/corpunk_corpses.dat}. This class is the {@code SavedData} shell - disk format, retrieval,
 * dirty tracking - and holds no decay logic, which lives in {@code core/corpse} where it can be tested
 * without a server.
 *
 * <p><b>Why a {@code SavedData} and not the entities themselves.</b> An entity in an unloaded chunk is
 * neither ticked nor written, so a corpse that stores its own vitality freezes at whatever it was when the
 * chunk last unloaded. The ledger is loaded with the overworld, so one elapsed-tick delta per row reproduces
 * any amount of offline time, and the answer agrees with a corpse that stayed loaded - {@code DecayModel} is
 * additive over the span. It is also the multiplayer touchpoint: two clients reading the same book see the
 * same rot.
 *
 * <p><b>Why no positions.</b> A corpse keeps its coordinates in its own entity NBT; the chunk loader is what
 * puts it back, and duplicating the position here would give the file a second claim about where a body lies
 * that could disagree with the first after a {@code /tp} or a region-file restore. The ledger's job is only
 * the {@code uuid -> age} fact nothing else can supply while the chunk is dark.
 *
 * <p><b>Staleness.</b> A row older than {@link #STALE_GRACE_TICKS} becomes an eviction <em>candidate</em>,
 * and eviction additionally requires the caller to prove the entity is gone. A corpse in an unloaded chunk is
 * indistinguishable from a corpse an admin {@code /kill}ed, and guessing wrong deletes loot for a player who
 * merely walked away - so a candidate a pass cannot resolve is kept for the next one.
 */
public final class CorpseLedger extends SavedData {

    public static final String DATA_NAME = "corpunk_corpses";

    public static final String F_VERSION = "V";
    /** Row list; the letter is the "collection of corpses" column from docs/dev/数据格式.md. */
    public static final String F_ROWS = "C";

    public static final String F_ID = "U";
    public static final String F_AT = "T";
    public static final String F_LIMBS = "L";
    public static final String F_CURVE = "K";

    /**
     * Twenty in-game minutes (24 000 ticks) before a row may even be considered stale. Shorter than this and
     * a corpse the player has walked out of render distance competes with one that no longer exists; longer
     * and an orphaned row outlives the world session that could have collected it.
     */
    public static final long STALE_GRACE_TICKS = 20L * 60L * 20L;

    /**
     * Rows are kept for the lifetime of the world unless they are harvested or proven missing; the sweep is
     * what bounds the per-tick cost, not the size of the book. Sharding this file by dimension is the M2
     * answer to a book in the thousands, and the rows are already keyed by {@code corpseId}, so that split
     * needs no format change.
     */
    private final DecayLedger rows = new DecayLedger();

    public CorpseLedger() {
    }

    /**
     * The book for this server, created on first use.
     *
     * <p>Hanging off the overworld is deliberate: {@code SavedData} is per-level, and a per-dimension ledger
     * would age a Nether corpse on a different clock than the one that recorded it. The Nether's clock is the
     * same {@code getGameTime()} anyway, so a single book costs nothing extra and keeps one owner.
     */
    public static CorpseLedger get(MinecraftServer server) {
        DimensionDataStorage storage = server.overworld().getDataStorage();
        return storage.computeIfAbsent(CorpseLedger::load, CorpseLedger::new, DATA_NAME);
    }

    public static CorpseLedger load(CompoundTag tag) {
        CorpseLedger ledger = new CorpseLedger();
        ledger.read(tag);
        return ledger;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt(F_VERSION, CP.CORPSE_FORMAT_VERSION);
        ListTag rowsOut = new ListTag();
        // uuid order, not arrival order: the file must be byte-stable across relogs, or a diff of two saves
        // shows a reshuffle instead of the one row that actually changed.
        for (CorpseEntry entry : rows.rows()) rowsOut.add(entry(entry));
        tag.put(F_ROWS, rowsOut);
        return tag;
    }

    private static CompoundTag entry(CorpseEntry entry) {
        CompoundTag tag = new CompoundTag();
        tag.putString(F_ID, entry.corpseId().toString());
        tag.putLong(F_AT, entry.harvestGameTime());
        ListTag limbs = new ListTag();
        for (String limb : entry.limbIds()) limbs.add(StringTag.valueOf(limb));
        tag.put(F_LIMBS, limbs);
        tag.putString(F_CURVE, entry.paramsKey());
        return tag;
    }

    private void read(CompoundTag tag) {
        try {
            readRows(tag);
        } catch (RuntimeException e) {
            // load() must not throw. DimensionDataStorage.readSavedData catches Exception, logs, and hands
            // computeIfAbsent a null - which makes it build the book from the supplier and register it, so a
            // thrown refusal is an empty ledger that <em>is</em> scheduled for writing. Returning an empty,
            // un-dirtied one instead leaves the file on disk alone until something real changes it.
            CP.log().error("corpunk corpse ledger is unreadable ({}); ignoring it for this session",
                    e.getMessage());
        }
    }

    private void readRows(CompoundTag tag) {
        // Unlike a limb_shape file, this one can only exist because this mod wrote it, so a missing V means a
        // truncated or hand-edited save rather than a legacy author. Reading it anyway costs nothing (the
        // layout has never moved) and refusing it would stop every corpse in the world from aging; the version
        // is stamped on the next save, so the ambiguity is repaired the moment the file is written.
        int version = tag.contains(F_VERSION)
                ? NbtJsonBridge.reqInt(tag, F_VERSION, "/" + DATA_NAME)
                : 1;
        if (version > CP.CORPSE_FORMAT_VERSION) {
            CP.log().error("corpunk corpse ledger was written by format version {} and this build reads {};"
                    + " leaving the file untouched", version, CP.CORPSE_FORMAT_VERSION);
            return;
        }
        if (!tag.contains(F_ROWS)) return;
        ListTag rowsIn = NbtJsonBridge.reqList(tag, F_ROWS, "/" + DATA_NAME);
        for (int i = 0; i < rowsIn.size(); i++) {
            String pointer = "/" + DATA_NAME + "/" + F_ROWS + "/" + i;
            if (!(rowsIn.get(i) instanceof CompoundTag row)) {
                // Skipping a malformed row is the right call here, unlike BodyNbt's strict read: the ledger is
                // derived bookkeeping, and the limb it describes is still safe inside a specimen bag. Refusing
                // the whole file would turn one bad entry into a world where no corpse ages.
                CP.log().warn("corpunk ledger row {} is not a compound; dropped", pointer);
                continue;
            }
            CorpseEntry parsed = parse(row, pointer);
            if (parsed != null) rows.put(parsed);
        }
    }

    @Nullable
    private static CorpseEntry parse(CompoundTag row, String pointer) {
        if (!row.contains(F_ID) || !row.contains(F_AT)) {
            CP.log().warn("corpunk ledger row {} has no uuid or death stamp; dropped", pointer);
            return null;
        }
        UUID corpseId;
        try {
            corpseId = UUID.fromString(row.getString(F_ID));
        } catch (IllegalArgumentException e) {
            CP.log().warn("corpunk ledger row {} names '{}' which is not a uuid; dropped",
                    pointer, row.getString(F_ID));
            return null;
        }
        ListTag limbs = row.contains(F_LIMBS) ? row.getList(F_LIMBS, Tag.TAG_STRING) : new ListTag();
        List<String> limbIds = new ArrayList<>(limbs.size());
        for (int i = 0; i < limbs.size(); i++) limbIds.add(limbs.getString(i));
        String curve = row.contains(F_CURVE) ? row.getString(F_CURVE) : DecayCurves.DEFAULT;
        return new CorpseEntry(corpseId, row.getLong(F_AT), limbIds, curve);
    }

    /**
     * File a death. Idempotent by uuid, so a death event that fires twice cannot double the book.
     *
     * <p>An unknown curve becomes {@link DecayCurves#DEFAULT} here, which is the opposite of what
     * {@link DecayLedger#sweepBatch} does with one on the read side, and the asymmetry is the point: at the
     * write side there is no row to protect and refusing the death would lose the corpse entirely, while a
     * loaded row already carries evidence that a pack went away - rewriting it to the default would quietly
     * re-rot every corpse that pack owned.
     */
    public CorpseLedger record(UUID corpseId, long harvestGameTime, List<String> limbIds, String paramsKey) {
        String curve = DecayCurves.isKnown(paramsKey) ? paramsKey : DecayCurves.DEFAULT;
        rows.put(new CorpseEntry(corpseId, harvestGameTime, limbIds, curve));
        setDirty();
        return this;
    }

    public boolean forget(UUID corpseId) {
        boolean present = rows.remove(corpseId) != null;
        if (present) setDirty();
        return present;
    }

    public CorpseEntry find(UUID corpseId) {
        return rows.get(corpseId);
    }

    public boolean knows(UUID corpseId) {
        return rows.contains(corpseId);
    }

    public int size() {
        return rows.size();
    }

    /** The whole book, in the order it is stored and swept. */
    public List<CorpseEntry> entries() {
        return rows.rows();
    }

    /**
     * Reprice up to {@code limit} rows and return the cursor for the next tick's slice. Mutates nothing: a
     * row's stage is a function of the clock, and the stale list is advice for a caller that can see entities.
     */
    public DecayLedger.Sweep sweep(long nowGameTime, int limit, int cursor) {
        return rows.sweepBatch(nowGameTime, cursor, limit, DecayCurves::resolve, STALE_GRACE_TICKS);
    }

    /** Rebuild rows for corpses whose bookkeeping was lost but whose entity survived. */
    public int absorb(Collection<CorpseEntry> orphans) {
        int added = rows.absorb(orphans);
        if (added > 0) setDirty();
        return added;
    }

    /**
     * Drop the rows a caller has proven worthless; {@link DecayLedger#removeIf} owns the reasoning. Returns
     * the number deleted, because a caller that deletes rows it cannot see needs to log exactly how many.
     */
    public int forgetWhere(Predicate<CorpseEntry> doomed) {
        int removed = rows.removeIf(doomed);
        if (removed > 0) setDirty();
        return removed;
    }

    /** The debug report: the book's size, then one line per row up to {@code limit}. */
    public String report(long nowGameTime, int limit) {
        return rows.describe(nowGameTime, DecayCurves::resolve, limit);
    }
}
