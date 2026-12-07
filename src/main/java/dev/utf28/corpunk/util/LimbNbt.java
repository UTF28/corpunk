package dev.utf28.corpunk.util;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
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
    public static final String KEY_ATTRIBUTES = "Attr";
    public static final String KEY_TAGS = "Tags";
    public static final String KEY_ORIGIN = "Org";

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
            .field(KEY_ATTRIBUTES, NbtJsonBridge.Kind.COMPOUND)
            .field(KEY_TAGS, NbtJsonBridge.Kind.LIST)
            .field(KEY_ORIGIN, NbtJsonBridge.Kind.COMPOUND)
            .schema(KEY_ORIGIN, ORIGIN_SCHEMA)
            .values(KEY_ATTRIBUTES, NbtJsonBridge.Schema.generic().unknownIs(NbtJsonBridge.Kind.DOUBLE));

    private LimbNbt() {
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
        return into;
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

        return new LimbInstance(id, limbId, shapeId, LimbAttributes.of(attributes), vitality, origin, created, tags);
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
