package dev.utf28.corpunk.anatomy;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Turns a {@code limb} block from a datapack into a limb that exists: the one bridge between "what a
 * creature is made of" (track B) and "what the volume system stores and the attribute system weighs"
 * (tracks A and C).
 *
 * <p>Identity is the part worth reading twice. When the source corpse is known, the uuid is derived
 * from {@code (source uuid, socket, limb id)}, so harvesting the same zombie twice - after a relog,
 * after a chunk unload, after a server restart - produces the same limb instances and the host's
 * attribute total does not quietly double. When the source is unknown, which is the case for anything
 * a command or a loot table conjures, a random uuid is used instead: two armless players given
 * {@code corpunk:left_arm} must not receive two limbs that a bag treats as one.
 *
 * <p>Rolls are not applied here. {@code roll.mode = "random"} parses and persists from B1 onward, but
 * the stat-rolling milestone is what makes it live, so a rolled spec still yields its fixed
 * {@code base_attributes} and the pack author sees a limb rather than a crash.
 */
public final class LimbInstanceFactory {

    /** Namespace seed for {@link LimbInstance#deterministicId}; renaming it re-ids every harvested limb. */
    public static final String ID_NAMESPACE = "corpunk:limb";

    /** A limb the moment it leaves the body is at full vitality; decay starts the next tick. */
    public static final double FRESH = 1.0;

    private LimbInstanceFactory() {
    }

    public static LimbInstance from(AnatomySpec.LimbSpec spec, Origin origin, long gameTime) {
        if (spec == null) throw new IllegalArgumentException("no limb block to instantiate");
        Origin source = origin == null ? Origin.unknown() : origin;
        return new LimbInstance(idFor(spec, source), spec.limb(), spec.effectiveShapeId(),
                LimbAttributes.of(spec.baseAttributes()), FRESH, source, gameTime, spec.tags());
    }

    /** Every part of a resolved body, in the order the spec declares them. */
    public static List<LimbInstance> forBody(AnatomySpec spec, Origin origin, long gameTime) {
        if (spec == null) return List.of();
        List<AnatomySpec.LimbSpec> parts = spec.parts();
        List<LimbInstance> out = new ArrayList<>(parts.size());
        for (AnatomySpec.LimbSpec part : parts) {
            out.add(from(part, origin, gameTime));
        }
        return List.copyOf(out);
    }

    public static List<LimbInstance> forBody(AnatomyIndex.Result result, Origin origin, long gameTime) {
        return result == null ? List.of() : forBody(result.spec(), origin, gameTime);
    }

    /** Reads a live entity as the source of a harvest: type id, its uuid, its dimension, this tick. */
    public static Origin originOf(Entity entity) {
        if (entity == null) throw new IllegalArgumentException("no entity to harvest from");
        return new Origin(EntityAnatomyProbe.idOf(entity.getType()), entity.getUUID(),
                entity.level().dimension().location().toString(), entity.level().getGameTime());
    }

    /**
     * The same limb, measured at {@code nowTicks}. Additive by construction: ageing in one step and in
     * a hundred ticks agree, which is what lets an unloaded corpse catch up from a single delta.
     */
    public static LimbInstance aged(LimbInstance limb, long nowTicks, DecayModel.Params params) {
        if (limb == null || params == null) return limb;
        long elapsed = nowTicks - limb.createdGameTime();
        if (elapsed <= 0) return limb;
        return limb.withVitality(DecayModel.vitalityAt(limb.vitality(), elapsed, params));
    }

    /** A limb with nothing behind it but a name - what {@code /corpunk limb give} falls back to. */
    public static LimbInstance blank(LimbId limbId, String... tags) {
        return new LimbInstance(UUID.randomUUID(), limbId, limbId.asString(), LimbAttributes.EMPTY, FRESH,
                Origin.unknown(), 0L, Set.of(tags));
    }

    /**
     * Every limb id the loaded table declares, in id order. Tab-completion reads this, and completion
     * order is visible to the player, so the sort is the contract rather than a nicety.
     */
    public static List<LimbId> declared() {
        TreeSet<LimbId> out = new TreeSet<>();
        for (AnatomySpec spec : ordered()) {
            for (AnatomySpec.LimbSpec part : spec.parts()) out.add(part.limb());
        }
        return List.copyOf(out);
    }

    /**
     * The part block that supplies this limb, or {@code null}. Specs are scanned in the same order the
     * identification ladder uses - {@code (priority, id)} - so a limb handed out by {@code /corpunk limb
     * give} carries the numbers the most specific matching rule would have used, and two packs that both
     * declare {@code corpunk:left_arm} resolve identically on every machine.
     */
    public static AnatomySpec.LimbSpec declare(LimbId limb) {
        for (AnatomySpec spec : ordered()) {
            for (AnatomySpec.LimbSpec part : spec.parts()) {
                if (part.limb().equals(limb)) return part;
            }
        }
        return null;
    }

    /** Sorted by {@code (priority, id)}; the file's own id is authoritative, not its datapack path key. */
    private static List<AnatomySpec> ordered() {
        List<AnatomySpec> out = new ArrayList<>(CorpunkDataRegistry.anatomies().values());
        out.sort(Comparator.comparingInt(AnatomySpec::priority).thenComparing(AnatomySpec::id));
        return out;
    }

    private static UUID idFor(AnatomySpec.LimbSpec spec, Origin origin) {
        if (origin.sourceUuid() == null) return UUID.randomUUID();
        return LimbInstance.deterministicId(ID_NAMESPACE, List.of(
                origin.sourceUuid().toString(), origin.entityType(), spec.socket().id(),
                spec.limb().asString()));
    }
}
