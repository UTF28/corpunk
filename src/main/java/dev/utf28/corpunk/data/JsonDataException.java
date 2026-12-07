package dev.utf28.corpunk.data;

/**
 * A data file this build cannot honour, with the exact node that caused it.
 *
 * <p>The pointer is the payload: {@code [CORPUNK-S0004] corpunk:arm_left @ /connectors/0/cell - ...}
 * tells a pack author which line to fix, while "invalid shape" tells them to re-read the whole file.
 * The same rule is why {@code /Slots/1/P} is in the stored-NBT exception too
 * ({@code volume/VolumeNbt}).
 */
public class JsonDataException extends RuntimeException {

    private final String code;
    private final String pointer;

    public JsonDataException(String code, String pointer, String message) {
        super(message);
        this.code = code;
        this.pointer = pointer;
    }

    public String code() {
        return code;
    }

    public String pointer() {
        return pointer;
    }

    public ValidationIssue asIssue(String sourceId) {
        return ValidationIssue.error(code, sourceId, pointer, getMessage());
    }
}
