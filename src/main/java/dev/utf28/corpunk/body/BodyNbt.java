package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.body.SocketOccupancy;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.util.LimbNbt;
import dev.utf28.corpunk.util.NbtJsonBridge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The {@code corpunk_body} layout from docs/dev/数据格式.md §3.4: the limbs mounted on one living entity,
 * the sockets they sit on, and the audit list of what the host was credited for.
 *
 * <p>Socket order is written out ({@code S}) even though the anatomy can derive it, for the same reason the
 * volume codec keeps both a bitset and a slot list: a save whose socket list and limb list disagree is
 * evidence of an edit, and having both lets this class say <em>which half</em> is wrong instead of guessing.
 * The anatomy id is stored too, so a body still reads after its datapack is gone - the alternative is a player
 * waking up with no limbs and no explanation.
 *
 * <p>Reads are strict; {@link LimbBody} turns a {@link BodyDataException} into a read-only body rather than an
 * empty one, because writing back "no limbs" over a tag this build could not parse is how a typo becomes data
 * loss. Refusals that are <em>not</em> fatal - a limb on a socket the anatomy no longer declares - are kept as
 * ghosts: the audit list says the host is still carrying that limb's attributes, and forgetting it is how a
 * body stays permanently stronger after a pack downgrade.
 */
public final class BodyNbt {

    public static final String KEY = "corpunk_body";

    public static final String F_VERSION = "V";
    public static final String F_ANATOMY = "A";
    public static final String F_REVISION = "R";
    public static final String F_SOCKETS = "S";
    public static final String F_LIMBS = "L";
    public static final String F_MOD_IDS = "ModIds";
    /** Declared sockets whose own part is gone. Absent in version 1, where every empty socket was native. */
    public static final String F_MISSING = "M";

    /** Per-entry socket, alongside the limb fields {@link LimbNbt} owns. */
    public static final String F_SOCKET = "K";

    /** The one {@code V} this class will accept from a tag with no version field written by hand. */
    static final int LEGACY_VERSION = 1;

    /**
     * Socket ids and limb ids are data, so neither is typed by name here; {@code elements} pins the union of
     * the limb schema and the one placement field this layout adds. {@link LimbNbt#SCHEMA} keeping
     * {@code Attr} values as DOUBLE is what lets a {@code 3} in a hand-written tag survive as a DoubleTag
     * instead of collapsing to an IntTag.
     */
    public static final NbtJsonBridge.Schema SCHEMA = NbtJsonBridge.Schema.generic()
            .fields(NbtJsonBridge.Kind.INT, F_VERSION, F_REVISION)
            .field(F_ANATOMY, NbtJsonBridge.Kind.STRING)
            .field(F_SOCKETS, NbtJsonBridge.Kind.LIST)
            .field(F_LIMBS, NbtJsonBridge.Kind.LIST)
            .field(F_MOD_IDS, NbtJsonBridge.Kind.LIST)
            .field(F_MISSING, NbtJsonBridge.Kind.LIST)
            .elements(LimbNbt.SCHEMA.field(F_SOCKET, NbtJsonBridge.Kind.STRING));

    /** Thrown with the JSON pointer of the offending node already in the message. */
    public static final class BodyDataException extends IllegalArgumentException {

        private final String pointer;

        public BodyDataException(String pointer, String message) {
            super(pointer + ": " + message);
            this.pointer = pointer;
        }

        public String pointer() {
            return pointer;
        }

        public ValidationIssue asIssue(String sourceId) {
            return ValidationIssue.error("N0001", sourceId, pointer, getMessage());
        }
    }

    /**
     * Everything a stored tag said, already split into what mounted and what was refused. {@code version} is
     * carried out because {@link S2CLimbState} pins its wire format to it and must not re-read the tag.
     */
    public record Parsed(int version, String anatomyId, int revision, SocketOccupancy occupancy) {
    }

    private BodyNbt() {
    }

    public static CompoundTag write(LimbBody body) {
        return writeDocument(body.occupancy(), body.anatomyId(), body.revision(), body.auditIds(),
                new CompoundTag());
    }

    /**
     * The body document on its own: the field layout both the saved tag and the S2C message use, so a change
     * to one is a change to the other and cannot be half-applied. {@code auditIds} is written in the order the
     * caller keeps it, which is the order the save was read in - a relog must not shuffle the audit column.
     */
    static CompoundTag writeDocument(SocketOccupancy occupancy, String anatomyId, int revision,
                                     List<String> auditIds, CompoundTag into) {
        into.putInt(F_VERSION, CP.BODY_FORMAT_VERSION);
        into.putString(F_ANATOMY, anatomyId == null ? LimbBody.UNKNOWN_ANATOMY : anatomyId);
        into.putInt(F_REVISION, revision);
        into.put(F_SOCKETS, socketList(occupancy.declared()));
        into.put(F_LIMBS, limbList(occupancy));
        into.put(F_MOD_IDS, stringList(auditIds));
        into.put(F_MISSING, socketList(occupancy.missing()));
        return into;
    }

