package dev.utf28.corpunk.data;

/**
 * A machine-readable data problem. Codes are stable and never recycled: resource-pack authors see
 * {@code [CORPUNK-A0009]} in chat and can look it up, and CI can fail a pack on a specific code.
 *
 * <p>A range per source: {@code A} anatomy, {@code S} limb shape, {@code L} limb definition,
 * {@code T} attribute mapping, {@code R} registry consistency, {@code N} stored save data.
 */
public record ValidationIssue(String code, Severity severity, String sourceId, String pointer, String message) {

    public enum Severity {
        /** The file was skipped; other files still loaded. */
        ERROR,
        /** The file loaded with a compromise, e.g. a clamped grid edge. */
        WARN,
        /** Informational, shown only under {@code /corpunk debug}. */
        INFO
    }

    public static ValidationIssue error(String code, String sourceId, String pointer, String message) {
        return new ValidationIssue(code, Severity.ERROR, sourceId, pointer, message);
    }

    public static ValidationIssue warn(String code, String sourceId, String pointer, String message) {
        return new ValidationIssue(code, Severity.WARN, sourceId, pointer, message);
    }

    /** What the player sees in chat: {@code [CORPUNK-A0009] corpunk:zombie parts[0].limb ...}. */
    public String formatted() {
        StringBuilder sb = new StringBuilder("[CORPUNK-").append(code).append("] ");
        if (sourceId != null) sb.append(sourceId);
        if (pointer != null && !pointer.isBlank()) sb.append(" @ ").append(pointer);
        sb.append(" - ").append(message);
        return sb.toString();
    }

    public boolean blocks() {
        return severity == Severity.ERROR;
    }
}
