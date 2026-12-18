package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.body.BodySnapshot;
import dev.utf28.corpunk.core.body.SocketOccupancy;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.data.ValidationIssue;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The server-side body: a declared socket set, at most one limb per socket, a revision counter.
 *
 * <p>Deliberately free of {@code net.minecraft.world.entity} - it holds a {@link UUID}, not an entity
 * reference. Two reasons. First, it lets the invariants of {@code core/body} (ordering, replace-on-install,
 * refusal rules, ghost accounting) be tested in a plain JVM against a real {@code AttributeMap}, which is the
 * only thing standing between ADR-0005's "unloading is exact" claim and a human in game. Second, a body that
 * cached its entity would outlive it: Forge hands the capability to the new player instance on
 * {@code PlayerEvent.Clone}, and grafting onto the reference from before the death writes attributes onto a
 * corpse.
 *
 * <p>Mutators answer rather than throw, because the callers are a network packet from a client, a command
 * from an operator, and a datapack that may have changed since the save was written.
 */
public final class LimbBody implements ILimbBody {

    /** What a body carries when nothing recognised the entity, or when the stored id is blank. */
    public static final String UNKNOWN_ANATOMY = "unknown";

    private final UUID hostId;
    private final String anatomyId;
    private final Set<BodySocket> sockets;
    private final Map<BodySocket, LimbInstance> placed = new LinkedHashMap<>();
    /** Declared sockets whose own part was taken off and that nothing has been mounted on since. */
    private final Set<BodySocket> missing = new LinkedHashSet<>();
    /** Limbs the read could not mount, kept so their attribute credit can still be removed. */
    private final List<LimbInstance> ghosts = new ArrayList<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final List<ValidationIssue> issues = new ArrayList<>();

    private List<String> auditIds = List.of();
    private int revision;
    private boolean readOnly;
    private boolean dirty;
    @Nullable
    private ValidationIssue rejectReason;
    @Nullable
    private BodySnapshot cached;

    public LimbBody(UUID hostId, String anatomyId, Collection<BodySocket> sockets) {
        if (hostId == null) throw new IllegalArgumentException("a limb body needs its host uuid");
        this.hostId = hostId;
        this.anatomyId = anatomyId == null || anatomyId.isBlank() ? UNKNOWN_ANATOMY : anatomyId;
        this.sockets = new LinkedHashSet<>(sockets);
    }

    /** A body as a freshly recognised entity has it: sockets declared, nothing mounted. */
    public static LimbBody fresh(UUID hostId, String anatomyId, Collection<BodySocket> sockets) {
        return new LimbBody(hostId, anatomyId, sockets);
    }

    /**
     * Rebuild from what a stored tag yielded. The occupancy already carries its refused entries, so this is
     * the only place the ghost list is ever filled - a body assembled by hand has none, which is correct.
     */
    public static LimbBody read(UUID hostId, String anatomyId, SocketOccupancy occupancy) {
        LimbBody body = new LimbBody(hostId, anatomyId, occupancy.declared());
        body.adopt(occupancy);
        return body;
    }

    /**
     * The whole load path: ask the anatomy what it declares now, ask the save what it stored, and merge.
     *
     * <p>Socket order is the current anatomy first, then anything the save declared that the pack no longer
     * knows about. Order decides which limb wins when a socket is listed twice, so following the pack keeps
     * the GUI and the numbers matching the datapack the player is running; keeping the extra stored sockets
     * afterwards is what stops a pack downgrade from reshuffling a body it cannot explain.
     *
     * <p>An unreadable tag does not produce an empty body. The limbs that could not be parsed stay unparsed,
     * the body is frozen read-only, and {@code BodyCaps} writes the original tag back - so a bad datapack
     * version, or one field an operator mistyped, costs the player a surgery session rather than their body.
     */
    public static LimbBody load(UUID hostId, String anatomyId, Collection<BodySocket> anatomySockets,
                                @Nullable CompoundTag root) {
        List<ValidationIssue> issues = new ArrayList<>();
        SocketOccupancy occupancy = null;
        String storedAnatomy = null;
        int revision = 0;
        BodyNbt.BodyDataException failure = null;
        try {
            BodyNbt.Parsed parsed = BodyNbt.read(root, issues);
            if (parsed != null) {
                occupancy = parsed.occupancy();
                storedAnatomy = parsed.anatomyId();
                revision = parsed.revision();
            }
        } catch (BodyNbt.BodyDataException e) {
            failure = e;
        }

        Set<BodySocket> sockets = new LinkedHashSet<>(anatomySockets);
        if (occupancy != null) sockets.addAll(occupancy.declared());
        LimbBody body = new LimbBody(hostId, storedAnatomy == null ? anatomyId : storedAnatomy, sockets);
        body.issues.addAll(issues);
        if (occupancy != null) {
            body.placed.putAll(occupancy.placed());
            body.missing.addAll(occupancy.missing());
            body.ghosts.addAll(occupancy.rejected());
            body.auditIds = new ArrayList<>(occupancy.taggedIds());
            reportRefusals(body.issues, body.anatomyId, occupancy);
        }
        body.revision = Math.max(0, revision);
        if (failure != null) body.markReadOnly(failure.asIssue(body.anatomyId()));
        return body;
    }

