package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.shape.BakeProvenance;
import dev.utf28.corpunk.core.shape.LimbBake;
import dev.utf28.corpunk.core.volume.LimbShape;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Locale;

/**
 * What a bake produced, or the reason it did not, in a type the command can hold on either side.
 *
 * <p>Living outside {@code client/render} is the point: a dedicated server has no renderers, but it still
 * has collision boxes, and the operator needs the same answer - shape, volume, provenance - whichever
 * source it came from. Keeping the outcome type common is what stops the command from importing client
 * classes just to report a number.
 *
 * @param from which entity, part and pose the cells came from, which is what a dump writes as
 *             {@code derived_from}; null only on a failure, where there is nothing to attribute
 */
public record BakeOutcome(LimbShape shape, String via, int boxes, String problem, BakeProvenance from) {

    public static final String VIA_MODEL = "render_model";
    public static final String VIA_COLLISION = "collision";

    public boolean ok() {
        return shape != null;
    }

    public static BakeOutcome failed(String problem) {
        return new BakeOutcome(null, "none", 0, problem, null);
    }

    /**
     * A failed rung still carries its complaint into the next one. "The model has no left_arm part" is the
     * information that makes a collision-shaped arm understandable rather than suspicious.
     */
    public BakeOutcome retain(BakeOutcome fallback) {
        if (fallback.ok()) {
            return new BakeOutcome(fallback.shape, fallback.via, fallback.boxes, problem, fallback.from);
        }
        return failed(problem + "; " + fallback.problem());
    }

    /** The server-safe rung: the hit box the anatomy already declares, which needs no renderer. */
    public static BakeOutcome fromHitBox(AnatomySpec.LimbSpec spec, String entityTypeId) {
        BakeProvenance from = BakeProvenance.collision(entityTypeId, spec.limb().asString());
        try {
            return new BakeOutcome(LimbBake.bakeFromHitBox(from.shapeId(), spec.hitCenter(),
                    spec.hitRadius(), spec.voxelsPerBlock()), VIA_COLLISION, 1, null, from);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return failed("collision bake of " + spec.limb().asString() + " failed: " + e.getMessage());
        }
    }

    /**
     * One line per fact an operator acts on: the id to reference, the volume in blocks, how solid the
     * bounding box is, and whether the number came from a real model or from a guessed hit box.
     *
     * <p>An occupancy below 1.0 is what "the bake is not a cuboid" means in practice, so it belongs in the
     * printout rather than in a test the developer has to remember to run.
     */
    public String summary() {
        if (!ok()) return "bake failed: " + problem;
        LimbShape s = shape;
        double pitch = 1.0 / s.voxelsPerBlock();
        return String.format(Locale.ROOT, "%s via %s: %d cells, %.3f x %.3f x %.3f blocks, "
                        + "occupancy %.0f%%, anchor %s, digest %s",
                s.id(), via, s.cellCount(), s.width() * pitch, s.height() * pitch, s.depth() * pitch,
                LimbBake.occupancy(s) * 100.0, s.anchor(), s.digest());
    }

    /** Warnings that should be shown even when the bake succeeded, e.g. the model rung that failed. */
    public List<String> notes() {
        return problem == null ? List.of() : List.of(problem);
    }
}
