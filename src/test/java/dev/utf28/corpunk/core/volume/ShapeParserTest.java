package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShapeParserTest {

    @Test
    void layersStackBottomUpWithRowsReadTopDown() {
        // Two layers: bottom is a full 2x2, top has a single cell at its own top row (highest Y).
        List<List<String>> layers = List.of(
                List.of("##", "##"),
                List.of("#.", ".."));
        LimbShape shape = LimbShape.of("corpunk:steps", ShapeParser.fromLayers(layers),
                Voxel.ZERO, List.of());

        assertEquals(2, shape.width());
        assertEquals(2, shape.height());
        assertEquals(2, shape.depth());
        assertEquals(5, shape.cellCount());
        assertTrue(shape.cells().contains(new Voxel(0, 1, 1)), "row 0 of a layer is the top of Y");
        assertTrue(shape.cells().contains(new Voxel(0, 0, 0)));
        assertTrue(shape.isContiguous());
    }

    @Test
    void layerToShapeToLayerRoundTripsThroughTheDigest() {
        List<List<String>> layers = List.of(List.of("#..", "###", ".#."));
        LimbShape shape = LimbShape.of("corpunk:t", ShapeParser.fromLayers(layers), Voxel.ZERO, List.of());
        List<List<String>> written = ShapeParser.toLayers(shape);
        LimbShape again = LimbShape.of("corpunk:t", ShapeParser.fromLayers(written), Voxel.ZERO, List.of());
        assertEquals(shape.digest(), again.digest());
    }

    @Test
    void connectorMarkerIsSolidAndKeepsItsCell() {
        LimbShape shape = LimbShape.of("corpunk:c", ShapeParser.fromLayers(List.of(List.of("C#"))),
                Voxel.ZERO, List.of(new ConnectorCell("p", new Voxel(0, 0, 0), new Voxel(1, 0, 0),
                        BusKind.NERVE, PinKind.FEMALE, "corpunk:standard-8", 2, Set.of())));
        assertTrue(shape.cells().contains(new Voxel(0, 0, 0)));
        assertEquals(2, shape.cellCount());
        assertEquals(List.of("C#"), reMark(shape));
    }

    private static List<String> reMark(LimbShape shape) {
        return String.join("", ShapeParser.toLayers(shape).get(0)).contains("C")
                ? List.of("C#") : List.of();
    }

    @Test
    void cellsAndBoxesFormsAgreeWithLayers() {
        LimbShape fromCells = LimbShape.of("corpunk:a",
                ShapeParser.fromCells(List.of(new int[]{0, 0, 0}, new int[]{1, 0, 0})), Voxel.ZERO, List.of());
        LimbShape fromBoxes = LimbShape.of("corpunk:b",
                ShapeParser.fromBoxes(List.<int[][]>of(new int[][]{{0, 0, 0}, {1, 0, 0}})), Voxel.ZERO, List.of());
        assertEquals(fromCells.digest(), fromBoxes.digest());
    }

    @Test
    void malformedInputFailsLoudly() {
        assertThrows(IllegalArgumentException.class,
                () -> ShapeParser.fromLayers(List.of(List.of("?.", ".."))));
        assertThrows(IllegalArgumentException.class, () -> ShapeParser.fromLayers(List.of(List.of("..."))));
        assertThrows(IllegalArgumentException.class, () -> ShapeParser.fromLayers(List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> ShapeParser.fromBoxes(List.<int[][]>of(new int[][]{{0, 0}, {1, 1}})));
    }

    @Test
    void emptyMarkerCharactersAreAllowed() {
        LimbShape shape = LimbShape.of("corpunk:sparse",
                ShapeParser.fromLayers(List.of(List.of("..", ".#"))), Voxel.ZERO, List.of());
        assertEquals(1, shape.cellCount());
    }
}
