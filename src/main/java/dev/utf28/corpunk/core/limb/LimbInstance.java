package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.decay.DecayModel;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * One physical limb, as an immutable value. Everything that "changes" a limb returns a copy, which
 * is what lets the item stack be the single authority: the grid stores the instance, not a handle
 * into a mutable object.
 *
 * <p>Identity is a caller-supplied uuid. Deterministic derivation from
 * {@code (host, forge attribute key)} happens in {@code core.attr.GraftMath}, never here, so the
 * same limb can be moved between bags without dragging a stale modifier id along.
 */
public final class LimbInstance {

    private final UUID id;
    private final LimbId limbId;
    private final String shapeId;
    private final LimbAttributes attributes;
    private final double vitality;
    private final Origin origin;
    private final long createdGameTime;
    private final Set<String> tags;
    private final LimbGeneration generation;
    private final long settledAtMillis;

    public LimbInstance(UUID id, LimbId limbId, String shapeId, LimbAttributes attributes, double vitality,
                        Origin origin, long createdGameTime, Set<String> tags) {
        this(id, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags,
                LimbGeneration.UNIDENTIFIED);
    }

    /**
     * As the eight-argument form, plus what identification found.
     *
     * <p>The overload rather than a changed signature is deliberate: every existing construction site -
     * harvest, {@code /corpunk give}, the NBT reader - keeps producing an unidentified limb, which is
     * the state that writes nothing extra to storage.
     */
    public LimbInstance(UUID id, LimbId limbId, String shapeId, LimbAttributes attributes, double vitality,
                        Origin origin, long createdGameTime, Set<String> tags, LimbGeneration generation) {
        this(id, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags, generation, 0L);
    }

    /**
     * As the nine-argument form, plus the wall-clock instant {@code vitality} was last settled at.
     *
     * <p>Zero means "never settled", which is what every limb written before real-time decay existed
     * carries, and what a freshly harvested one carries until something reads it. It is not a stamp that
     * can legitimately occur - the epoch is not a moment a server settled anything - so the two cases
     * cannot be confused.
     */
    public LimbInstance(UUID id, LimbId limbId, String shapeId, LimbAttributes attributes, double vitality,
                        Origin origin, long createdGameTime, Set<String> tags, LimbGeneration generation,
                        long settledAtMillis) {
        this.id = id;
        this.limbId = limbId;
        this.shapeId = shapeId == null ? limbId.asString() : shapeId;
        this.attributes = attributes == null ? LimbAttributes.EMPTY : attributes;
        this.vitality = clamp01(vitality);
        this.origin = origin == null ? Origin.unknown() : origin;
        this.createdGameTime = createdGameTime;
        this.tags = tags == null ? Set.of() : Set.copyOf(tags);
        this.generation = generation == null ? LimbGeneration.UNIDENTIFIED : generation;
        this.settledAtMillis = Math.max(0L, settledAtMillis);
    }

    public static LimbInstance of(LimbId limbId, String shapeId, LimbAttributes attributes, Set<String> tags) {
        return new LimbInstance(UUID.randomUUID(), limbId, shapeId, attributes, 1.0,
                Origin.unknown(), 0L, tags);
    }

    /**
     * Stable identity for limbs produced by the same harvest: re-identifying a corpse twice must not
     * duplicate its attribute contribution.
     */
    public static UUID deterministicId(String namespace, List<String> components) {
        StringBuilder sb = new StringBuilder(namespace);
        for (String c : components) sb.append('|').append(c == null ? "" : c.toLowerCase(Locale.ROOT));
        return UUID.nameUUIDFromBytes(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) return 0.0;
        return Math.max(0.0, Math.min(1.0, v));
    }

    public UUID id() {
        return id;
    }

    public LimbId limbId() {
        return limbId;
    }

    /** Which {@code limb_shape} entry describes the volume this limb occupies. */
    public String shapeId() {
        return shapeId;
    }

    public LimbAttributes attributes() {
        return attributes;
    }

