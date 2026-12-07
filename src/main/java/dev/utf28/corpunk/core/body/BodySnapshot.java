package dev.utf28.corpunk.core.body;

import dev.utf28.corpunk.core.attr.AttributeBridge;
import dev.utf28.corpunk.core.attr.AttributeDef;
import dev.utf28.corpunk.core.attr.GraftMath;
import dev.utf28.corpunk.core.attr.ModifierPlan;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a body is worth right now: the aggregate host-attribute sums, the per-limb plans behind them, and
 * the audit list of grafted limb ids. One derived value, several readers - {@link GraftMath}'s output feeds
 * the host attributes, the tooltip, the sync packet and {@code /corpunk stats}, and they cannot disagree
 * because they all read this.
 *
 * <p>No arithmetic lives here. The sums come from {@link GraftMath#aggregate} and
 * {@link GraftMath#operationsFor}, so clamping and scaling stay defined in exactly one place
 * ({@link AttributeDef#contribute}); a snapshot that re-derived them would be a second truth with slightly
 * different rounding.
 *
 * <p>{@link #from} recomputes from scratch rather than folding in a delta. An incremental version would
 * need an inverse for every rule added later, and the cost of a full recompute is a few dozen map puts on an
 * action a player performs by clicking.
 *
 * <p>Ordering is fixed: limbs are visited in socket-declaration order, so {@link #graftedIds()} and the
 * per-attribute sums of a given body are identical across JVMs, clients and relogs. That stability is what
 * lets the write side compare an old snapshot with a new one to decide whether anything changed at all.
 */
public final class BodySnapshot {

    private final int revision;
    private final Collection<BodySocket> sockets;
    private final List<LimbInstance> limbs;
    private final Map<String, Double> sums;
    private final Map<String, Integer> operations;
    private final List<ModifierPlan> plans;

    BodySnapshot(int revision, Collection<BodySocket> sockets, List<LimbInstance> limbs,
                 Map<String, Double> sums, Map<String, Integer> operations, List<ModifierPlan> plans) {
        this.revision = revision;
        this.sockets = List.copyOf(sockets);
        this.limbs = List.copyOf(limbs);
        this.sums = Collections.unmodifiableMap(new LinkedHashMap<>(sums));
        this.operations = Collections.unmodifiableMap(new LinkedHashMap<>(operations));
        this.plans = List.copyOf(plans);
    }

    /**
     * @param bridge the same bridge the host write will use; passing a different one to the snapshot and to
     *               {@code HostAttributeSink} is a bug this class cannot detect
     */
    public static BodySnapshot from(SocketOccupancy occupancy, AttributeBridge bridge, int revision) {
        List<LimbInstance> limbs = graftable(occupancy);
        List<ModifierPlan> plans = new ArrayList<>();
        for (LimbInstance limb : limbs) {
            plans.addAll(GraftMath.planFor(limb, bridge));
        }
        return new BodySnapshot(revision, occupancy.declared(), limbs, GraftMath.aggregate(limbs, bridge),
                GraftMath.operationsFor(limbs, bridge), plans);
    }

    /** Mounted limbs in socket-declaration order, before any ghost. */
    static List<LimbInstance> placed(SocketOccupancy occupancy, Collection<BodySocket> socketOrder) {
        List<LimbInstance> out = new ArrayList<>();
        for (BodySocket socket : socketOrder) {
            LimbInstance limb = occupancy.at(socket);
            if (limb != null && !containsSame(out, limb)) out.add(limb);
        }
        for (LimbInstance limb : occupancy.limbs()) {
            if (!containsSame(out, limb)) out.add(limb);
        }
        return out;
    }

    /**
     * The limbs grafting must credit: everything mounted, plus read-but-refused entries the save's audit list
     * still names. The second half is the precise-unloading rule from ADR-0005 taken to its limit - a limb
     * whose socket no longer exists still had its attributes written to the host, and forgetting it here is
     * how a body ends up permanently stronger after a datapack downgrade.
     */
    public static List<LimbInstance> graftable(SocketOccupancy occupancy) {
        List<LimbInstance> out = placed(occupancy, occupancy.declared());
        for (Map.Entry<String, LimbInstance> e : occupancy.graftable().entrySet()) {
            if (!containsSame(out, e.getValue())) out.add(e.getValue());
        }
        return out;
    }

    private static boolean containsSame(List<LimbInstance> list, LimbInstance limb) {
        for (LimbInstance other : list) {
            if (other.id().equals(limb.id())) return true;
        }
        return false;
    }

    public int revision() {
        return revision;
    }

    /** Host attribute id → summed amount, pre-rounded and pre-clamped exactly as {@code GraftMath} emits. */
    public Map<String, Double> sums() {
        return sums;
    }

    public Map<String, Integer> operations() {
        return operations;
    }

    /** Every (limb, attribute) slice, in contribution order; the audit trail the aggregate collapses. */
    public List<ModifierPlan> plans() {
        return plans;
    }

    /** Mounted limbs in contribution order. */
    public List<LimbInstance> limbs() {
        return limbs;
    }

    /** Socket ids the body declares, in declaration order. */
    public Collection<BodySocket> sockets() {
        return sockets;
    }

    /** Grafted limb ids in contribution order - the {@code ModIds} audit column. */
    public List<String> graftedIds() {
        List<String> out = new ArrayList<>(limbs.size());
        for (LimbInstance limb : limbs) out.add(limb.id().toString());
        return out;
    }

    public double sum(String forgeKey) {
        return sums.getOrDefault(forgeKey, 0.0);
    }

    /** True when a write would produce no modifiers at all, so the caller can skip the attribute churn. */
    public boolean empty() {
        return sums.isEmpty();
    }

    /** How much of one host attribute a single limb is responsible for, for tooltips. */
    public double from(LimbInstance limb, String forgeKey) {
        double total = 0.0;
        for (ModifierPlan plan : plans) {
            if (plan.limbId().equals(limb.id()) && plan.forgeKey().equals(forgeKey)) total += plan.value();
        }
        return total;
    }

    /** The operation the aggregate will be written with; {@code ADD_VALUE} when nothing contributes. */
    public int operation(String forgeKey) {
        return operations.getOrDefault(forgeKey, AttributeDef.ADD_VALUE);
    }

    public String describe() {
        StringBuilder sb = new StringBuilder("BodySnapshot rev=").append(revision)
                .append(" limbs=").append(limbs.size());
        List<String> keys = new ArrayList<>(sums.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            sb.append(' ').append(key).append('=')
                    .append(String.format(Locale.ROOT, "%.2f", sums.get(key)));
        }
        return sb.toString();
    }
}
