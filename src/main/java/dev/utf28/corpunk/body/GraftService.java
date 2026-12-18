package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.core.limb.LimbInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;

import java.util.ArrayList;
import java.util.List;

/**
 * The one path from "a body changed" to "the host is different". Everything else - the command, a surgery
 * menu, a corpse being harvested - edits a {@link ILimbBody} and calls {@link #recompute}, because the
 * alternative is N call sites each remembering to clear, re-add and sync.
 *
 * <p>Two properties matter and both are testable without a level:
 *
 * <ul>
 *   <li><b>Idempotent.</b> {@code HostAttributeSink} rewrites the whole aggregate for every key the bridge
 *       knows, so calling this twice with an unchanged body changes nothing. That is what makes it safe to
 *       hang off {@code EntityJoinLevelEvent}, {@code PlayerEvent.Clone} and an edit in the same tick.</li>
 *   <li><b>Total.</b> The write walks {@code ModAttributesBridge.forgeKeys()}, not just the keys the current
 *       limbs touch, so removing the last limb deletes the modifiers instead of leaving them at their last
 *       value (ADR-0005's unload rule).</li>
 * </ul>
 *
 * <p>Clients need nothing from here. Every corpunk attribute is registered syncable, so
 * {@code ServerEntity} pushes {@code ClientboundUpdateAttributesPacket} to tracking players on the change and
 * to a joining player with the rest of the map - which is how "another client sees the graft" works before
 * C4's limb-list packet exists.
 */
public final class GraftService {

    private GraftService() {
    }

    /**
     * @return the modifiers actually written, empty when the host has no attributes to write to
     */
    public static List<HostAttributeSink.Applied> recompute(LivingEntity host) {
        if (host == null) return List.of();
        ILimbBody body = BodyCaps.of(host);
        return recompute(host, body);
    }

    /**
     * Split out because a caller that is mid-edit knows the body it is holding, and because the read-only
     * case must stay visible: a frozen body still gets its recorded limbs applied, so a save that this build
     * cannot fully parse still behaves like the body it describes.
     */
    public static List<HostAttributeSink.Applied> recompute(LivingEntity host, ILimbBody body) {
        if (host == null || body == null) return List.of();
        AttributeMap map = host.getAttributes();
        if (map == null) return List.of();
        List<HostAttributeSink.Applied> applied = HostAttributeSink.apply(map, host.getUUID(),
                ModAttributesBridge.INSTANCE, settled(body.graftLimbs()), HostAttributeSink.REGISTRY);
        if (!applied.isEmpty()) {
            CP.log().debug("corpunk graft: host {} rev {} wrote {} aggregate modifier(s)",
                    host.getUUID(), body.revision(), applied.size());
        }
        return applied;
    }

    /**
     * Every mounted limb as it is <em>now</em>, which is not what the save holds: a limb ages in real time
     * whether or not anything ticks, so the stored vitality is a reading from whenever it was last
     * settled. The settled copies are what the attributes are computed from; the body is left alone, since
     * re-deriving from the stored baseline on the next recompute gives the same answer and writing back
     * would turn a read into an edit.
     */
    private static List<LimbInstance> settled(List<LimbInstance> limbs) {
        DecayModel.Params params = DecayCurves.resolve(DecayCurves.DEFAULT);
        long now = System.currentTimeMillis();
        List<LimbInstance> out = new ArrayList<>(limbs.size());
        for (LimbInstance limb : limbs) out.add(limb.settle(now, params, true));
        return out;
    }

    /**
     * One limb as it prices right now, for the server-side callers that must print or measure the same
     * number the attributes were computed from - {@code /corpunk graft hand}, {@code /corpunk stats},
     * {@code /corpunk identify}. A read, never a write.
     *
     * <p>Limbs carry no curve key of their own yet, so the shipped flesh curve prices all of them, here and
     * in the list form above; when anatomy data grows a per-limb curve, those are the two lines that change.
     */
    public static LimbInstance settled(LimbInstance limb, boolean grafted) {
        if (limb == null) return null;
        return limb.settle(System.currentTimeMillis(), DecayCurves.resolve(DecayCurves.DEFAULT), grafted);
    }

    /**
     * Strip every corpunk modifier from a host, leaving other mods' modifiers alone. Used on unload, when a
     * body is discarded, and by {@code /corpunk graft clear}.
     */
    public static int clear(LivingEntity host) {
        if (host == null) return 0;
        AttributeMap map = host.getAttributes();
        if (map == null) return 0;
        return HostAttributeSink.clear(map, host.getUUID(), ModAttributesBridge.INSTANCE.forgeKeys(),
                HostAttributeSink.REGISTRY);
    }
}
