package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.core.volume.UnitShape;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Preset plus modifications: the volume an identified limb actually occupies.
 *
 * <p><b>Only the delta is stored, never the geometry.</b> A limb that was cut, burned or left to rot keeps
 * the preset it came from and the list of what was done to it; this class turns that pair into a shape on
 * read. Storing the derived shape would cost one copy of the geometry per wound, and the whole point of
 * the generated limb model is that a limb's volume stays the size of its deltas.
 *
 * <p>The derived id is {@code base#<deltaDigest>}, where the digest is the one
 * {@link LimbGeneration#deltaDigest()} already computes. One digest implementation, so a shape id read off
 * a save and one computed from a live limb cannot disagree - and two limbs that took the same damage
 * resolve to the same shape instead of two copies of it.
 *
 * <p><b>Every kind removes the cells it names, and that is the whole M1 rule.</b> A cut, a burn, a missing
 * piece and a patch of rot all mean "this tissue is not here any more" at cube precision; what separates
 * them is recorded in the delta, where a later surgical system can read it, rather than baked into
 * geometry that would then have to be re-derived when that system arrives. Giving the four kinds different
 * geometry now would be inventing surgery rules the plan has not decided.
 *
 * <p>A derived shape may come out disconnected - a limb cut through the middle is two pieces - and is kept
 * that way. Refusing it would make an identified limb unloadable, and quietly keeping only the largest
 * piece would delete tissue the player still has. Contiguity stays a rule for authored shapes
 * ({@code data/ShapeJson}), where it protects a pack author from a typo.
 *
 * <p>Game-free on purpose: this is the half of the limb model that can be tested without a game.
 */
public final class ShapeComposer {

    /** Between a preset id and the digest of what was done to it. Not a valid id character, so it cannot collide. */
    public static final String DERIVED_SEPARATOR = "#";

    private ShapeComposer() {
    }

    /** The id a composed shape carries; {@code null} when there is nothing to compose. */
    public static String derivedId(String presetId, LimbGeneration generation) {
        if (presetId == null || generation == null || generation.isUnidentified()) return presetId;
        return presetId + DERIVED_SEPARATOR + generation.deltaDigest();
    }

    /**
     * @return the preset itself while the limb is unidentified, the composed shape otherwise, and
     *         {@code null} when the modifications removed every cell - a limb with nothing left has no
     *         volume to place, which is a fact the caller has to see rather than an empty shape
     */
    public static LimbShape compose(LimbShape preset, LimbGeneration generation) {
        if (preset == null) return null;
        if (generation == null || generation.isUnidentified() || generation.modifications().isEmpty()) {
            return preset;
        }
        Set<Voxel> cells = new TreeSet<>(preset.cells());
        for (LimbModification modification : generation.modifications()) {
            // A pixel-precision modification describes detail inside a cube, not a cube that is gone.
            // Removing it would shrink a limb level 1 already measured, and the snapshot level 2 reads
            // would stop matching the limb it was taken from.
            if (modification.precision() == Precision.PIXEL) continue;
            for (int packed : modification.cells()) {
                cells.remove(new Voxel(LimbModification.cellX(packed), LimbModification.cellY(packed),
                        LimbModification.cellZ(packed)));
            }
        }
        if (cells.isEmpty()) return null;

        List<ConnectorCell> connectors = new ArrayList<>();
        for (ConnectorCell connector : preset.connectors()) {
            // A pin standing on removed tissue has no mating cell, so keeping it would let two limbs
            // claim a join that cannot physically exist.
            if (cells.contains(connector.local())) connectors.add(connector);
        }
        List<UnitShape> units = new ArrayList<>();
        for (UnitShape unit : preset.units()) {
            Set<Voxel> unitCells = new TreeSet<>();
            for (Voxel v : unit.cells()) {
                if (cells.contains(v)) unitCells.add(v);
            }
            if (unitCells.isEmpty()) continue;
            List<ConnectorCell> unitPins = new ArrayList<>();
            for (ConnectorCell pin : unit.connectors()) {
                if (cells.contains(pin.local())) unitPins.add(pin);
            }
            units.add(new UnitShape(unit.id(), unitCells, unitPins));
        }

        return LimbShape.of(derivedId(preset.id(), generation), cells, preset.anchor(), connectors,
                preset.voxelsPerBlock(), preset.forbiddenOrientations(), units);
    }
}
