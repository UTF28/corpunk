package dev.utf28.corpunk.core.net;

/**
 * The discriminant space of the corpunk channel: every message that may ever cross it, with the id it will
 * use and the side that sends it. Nothing here knows about {@code SimpleChannel} - the enum is the
 * <b>declaration</b>, and {@code net/CorpunkChannel} is the <b>wiring</b> - so the id table is assertable in
 * the offline test layer, where a reused or gapped id is a one-line failure instead of a packet that silently
 * decodes as something else on a peer two builds away.
 *
 * <p><b>Why ids are frozen here rather than handed out by registration order.</b> A {@code SimpleChannel}
 * keys messages by an int, and that int is the only thing both sides must agree on. If it came from a counter,
 * adding a message in the middle of the list would shift every later id and a mixed-version pair would
 * interpret, say, a rotate intent as a graft - the worst possible failure, because it mutates the world
 * rather than failing to render it. Listing the ids explicitly makes that class of mistake a diff a reviewer
 * sees.
 *
 * <p><b>Why one id space for both directions.</b> {@code SimpleChannel} already keys per direction, so C2S
 * and S2C ids cannot collide in the codec; keeping them in a single numbering anyway means {@link #byId(int)}
 * is total, which is what a log line and the debug probe need. The cost is that ids are scarce; the benefit is
 * that {@code /corpunk debug net} can print one table.
 */
public enum WireKind {

    /** Client says "my mirror is at revision N or I have none"; server answers with a full snapshot. */
    C2S_REQUEST_SNAPSHOT(1, Side.C2S),
    /** The ten intent messages. They are declared before their codecs exist so the id space is settled. */
    C2S_PLACE(2, Side.C2S),
    C2S_REMOVE(3, Side.C2S),
    C2S_ROTATE(4, Side.C2S),
    C2S_MOVE(5, Side.C2S),
    C2S_AUTO_PACK(6, Side.C2S),
    C2S_CHANGE_LAYER(7, Side.C2S),
    C2S_GRAFT(8, Side.C2S),
    C2S_EXTRACT(9, Side.C2S),

    /** One host's limb document; wraps {@code S2CLimbState.toNbt()} rather than inventing a second format. */
    S2C_LIMB_STATE(10, Side.S2C),
    /** A whole {@code corpunk_volume} document plus the revision it was taken at. */
    S2C_VOLUME_SNAPSHOT(11, Side.S2C),
    /** "Your last intent was refused", with the {@code Nxxxx} code the server already produced. */
    S2C_VOLUME_ERROR(12, Side.S2C),
    /** String keys only: attribute ids, limb ids, curve keys. Never a numeric registry id. */
    S2C_DATA_SYNC(13, Side.S2C),
    /** What a scan of an entity found, for the identify flow. */
    S2C_IDENTIFY(14, Side.S2C),

    /**
     * Re-decide the whole layout, placed limbs included; a second one supersedes the first.
     *
     * <p>Declared last rather than beside the other intents because it was added after the S2C block was
     * already on the wire: taking id 10 would have shifted five live discriminants, which is the one
     * mistake this table exists to make impossible. Declaration order is id order for the same reason.
     */
    C2S_TIDY(15, Side.C2S);

    /** Which side is allowed to send a kind; a peer that sends the other way is dropped, not trusted. */
    public enum Side {
        C2S, S2C;

        public boolean fromClient() {
            return this == C2S;
        }
    }

    /** Highest declared id; also the size of the id space, since the ids are contiguous from 1. */
    public static final int MAX_ID = 15;

    private final int id;
    private final Side side;

    WireKind(int id, Side side) {
        this.id = id;
        this.side = side;
    }

    public int id() {
        return id;
    }

    public Side side() {
        return side;
    }

    /** The name used in logs and in {@code /corpunk debug net}; {@link #name()} on purpose, so a rename is a
     *  visible contract change rather than an accident of formatting. */
    public String label() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * @return the kind with that discriminant, or {@code null} for an id this build does not know. Null rather
     *         than an exception because the callers are a log line and a receive path that must degrade to
     *         "ignored" - a malformed packet must never be able to end a session.
     */
    public static WireKind byId(int id) {
        if (id < 1 || id > MAX_ID) return null;
        for (WireKind kind : values()) {
            if (kind.id == id) return kind;
        }
        return null;
    }
}
