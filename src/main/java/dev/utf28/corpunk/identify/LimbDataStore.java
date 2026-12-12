package dev.utf28.corpunk.identify;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.limb.LimbDataCache;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.item.LimbItem;
import dev.utf28.corpunk.util.LimbNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Where an identified limb's snapshot lives: memory until something asks for it to be written, then the
 * limb's own item stack or the world.
 *
 * <p><b>The cache is not the truth.</b> {@link LimbDataCache} holds blobs keyed by the snapshot uuid that
 * {@code LimbGeneration} already carries; flushing empties it and loses nothing but the work of writing it
 * again. That is what makes the thresholds safe to hit and what makes "we lost it on a crash" a
 * performance problem rather than a data-loss one.
 *
 * <p><b>Two destinations, one decision.</b> A blob small enough for a stack goes into the limb item's tag,
 * so the limb carries its own history between worlds. A blob past {@link LimbDataCache#MAX_LIMB_BYTES} -
 * or a pack past {@link LimbDataCache#MAX_PACK_BYTES} - goes to the world's {@code SavedData} instead and
 * the item keeps only the uuid, because an item stack has to stay small enough to be copied into every
 * inventory sync.
 *
 * <p>The flush walks the online inventories rather than remembering a stack: an {@code ItemStack} is a
 * value, and the limb the identification was performed on may have been dropped, traded or moved since. A
 * blob whose limb cannot be found stays resident and is written the next time it is seen.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LimbDataStore {

    private static final LimbDataCache CACHE = new LimbDataCache();

    private LimbDataStore() {
    }

    /** Files a blob. Nothing is written to disk here; {@link #flush()} and the events below do that. */
    public static void file(UUID key, byte[] blob) {
        if (key == null || blob == null) return;
        CACHE.put(key, blob);
        if (CACHE.shouldFlush()) flush();
    }

    public static int residentCount() {
        return CACHE.size();
    }

    public static long residentBytes() {
        return CACHE.bytes();
    }

    /** The blob a snapshot key names, wherever it currently lives. */
    @Nullable
    public static byte[] find(MinecraftServer server, UUID key) {
        if (key == null) return null;
        byte[] resident = CACHE.get(key);
        if (resident != null) return resident;
        for (ItemStack stack : limbStacks(server)) {
            LimbInstance limb = LimbItem.ofStack(stack);
            if (limb != null && limb.generation().isIdentified()
                    && key.equals(limb.generation().snapshotKey())) {
                byte[] inline = LimbNbt.readSnapshot(stack.getTag());
                if (inline != null) return inline;
            }
        }
        return worldStore(server).get(key);
    }

    /**
     * Re-files the inline snapshot a stack tag is about to lose.
     *
     * <p>An inline blob sits beside {@code corpunk_limb} rather than inside the limb document, so the moment
     * a stack becomes a {@link LimbInstance} - which is exactly what the pile slots do - the blob has nowhere
     * to go and would simply stop existing. Call this before such a conversion: the blob is filed under the
     * key the generation already carries, so {@link #find} keeps answering for a limb that is inside a bag
     * rather than in a hand.
     *
     * <p>The tag itself is left alone. The stack may still be on screen, and a second copy costs bytes rather
     * than correctness because {@link #find} reads the stack first.
     *
     * <p>Server thread only: the menu calls it from {@code writeBackTo}, which is gated on the editor being a
     * {@code ServerPlayer}. With no server there is no world to write into, so the blob stays resident and the
     * next flush files it.
     */
    public static void absorb(@Nullable CompoundTag stackTag) {
        byte[] blob = LimbNbt.readSnapshot(stackTag);
        if (blob == null) return;
        LimbInstance limb = LimbNbt.unwrap(stackTag);
        if (limb == null || !limb.generation().isIdentified()) return;
        UUID key = limb.generation().snapshotKey();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            CACHE.put(key, blob);
            return;
        }
        worldStore(server).put(key, blob);
    }

    /**
     * Writes everything resident. Called on a threshold, on a world save and on server stop; safe to call
     * when there is nothing to write.
     */
    public static void flush() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (CACHE.isEmpty()) return;
        List<LimbDataCache.Entry> drained = CACHE.drain();
        if (server == null) {
            // No server to write into: put them back rather than dropping a snapshot on the floor.
            for (LimbDataCache.Entry entry : drained) {
                CACHE.put(entry.key(), entry.payload());
            }
            return;
        }
        List<ItemStack> stacks = limbStacks(server);
        long packBytes = 0;
        for (LimbDataCache.Entry entry : drained) {
            packBytes += entry.bytes();
        }
        SnapshotStore world = worldStore(server);
        for (LimbDataCache.Entry entry : drained) {
            ItemStack target = stackFor(stacks, entry.key());
            if (target != null && LimbDataCache.tierFor(entry.bytes(), packBytes)
                    == LimbDataCache.Tier.INLINE) {
                LimbNbt.writeSnapshot(target.getOrCreateTag(), entry.payload());
            } else {
                world.put(entry.key(), entry.payload());
                if (target == null) {
                    // A limb sitting in a bag is not an inventory stack, so "nothing to carry it" is an
                    // ordinary destination rather than the size failure the warning below is about.
                    CP.log().debug("corpunk snapshot {} is not on any online limb stack; it is stored "
                            + "in the world", entry.key());
                } else {
                    CompoundTag tag = target.getTag();
                    if (tag != null) tag.remove(LimbNbt.KEY_BLOB);
                    CP.log().warn("corpunk snapshot {} is {} bytes, which an item stack cannot carry; it is "
                            + "stored in the world and the limb keeps only its uuid", entry.key(), entry.bytes());
                }
            }
        }
        world.setDirty();
        CP.log().debug("corpunk flushed {} snapshot blob(s), {} resident", drained.size(), CACHE.size());
    }

    @SubscribeEvent
    public static void onLevelSave(LevelEvent.Save event) {
        flush();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        flush();
    }

    /** Every limb stack an online player is carrying, including the off hand. */
    private static List<ItemStack> limbStacks(@Nullable MinecraftServer server) {
        List<ItemStack> out = new ArrayList<>();
        if (server == null) return out;
        for (var player : server.getPlayerList().getPlayers()) {
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.getItem() instanceof LimbItem) out.add(stack);
            }
            if (player.getOffhandItem().getItem() instanceof LimbItem) out.add(player.getOffhandItem());
        }
        return out;
    }

    @Nullable
    private static ItemStack stackFor(List<ItemStack> stacks, UUID key) {
        for (ItemStack stack : stacks) {
            LimbInstance limb = LimbItem.ofStack(stack);
            if (limb != null && limb.generation().isIdentified()
                    && key.equals(limb.generation().snapshotKey())) {
                return stack;
            }
        }
        return null;
    }

    private static SnapshotStore worldStore(@Nullable MinecraftServer server) {
        ServerLevel level = server == null ? null : server.overworld();
        if (level == null) return new SnapshotStore();
        return level.getDataStorage().computeIfAbsent(SnapshotStore::load, SnapshotStore::new,
                SnapshotStore.NAME);
    }

    /** The blobs an item stack could not carry, keyed by snapshot uuid. */
    private static final class SnapshotStore extends SavedData {

        static final String NAME = "corpunk_snapshots";
        private static final String F_KEYS = "K";
        private static final String F_BLOBS = "B";

        private final Map<UUID, byte[]> blobs = new LinkedHashMap<>();

        byte[] get(UUID key) {
            byte[] blob = blobs.get(key);
            return blob == null ? null : blob.clone();
        }

        void put(UUID key, byte[] blob) {
            blobs.put(key, blob);
            setDirty();
        }

        static SnapshotStore load(CompoundTag tag) {
            SnapshotStore store = new SnapshotStore();
            ListTag keys = tag.getList(F_KEYS, Tag.TAG_INT_ARRAY);
            ListTag values = tag.getList(F_BLOBS, Tag.TAG_BYTE_ARRAY);
            for (int i = 0; i < Math.min(keys.size(), values.size()); i++) {
                Tag keyTag = keys.get(i);
                Tag blobTag = values.get(i);
                if (!(keyTag instanceof net.minecraft.nbt.IntArrayTag raw)
                        || !(blobTag instanceof net.minecraft.nbt.ByteArrayTag blob)) {
                    continue;
                }
                int[] parts = raw.getAsIntArray();
                if (parts.length != 4) continue;
                store.blobs.put(new UUID(
                        (long) parts[0] << 32 | (parts[1] & 0xFFFFFFFFL),
                        (long) parts[2] << 32 | (parts[3] & 0xFFFFFFFFL)), blob.getAsByteArray());
            }
            return store;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag keys = new ListTag();
            ListTag values = new ListTag();
            for (Map.Entry<UUID, byte[]> entry : blobs.entrySet()) {
                UUID key = entry.getKey();
                keys.add(new net.minecraft.nbt.IntArrayTag(new int[]{
                        (int) (key.getMostSignificantBits() >>> 32), (int) key.getMostSignificantBits(),
                        (int) (key.getLeastSignificantBits() >>> 32), (int) key.getLeastSignificantBits()}));
                values.add(new net.minecraft.nbt.ByteArrayTag(entry.getValue()));
            }
            tag.put(F_KEYS, keys);
            tag.put(F_BLOBS, values);
            return tag;
        }
    }
}
