package dev.utf28.corpunk.data;

/**
 * Numeric half of every validation code; the letter comes from the family the loader belongs to, so
 * {@code MISSING} in anatomy is {@code A0001} and in a shape is {@code S0001}. One number means one
 * kind of mistake everywhere, which is what makes {@code /corpunk debug issues --code=S0004} useful.
 *
 * <p>Codes are append-only: a released number keeps its meaning even after the field that produced it
 * is gone, because pack authors and CI keep old logs.
 */
public final class JsonCodes {

    /** The file is not readable JSON at all. */
    public static final String MALFORMED = "0000";
    /** A field the format requires is absent. */
    public static final String MISSING = "0001";
    /** {@code schema_version} is newer than this build understands. */
    public static final String NEWER_SCHEMA = "0002";
    /** The value is present but not the JSON type the field needs. */
    public static final String WRONG_TYPE = "0003";
    /** Right type, unacceptable value: a non-positive size, an edge over the limit, a bad index. */
    public static final String OUT_OF_RANGE = "0004";
    /** Declared twice where once is required. */
    public static final String DUPLICATE = "0005";
    /** An unrecognised token: enum name, layer character, derive source, object key. */
    public static final String UNKNOWN_TOKEN = "0006";
    /** Cells are not face-connected, so the limb would fall apart. */
    public static final String NOT_CONTIGUOUS = "0007";
    /** Geometry resolved to zero cells. */
    public static final String EMPTY_GEOMETRY = "0008";
    /** References an id that is not registered, e.g. a shape no pack provides. */
    public static final String UNKNOWN_REFERENCE = "0009";
    /** A {@code fallback} chain that returns to itself. */
    public static final String CYCLE = "0010";
    /** Two files declare the same id; the later one won. */
    public static final String OVERRIDDEN = "0011";
    /** A value was clamped or defaulted rather than rejected, so the file loaded with a compromise. */
    public static final String CLAMPED = "0012";
    /** A shape offered by code was refused, or lost the id to a file that declares it too. */
    public static final String CONTRIBUTION = "0013";

    /** The code reported when Gson itself throws on a file: nothing more specific is known. */
    public static final String PARSE_FAILED = MALFORMED;

    private JsonCodes() {
    }
}
