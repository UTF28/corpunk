package dev.utf28.corpunk.core.volume;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Text forms for shapes, shared by the datapack loader, the bake command and datagen so all three
 * agree on what a layer slice means.
 *
 * <p>Layer convention (documented in {@code docs/dev/数据格式.md}): {@code layers[z][row]}, z grows
 * upwards, each row is read top-to-bottom in Y, and characters run left-to-right along +X. Because
 * rows are visually inverted, the Y of row {@code r} in a stack of {@code h} rows is {@code h-1-r}.
 */
public final class ShapeParser {

    public static final char EMPTY = '.';
    public static final char SOLID = '#';
    /** Solid cell that also carries a connector pin. */
    public static final char CONNECTOR = 'C';

    private ShapeParser() {
    }

    public static java.util.Set<Voxel> fromLayers(List<List<String>> layers) {
        if (layers == null || layers.isEmpty()) throw new IllegalArgumentException("no layers");
        int height = 0;
        int width = 0;
        for (List<String> layer : layers) {
            height = Math.max(height, layer.size());
            for (String row : layer) width = Math.max(width, row.length());
        }
        java.util.Set<Voxel> out = new java.util.TreeSet<>();
        for (int z = 0; z < layers.size(); z++) {
            List<String> layer = layers.get(z);
            for (int row = 0; row < layer.size(); row++) {
                String line = layer.get(row);
                int y = height - 1 - row;
                for (int x = 0; x < line.length(); x++) {
                    char c = line.charAt(x);
                    if (c == EMPTY || c == ' ') continue;
                    if (c == SOLID || c == CONNECTOR) out.add(new Voxel(x, y, z));
                    else throw new IllegalArgumentException("unknown shape char '" + c + "' at z=" + z
                            + " row=" + row + " x=" + x);
                }
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("layers contain no solid cells");
        return out;
    }

    public static java.util.Set<Voxel> fromCells(Collection<int[]> cells) {
        java.util.Set<Voxel> out = new java.util.TreeSet<>();
        for (int[] c : cells) {
            if (c == null || c.length < 3) throw new IllegalArgumentException("cell needs 3 components");
            out.add(new Voxel(c[0], c[1], c[2]));
        }
        if (out.isEmpty()) throw new IllegalArgumentException("no cells");
        return out;
    }

    /** Boxes as {@code [[minX,minY,minZ],[maxX,maxY,maxZ]]}, both corners inclusive. */
    public static java.util.Set<Voxel> fromBoxes(Collection<int[][]> boxes) {
        java.util.Set<Voxel> out = new java.util.TreeSet<>();
        for (int[][] b : boxes) {
            if (b == null || b.length < 2 || b[0].length < 3 || b[1].length < 3) {
                throw new IllegalArgumentException("box needs two 3-component corners");
            }
            for (int x = b[0][0]; x <= b[1][0]; x++) {
                for (int y = b[0][1]; y <= b[1][1]; y++) {
                    for (int z = b[0][2]; z <= b[1][2]; z++) {
                        out.add(new Voxel(x, y, z));
                    }
                }
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("boxes contain no cells");
        return out;
    }

    /** Write side emits layers only; every reader above accepts them. */
    public static List<List<String>> toLayers(LimbShape shape) {
        List<List<String>> layers = new ArrayList<>();
        java.util.Set<Voxel> connectorCells = new java.util.HashSet<>();
        for (ConnectorCell c : shape.connectors()) connectorCells.add(c.local());
        for (int z = 0; z < shape.depth(); z++) {
            List<String> rows = new ArrayList<>();
            for (int y = shape.height() - 1; y >= 0; y--) {
                StringBuilder sb = new StringBuilder(shape.width());
                for (int x = 0; x < shape.width(); x++) {
                    Voxel v = new Voxel(x, y, z);
                    if (!shape.cells().contains(v)) sb.append(EMPTY);
                    else sb.append(connectorCells.contains(v) ? CONNECTOR : SOLID);
                }
                rows.add(sb.toString());
            }
            layers.add(rows);
        }
        return layers;
    }
}
