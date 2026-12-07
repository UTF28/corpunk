package dev.utf28.corpunk.core.attr;

import dev.utf28.corpunk.core.limb.LimbInstance;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Pure grafting arithmetic. Two rules make the whole attribute system safe to use:
 *
 * <ol>
 *   <li><b>One modifier per (host, forge attribute).</b> Its uuid is
 *       {@link #modifierUuid(UUID, String)}, never the limb's uuid. Removing one arm therefore
 *       rewrites the aggregate instead of blowing away another arm's contribution.</li>
 *   <li><b>Deterministic uuid.</b> Derived with {@code nameUUIDFromBytes}, so after a crash or a
 *       relog the server can recompute exactly which modifiers it owns and clean up strays.</li>
 * </ol>
 */
public final class GraftMath {

    private GraftMath() {
    }

    public static UUID modifierUuid(UUID host, String forgeAttributeKey) {
        if (host == null) throw new IllegalArgumentException("host uuid required");
        String seed = "corpunk:graft:" + host + ":" + forgeAttributeKey;
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    /** Which limb produced which slice of which host attribute; used for tooltips and selftest. */
    public static List<ModifierPlan> planFor(LimbInstance limb, AttributeBridge bridge) {
        List<ModifierPlan> out = new ArrayList<>();
        if (limb == null || bridge == null) return out;
        for (Map.Entry<String, Double> e : limb.attributes().asMap().entrySet()) {
            AttributeDef def = bridge.def(e.getKey());
            if (def == null || !def.contributes()) continue;
            out.add(new ModifierPlan(def.forgeKey(), def.contribute(e.getValue(), limb.vitality()),
                    def.operation(), limb.id(), e.getKey()));
        }
        return out;
    }

    /** Sum of every installed limb's contribution, keyed by host attribute id and operation. */
    public static Map<String, Double> aggregate(List<LimbInstance> limbs, AttributeBridge bridge) {
        Map<String, Double> sums = new TreeMap<>();
        for (LimbInstance limb : limbs) {
            for (ModifierPlan p : planFor(limb, bridge)) {
                sums.merge(p.forgeKey(), p.value(), Double::sum);
            }
        }
        return sums;
    }

    /**
     * Operation per host attribute. Mixed operations on one attribute are a data error; we take the
     * first limb's operation and let validation report it, because silently inventing a blend would
     * make the aggregate non-reproducible.
     */
    public static Map<String, Integer> operationsFor(List<LimbInstance> limbs, AttributeBridge bridge) {
        Map<String, Integer> ops = new LinkedHashMap<>();
        for (LimbInstance limb : limbs) {
            for (ModifierPlan p : planFor(limb, bridge)) {
                ops.putIfAbsent(p.forgeKey(), p.operation());
            }
        }
        return ops;
    }
}
