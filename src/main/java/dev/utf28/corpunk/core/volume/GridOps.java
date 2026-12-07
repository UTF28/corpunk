package dev.utf28.corpunk.core.volume;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Grid deltas. Nothing sends these in M1 (every accepted edit ships a full snapshot) but the
 * machinery is here so the incremental mode is a config flip, and so the client can preview an
 * edit before committing it.
 */
public final class GridOps {

    private GridOps() {
    }

    /** One atomic change: place {@code key} if {@code removal} is false, drop it if true. */
    public record GridEdit(String key, String shapeId, Voxel origin, int orientationIndex, boolean removal) {
    }

    public static List<GridEdit> diff(VolumeGrid before, VolumeGrid after) {
        List<GridEdit> out = new ArrayList<>();
        Map<String, Placement> a = before.placements();
        Map<String, Placement> b = after.placements();

        Set<String> keys = new LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        for (String key : keys) {
            Placement from = a.get(key);
            Placement to = b.get(key);
            if (from == null && to != null) {
                out.add(new GridEdit(key, to.shape().id(), to.origin(), to.orientation().index(), false));
            } else if (from != null && to == null) {
                out.add(new GridEdit(key, from.shape().id(), from.origin(), from.orientation().index(), true));
            } else if (from != null && !same(from, to)) {
                out.add(new GridEdit(key, from.shape().id(), from.origin(), from.orientation().index(), true));
                out.add(new GridEdit(key, to.shape().id(), to.origin(), to.orientation().index(), false));
            }
        }
        return out;
    }

    private static boolean same(Placement a, Placement b) {
        return a.origin().equals(b.origin()) && a.orientation().index() == b.orientation().index()
                && a.shape().id().equals(b.shape().id());
    }

    /** Applies edits in order; a removal of an absent key and a duplicate placement are both tolerated. */
    public static void apply(VolumeGrid target, List<GridEdit> edits, ShapeResolver resolver) {
        for (GridEdit e : edits) {
            if (e.removal()) {
                target.remove(e.key());
            } else if (!target.contains(e.key())) {
                LimbShape shape = resolver.resolve(e.shapeId());
                if (shape != null) target.place(shape, e.key(), e.origin(), Orientation.byIndex(e.orientationIndex()));
            }
        }
    }

    /** Indirection so {@code core} never has to know where shapes came from. */
    public interface ShapeResolver {
        LimbShape resolve(String shapeId);
    }
}
