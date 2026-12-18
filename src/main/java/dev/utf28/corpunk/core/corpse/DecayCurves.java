package dev.utf28.corpunk.core.corpse;

import dev.utf28.corpunk.core.decay.DecayModel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The closed set of decay curves a ledger row may name. The ledger stores a <b>key</b>, never the curve:
 * writing {@code halfLifeMillis} into the save would make every corpse carry its own copy of a balance
 * change, so re-tuning decay would silently do nothing to the corpses already in the world, and a row whose
 * pack vanished would still rot on a schedule nobody authored.
 *
 * <p>Resolution is by exact string and returns {@code null} for anything unknown - deliberately not a
 * fallback to {@link #ZOMBIE}. A missing curve is a datapack that was removed, and the honest reading of
 * that is "this corpse cannot be priced right now", which {@link DecayLedger#sweepBatch} reports as
 * unpriced. Defaulting it would make an uninstall look like immortality.
 *
 * <p>M2 replaces this table with the {@code limb_shape}-style datapack read; the key vocabulary and the
 * {@code null}-on-unknown contract are the parts callers depend on, so that swap changes no ledger row.
 */
public final class DecayCurves {

    /** The shipped flesh curve: 48 000 ticks (two in-game days) to halve, mummifies at 5% vitality. */
    public static final String ZOMBIE = "corpunk:zombie";

    /** Preserved or mechanical remains; a real row, so the ledger still sweeps and evicts it normally. */
    public static final String IMMORTAL = "corpunk:immortal";

    /** What a fresh corpse is filed under when nothing more specific claims it. */
    public static final String DEFAULT = ZOMBIE;

    private static final Map<String, DecayModel.Params> CURVES = curves();

    private static Map<String, DecayModel.Params> curves() {
        Map<String, DecayModel.Params> out = new LinkedHashMap<>();
        out.put(ZOMBIE, DecayModel.Params.zombieArm());
        out.put(IMMORTAL, DecayModel.Params.immortal());
        return Collections.unmodifiableMap(out);
    }

    private DecayCurves() {
    }

    /** {@code null} for a key this build does not know; callers must treat that as unpriced, not immortal. */
    public static DecayModel.Params resolve(String key) {
        return key == null ? null : CURVES.get(key);
    }

    public static boolean isKnown(String key) {
        return key != null && CURVES.containsKey(key);
    }

    /**
     * The write-side reading of an unknown key: fall back to {@link #DEFAULT}. The opposite of
     * {@link #resolve}, and the asymmetry is the point - at write time there is no row to protect, so
     * refusing the value would lose a death, while a stored row already carries evidence that a pack went
     * away and rewriting it would quietly re-rot every corpse that pack owned.
     */
    public static String keyOrDefault(String key) {
        return isKnown(key) ? key : DEFAULT;
    }

    /** Declaration order, so {@code /corpunk debug} lists the curves the same way every run. */
    public static List<String> keys() {
        return List.copyOf(CURVES.keySet());
    }
}