    /**
     * Re-read a tag into an existing body, for an entity that was already live when the data arrived. Keeps
     * the object identity callers hold; clears the read-only flag when the new tag parses, which is what lets
     * a fixed save be fixed without a server restart.
     */
    public void reload(CompoundTag root) {
        LimbBody fresh = load(hostId, anatomyId, sockets, root);
        sockets.clear();
        sockets.addAll(fresh.sockets);
        placed.clear();
        placed.putAll(fresh.placed);
        missing.clear();
        missing.addAll(fresh.missing);
        ghosts.clear();
        ghosts.addAll(fresh.ghosts);
        issues.clear();
        issues.addAll(fresh.issues);
        auditIds = fresh.auditIds;
        revision = fresh.revision;
        readOnly = fresh.readOnly;
        rejectReason = fresh.rejectReason;
        cached = null;
        // Reloaded from the save, so this body is by definition what the tag says: not dirty.
        dirty = false;
    }

    /**
     * Adopt another body's contents - the respawn path, where the entity is new but the player is not. The
     * revision is inherited rather than bumped: "same limbs, same revision" is what lets a client that already
     * has this body ignore the packet, and a clone is not an edit.
     *
     * <p>Limbs on sockets this body does not declare arrive as ghosts, which is the same rule a loaded save
     * follows, so an anatomy that shrank between death and respawn neither deletes meat nor credits it twice.
     * C3's corpse system decides whether a death keeps limbs at all; that policy belongs to the event handler,
     * not to this method.
     */
    public void copyFrom(ILimbBody source) {
        if (readOnly || source == null || source == this) return;
        placed.clear();
        missing.clear();
        ghosts.clear();
        for (BodySocket socket : source.sockets()) {
            LimbInstance limb = source.at(socket);
            if (limb == null) continue;
            if (sockets.contains(socket)) placed.put(socket, limb);
            else ghosts.add(limb);
        }
        if (source instanceof LimbBody original) {
            for (BodySocket socket : original.missing) {
                if (sockets.contains(socket)) missing.add(socket);
            }
            for (LimbInstance ghost : original.ghosts) {
                if (!contains(placed.values(), ghost) && !contains(ghosts, ghost)) ghosts.add(ghost);
            }
            auditIds = new ArrayList<>(original.auditIds);
        }
        revision = Math.max(revision, source.revision());
        cached = null;
        dirty = true;
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private static boolean contains(Collection<LimbInstance> list, LimbInstance limb) {
        for (LimbInstance other : list) {
            if (other.id().equals(limb.id())) return true;
        }
        return false;
    }

    private void adopt(SocketOccupancy occupancy) {
        placed.putAll(occupancy.placed());
        missing.addAll(occupancy.missing());
        ghosts.addAll(occupancy.rejected());
        auditIds = new ArrayList<>(occupancy.taggedIds());
        reportRefusals(issues, anatomyId, occupancy);
        cached = null;
    }

    /**
     * Every refusal names the list entry it came from, which is the difference between "your body has a
     * problem" and "the limb at {@code /L/3} sits on a socket your pack stopped declaring" - the second one is
     * answerable by whoever is handed the log line.
     */
    private static void reportRefusals(List<ValidationIssue> into, String anatomyId,
                                       SocketOccupancy occupancy) {
        for (SocketOccupancy.Rejection rejection : occupancy.rejections()) {
            into.add(ValidationIssue.warn(rejection.code(), anatomyId,
                    "/" + BodyNbt.F_LIMBS + "/" + rejection.entry(), rejection.reason()));
        }
    }

    @Override
    public UUID hostId() {
        return hostId;
    }

    @Override
    public String anatomyId() {
        return anatomyId;
    }

    @Override
    public Set<BodySocket> sockets() {
        // An ordered view, because the interface promises declaration order and a caller that iterates it to
        // lay out a surgery panel has to get the same order the datapack declares. Set.copyOf would quietly
        // hand back a hash order, which is why this is a wrapper rather than a copy.
        return Collections.unmodifiableSet(sockets);
    }

    @Override
    public List<LimbInstance> limbs() {
        return new ArrayList<>(placed.values());
    }

    @Override
    public @Nullable LimbInstance at(BodySocket socket) {
        return socket == null ? null : placed.get(socket);
    }

    @Override
    public @Nullable BodySocket socketOf(LimbInstance limb) {
        if (limb == null) return null;
        for (Map.Entry<BodySocket, LimbInstance> e : placed.entrySet()) {
            if (e.getValue().id().equals(limb.id())) return e.getKey();
        }
        return null;
    }

    @Override
    public int revision() {
        return revision;
    }

    /** Restored from {@code R} by the store, so a reload is not mistaken for an edit. */
    public void setRevision(int value) {
        this.revision = Math.max(0, value);
    }

    @Override
    public MountResult install(LimbInstance limb, BodySocket socket) {
        if (readOnly || limb == null || socket == null) return MountResult.REFUSED;
        if (!sockets.contains(socket)) return MountResult.REFUSED;
        LimbInstance previous = placed.put(socket, limb);
        missing.remove(socket);
        ghosts.removeIf(other -> other.id().equals(limb.id()));
        touch();
        return MountResult.of(previous);
    }

    @Override
    public boolean isNative(BodySocket socket) {
        return socket != null && sockets.contains(socket) && !placed.containsKey(socket)
                && !missing.contains(socket);
    }

    /** Declared, nothing mounted, and the host's own part was taken off earlier. */
    public boolean isMissing(BodySocket socket) {
        return socket != null && missing.contains(socket);
    }

    @Override
    public boolean removeNative(BodySocket socket) {
        if (readOnly || !isNative(socket)) return false;
        missing.add(socket);
        touch();
        return true;
    }

    @Override
    public boolean detach(BodySocket socket) {
        if (readOnly || socket == null) return false;
        if (placed.remove(socket) == null) return false;
        // Whatever the host was born with did not come back: the socket is empty from here on.
        missing.add(socket);
        touch();
        return true;
    }

    /** Take everything off, in socket order. Returns how many limbs were actually removed. */
    public int detachAll() {
        if (readOnly) return 0;
        int removed = 0;
        for (BodySocket socket : new ArrayList<>(sockets)) {
            if (detach(socket)) removed++;
        }
        return removed;
    }

    @Override
    public boolean detach(LimbInstance limb) {
        if (readOnly || limb == null) return false;
        BodySocket socket = socketOf(limb);
        return socket != null && detach(socket);
    }

    @Override
    public List<LimbInstance> graftLimbs() {
        return BodySnapshot.graftable(occupancy());
    }

    @Override
    public BodySnapshot snapshot() {
        BodySnapshot local = cached;
        if (local == null) {
            local = BodySnapshot.from(occupancy(), ModAttributesBridge.INSTANCE, revision);
            cached = local;
        }
        return local;
    }

    /**
     * The state as a core value. Ghosts are offered with no socket, which is how {@link SocketOccupancy}
     * learns to refuse them, and the audit list decides which of those refusals still count for grafting.
     */
    public SocketOccupancy occupancy() {
        SocketOccupancy.Builder builder = SocketOccupancy.builder(sockets).withTaggedIds(auditIds);
        for (BodySocket socket : sockets) {
            LimbInstance limb = placed.get(socket);
            if (limb != null) builder.offer(socket.id(), limb);
        }
        for (LimbInstance ghost : ghosts) builder.offer(null, ghost);
        for (BodySocket socket : missing) builder.markMissing(socket.id());
        return builder.build();
    }

    /** The {@code ModIds} column exactly as the save carried it, minus blanks. */
    public List<String> auditIds() {
        return List.copyOf(auditIds);
    }

    /** Set by the store next to {@link #setRevision}; the body never edits its own audit list. */
    public void setAuditIds(Collection<String> ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) {
            if (id != null && !id.isBlank()) out.add(id.trim());
        }
        auditIds = out;
    }

