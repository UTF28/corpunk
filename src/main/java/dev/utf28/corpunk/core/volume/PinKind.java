package dev.utf28.corpunk.core.volume;

/** Connector gender. {@code NEUTRAL} never blocks a match but never completes one either. */
public enum PinKind {
    MALE,
    FEMALE,
    NEUTRAL;

    public PinKind other() {
        return switch (this) {
            case MALE -> FEMALE;
            case FEMALE -> MALE;
            case NEUTRAL -> NEUTRAL;
        };
    }

    public static PinKind parse(String s) {
        return valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
    }
}
