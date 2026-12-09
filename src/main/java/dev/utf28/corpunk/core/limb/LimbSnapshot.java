package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;

import java.nio.ByteBuffer;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The full volume a limb had when it was identified, in bytes.
 *
 * <p><b>Why a snapshot exists at all.</b> Level 2 reads the whole limb, not what is left of it. A limb can
 * be cut into pieces after level 1, and the second pass must still see nerves and vessels that ran through
 * tissue that is now gone; without a filed copy, "identify the rest" would quietly describe a third of a
 * limb and call it the limb.
 *
 * <p><b>What is in it and what is not.</b> Cells and the anchor - the volume, which is what level 2 needs.
 * Connectors are deliberately absent: a snapshot answers "what did this limb occupy", and a limb rebuilt
 * from one is a record rather than something a player can place. Re-attaching pins would make a snapshot
 * look placeable and invite a caller to put a derived record into a grid.
 *
 * <p>Game-free so the round trip is testable without a game.
 */
public final class LimbSnapshot {

    private static final int MAGIC = 0x43504C4B; // "CPLK"
    private static final int VERSION = 1;
    /** magic, format, pitch, anchor x/y/z, cell count. */
    private static final int HEADER = 7 * 4;

    private LimbSnapshot() {
    }

    public static byte[] write(LimbShape shape) {
        if (shape == null) throw new IllegalArgumentException("cannot snapshot a limb with no shape");
        Set<Voxel> cells = shape.cells();
        ByteBuffer buf = ByteBuffer.allocate(HEADER + cells.size() * 12);
        buf.putInt(MAGIC);
        buf.putInt(VERSION);
        buf.putInt(shape.voxelsPerBlock());
        buf.putInt(shape.anchor().x());
        buf.putInt(shape.anchor().y());
        buf.putInt(shape.anchor().z());
        buf.putInt(cells.size());
        for (Voxel v : cells) {
            buf.putInt(v.x());
            buf.putInt(v.y());
            buf.putInt(v.z());
        }
        return buf.array();
    }

    /**
     * @param id the shape id to give the result; a snapshot carries no id because the same volume may be
     *           reached from two limbs that were damaged the same way
     * @throws IllegalArgumentException when the bytes are not a snapshot this build wrote - a truncated or
     *                                  foreign blob must fail loudly rather than rebuild a smaller limb
     */
    public static LimbShape read(byte[] bytes, String id) {
        if (bytes == null || bytes.length < HEADER) {
            throw new IllegalArgumentException("snapshot is missing or truncated");
        }
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        if (buf.getInt() != MAGIC) throw new IllegalArgumentException("not a limb snapshot");
        int version = buf.getInt();
        if (version > VERSION) {
            throw new IllegalArgumentException("snapshot format " + version + " is newer than this build reads");
        }
        int voxelsPerBlock = buf.getInt();
        Voxel anchor = new Voxel(buf.getInt(), buf.getInt(), buf.getInt());
        int count = buf.getInt();
        if (count < 1) throw new IllegalArgumentException("snapshot holds no cells");
        if (bytes.length != HEADER + count * 12) {
            throw new IllegalArgumentException("snapshot declares " + count + " cells but carries "
                    + (bytes.length - HEADER) + " bytes of them");
        }
        Set<Voxel> cells = new LinkedHashSet<>(count * 2);
        for (int i = 0; i < count; i++) {
            cells.add(new Voxel(buf.getInt(), buf.getInt(), buf.getInt()));
        }
        return LimbShape.of(id, cells, anchor, java.util.List.of(), voxelsPerBlock, Set.of(), java.util.List.of());
    }
}
