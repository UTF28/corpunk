package dev.utf28.corpunk.core.volume;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A rectangular 3D inventory of voxels: the inside of a specimen bag or a body cavity.
 *
 * <p>The canonical index {@code x + w * (y + h * z)} is shared with the GUI, the network packet
 * and the saved {@code Occ:[I;} bitset. Changing it invalidates every existing bag.
 *
 * <p>Not thread safe. Every grid lives inside the container that owns it and is only touched from
 * the server thread, or from the client thread for the local mirror.
 */
public final class VolumeGrid {

    public static final int MAX_EDGE_DEFAULT = 16;

    private final int w;
    private final int h;
    private final int d;
    private final int capacity;
    private final BitSet occupied = new BitSet();
    /**
     * Cell index to owning placement key, {@code null} when free. The occupancy {@link BitSet} stays
     * the authority (it is what gets saved), and this mirror exists because {@code check()} otherwise
     * rescans every placement's cell list per occupied cell, which costs more than the scan it avoids.
     */
    private final String[] owner;
    /** Insertion ordered so snapshots and the GUI enumerate limbs deterministically. */
    private final Map<String, Placement> placements = new LinkedHashMap<>();
    private int revision;
    private boolean locked;
    private int maxEdge = MAX_EDGE_DEFAULT;
    private int pitch = LimbShape.DEFAULT_VOXELS_PER_BLOCK;
    /**
     * One trait mask per cell, parallel to {@link #owner}. Kept out of {@link #revision} on purpose:
     * a trait map describes what the host is, not what the player did, so re-deriving it on load must
     * not look like an edit.
     */
    private final int[] traits;

    public VolumeGrid(int w, int h, int d) {
        this(w, h, d, 0);
    }

    public VolumeGrid(int w, int h, int d, int revision) {
        if (w < 1 || h < 1 || d < 1) throw new IllegalArgumentException("grid must be at least 1x1x1");
        this.w = w;
        this.h = h;
        this.d = d;
        this.capacity = w * h * d;
        this.owner = new String[capacity];
        this.traits = new int[capacity];
        Arrays.fill(this.traits, CellTrait.DEFAULT);
        this.revision = revision;
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    public int depth() {
        return d;
    }

    public int capacity() {
        return capacity;
    }

    public int occupiedCells() {
        return occupied.cardinality();
    }

    public int freeCells() {
        return capacity - occupied.cardinality();
    }

    public int revision() {
        return revision;
    }

    public boolean isLocked() {
        return locked;
    }

    /** A grid is locked while another player has its container open. */
    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public int maxEdge() {
        return maxEdge;
    }

    /** Configurable so a server can shrink or raise the biggest limb it will accept. */
    public void setMaxEdge(int maxEdge) {
        this.maxEdge = maxEdge;
    }

    /** Voxels per block this grid's cells are cut at; 8 means one cell is 1/8 of a block. */
    public int pitch() {
        return pitch;
    }

    /**
     * Changes the pitch a host cuts at. Not an edit and not a revision bump: it describes the host,
     * and a later cut-product grid (M2) gets its own instance rather than mutating a live bag.
     */
    public void setPitch(int pitch) {
        if (pitch < 1) throw new IllegalArgumentException("pitch must be >= 1");
        this.pitch = pitch;
    }

    /** Canonical cell index; also the bit position in the saved occupancy set. */
    public int index(int x, int y, int z) {
        return x + w * (y + h * z);
    }

    public int index(Voxel v) {
        return index(v.x(), v.y(), v.z());
    }

    public int[] coord(int i) {
        int x = i % w;
        int rest = i / w;
        int y = rest % h;
        int z = rest / h;
        return new int[]{x, y, z};
    }

    public boolean isOccupied(int x, int y, int z) {
        return inBounds(x, y, z) && occupied.get(index(x, y, z));
    }

    public boolean inBounds(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < w && y < h && z < d;
    }

    /** Trait mask of one cell; {@link CellTrait#NONE} outside the grid, so a caller never reads past the array. */
    public int traitsAt(int x, int y, int z) {
        return inBounds(x, y, z) ? traits[index(x, y, z)] : CellTrait.NONE;
    }

    public int traitsAt(int index) {
        return index < 0 || index >= capacity ? CellTrait.NONE : traits[index];
    }

    /** Sets one cell's traits. Not an edit: it never bumps {@link #revision}. */
    public void setTraits(int x, int y, int z, int mask) {
        if (inBounds(x, y, z)) traits[index(x, y, z)] = mask;
    }

    /** Sets every cell to the same mask, which is how a host that has no trait map stays the old grid. */
    public void fillTraits(int mask) {
        Arrays.fill(traits, mask);
    }

    /** One int per cell, in canonical index order; the shape an {@code INT_ARRAY} tag would hold. */
    public int[] traitWords() {
        return traits.clone();
    }

    /**
     * Restores traits from a saved array. A short or long array is padded or truncated rather than
     * rejected: a trait map is derived from the host, so a save written by a different grid size must
     * not be able to freeze the container.
     */
    public void restoreTraits(int[] words) {
        Arrays.fill(traits, CellTrait.DEFAULT);
        if (words == null) return;
        System.arraycopy(words, 0, traits, 0, Math.min(words.length, capacity));
    }

    public List<Voxel> occupiedCellsList() {
        List<Voxel> out = new ArrayList<>(occupied.cardinality());
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            int[] c = coord(i);
            out.add(new Voxel(c[0], c[1], c[2]));
        }
        return out;
    }

    /**
     * Whether {@code shape} may sit at {@code origin} with {@code orientation}.
     *
     * @param selfKey the key being moved, whose own cells are ignored; {@code null} for a fresh place
     */
    public PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey) {
        return check(shape, origin, orientation, selfKey, CellTrait.NONE);
    }

    /**
     * As {@link #check(LimbShape, Voxel, Orientation, String)}, plus a per-cell trait requirement.
     *
     * <p>The trait gate runs last, after bounds and overlap, so refusing a cell for lacking a trait can
     * never hide a conflict the player has to see first. {@code requiredTraits == 0} is the previous
     * behaviour exactly, which is what keeps every existing assertion unchanged.
     */
    public PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey,
                                int requiredTraits) {
        if (locked) {
            return PlacementCheck.fail(PlacementStatus.GRID_LOCKED, Set.of(), Set.of(), freeCells());
        }
        if (shape == null || orientation == null || origin == null) {
            return PlacementCheck.fail(PlacementStatus.UNKNOWN_SHAPE, Set.of(), Set.of(), freeCells());
        }
        // Checked before anything positional: a shape authored at another pitch has cells that do
        // not mean the same size, so every later answer would be true and useless.
        if (shape.voxelsPerBlock() != pitch) {
            return PlacementCheck.fail(PlacementStatus.PITCH_MISMATCH, Set.of(), Set.of(), freeCells());
        }
        if (!shape.allows(orientation)) {
            return PlacementCheck.fail(PlacementStatus.ORIENTATION_FORBIDDEN, Set.of(), Set.of(), freeCells());
        }
        if (!fitsInAnyOrientation(shape)) {
            return PlacementCheck.fail(PlacementStatus.NO_CAPACITY, Set.of(), Set.of(), freeCells());
        }
        if (shape.cellCount() > freeCells() + (selfKey == null ? 0 : ownCells(selfKey))) {
            return PlacementCheck.fail(PlacementStatus.NO_CAPACITY, Set.of(), Set.of(), freeCells());
        }

        LimbShape rotated = shape.oriented(orientation);
        Set<Voxel> target = new HashSet<>(rotated.cellCount());
        Set<String> conflicts = new HashSet<>();
        boolean outOfBounds = false;
        boolean overlap = false;
        for (Voxel local : rotated.cells()) {
            Voxel v = local.add(origin);
            if (!inBounds(v.x(), v.y(), v.z())) {
                outOfBounds = true;
                continue;
            }
            target.add(v);
            int i = index(v);
            if (!occupied.get(i)) continue;
            // The bit is the authority for "taken"; the owner mirror only names the culprit. A cell can
            // be set without a record behind it (a save whose Slots list was truncated), and that must
            // still read as an overlap rather than an empty cell the player is allowed to double-book.
            String holder = owner[i];
            if (holder == null || !holder.equals(selfKey)) {
                overlap = true;
                if (holder != null) conflicts.add(holder);
            }
        }
        if (outOfBounds) {
            return PlacementCheck.fail(PlacementStatus.OUT_OF_BOUNDS, target, conflicts, freeCells());
        }
        if (overlap) {
            return PlacementCheck.fail(PlacementStatus.OVERLAP, target, conflicts, freeCells());
        }
        if (requiredTraits != CellTrait.NONE) {
            for (Voxel v : target) {
                if (!CellTrait.has(traits[index(v)], requiredTraits)) {
                    return PlacementCheck.fail(PlacementStatus.CELL_FORBIDDEN, target, conflicts, freeCells());
                }
            }
        }
        return PlacementCheck.ok(target, freeCells() - target.size());
    }

    private int ownCells(String key) {
        Placement p = placements.get(key);
        return p == null ? 0 : p.shape().oriented(p.orientation()).cellCount();
    }

    /**
     * Whether some rotation of {@code shape} could ever sit in this grid. The 24 proper rotations
     * realise all six axis permutations, so comparing sorted edge lengths is exact. Testing only the
     * identity box instead would report {@code NO_CAPACITY} for a limb that fits lying down, which is
     * the common case for a long arm in a wide specimen bag.
     */
    private boolean fitsInAnyOrientation(LimbShape shape) {
        int[] dims = sortedEdges(shape.width(), shape.height(), shape.depth());
        int[] box = sortedEdges(w, h, d);
        return dims[0] <= box[0] && dims[1] <= box[1] && dims[2] <= box[2];
    }

    private static int[] sortedEdges(int a, int b, int c) {
        int[] out = {a, b, c};
        Arrays.sort(out);
        return out;
    }

    /** The placement occupying {@code v}, or {@code null} when the cell is free or unsourced. */
    public Placement ownerOf(Voxel v) {
        if (!inBounds(v.x(), v.y(), v.z())) return null;
        String key = owner[index(v)];
        return key == null ? null : placements.get(key);
    }

    /**
     * Rebuilds the owner mirror from the placement records. Only needed after bulk-loading placements
     * without going through {@link #place}; ordinary mutation paths keep it in step on their own.
     */
    public void reindexOwners() {
        Arrays.fill(owner, null);
        for (Placement p : placements.values()) {
            for (Voxel v : p.occupied()) {
                if (inBounds(v.x(), v.y(), v.z())) owner[index(v)] = p.key();
            }
        }
    }

    public Placement get(String key) {
        return placements.get(key);
    }

    public boolean contains(String key) {
        return placements.containsKey(key);
    }

    /**
     * An unmodifiable <b>view</b>, deliberately not a copy: {@code Map.copyOf} rehashes and hands the
     * caller an order that depends on the uuid strings, which would make the saved {@code Slots} list,
     * the GUI enumeration and every snapshot differ from the order the limbs were placed in.
     */
    public Map<String, Placement> placements() {
        return Collections.unmodifiableMap(placements);
    }

    public List<String> placementKeys() {
        return List.copyOf(placements.keySet());
    }

    public void place(LimbShape shape, String key, Voxel origin, Orientation orientation) {
        if (placements.containsKey(key)) throw new IllegalStateException("placement key in use: " + key);
        Placement p = new Placement(key, shape, origin, orientation);
        for (Voxel v : p.occupied()) {
            if (!inBounds(v.x(), v.y(), v.z())) throw new IllegalArgumentException("placement out of bounds: " + v);
            int i = index(v);
            if (occupied.get(i)) throw new IllegalArgumentException("cell already occupied: " + v);
            occupied.set(i);
            owner[i] = key;
        }
        placements.put(key, p);
        revision++;
    }

    /**
     * Replaces an existing placement in one step so a move cannot leave holes behind. The move is
     * validated before anything is freed: a rejected {@code C2SMove} must leave the grid exactly as
     * it was, not delete the limb the player was trying to nudge.
     */
    public void relocate(String key, Voxel origin, Orientation orientation) {
        Placement existing = placements.get(key);
        if (existing == null) throw new IllegalArgumentException("no placement " + key);
        PlacementCheck move = check(existing.shape(), origin, orientation, key);
        if (!move.allowed()) throw new IllegalArgumentException("cannot relocate " + key + ": " + move.status());
        clear(existing);
        placements.remove(key);
        place(existing.shape(), key, origin, orientation);
    }

    public boolean remove(String key) {
        Placement existing = placements.remove(key);
        if (existing == null) return false;
        clear(existing);
        revision++;
        return true;
    }

    private void clear(Placement p) {
        if (p == null) return;
        for (Voxel v : p.occupied()) {
            if (!inBounds(v.x(), v.y(), v.z())) continue;
            int i = index(v);
            occupied.clear(i);
            if (p.key().equals(owner[i])) owner[i] = null;
        }
    }

    /** Occupancy as ints, matching the saved {@code Occ:[I;} field bit for bit. */
    public int[] occupancyBits() {
        int words = (capacity + 31) >>> 5;
        int[] out = new int[words];
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            out[i >>> 5] |= 1 << (i & 31);
        }
        return out;
    }

    /**
     * Restores occupancy from a saved bitset; placement records come from the caller. The owner mirror
     * stays empty, so {@code check()} reports a bare overlap for these cells until {@link #reindexOwners()}
     * runs - which is the desired behaviour for a half-restored grid.
     */
    public void restoreOccupancy(int[] bits) {
        occupied.clear();
        Arrays.fill(owner, null);
        if (bits == null) return;
        for (int word = 0; word < bits.length; word++) {
            int value = bits[word];
            for (int bit = 0; bit < 32; bit++) {
                if ((value & (1 << bit)) != 0) occupied.set(word * 32 + bit);
            }
        }
    }

    public VolumeGrid copy() {
        VolumeGrid g = new VolumeGrid(w, h, d, revision);
        g.maxEdge = maxEdge;
        g.pitch = pitch;
        g.locked = locked;
        g.occupied.or(occupied);
        g.placements.putAll(placements);
        System.arraycopy(owner, 0, g.owner, 0, capacity);
        System.arraycopy(traits, 0, g.traits, 0, capacity);
        return g;
    }

    @Override
    public String toString() {
        return "VolumeGrid[" + w + "x" + h + "x" + d + " used=" + occupied.cardinality()
                + "/" + capacity + " limbs=" + placements.size() + " rev=" + revision + "]";
    }
}