    /** 0..1, as of {@link #settledAtMillis()}; drives necrosis and every attribute it scales. */
    public double vitality() {
        return vitality;
    }

    public Origin origin() {
        return origin;
    }

    public long createdGameTime() {
        return createdGameTime;
    }

    /**
     * Wall-clock milliseconds {@link #vitality()} was last settled at, or {@code 0} when nothing has
     * settled it yet. Read it as "this number was true at that moment", never as an age.
     */
    public long settledAtMillis() {
        return settledAtMillis;
    }

    public Set<String> tags() {
        return tags;
    }

    /** What identification found; {@link LimbGeneration#UNIDENTIFIED} for every limb that never was. */
    public LimbGeneration generation() {
        return generation;
    }

    public boolean hasTag(String tag) {
        return tags.contains(tag);
    }

    public LimbInstance withVitality(double v) {
        return new LimbInstance(id, limbId, shapeId, attributes, v, origin, createdGameTime, tags, generation,
                settledAtMillis);
    }

    public LimbInstance withSettledAt(long next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags,
                generation, next);
    }

    public LimbInstance withAttribute(String key, double value) {
        return new LimbInstance(id, limbId, shapeId, attributes.with(key, value), vitality, origin,
                createdGameTime, tags, generation, settledAtMillis);
    }

    public LimbInstance withAttributes(LimbAttributes next) {
        return new LimbInstance(id, limbId, shapeId, next, vitality, origin, createdGameTime, tags, generation,
                settledAtMillis);
    }

    public LimbInstance withId(UUID next) {
        return new LimbInstance(next, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags,
                generation, settledAtMillis);
    }

    public LimbInstance withOrigin(Origin next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, next, createdGameTime, tags,
                generation, settledAtMillis);
    }

    public LimbInstance withCreatedGameTime(long next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, origin, next, tags, generation,
                settledAtMillis);
    }

    public LimbInstance withGeneration(LimbGeneration next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags, next,
                settledAtMillis);
    }

    /**
     * Advance this limb to {@code nowMillis}. Three cases, and the third is the one that makes reading a
     * limb twice safe:
     *
     * <ul>
     *   <li><b>Never settled.</b> The baseline is established at {@code nowMillis} and the stored vitality
     *       stands. A limb written before real-time decay existed cannot say how long it has been rotting,
     *       and guessing would hand a player meat they did not earn - or take meat they did.</li>
     *   <li><b>Clock behind the baseline.</b> Nothing moves. Settling would either re-charge a span already
     *       paid for or, if the baseline were dragged back with the clock, charge it a second time when the
     *       clock catches up.</li>
     *   <li><b>Time passed.</b> The span is charged once and the baseline moves forward, so settling again
     *       at the same instant charges nothing.</li>
     * </ul>
     *
     * @param params the resolved curve; {@code null} leaves the limb alone rather than inventing a decay
     */
    public LimbInstance settle(long nowMillis, DecayModel.Params params) {
        return settle(nowMillis, params, false);
    }

    public LimbInstance settle(long nowMillis, DecayModel.Params params, boolean grafted) {
        if (params == null) return this;
        if (settledAtMillis <= 0L) return withSettledAt(nowMillis);
        long elapsed = nowMillis - settledAtMillis;
        if (elapsed <= 0L) return this;
        return new LimbInstance(id, limbId, shapeId, attributes,
                DecayModel.vitalityAt(vitality, elapsed, params, grafted), origin, createdGameTime, tags,
                generation, nowMillis);
    }

    /**
     * Composite score shown in tooltips and used for grafting preference: attributes weighted by how
     * alive the meat is. Pure function, so two clients always agree.
     */
    public double quality() {
        double sum = 0.0;
        for (Double v : attributes.asMap().values()) sum += Math.max(0.0, v);
        return sum * vitality;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LimbInstance other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Limb[" + limbId + " vit=" + String.format(Locale.ROOT, "%.2f", vitality) + "]";
    }
}
