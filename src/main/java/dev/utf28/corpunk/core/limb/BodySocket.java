package dev.utf28.corpunk.core.limb;

import java.util.Locale;

/**
 * Where on a host a limb attaches. A record rather than an enum so datapacks can invent sockets
 * (a modded dragon's wing) without a code change, while the common ones stay typed constants.
 */
public record BodySocket(String id) implements Comparable<BodySocket> {

    public static final BodySocket HEAD = of("head");
    public static final BodySocket TORSO = of("torso");
    public static final BodySocket ARM_L = of("arm_l");
    public static final BodySocket ARM_R = of("arm_r");
    public static final BodySocket LEG_L = of("leg_l");
    public static final BodySocket LEG_R = of("leg_r");
    public static final BodySocket HAND_L = of("hand_l");
    public static final BodySocket HAND_R = of("hand_r");
    public static final BodySocket FOOT_L = of("foot_l");
    public static final BodySocket FOOT_R = of("foot_r");
    public static final BodySocket CORE = of("core");

    public BodySocket {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("socket id required");
        id = id.trim().toLowerCase(Locale.ROOT);
    }

    public static BodySocket of(String id) {
        return new BodySocket(id);
    }

    @Override
    public String toString() {
        return id;
    }

    @Override
    public int compareTo(BodySocket o) {
        return id.compareTo(o.id);
    }
}
