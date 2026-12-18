package dev.utf28.corpunk.core.body;

import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Which limb sits on which socket of one body, plus the entries a save carried that could not be placed.
 * This is the entire state an {@code ILimbBody} has to persist, which is why the assembly rules live here
 * rather than in the NBT class: they must be testable in a plain JVM, and they are the part an operator
 * hand-editing a save can get wrong.
 *
 * <p><b>First entry wins.</b> A hand-edited list may name one socket twice. Choosing the first rather than
 * the last means appending an entry to a live player's NBT cannot take over a slot, and it makes the loss
 * reportable: the loser lands in {@link #rejected()} with a {@link Rejection} instead of
 * vanishing. Nothing here throws - the caller decides whether to warn, and the read side still freezes the
 * body on a structurally broken tag.
 *
 * <p>A declared socket is in exactly one of three states: <b>native</b> (the host's own part is still there),
 * <b>missing</b> (it was taken off and nothing replaced it) or <b>occupied</b>. Only the third was expressible
 * before, which is why {@link #missing()} is the one piece of state a save has to carry: an empty socket with
 * no entry in it is native, so a document written by an older build reads unchanged.
 *
 * <p>Rejected limbs are kept, not discarded, because of {@link #graftable()}: if the audit list named a
 * limb that failed to place, its attributes are already credited to the host, so grafting must still see
 * it or the host keeps power from meat that is no longer attached.
 *
 * <p>Each refusal carries one of the shared {@code JsonCodes} suffixes as a string, not a
 * {@code ValidationIssue}: {@code core} must compile with nothing but {@code java.*} and its own classes on
 * the classpath, which is the L1 probe in docs/test/测试规范.md. The caller attaches source id and pointer.
 */
public final class SocketOccupancy {

    /** Reuse of the shared {@code JsonCodes} suffixes, spelled with the {@code N} family letter. */
    public static final String CODE_UNREADABLE = "N0001";
    public static final String CODE_DUPLICATE = "N0005";
    public static final String CODE_UNKNOWN_SOCKET = "N0009";

    /**
     * A limb entry the body refused, and why. {@code entry} is the offer's position in the stored list, which
     * is the only way the caller can point at {@code /L/3} instead of guessing which entry broke.
     */
    public record Rejection(String code, LimbInstance limb, String reason, int entry) {
    }

    private final Set<BodySocket> declared;
    private final Map<BodySocket, LimbInstance> placed;
    private final List<LimbInstance> rejected;
    private final List<Rejection> rejections;
    private final List<String> taggedIds;
    private final Set<BodySocket> missing;

    private SocketOccupancy(Set<BodySocket> declared, Map<BodySocket, LimbInstance> placed,
                           List<Rejection> rejections, Set<String> taggedIds, Set<BodySocket> missing) {
        this.declared = Collections.unmodifiableSet(new LinkedHashSet<>(declared));
        this.placed = Collections.unmodifiableMap(placed);
        this.rejections = List.copyOf(rejections);
        List<LimbInstance> kept = new ArrayList<>(this.rejections.size());
        for (Rejection r : this.rejections) {
            if (r.limb() != null) kept.add(r.limb());
        }
        this.rejected = List.copyOf(kept);
        // List, not Set: the audit column is rewritten verbatim, so a relog must not shuffle it.
        this.taggedIds = List.copyOf(taggedIds);
        // Kept in declaration order and only where nothing is mounted: a limb that sits on a socket is a
        // fact about the limb, and "the host's own part is gone" must never outrank it.
        Set<BodySocket> gone = new LinkedHashSet<>();
        for (BodySocket socket : this.declared) {
            if (missing.contains(socket) && !this.placed.containsKey(socket)) gone.add(socket);
        }
        this.missing = Collections.unmodifiableSet(gone);
    }

    public static Builder builder(Collection<BodySocket> declared) {
        return new Builder(declared);
    }

    /** The sockets this body declares, in declaration order, whether or not anything is on them. */
    public Set<BodySocket> declared() {
        return declared;
    }

    /** Occupied sockets only. {@code keySet()} is the "where is what" answer the GUI renders. */
    public Map<BodySocket, LimbInstance> placed() {
        return placed;
    }

    public LimbInstance at(BodySocket socket) {
        return placed.get(socket);
    }

    public boolean isDeclared(BodySocket socket) {
        return declared.contains(socket);
    }

    public boolean isOccupied(BodySocket socket) {
        return placed.containsKey(socket);
    }

    /**
     * Declared sockets whose own part is gone and which nothing has been mounted on since, in declaration
     * order. The only thing that separates them from an untouched socket is this set, which is why a document
     * written before the three states existed reads every empty declared socket as native.
     */
    public Set<BodySocket> missing() {
        return missing;
    }

    public boolean isMissing(BodySocket socket) {
        return missing.contains(socket);
    }

    /** The host's own part is still on that socket: declared, nothing mounted, never taken off. */
    public boolean isNative(BodySocket socket) {
        return declared.contains(socket) && !placed.containsKey(socket) && !missing.contains(socket);
    }

    /** Sockets that still carry the host's own part, in declaration order. */
    public Set<BodySocket> nativeSockets() {
        Set<BodySocket> out = new LinkedHashSet<>();
        for (BodySocket socket : declared) {
            if (isNative(socket)) out.add(socket);
        }
        return out;
    }

    public int size() {
        return placed.size();
    }

    /** Placed limbs, in socket order. */
    public List<LimbInstance> limbs() {
        return new ArrayList<>(placed.values());
    }

    /** Parsed limbs the body refused to mount, in the order they were read. */
    public List<LimbInstance> rejected() {
        return rejected;
    }

    /** Every refusal, including entries too broken to yield a limb, with the code the caller should log. */
    public List<Rejection> rejections() {
        return rejections;
    }

    /** Uuids the save's audit list named, in the order it named them. */
    public List<String> taggedIds() {
        return taggedIds;
    }

    /**
     * What attribute aggregation reads: every placed limb, plus refused limbs the audit list still claims.
     * Keyed by uuid string because that is the only handle the audit list keeps. Merging by id is correct
     * rather than ambiguous - the aggregate modifier is one per (host, attribute), so two entries with the
     * same limb are the same meat and must contribute once.
     */
    public Map<String, LimbInstance> graftable() {
        Map<String, LimbInstance> out = new LinkedHashMap<>();
        for (LimbInstance limb : placed.values()) out.put(limb.id().toString(), limb);
        for (LimbInstance limb : rejected) {
            if (taggedIds.contains(limb.id().toString())) out.putIfAbsent(limb.id().toString(), limb);
        }
        return out;
    }

    /** The socket a limb is mounted on, or {@code null} for a rejected one. */
    public BodySocket socketOf(LimbInstance limb) {
        for (Map.Entry<BodySocket, LimbInstance> e : placed.entrySet()) {
            if (e.getValue().id().equals(limb.id())) return e.getKey();
        }
        return null;
    }

    public static final class Builder {

        private final Set<BodySocket> declared;
        private final Map<BodySocket, LimbInstance> placed = new LinkedHashMap<>();
        private final List<Rejection> rejections = new ArrayList<>();
        private final Set<String> seenIds = new LinkedHashSet<>();
        private final Set<String> taggedIds = new LinkedHashSet<>();
        private final Set<BodySocket> missing = new LinkedHashSet<>();
        /** How many entries this builder was handed, which is the index the stored list gave them. */
        private int offered;

        Builder(Collection<BodySocket> declared) {
            this.declared = new LinkedHashSet<>(declared);
        }

        /** Entries of {@code ModIds}; blank values are ignored rather than becoming a wildcard. */
        public Builder withTaggedIds(Collection<String> uuids) {
            for (String uuid : uuids) {
                if (uuid != null && !uuid.isBlank()) taggedIds.add(uuid.trim().toLowerCase(Locale.ROOT));
            }
            return this;
        }

        /**
         * A declared socket whose own part is gone. Raw socket text like {@link #offer}; an id this body does
         * not declare has no part to be missing, so it is dropped rather than refused - nothing about it can be
         * reported against a list entry.
         */
        public Builder markMissing(String socket) {
            if (socket == null || socket.isBlank()) return this;
            BodySocket key = BodySocket.of(socket);
            if (declared.contains(key)) missing.add(key);
            return this;
        }

        /**
         * @param socket raw socket text from the save; {@code null} reads as "no socket"
         * @param limb   the parsed limb, or {@code null} when the entry itself was unreadable
         * @return whether the entry was mounted
         */
        public boolean offer(String socket, LimbInstance limb) {
            int entry = offered++;
            if (limb == null) return reject(CODE_UNREADABLE, null, entry, "limb entry is not readable");
            String id = limb.id().toString();
            if (socket == null || socket.isBlank()) {
                return reject(CODE_UNREADABLE, limb, entry, "limb " + id + " carries no socket");
            }
            BodySocket key = BodySocket.of(socket);
            if (!declared.contains(key)) {
                return reject(CODE_UNKNOWN_SOCKET, limb, entry,
                        "socket '" + key + "' is not declared by anatomy; limb " + id + " is kept for unloading");
            }
            if (placed.containsKey(key)) {
                return reject(CODE_DUPLICATE, limb, entry,
                        "socket '" + key + "' already held by " + placed.get(key).id() + "; first entry wins");
            }
            if (seenIds.contains(id)) {
                return reject(CODE_DUPLICATE, limb, entry, "limb id " + id + " appears twice");
            }
            placed.put(key, limb);
            seenIds.add(id);
            return true;
        }

        private boolean reject(String code, LimbInstance limb, int entry, String reason) {
            rejections.add(new Rejection(code, limb, reason, entry));
            return false;
        }

        public SocketOccupancy build() {
            return new SocketOccupancy(declared, placed, rejections, taggedIds, missing);
        }
    }
}