    /** Mounted limbs first in socket order, then ghosts with an explicit empty {@code K}. */
    private static ListTag limbList(SocketOccupancy occupancy) {
        ListTag out = new ListTag();
        for (BodySocket socket : occupancy.declared()) {
            LimbInstance limb = occupancy.at(socket);
            if (limb != null) out.add(entry(limb, socket.id()));
        }
        for (LimbInstance ghost : occupancy.rejected()) {
            out.add(entry(ghost, ""));
        }
        return out;
    }

    private static CompoundTag entry(LimbInstance limb, String socket) {
        CompoundTag tag = LimbNbt.toNbt(limb);
        tag.putString(F_SOCKET, socket);
        return tag;
    }

    private static ListTag socketList(Set<BodySocket> sockets) {
        ListTag out = new ListTag();
        for (BodySocket socket : sockets) out.add(StringTag.valueOf(socket.id()));
        return out;
    }

    private static ListTag stringList(List<String> values) {
        ListTag out = new ListTag();
        for (String value : values) out.add(StringTag.valueOf(value));
        return out;
    }

    /**
     * @param root the entity's compound; the body lives under {@link #KEY} inside it
     * @return {@code null} when no body is stored, which is not an error - nothing has grafted yet
     * @throws BodyDataException when a stored body cannot be trusted; the caller marks it read-only
     */
    @Nullable
    public static Parsed read(@Nullable CompoundTag root) {
        return read(root, new ArrayList<>());
    }

    @Nullable
    public static Parsed read(@Nullable CompoundTag root, List<ValidationIssue> issues) {
        if (root == null || !(root.get(KEY) instanceof CompoundTag tag)) return null;
        return parse(tag, "/" + KEY, issues);
    }

    /**
     * The read side of {@link #writeDocument} for a document that is not wrapped in an entity tag: the S2C
     * message. Same rules, and the warnings it collects are dropped - a client is told about a save by the
     * server's log, not by decoding complaints of its own.
     */
    @Nullable
    public static Parsed readSync(@Nullable CompoundTag tag) {
        return tag == null ? null : parse(tag, "/" + KEY, new ArrayList<>());
    }

    private static Parsed parse(CompoundTag tag, String pointer, List<ValidationIssue> issues) {
        try {
            return readFields(tag, pointer, issues);
        } catch (NbtJsonBridge.BridgeException e) {
            // A field of the right name and the wrong NBT type is the same failure as a missing one. The
            // bridge has its own exception, and {@code LimbBody} only freezes on this class, so letting it
            // escape would turn one mistyped number in a hand-edited save into a crash during entity load.
            throw new BodyDataException(e.pointer(), withoutPointer(e));
        }
    }

    /** {@link NbtJsonBridge.BridgeException#getMessage()} is already {@code pointer: reason}. */
    private static String withoutPointer(NbtJsonBridge.BridgeException e) {
        String message = String.valueOf(e.getMessage());
        String prefix = e.pointer() + ": ";
        return message.startsWith(prefix) ? message.substring(prefix.length()) : message;
    }

    private static Parsed readFields(CompoundTag tag, String pointer, List<ValidationIssue> issues) {
        int version = tag.contains(F_VERSION)
                ? NbtJsonBridge.reqInt(tag, F_VERSION, pointer)
                : legacyVersion(issues, pointer);
        if (version > CP.BODY_FORMAT_VERSION) {
            throw new BodyDataException(pointer + "/" + F_VERSION, "format version " + version
                    + " is newer than " + CP.BODY_FORMAT_VERSION + "; this build cannot read it safely");
        }

        String anatomyId = tag.contains(F_ANATOMY)
                ? NbtJsonBridge.reqString(tag, F_ANATOMY, pointer)
                : LimbBody.UNKNOWN_ANATOMY;

        Set<BodySocket> sockets = readSockets(tag, pointer, anatomyId, issues);
        SocketOccupancy.Builder builder = SocketOccupancy.builder(sockets);
        readAudit(tag, pointer, anatomyId, issues, builder);
        readLimbs(tag, pointer, builder);
        readMissing(tag, pointer, builder);

        SocketOccupancy occupancy = builder.build();
        int revision = NbtJsonBridge.reqInt(tag, F_REVISION, pointer);
        if (revision < occupancy.placed().size()) {
            throw new BodyDataException(pointer + "/" + F_REVISION, "revision " + revision
                    + " cannot describe " + occupancy.placed().size() + " mounted limbs");
        }
        return new Parsed(version, anatomyId, revision, occupancy);
    }

