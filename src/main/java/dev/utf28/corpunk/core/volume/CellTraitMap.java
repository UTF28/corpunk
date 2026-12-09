package dev.utf28.corpunk.core.volume;

import java.util.Arrays;

/**
 * A whole grid's cell traits as one value.
 *
 * <p>A trait map describes the host, never the player, so it is applied to a grid rather than stored
 * in one: nothing here can reach a save, the same bag loaded twice yields the same traits, and a
 * build that changes the split has nothing to migrate.
 */
public final class CellTraitMap {

    private final int width;
    private final int height;
    private final int depth;
    private final int[] masks;

    private CellTraitMap(int width, int height, int depth, int[] masks) {
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.masks = masks;
    }

    /** Every cell carries {@code mask}. */
    public static CellTraitMap of(int width, int height, int depth, int mask) {
        int[] masks = new int[capacity(width, height, depth)];
        Arrays.fill(masks, mask);
        return new CellTraitMap(width, height, depth, masks);
    }

    /**
     * Layers from {@code editFromY} upwards carry {@code editMask}, every layer below carries
     * {@code storeMask}.
     *
     * <p>{@code editFromY} is clamped rather than validated: a host asking for more editable layers
     * than it has should get all of them, not an exception from a config value.
     */
    public static CellTraitMap splitY(int width, int height, int depth, int editFromY,
                                      int editMask, int storeMask) {
        int[] masks = new int[capacity(width, height, depth)];
        int from = Math.max(0, Math.min(height, editFromY));
        for (int z = 0; z < depth; z++) {
            for (int y = 0; y < height; y++) {
                int mask = y >= from ? editMask : storeMask;
                for (int x = 0; x < width; x++) {
                    masks[x + width * (y + height * z)] = mask;
                }
            }
        }
        return new CellTraitMap(width, height, depth, masks);
    }

    /**
     * Rebuilds a map from saved words, padding or truncating rather than rejecting, exactly as
     * {@link VolumeGrid#restoreTraits(int[])} does. A trait map is derived from the host, so a
     * mismatched array must not be able to freeze a container.
     */
    public static CellTraitMap fromWords(int width, int height, int depth, int[] words) {
        int size = capacity(width, height, depth);
        int[] masks = new int[size];
        Arrays.fill(masks, CellTrait.DEFAULT);
        if (words != null) {
            System.arraycopy(words, 0, masks, 0, Math.min(words.length, size));
        }
        return new CellTraitMap(width, height, depth, masks);
    }

    private static int capacity(int width, int height, int depth) {
        if (width < 1 || height < 1 || depth < 1) {
            throw new IllegalArgumentException("trait map must be at least 1x1x1");
        }
        return width * height * depth;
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

    public int capacity() {
        return masks.length;
    }

    /** The mask of one cell, {@link CellTrait#NONE} outside the map. */
    public int at(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= depth) return CellTrait.NONE;
        return masks[x + width * (y + height * z)];
    }

    public int at(int index) {
        return index < 0 || index >= masks.length ? CellTrait.NONE : masks[index];
    }

    /** One int per cell in canonical index order, the shape an {@code INT_ARRAY} tag would hold. */
    public int[] words() {
        return masks.clone();
    }

    /** How many cells carry every bit in {@code required}. */
    public int countWith(int required) {
        int count = 0;
        for (int mask : masks) {
            if (CellTrait.has(mask, required)) count++;
        }
        return count;
    }

    /**
     * Writes this map onto a grid, leaving cells the map does not cover untouched: a map that says
     * nothing about a cell must not be read as "that cell accepts nothing".
     */
    public void applyTo(VolumeGrid grid) {
        if (grid == null) return;
        for (int z = 0; z < Math.min(depth, grid.depth()); z++) {
            for (int y = 0; y < Math.min(height, grid.height()); y++) {
                for (int x = 0; x < Math.min(width, grid.width()); x++) {
                    grid.setTraits(x, y, z, masks[x + width * (y + height * z)]);
                }
            }
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof CellTraitMap map)) return false;
        return width == map.width && height == map.height && depth == map.depth
                && Arrays.equals(masks, map.masks);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(masks) * 31 + width * 17 + height * 7 + depth;
    }

    @Override
    public String toString() {
        return "CellTraitMap[" + width + 'x' + height + 'x' + depth
                + " editable=" + countWith(CellTrait.EDITABLE)
                + " storable=" + countWith(CellTrait.STORABLE) + ']';
    }
}
