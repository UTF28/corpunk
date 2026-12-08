package dev.utf28.corpunk.core.limb;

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
        this.id = id;
        this.limbId = limbId;
        this.shapeId = shapeId == null ? limbId.asString() : shapeId;
        this.attributes = attributes == null ? LimbAttributes.EMPTY : attributes;
        this.vitality = clamp01(vitality);
        this.origin = origin == null ? Origin.unknown() : origin;
        this.createdGameTime = createdGameTime;
        this.tags = tags == null ? Set.of() : Set.copyOf(tags);
        this.generation = generation == null ? LimbGeneration.UNIDENTIFIED : generation;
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

    /** 0..1; decays with time since {@code createdGameTime} and drives necrosis. */
    public double vitality() {
        return vitality;
    }

    public Origin origin() {
        return origin;
    }

    public long createdGameTime() {
        return createdGameTime;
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
        return new LimbInstance(id, limbId, shapeId, attributes, v, origin, createdGameTime, tags, generation);
    }

    public LimbInstance withAttribute(String key, double value) {
        return new LimbInstance(id, limbId, shapeId, attributes.with(key, value), vitality, origin,
                createdGameTime, tags, generation);
    }

    public LimbInstance withAttributes(LimbAttributes next) {
        return new LimbInstance(id, limbId, shapeId, next, vitality, origin, createdGameTime, tags, generation);
    }

    public LimbInstance withId(UUID next) {
        return new LimbInstance(next, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags,
                generation);
    }

    public LimbInstance withOrigin(Origin next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, next, createdGameTime, tags, generation);
    }

    public LimbInstance withCreatedGameTime(long next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, origin, next, tags, generation);
    }

    public LimbInstance withGeneration(LimbGeneration next) {
        return new LimbInstance(id, limbId, shapeId, attributes, vitality, origin, createdGameTime, tags, next);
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