    private static Set<BodySocket> readSockets(CompoundTag tag, String pointer, String anatomyId,
                                               List<ValidationIssue> issues) {
        if (!tag.contains(F_SOCKETS)) {
            throw new BodyDataException(pointer + "/" + F_SOCKETS, "socket list is missing entirely");
        }
        ListTag raw = NbtJsonBridge.reqList(tag, F_SOCKETS, pointer);
        Set<BodySocket> sockets = new LinkedHashSet<>();
        for (int i = 0; i < raw.size(); i++) {
            String text = text(raw.get(i));
            String at = pointer + "/" + F_SOCKETS + "/" + i;
            if (text == null || text.isBlank()) {
                throw new BodyDataException(at, "a socket id must be a non-blank string");
            }
            if (!sockets.add(BodySocket.of(text))) {
                issues.add(ValidationIssue.warn("N0005", anatomyId, at,
                        "socket '" + text + "' declared twice; the first declaration orders the graft"));
            }
        }
        return sockets;
    }

    private static void readAudit(CompoundTag tag, String pointer, String anatomyId,
                                  List<ValidationIssue> issues, SocketOccupancy.Builder builder) {
        if (!tag.contains(F_MOD_IDS)) {
            issues.add(ValidationIssue.warn("N0001", anatomyId, pointer + "/" + F_MOD_IDS,
                    "no audit list: unloading stays exact for the limbs that mount, and for nothing else"));
            return;
        }
        ListTag raw = NbtJsonBridge.reqList(tag, F_MOD_IDS, pointer);
        List<String> audit = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String text = text(raw.get(i));
            if (text == null || !isUuid(text)) {
                issues.add(ValidationIssue.warn("N0006", anatomyId, pointer + "/" + F_MOD_IDS + "/" + i,
                        "'" + text + "' is not a limb uuid; ignored"));
                continue;
            }
            audit.add(text.trim().toLowerCase(java.util.Locale.ROOT));
        }
        builder.withTaggedIds(audit);
    }

    private static void readLimbs(CompoundTag tag, String pointer, SocketOccupancy.Builder builder) {
        if (!tag.contains(F_LIMBS)) {
            throw new BodyDataException(pointer + "/" + F_LIMBS, "limb list is missing entirely");
        }
        ListTag raw = NbtJsonBridge.reqList(tag, F_LIMBS, pointer);
        for (int i = 0; i < raw.size(); i++) {
            String at = pointer + "/" + F_LIMBS + "/" + i;
            if (!(raw.get(i) instanceof CompoundTag entry)) {
                throw new BodyDataException(at, "expected a compound limb entry");
            }
            String socket = entry.contains(F_SOCKET)
                    ? NbtJsonBridge.reqString(entry, F_SOCKET, at)
                    : "";
            try {
                builder.offer(socket, LimbNbt.fromNbt(entry, at));
            } catch (NbtJsonBridge.BridgeException | IllegalArgumentException e) {
                // The entry is unreadable, so it can neither mount nor contribute: report and move on. The
                // body as a whole only freezes on the structural failures above, which is the volume rule.
                builder.offer(null, null);
            }
        }
    }

    /**
     * The sockets whose own part is gone. A document without this field is a version 1 document, where an
     * empty declared socket could only mean the host still had its own part there - so an absent {@code M}
     * reads as "nothing is missing" rather than as a defect.
     */
    private static void readMissing(CompoundTag tag, String pointer, SocketOccupancy.Builder builder) {
        if (!tag.contains(F_MISSING)) return;
        ListTag raw = NbtJsonBridge.reqList(tag, F_MISSING, pointer);
        for (int i = 0; i < raw.size(); i++) {
            String text = text(raw.get(i));
            if (text != null) builder.markMissing(text);
        }
    }

    private static int legacyVersion(List<ValidationIssue> issues, String pointer) {
        issues.add(ValidationIssue.warn("N0002", null, pointer + "/" + F_VERSION,
                "no format version; reading as " + LEGACY_VERSION));
        return LEGACY_VERSION;
    }

    private static String text(Tag tag) {
        return tag == null || tag.getId() != Tag.TAG_STRING ? null : tag.getAsString();
    }

    private static boolean isUuid(String raw) {
        try {
            UUID.fromString(raw.trim());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
