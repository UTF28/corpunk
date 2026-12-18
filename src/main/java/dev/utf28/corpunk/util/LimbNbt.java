package dev.utf28.corpunk.util;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * {@link LimbInstance} &lt;-&gt; {@code CompoundTag}. This is the storage half of the limb value
 * type: everything the instance carries must survive the trip, because "log out, log back in,
 * nothing changed" is the M1 acceptance criterion.
 *
 * <p>Field names are the ones in docs/dev/数据格式.md §3 and are wire format: renaming one is a
 * migration, not a refactor. UUIDs are stored as strings rather than with
 * {@link CompoundTag#putUUID} so the JSON bridge and the NBT form of a limb are the same document.
 *
 * <p>Reads are strict (a missing {@code T} is a pointer-bearing error, not a silent default) but
 * optional fields fall back: an absent {@code Org} means {@link Origin#unknown()}, which is what
 * a limb forged by {@code /corpunk give} legitimately has.
 */
public final class LimbNbt {

    /**
     * The key a limb hides under on an item stack, matching {@code corpunk_volume} on a specimen bag
     * (数据格式 §3.3). Owned here rather than by {@code LimbItem} because it is wire format: renaming it
     * is a save migration, and the tests that pin it must run in a plain JVM, which touching an
     * {@code Item} subclass does not.
     */
    public static final String TAG_KEY = "corpunk_limb";

    public static final String KEY_ID = "U";
    public static final String KEY_LIMB = "T";
    public static final String KEY_SHAPE = "S";
    public static final String KEY_VITALITY = "Vit";
    public static final String KEY_CREATED = "Cre";
    /**
     * Wall-clock milliseconds {@code Vit} was last settled at. Written only once something has settled
     * the limb, so a limb no server has ever priced keeps producing the document earlier builds wrote -
     * the key's absence <em>is</em> the legacy marker, and reading it as "settled at the epoch" would rot
     * every old limb the instant it loaded.
     */
    public static final String KEY_SETTLED = "Set";
    public static final String KEY_ATTRIBUTES = "Attr";
    public static final String KEY_TAGS = "Tags";
    public static final String KEY_ORIGIN = "Org";

    /**
     * Absent for an unidentified limb, which is every limb an existing save holds. Writing it only
     * when there is something to say keeps the round-trip document of an untouched limb byte-identical
     * to what earlier builds wrote, so adding generation data is not a save migration.
     */
    public static final String KEY_GENERATION = "Gen";
    public static final String GEN_STATE = "St";
    public static final String GEN_SNAPSHOT = "Snap";
    public static final String GEN_MODS = "Mods";
    public static final String MOD_KIND = "K";
    public static final String MOD_PRECISION = "P";
    public static final String MOD_CELLS = "C";
    public static final String MOD_SEED = "S";

    public static final String ORIGIN_ENTITY = "E";
    public static final String ORIGIN_SOURCE = "U";
    public static final String ORIGIN_DIMENSION = "D";
    public static final String ORIGIN_HARVESTED = "G";

    /** Origin keys are field names, so they can be pinned individually. */
    public static final NbtJsonBridge.Schema ORIGIN_SCHEMA = NbtJsonBridge.Schema.generic()
            .field(ORIGIN_ENTITY, NbtJsonBridge.Kind.STRING)
            .field(ORIGIN_SOURCE, NbtJsonBridge.Kind.STRING)
            .field(ORIGIN_DIMENSION, NbtJsonBridge.Kind.STRING)
            .field(ORIGIN_HARVESTED, NbtJsonBridge.Kind.LONG);

    /** Modifications are a list of compounds, so the element typing is declared one level down. */
    public static final NbtJsonBridge.Schema MODIFICATION_SCHEMA = NbtJsonBridge.Schema.generic()
            .field(MOD_KIND, NbtJsonBridge.Kind.STRING)
            .field(MOD_PRECISION, NbtJsonBridge.Kind.STRING)
            .field(MOD_CELLS, NbtJsonBridge.Kind.INT_ARRAY)
            .field(MOD_SEED, NbtJsonBridge.Kind.LONG);

    public static final NbtJsonBridge.Schema GENERATION_SCHEMA = NbtJsonBridge.Schema.generic()
            .field(GEN_STATE, NbtJsonBridge.Kind.STRING)
            .field(GEN_SNAPSHOT, NbtJsonBridge.Kind.STRING)
            .field(GEN_MODS, NbtJsonBridge.Kind.LIST)
            .schema(GEN_MODS, MODIFICATION_SCHEMA.elements(MODIFICATION_SCHEMA));

    /**
     * {@code Attr} keys are attribute ids rather than field names, so its children are typed by
     * {@code values(...)}: every one of them is a DOUBLE, which is what makes an integral-looking
     * {@code 3} survive {@code nbt-json-nbt} as a DoubleTag instead of collapsing to an IntTag.
     */
    public static final NbtJsonBridge.Schema SCHEMA = NbtJsonBridge.Schema.generic()
            .field(KEY_ID, NbtJsonBridge.Kind.STRING)
            .field(KEY_LIMB, NbtJsonBridge.Kind.STRING)
            .field(KEY_SHAPE, NbtJsonBridge.Kind.STRING)
            .field(KEY_VITALITY, NbtJsonBridge.Kind.FLOAT)
            .field(KEY_CREATED, NbtJsonBridge.Kind.LONG)
            .field(KEY_SETTLED, NbtJsonBridge.Kind.LONG)
            .field(KEY_ATTRIBUTES, NbtJsonBridge.Kind.COMPOUND)
            .field(KEY_TAGS, NbtJsonBridge.Kind.LIST)
            .field(KEY_ORIGIN, NbtJsonBridge.Kind.COMPOUND)
            .field(KEY_GENERATION, NbtJsonBridge.Kind.COMPOUND)
            .schema(KEY_ORIGIN, ORIGIN_SCHEMA)
            .schema(KEY_GENERATION, GENERATION_SCHEMA)
            .values(KEY_ATTRIBUTES, NbtJsonBridge.Schema.generic().unknownIs(NbtJsonBridge.Kind.DOUBLE));

    private LimbNbt() {
    }

    /**
     * The filed snapshot, as a side-car beside {@link #TAG_KEY} rather than inside the limb document.
     *
     * <p>Deliberately not part of {@link #SCHEMA} and not part of {@code LimbInstance}: the snapshot is a
     * blob the item carries, not a fact about the limb, and keeping it out of the limb document is what
     * lets an untouched limb keep producing byte-identical NBT. Its absence is normal - a limb too big for
     * a stack keeps only the uuid, and the world holds the data.
     */
    public static final String KEY_BLOB = "corpunk_snapshot";

    public static void writeSnapshot(CompoundTag stackTag, byte[] blob) {
        if (stackTag == null || blob == null) return;
        stackTag.putByteArray(KEY_BLOB, blob);
    }

    /** {@code null} when the stack carries no inline snapshot, which is the ordinary case. */
    public static byte[] readSnapshot(@Nullable CompoundTag stackTag) {
        if (stackTag == null || !stackTag.contains(KEY_BLOB, Tag.TAG_BYTE_ARRAY)) return null;
        return stackTag.getByteArray(KEY_BLOB);
    }

    public static CompoundTag toNbt(LimbInstance limb) {
        return toNbt(limb, new CompoundTag());
    }

    /** The stack-tag envelope: {@code {corpunk_limb:{...}}}. Nothing else on the stack belongs to us. */
    public static CompoundTag wrap(LimbInstance limb) {
        CompoundTag root = new CompoundTag();
        root.put(TAG_KEY, toNbt(limb));
        return root;
    }

    /**
     * The read side of {@link #wrap}: {@code null} for a stack that carries no limb, or one this build
     * cannot parse. Callers render what comes back, and a hover runs client-side every frame the cursor
     * rests on the slot - so an operator's typo in {@code /give @s corpunk:limb{corpunk_limb:{...}}} has
     * to read as "no limb" rather than as a crash in the mod.
     */
    public static LimbInstance unwrap(@Nullable CompoundTag tag) {
        if (tag == null || !(tag.get(TAG_KEY) instanceof CompoundTag limb)) return null;
        try {
            return fromNbt(limb, TAG_KEY);
        } catch (NbtJsonBridge.BridgeException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Writes into {@code into} so a caller can add placement fields to the same compound. */
    public static CompoundTag toNbt(LimbInstance limb, CompoundTag into) {
        into.putString(KEY_ID, limb.id().toString());
        into.putString(KEY_LIMB, limb.limbId().asString());
        into.putString(KEY_SHAPE, limb.shapeId());
        into.putFloat(KEY_VITALITY, (float) limb.vitality());
        into.putLong(KEY_CREATED, limb.createdGameTime());
        if (limb.settledAtMillis() > 0L) into.putLong(KEY_SETTLED, limb.settledAtMillis());

        CompoundTag attrs = new CompoundTag();
        // Sorted: attribute contribution order must not depend on map iteration order.
        Map<String, Double> sorted = new TreeMap<>(limb.attributes().asMap());
        for (Map.Entry<String, Double> e : sorted.entrySet()) {
            attrs.putDouble(e.getKey(), e.getValue());
        }
        into.put(KEY_ATTRIBUTES, attrs);

        ListTag tags = new ListTag();
        for (String tag : new java.util.TreeSet<>(limb.tags())) {
            tags.add(StringTag.valueOf(tag));
        }
        into.put(KEY_TAGS, tags);

        Origin origin = limb.origin();
        CompoundTag org = new CompoundTag();
        org.putString(ORIGIN_ENTITY, origin.entityType() == null ? "" : origin.entityType());
        org.putString(ORIGIN_SOURCE, origin.sourceUuid() == null ? "" : origin.sourceUuid().toString());
        org.putString(ORIGIN_DIMENSION, origin.dimension() == null ? "" : origin.dimension());
        org.putLong(ORIGIN_HARVESTED, origin.harvestedGameTime());
        into.put(KEY_ORIGIN, org);

        if (!limb.generation().isUnidentified()) {
            into.put(KEY_GENERATION, generationToNbt(limb.generation()));
        }
        return into;
    }

    private static CompoundTag generationToNbt(LimbGeneration generation) {
        CompoundTag gen = new CompoundTag();
        gen.putString(GEN_STATE, generation.state().name());
        // A string rather than putUUID, for the same reason Origin does it: the JSON bridge and the
        // NBT form of a limb have to be the same document.
        gen.putString(GEN_SNAPSHOT, generation.snapshotKey().toString());
        ListTag mods = new ListTag();
        for (LimbModification mod : generation.modifications()) {
            CompoundTag entry = new CompoundTag();
            entry.putString(MOD_KIND, mod.kind().name());
            entry.putString(MOD_PRECISION, mod.precision().name());
            entry.putIntArray(MOD_CELLS, mod.cells());
            entry.putLong(MOD_SEED, mod.seed());
            mods.add(entry);
        }
        gen.put(GEN_MODS, mods);
        return gen;
    }

    private static LimbGeneration generationFromNbt(CompoundTag tag, String pointer) {
        CompoundTag gen = NbtJsonBridge.reqCompound(tag, KEY_GENERATION, pointer);
        if (gen.isEmpty()) return LimbGeneration.UNIDENTIFIED;
        String at = NbtJsonBridge.at(pointer, KEY_GENERATION);
        LimbGeneration.State state = enumValue(LimbGeneration.State.class, gen, GEN_STATE, at);
        if (state == LimbGeneration.State.UNIDENTIFIED) return LimbGeneration.UNIDENTIFIED;

        String rawSnapshot = NbtJsonBridge.reqString(gen, GEN_SNAPSHOT, at);
        UUID snapshot;
        try {
            snapshot = UUID.fromString(rawSnapshot);
        } catch (IllegalArgumentException e) {
            throw new NbtJsonBridge.BridgeException(NbtJsonBridge.at(at, GEN_SNAPSHOT),
                    "'" + rawSnapshot + "' is not a uuid");
        }

        List<LimbModification> mods = new ArrayList<>();
        ListTag rawMods = NbtJsonBridge.reqList(gen, GEN_MODS, at);
        for (int i = 0; i < rawMods.size(); i++) {
            Tag element = rawMods.get(i);
            String modAt = at + "/" + GEN_MODS + "/" + i;
            if (!(element instanceof CompoundTag entry)) {
                throw new NbtJsonBridge.BridgeException(modAt, "expected a compound modification");
            }
            LimbModification.Kind kind = enumValue(LimbModification.Kind.class, entry, MOD_KIND, modAt);
            Precision precision = enumValue(Precision.class, entry, MOD_PRECISION, modAt);
            int[] cells = NbtJsonBridge.reqIntArray(entry, MOD_CELLS, modAt, -1, true);
            long seed = NbtJsonBridge.reqLong(entry, MOD_SEED, modAt);
            try {
                mods.add(new LimbModification(kind, precision, cells, seed));
            } catch (IllegalArgumentException e) {
                throw new NbtJsonBridge.BridgeException(modAt, e.getMessage());
            }
        }

        try {
            return state == LimbGeneration.State.LEVEL_1
                    ? LimbGeneration.level1(mods, snapshot)
                    : LimbGeneration.level2(mods, snapshot);
        } catch (IllegalArgumentException e) {
            // A save that breaks the level rule has to fail as a pointer-bearing document error, or the
            // bag loader would let it escape and take the whole inventory down with it.
            throw new NbtJsonBridge.BridgeException(at, e.getMessage());
        }
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, CompoundTag tag, String field, String pointer) {
        String raw = NbtJsonBridge.reqString(tag, field, pointer);
        try {
            return Enum.valueOf(type, raw);
        } catch (IllegalArgumentException e) {
            throw new NbtJsonBridge.BridgeException(NbtJsonBridge.at(pointer, field),
                    "'" + raw + "' is not one of " + java.util.Arrays.toString(type.getEnumConstants()));
        }
    }

    public static LimbInstance fromNbt(CompoundTag tag, String pointer) {
        String rawId = NbtJsonBridge.reqString(tag, KEY_ID, pointer);
        UUID id = parseUuid(rawId, NbtJsonBridge.at(pointer, KEY_ID));
        LimbId limbId = LimbId.parse(NbtJsonBridge.reqString(tag, KEY_LIMB, pointer));
        String shapeId = tag.contains(KEY_SHAPE) ? NbtJsonBridge.reqString(tag, KEY_SHAPE, pointer) : null;
        double vitality = tag.contains(KEY_VITALITY)
                ? NbtJsonBridge.reqFloat(tag, KEY_VITALITY, pointer)
                : 1.0;
        long created = tag.contains(KEY_CREATED) ? NbtJsonBridge.reqLong(tag, KEY_CREATED, pointer) : 0L;
        long settled = tag.contains(KEY_SETTLED) ? NbtJsonBridge.reqLong(tag, KEY_SETTLED, pointer) : 0L;

        Map<String, Double> attributes = readAttributes(
                NbtJsonBridge.reqCompound(tag, KEY_ATTRIBUTES, pointer), NbtJsonBridge.at(pointer, KEY_ATTRIBUTES));

        Set<String> tags = new LinkedHashSet<>();
        ListTag rawTags = NbtJsonBridge.reqList(tag, KEY_TAGS, pointer);
        for (int i = 0; i < rawTags.size(); i++) {
            Tag element = rawTags.get(i);
            if (element.getId() != Tag.TAG_STRING) {
                throw new NbtJsonBridge.BridgeException(pointer + "/" + KEY_TAGS + "/" + i,
                        "expected a string tag, got " + element.getAsString());
            }
            tags.add(element.getAsString());
        }

        Origin origin = tag.contains(KEY_ORIGIN)
                ? readOrigin(NbtJsonBridge.reqCompound(tag, KEY_ORIGIN, pointer), NbtJsonBridge.at(pointer, KEY_ORIGIN))
                : Origin.unknown();

        LimbGeneration generation = tag.contains(KEY_GENERATION)
                ? generationFromNbt(tag, pointer)
                : LimbGeneration.UNIDENTIFIED;

        return new LimbInstance(id, limbId, shapeId, LimbAttributes.of(attributes), vitality, origin, created,
                tags, generation, settled);
    }

    private static Origin readOrigin(CompoundTag org, String pointer) {
        String entity = org.contains(ORIGIN_ENTITY) ? NbtJsonBridge.reqString(org, ORIGIN_ENTITY, pointer) : "unknown";
        String dimension = org.contains(ORIGIN_DIMENSION)
                ? NbtJsonBridge.reqString(org, ORIGIN_DIMENSION, pointer) : "unknown";
        long harvested = org.contains(ORIGIN_HARVESTED) ? NbtJsonBridge.reqLong(org, ORIGIN_HARVESTED, pointer) : 0L;
        UUID source = null;
        if (org.contains(ORIGIN_SOURCE) && !org.getString(ORIGIN_SOURCE).isEmpty()) {
            source = parseUuid(org.getString(ORIGIN_SOURCE), NbtJsonBridge.at(pointer, ORIGIN_SOURCE));
        }
        return new Origin(entity, source, dimension, harvested);
    }

    private static Map<String, Double> readAttributes(CompoundTag attrs, String pointer) {
        Map<String, Double> out = new java.util.LinkedHashMap<>();
        List<String> keys = new ArrayList<>(attrs.getAllKeys());
        keys.sort(String::compareTo);
        for (String key : keys) {
            out.put(key, NbtJsonBridge.reqDouble(attrs, key, pointer));
        }
        return out;
    }

    public static ListTag toList(Collection<LimbInstance> limbs) {
        ListTag out = new ListTag();
        for (LimbInstance limb : limbs) {
            out.add(toNbt(limb));
        }
        return out;
    }

    public static List<LimbInstance> fromList(ListTag list, String pointer) {
        List<LimbInstance> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Tag element = list.get(i);
            String at = pointer + "/" + i;
            if (!(element instanceof CompoundTag compound)) {
                throw new NbtJsonBridge.BridgeException(at, "expected a compound limb entry");
            }
            out.add(fromNbt(compound, at));
        }
        return out;
    }

    private static UUID parseUuid(String raw, String pointer) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new NbtJsonBridge.BridgeException(pointer, "'" + raw + "' is not a uuid");
        }
    }
}
