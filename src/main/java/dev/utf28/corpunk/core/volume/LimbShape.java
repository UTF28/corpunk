package dev.utf28.corpunk.core.volume;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * A local-grid polycube: the volume a limb occupies, plus the connectors that make it
 * LEGO-compatible. Cells are always normalised so the lowest corner sits at the origin, which
 * is what makes {@link #digest()} reproducible between a client bake and a committed JSON file.
 *
 * <p>Instances are immutable and the 24 orientations are memoised, so a shape may be shared
 * across every grid in the game.
 */
public final class LimbShape {

    private final String id;
    private final Set<Voxel> cells;
    private final int width;
    private final int height;
    private final int depth;
    private final Voxel anchor;
    private final List<ConnectorCell> connectors;
    private final int voxelsPerBlock;
    private final Set<Integer> forbiddenOrientations;
    private final List<UnitShape> units;
    private final String digest;

    /** Populated lazily per orientation; index is {@link Orientation#index()}. */
    private final LimbShape[] rotations = new LimbShape[Orientation.count()];

    private LimbShape(String id, Set<Voxel> cells, Voxel anchor, List<ConnectorCell> connectors,
                      int voxelsPerBlock, Set<Integer> forbiddenOrientations, List<UnitShape> units) {
        this.id = id;
        this.cells = cells;
        this.anchor = anchor;
        this.connectors = List.copyOf(connectors);
        this.voxelsPerBlock = voxelsPerBlock;
        this.forbiddenOrientations = Set.copyOf(forbiddenOrientations);
        this.units = List.copyOf(units);
        int maxX = 0;
        int maxY = 0;
        int maxZ = 0;
        for (Voxel v : cells) {
            maxX = Math.max(maxX, v.x());
            maxY = Math.max(maxY, v.y());
            maxZ = Math.max(maxZ, v.z());
        }
        this.width = maxX + 1;
        this.height = maxY + 1;
        this.depth = maxZ + 1;
        this.digest = computeDigest();
    }

    /**
     * {@code cp} lives outside {@code core} on purpose; this keeps core free of the mod class. It is
     * public because {@link VolumeGrid#pitch()} has to default to the same number: two copies of the
     * pitch would let a shape and a grid disagree about what a cell is.
     */
    public static final int DEFAULT_VOXELS_PER_BLOCK = 8;

    /** Normalises the incoming cells so min(x,y,z) is the origin, moving the anchor and pins with them. */
    public static LimbShape of(String id, Collection<Voxel> cells, Voxel anchor, List<ConnectorCell> connectors) {
        return of(id, cells, anchor, connectors, DEFAULT_VOXELS_PER_BLOCK, Set.of(), List.of());
    }

    public static LimbShape of(String id, Collection<Voxel> cells, Voxel anchor, List<ConnectorCell> connectors,
                               int voxelsPerBlock, Set<Integer> forbiddenOrientations) {
        return of(id, cells, anchor, connectors, voxelsPerBlock, forbiddenOrientations, List.of());
    }

    /**
     * As the six-argument form, plus a partition of the limb into functional units.
     *
     * <p>Units move with the same normalisation shift as everything else and are then held to two
     * rules: a unit may not name a cell the limb does not have, and no two units may name the same
     * cell. Both are refusals rather than silent drops, because a unit that quietly lost a cell would
     * later make a surgery edit miss part of the organ it was aimed at.
     *
     * <p>Units stay out of {@link #digest()} on purpose. The digest is the geometry identity every
     * committed JSON file, datagen parity check and client bake already agree on, and two limbs with
     * the same cells are the same limb whether or not the author bothered to split them.
     */
    public static LimbShape of(String id, Collection<Voxel> cells, Voxel anchor, List<ConnectorCell> connectors,
                               int voxelsPerBlock, Set<Integer> forbiddenOrientations, List<UnitShape> units) {
        if (cells == null || cells.isEmpty()) {
            throw new IllegalArgumentException("shape " + id + " has no cells");
        }
        if (voxelsPerBlock < 1) throw new IllegalArgumentException("voxelsPerBlock must be >= 1");

        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (Voxel v : cells) {
            minX = Math.min(minX, v.x());
            minY = Math.min(minY, v.y());
            minZ = Math.min(minZ, v.z());
        }
        Voxel shift = new Voxel(-minX, -minY, -minZ);

        Set<Voxel> normalised = new LinkedHashSet<>();
        for (Voxel v : new TreeSet<>(cells)) {
            normalised.add(v.add(shift));
        }
        Voxel movedAnchor = anchor == null ? Voxel.ZERO : anchor.add(shift);
        if (!normalised.contains(movedAnchor)) {
            // An anchor outside the meat is legal (e.g. a hand rooted at the wrist), so clamp it.
            Voxel clamped = normalised.stream().min(Voxel::compareTo).orElse(Voxel.ZERO);
            movedAnchor = clamped;
        }
        List<ConnectorCell> movedConnectors = new ArrayList<>();
        if (connectors != null) {
            for (ConnectorCell c : connectors) {
                movedConnectors.add(new ConnectorCell(c.id(), c.local().add(shift), c.normal(), c.bus(),
                        c.pin(), c.gauge(), c.channels(), c.tags()));
            }
        }

        List<UnitShape> movedUnits = new ArrayList<>();
        if (units != null) {
            Set<Voxel> claimed = new java.util.HashSet<>();
            for (UnitShape u : units) {
                Set<Voxel> movedCells = new LinkedHashSet<>();
                for (Voxel v : new TreeSet<>(u.cells())) {
                    Voxel m = v.add(shift);
                    if (!normalised.contains(m)) {
                        throw new IllegalArgumentException("unit " + u.id() + " of shape " + id
                                + " names a cell the limb does not have: " + m);
                    }
                    if (!claimed.add(m)) {
                        throw new IllegalArgumentException("unit " + u.id() + " of shape " + id
                                + " shares a cell with another unit: " + m);
                    }
                    movedCells.add(m);
                }
                List<ConnectorCell> movedPins = new ArrayList<>(u.connectors().size());
                for (ConnectorCell c : u.connectors()) {
                    movedPins.add(new ConnectorCell(c.id(), c.local().add(shift), c.normal(), c.bus(),
                            c.pin(), c.gauge(), c.channels(), c.tags()));
                }
                movedUnits.add(new UnitShape(u.id(), movedCells, movedPins));
            }
        }

        return new LimbShape(id, Collections.unmodifiableSet(normalised), movedAnchor, movedConnectors,
                voxelsPerBlock, forbiddenOrientations == null ? Set.of() : forbiddenOrientations, movedUnits);
    }

    public String id() {
        return id;
    }

    public Set<Voxel> cells() {
        return cells;
    }

    public int cellCount() {
        return cells.size();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int depth() {
        return depth;
    }

    public Voxel anchor() {
        return anchor;
    }

    public List<ConnectorCell> connectors() {
        return connectors;
    }

    /** Voxel pitch this shape was authored at; 8 means one voxel is 1/8 of a block. */
    public int voxelsPerBlock() {
        return voxelsPerBlock;
    }

    public Set<Integer> forbiddenOrientations() {
        return forbiddenOrientations;
    }

    /**
     * The functional units this limb is split into, in declaration order.
     *
     * <p>Empty is the common answer and means the whole limb is one implicit unit, so a caller that
     * wants "the unit owning this cell" has to treat an empty list as a single unit covering
     * {@link #cells()} rather than as a limb with nothing to edit. Units are deliberately absent from
     * {@link #digest()}.
     */
    public List<UnitShape> units() {
        return units;
    }

    /** Physical size, so the GUI can print "this arm is 0.375 x 0.875 x 0.375 blocks". */
    public Voxel physicalSize() {
        return new Voxel(width, height, depth);
    }

    /** Rotated copy, memoised per orientation. Index 0 returns {@code this}. */
    public LimbShape oriented(Orientation o) {
        int i = o.index();
        if (i == Orientation.IDENTITY.index()) return this;
        LimbShape cached = rotations[i];
        if (cached != null) return cached;
        Set<Voxel> rotated = new TreeSet<>();
        for (Voxel v : cells) {
            rotated.add(o.apply(v));
        }
        List<ConnectorCell> rotatedConnectors = new ArrayList<>(connectors.size());
        for (ConnectorCell c : connectors) {
            rotatedConnectors.add(new ConnectorCell(c.id(), o.apply(c.local()), o.applyNormal(c.normal()),
                    c.bus(), c.pin(), c.gauge(), c.channels(), c.tags()));
        }
        // Units rotate with the limb, so of() still sees a partition that lines up with the cells.
        List<UnitShape> rotatedUnits = new ArrayList<>(units.size());
        for (UnitShape u : units) {
            Set<Voxel> unitCells = new TreeSet<>();
            for (Voxel v : u.cells()) unitCells.add(o.apply(v));
            List<ConnectorCell> unitPins = new ArrayList<>(u.connectors().size());
            for (ConnectorCell c : u.connectors()) {
                unitPins.add(new ConnectorCell(c.id(), o.apply(c.local()), o.applyNormal(c.normal()),
                        c.bus(), c.pin(), c.gauge(), c.channels(), c.tags()));
            }
            rotatedUnits.add(new UnitShape(u.id(), unitCells, unitPins));
        }
        // of() re-normalises, which is what keeps every rotated variant comparable and deduplicable.
        LimbShape shaped = of(id, rotated, o.apply(anchor), rotatedConnectors, voxelsPerBlock, Set.of(),
                rotatedUnits);
        rotations[i] = shaped;
        return shaped;
    }

    /** Whether the cells form one 6-connected piece; a floating finger should never load. */
    public boolean isContiguous() {
        if (cells.size() <= 1) return true;
        Set<Voxel> seen = new LinkedHashSet<>();
        java.util.Deque<Voxel> stack = new java.util.ArrayDeque<>();
        Voxel start = cells.iterator().next();
        stack.push(start);
        seen.add(start);
        int[] axes = {1, -1};
        while (!stack.isEmpty()) {
            Voxel v = stack.pop();
            for (int axis = 0; axis < 3; axis++) {
                for (int d : axes) {
                    Voxel n = switch (axis) {
                        case 0 -> new Voxel(v.x() + d, v.y(), v.z());
                        case 1 -> new Voxel(v.x(), v.y() + d, v.z());
                        default -> new Voxel(v.x(), v.y(), v.z() + d);
                    };
                    if (cells.contains(n) && seen.add(n)) stack.push(n);
                }
            }
        }
        return seen.size() == cells.size();
    }

    /** Content hash over geometry, anchor and connectors. Stable across JVMs; excludes {@code id}. */
    public String digest() {
        return digest;
    }

    private String computeDigest() {
        long h = 0xcbf29ce484222325L;
        StringBuilder sb = new StringBuilder(64 + cells.size() * 8);
        sb.append(voxelsPerBlock).append('|');
        for (Voxel v : new TreeSet<>(cells)) {
            sb.append(v.x()).append(',').append(v.y()).append(',').append(v.z()).append(';');
        }
        sb.append('|').append(anchor.x()).append(',').append(anchor.y()).append(',').append(anchor.z()).append(';');
        List<String> cs = new ArrayList<>();
        for (ConnectorCell c : connectors) {
            cs.add(c.id() + "@" + c.local() + ":" + c.normal() + ":" + c.bus() + ":" + c.pin()
                    + ":" + c.gauge() + ":" + c.channels());
        }
        Collections.sort(cs);
        for (String c : cs) sb.append(c).append(';');
        for (int i = 0; i < sb.length(); i++) {
            h ^= sb.charAt(i);
            h *= 0x100000001b3L;
        }
        // Zero padded, and Locale.ROOT because a digest must not depend on the player's locale:
        // some locales render decimal digits as non-ASCII, which would split a shape's identity in two.
        return String.format(java.util.Locale.ROOT, "%016x", h);
    }

    /** Whether this orientation may be used when placing into a grid. */
    public boolean allows(Orientation o) {
        return !forbiddenOrientations.contains(o.index());
    }

    @Override
    public String toString() {
        return "LimbShape[" + id + " " + width + "x" + height + "x" + depth + " n=" + cells.size()
                + " " + digest + "]";
    }
}
