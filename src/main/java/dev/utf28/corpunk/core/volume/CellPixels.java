package dev.utf28.corpunk.core.volume;

/**
 * Which of one cube's 2x2x2 sub-voxels are still there.
 *
 * <p>ADR-0002 pins the shipped grid at 1/8 of a block and every loader refuses any other pitch, so a
 * pixel is deliberately not a grid cell of its own. It is the state of one cell: a scalpel that
 * cannot cut finer than a cube still has to record which eighths of that cube survived, and the
 * cut product becomes a derived shape later rather than a second grid pitch.
 *
 * <p>Bit order is the grid's canonical index over a 2-wide box: {@code x + 2 * (y + 2 * z)}.
 */
public final class CellPixels {

    public static final int EDGE = 2;
    public static final int COUNT = EDGE * EDGE * EDGE;
    public static final int FULL_MASK = (1 << COUNT) - 1;

    public static final CellPixels FULL = new CellPixels(FULL_MASK);
    public static final CellPixels EMPTY = new CellPixels(0);

    private final int mask;

    private CellPixels(int mask) {
        this.mask = mask & FULL_MASK;
    }

    public static CellPixels of(int mask) {
        return new CellPixels(mask);
    }

    /** Bit position of one pixel. Throws rather than wrapping, because a wrapped bit is a silent lie. */
    public static int bit(int px, int py, int pz) {
        if (px < 0 || py < 0 || pz < 0 || px >= EDGE || py >= EDGE || pz >= EDGE) {
            throw new IllegalArgumentException("pixel outside a cube: " + px + "," + py + "," + pz);
        }
        return px + EDGE * (py + EDGE * pz);
    }

    public int mask() {
        return mask;
    }

    public boolean has(int px, int py, int pz) {
        return (mask & (1 << bit(px, py, pz))) != 0;
    }

    public CellPixels with(int px, int py, int pz, boolean on) {
        int b = 1 << bit(px, py, pz);
        return new CellPixels(on ? mask | b : mask & ~b);
    }

    public int count() {
        return Integer.bitCount(mask);
    }

    public boolean isFull() {
        return mask == FULL_MASK;
    }

    public boolean isEmpty() {
        return mask == 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof CellPixels other && other.mask == mask;
    }

    @Override
    public int hashCode() {
        return mask;
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "CellPixels[%02x]", mask);
    }
}