    /** Sockets a graft may target: declared and either empty or about to be replaced. */
    public boolean isMountable(BodySocket socket) {
        return !readOnly && socket != null && sockets.contains(socket);
    }

    @Override
    public boolean isReadOnly() {
        return readOnly;
    }

    /** Called by the store when the tag could not be parsed; blocks every later mutation and write-back. */
    public void markReadOnly(@Nullable ValidationIssue reason) {
        readOnly = true;
        rejectReason = reason;
        if (reason != null) issues.add(reason);
    }

    @Override
    public @Nullable ValidationIssue rejectReason() {
        return rejectReason;
    }

    @Override
    public List<ValidationIssue> issues() {
        return List.copyOf(issues);
    }

    @Override
    public void onChanged(Runnable listener) {
        if (listener != null) listeners.add(listener);
    }

    /**
     * Persist under {@link BodyNbt#KEY} inside {@code root}. A read-only body writes nothing at all: its
     * in-memory shape is a downgrade from what the save holds, and overwriting the document that disagrees
     * with this build is the data loss the read side worked to avoid.
     */
    @Override
    public void write(CompoundTag root) {
        if (root == null || readOnly) return;
        root.put(BodyNbt.KEY, BodyNbt.write(this));
        markClean();
    }

    /** True once an accepted edit has not been persisted yet. */
    public boolean isDirty() {
        return dirty;
    }

    public void markClean() {
        dirty = false;
    }

    private void touch() {
        revision++;
        cached = null;
        dirty = true;
        for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }
}
