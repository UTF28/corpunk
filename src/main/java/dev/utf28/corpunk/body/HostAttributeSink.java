package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.attr.AttributeBridge;
import dev.utf28.corpunk.core.attr.AttributeDef;
import dev.utf28.corpunk.core.attr.GraftMath;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.registry.ModAttributes;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The only class in the mod that writes onto a living entity's attributes, which is what makes the whole
 * system recoverable: one place to look for "why is this zombie stronger than it should be".
 *
 * <p>Two rules do the work.
 *
 * <ol>
 *   <li><b>Transient, never permanent.</b> {@code addTransientModifier} keeps the modifier out of the
 *       entity's saved NBT, so nothing corpunk owns survives a crash, a chunk unload, or a copy of the
 *       entity. The values are recomputed from the limb list on the next {@link #apply}, which is the only
 *       way a number can be right after a {@code PlayerEvent.Clone} - copying the old modifiers would
 *       re-attach a body that no longer exists.</li>
 *   <li><b>One modifier per (host, attribute), rewritten whole.</b> Every write walks the bridge's full
 *       key list, not just the keys the current limbs touched. That is what makes unloading precise: the
 *       arm that was removed leaves its key in the list with a sum of zero, so its modifier is deleted
 *       instead of lingering at its last value.</li>
 * </ol>
 *
 * <p>Attribute lookup is injected through {@link Resolver} so the arithmetic can be tested against a bare
 * {@link AttributeMap} in a plain JVM. Production passes {@link #REGISTRY}; the game never sees anything
 * else.
 */
public final class HostAttributeSink {

    /** Every modifier this class adds carries this name prefix, which is what a log line greps for. */
    public static final String MODIFIER_PREFIX = "corpunk:graft:";

    /** Turns a host attribute id into the attribute object; null means "not registered". */
    public interface Resolver {
        Attribute find(String forgeKey);
    }

    public static final Resolver REGISTRY = ModAttributes::resolve;

    /** One aggregate modifier as it now sits on the host. */
    public record Applied(String forgeKey, UUID uuid, String name, double amount, int operation) {
    }

    /** Any modifier on one attribute, corpunk's own or somebody else's, so a conflict is visible. */
    public record Modifier(String uuid, String name, double amount, int operation, boolean corpunk) {
    }

    /**
     * What one host attribute currently reads. {@code attached} is false when the entity type has no such
     * attribute, which is the difference between "no limbs installed" and "this mob was never given one".
     */
    public record Reading(String forgeKey, boolean attached, double base, double total,
                          List<Modifier> modifiers) {
    }

    private HostAttributeSink() {
    }

    /**
     * Recomputes every corpunk attribute of {@code host} from the limbs currently installed on it.
     * Calling it twice with the same list is a no-op, and calling it with one limb fewer deletes exactly
     * that limb's slice.
     */
    public static List<Applied> apply(AttributeMap map, UUID host, AttributeBridge bridge,
                                      List<LimbInstance> limbs, Resolver resolver) {
        if (map == null || host == null || bridge == null) return List.of();
        return rewrite(map, host, bridge.forgeKeys(), GraftMath.aggregate(limbs, bridge),
                GraftMath.operationsFor(limbs, bridge), resolver);
    }

    /**
     * The lower-level write, exposed because a caller that already has its own sums - a surgical preview, a
     * test, an item in a hand - should not have to fake a limb list to use it.
     *
     * @param keys the host attributes to touch; every one of them is cleared when its sum is absent
     */
    public static List<Applied> rewrite(AttributeMap map, UUID host, Collection<String> keys,
                                        Map<String, Double> sums, Map<String, Integer> operations,
                                        Resolver resolver) {
        List<Applied> out = new ArrayList<>();
        for (String key : keys) {
            Attribute attribute = resolver.find(key);
            AttributeInstance instance = attribute == null ? null : map.getInstance(attribute);
            if (instance == null) continue;
            UUID uuid = GraftMath.modifierUuid(host, key);
            instance.removeModifier(uuid);
            double amount = sums.getOrDefault(key, 0.0);
            if (amount == 0.0 || !Double.isFinite(amount)) continue;
            int operation = operations.getOrDefault(key, AttributeDef.ADD_VALUE);
            String name = modifierName(key);
            instance.addTransientModifier(new AttributeModifier(uuid, name, amount,
                    AttributeModifier.Operation.fromValue(operation)));
            out.add(new Applied(key, uuid, name, amount, operation));
        }
        return out;
    }

    /** Used when a body is dropped, a player respawns, or the mod unloads: leave nothing behind. */
    public static int clear(AttributeMap map, UUID host, Collection<String> keys, Resolver resolver) {
        int removed = 0;
        for (String key : keys) {
            Attribute attribute = resolver.find(key);
            AttributeInstance instance = attribute == null ? null : map.getInstance(attribute);
            if (instance == null) continue;
            if (instance.getModifier(GraftMath.modifierUuid(host, key)) != null) {
                instance.removeModifier(GraftMath.modifierUuid(host, key));
                removed++;
            }
        }
        return removed;
    }

    /**
     * Whether a modifier found on an entity belongs to corpunk. The uuid is the test, not the name: a name
     * can be imitated, while this uuid is the one {@link GraftMath#modifierUuid(UUID, String)} produces for
     * this host and attribute, so no other mod's modifier can be deleted by accident.
     */
    public static boolean owns(UUID host, String forgeKey, AttributeModifier modifier) {
        return modifier != null && GraftMath.modifierUuid(host, forgeKey).equals(modifier.getId());
    }

    /** Base, total and every modifier, for {@code /corpunk stats}. */
    public static List<Reading> read(AttributeMap map, UUID host, Collection<String> keys,
                                     Resolver resolver) {
        List<Reading> out = new ArrayList<>(keys.size());
        for (String key : keys) {
            Attribute attribute = resolver.find(key);
            AttributeInstance instance = attribute == null ? null : map.getInstance(attribute);
            if (instance == null) {
                out.add(new Reading(key, false, 0.0, 0.0, List.of()));
                continue;
            }
            List<Modifier> modifiers = new ArrayList<>();
            for (AttributeModifier m : instance.getModifiers()) {
                modifiers.add(new Modifier(m.getId().toString(), m.getName(), m.getAmount(),
                        m.getOperation().toValue(), owns(host, key, m)));
            }
            modifiers.sort((a, b) -> a.name().compareTo(b.name()));
            out.add(new Reading(key, true, instance.getBaseValue(), instance.getValue(), modifiers));
        }
        return out;
    }

    /** {@code corpunk:limb_mass} becomes {@code corpunk:graft:limb_mass}. */
    public static String modifierName(String forgeKey) {
        int at = forgeKey.indexOf(':');
        return MODIFIER_PREFIX + (at < 0 ? forgeKey : forgeKey.substring(at + 1));
    }
}
