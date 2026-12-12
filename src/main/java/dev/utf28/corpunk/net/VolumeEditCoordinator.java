package dev.utf28.corpunk.net;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.net.EditQueue;
import dev.utf28.corpunk.core.net.EditQueue.IntentKind;
import dev.utf28.corpunk.core.net.EditQueue.Verdict;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.PlacementCheck;
import dev.utf28.corpunk.volume.VolumeAutoPack;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.volume.IVolumeContainer;
import dev.utf28.corpunk.volume.VolumeCaps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import dev.utf28.corpunk.CP;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Where a volume edit actually happens: intent in, one snapshot out. The queue rule lives in
 * {@link EditQueue} (pure, unit-tested); this class is only the part that needs a player, a stack and a
 * grid.
 *
 * <p>Two decisions are load-bearing:
 *
 * <p><b>The client is never trusted with the outcome.</b> Every accepted intent is re-checked against the
 * live grid before it is applied - {@link IVolumeContainer#check} first, the mutation second - so the error
 * a player sees carries the server's {@code PlacementStatus}, not the client's guess about whether the cell
 * was free. A client that skips its own preview still cannot corrupt anything; it just gets told.
 *
 * <p><b>Revision is validated on arrival, not on apply.</b> A packet carries the grid revision the player
 * was looking at. If the grid has moved on - a second player editing the same bag - the intent is refused
 * immediately with {@code STALE_REVISION} and the client is pushed the true snapshot, instead of the queue
 * applying an edit that was sensible against a grid nobody can see any more. Merging cannot fix that race:
 * merging assumes the newest absolute intent supersedes the older one, which is only true while both were
 * computed against the same world.
 *
 * <p>{@link IntentKind#LAYER} is stored on the slot and never applied to the container: the slice layer is
 * which cross-section the menu is drawing, and the server only needs to remember it so the next place lands
 * at the depth the player is looking at.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class VolumeEditCoordinator {

    /**
     * One edit as the wire describes it. Kept here, rather than inside {@code EditQueue}, so the queue stays
     * a rule about ordering and never has to know what a voxel is.
     */
    public record Request(IntentKind kind, String subject, int x, int y, int z, int orientation, int axis,
                          int layer, int expectedRevision) {
    }

    /** One editor's state for one container: the queue, the payloads behind it, and the remembered layer. */
    private static final class Slot {
        final UUID editor;
        final String storageKey;
        final EditQueue queue = new EditQueue();
        final Map<Integer, Request> payloads = new LinkedHashMap<>();
        int layer;

        Slot(UUID editor, String storageKey) {
            this.editor = editor;
            this.storageKey = storageKey;
        }
    }

    private static final Map<String, Slot> SLOTS = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong TICK =
            new java.util.concurrent.atomic.AtomicLong();

    /** Edits that were refused before they ever reached a container, for {@code /corpunk debug net}. */
    private static final java.util.concurrent.atomic.AtomicLong REFUSED =
            new java.util.concurrent.atomic.AtomicLong();
    /** Edits the container itself rejected (overlap, bounds, read-only). */
    private static final java.util.concurrent.atomic.AtomicLong REJECTED_BY_RULE =
            new java.util.concurrent.atomic.AtomicLong();

    private VolumeEditCoordinator() {
    }

    // ---------------------------------------------------------------- intake

    /**
     * Called from every C2S edit packet's {@code handle}. Direction-gated, because a mod that could inject
     * these messages would otherwise be able to edit any bag in the game.
     */
    static void receive(Request request, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.setPacketHandled(true);
        if (request == null || context.getDirection() != NetworkDirection.PLAY_TO_SERVER) return;
        ServerPlayer sender = context.getSender();
        if (sender == null) return;
        context.enqueueWork(() -> offer(sender, request));
    }

    private static void offer(ServerPlayer player, Request request) {
        IVolumeContainer container = heldContainer(player);
        if (container == null) {
            refuse(player, request, "NO_TARGET");
            return;
        }
        int gridRevision = container.grid().revision();
        if (request.expectedRevision() >= 0 && request.expectedRevision() != gridRevision) {
            // Push the truth instead of arguing: the client's next edit will be against this revision.
            pushError(player, container, "STALE_REVISION", request.subject());
            refuse(player, request, "STALE_REVISION");
            return;
        }
        Slot slot = slotFor(player, container.storageKey());
        Verdict verdict = slot.queue.offer(request.kind(), request.subject(), TICK.get());
        if (verdict.rejected()) {
            slot.queue.pending();
            pushError(player, container, verdict.name(), request.subject());
            refuse(player, request, verdict.name());
            CP.log().warn("corpunk edit dropped: {}",
                    EditQueue.describe(verdict, request.kind(), request.subject(), slot.queue));
            return;
        }
        int seq = tailSeq(slot);
        slot.payloads.put(seq, request);
        if (request.kind() == IntentKind.LAYER) slot.layer = request.layer();
        prune(slot);
    }

    /**
     * The entry this offer just produced or collapsed into. Both accepted and merged offers end up as the
     * tail, which is exactly why {@code EditQueue} only ever merges with the tail.
     */
    private static int tailSeq(Slot slot) {
        List<EditQueue.Entry> pending = slot.queue.pending();
        return pending.isEmpty() ? -1 : pending.get(pending.size() - 1).seq();
    }

    /** Payloads outlive their entries when an entry is merged away, and a stale payload must never be applied. */
    private static void prune(Slot slot) {
        List<EditQueue.Entry> pending = slot.queue.pending();
        if (slot.payloads.size() == pending.size()) return;
        for (Iterator<Integer> it = slot.payloads.keySet().iterator(); it.hasNext(); ) {
            int seq = it.next();
            boolean alive = false;
            for (EditQueue.Entry entry : pending) {
                if (entry.seq() == seq) {
                    alive = true;
                    break;
                }
            }
            if (!alive) it.remove();
        }
    }

    private static void refuse(ServerPlayer player, Request request, String code) {
        REFUSED.incrementAndGet();
        CP.log().debug("corpunk edit refused {} {} for {}", code, request.kind(), request.subject());
    }

    // ---------------------------------------------------------------- flush

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SLOTS.isEmpty()) return;
        long tick = TICK.incrementAndGet();
        for (Slot slot : SLOTS.values()) {
            List<EditQueue.Entry> due = slot.queue.drain(tick);
            if (!due.isEmpty()) flush(slot, due);
        }
        if (SLOTS.isEmpty()) return;
        TICK.set(tick);
    }

    /** A logged-out editor's queue must not survive them: it holds a {@code ServerPlayer}. */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SLOTS.keySet().removeIf(key -> key.startsWith(id.toString() + "|"));
    }

    private static void flush(Slot slot, List<EditQueue.Entry> entries) {
        ServerPlayer player = playerOf(slot);
        if (player == null) {
            SLOTS.remove(slot.editor + "|" + slot.storageKey);
            return;
        }
        IVolumeContainer container = heldContainer(player);
        if (container == null || !container.storageKey().equals(slot.storageKey)) {
            slot.queue.clear();
            slot.payloads.clear();
            return;
        }
        int applied = 0;
        String failureCode = null;
        String failureSubject = "";
        for (EditQueue.Entry entry : entries) {
            Request request = slot.payloads.get(entry.seq());
            if (request == null) continue;
            if (request.kind() == IntentKind.LAYER) {
                applied++;
                continue;
            }
            String code = applyOne(container, request);
            if (code == null) applied++;
            else if (failureCode == null) {
                failureCode = code;
                failureSubject = request.subject();
                REJECTED_BY_RULE.incrementAndGet();
            }
        }
        slot.payloads.clear();
        if (applied > 0) pushSnapshot(player, container);
        if (failureCode != null) pushError(player, container, failureCode, failureSubject);
    }

    /**
     * @return {@code null} when the edit landed, otherwise the reason it did not, in the server's own words
     */
    private static String applyOne(IVolumeContainer container, Request request) {
        switch (request.kind()) {
            case PLACE: {
                LimbInstance limb = looseOf(container, request.subject());
                if (limb == null) return "UNKNOWN_LIMB";
                LimbShape shape = container.shapeOf(limb);
                if (shape == null) return "UNKNOWN_SHAPE";
                PlacementCheck check = container.check(shape, pos(request), orientation(request),
                        limb.id().toString(), CellTrait.EDITABLE);
                if (!check.allowed()) return check.status().name();
                return container.place(limb, pos(request), orientation(request)) ? null : "PLACEMENT_FAILED";
            }
            case MOVE: {
                PlacementCheck check = container.check(shapeOf(container, request.subject()),
                        pos(request), orientation(request), request.subject(), CellTrait.EDITABLE);
                if (!check.allowed()) return check.status().name();
                return container.move(request.subject(), pos(request), orientation(request))
                        ? null : "PLACEMENT_FAILED";
            }
            case ROTATE: {
                Orientation next = rotateTarget(container, request);
                if (next == null) return "ORIENTATION_FORBIDDEN";
                PlacementCheck check = container.check(shapeOf(container, request.subject()),
                        nextOrigin(container, request), next, request.subject(), CellTrait.EDITABLE);
                if (!check.allowed()) return check.status().name();
                return container.rotate(request.subject(), request.axis()) ? null : "PLACEMENT_FAILED";
            }
            case AUTO_PACK: {
                // The one intent with no subject and no coordinates: it asks the container to re-pack its own
                // loose pile, and the only thing it can fail with is "there was nowhere to put them".
                VolumeAutoPack.Result packed = VolumeAutoPack.pack(container);
                if (packed.nothingHappened()) return "NO_CAPACITY";
                return packed.complete() ? null : "PACK_INCOMPLETE";
            }
            case TIDY: {
                // Same shape of answer, different question: tidy also re-decides where the limbs already in
                // the grid sit, so a bag that was already full and messy reports nothing to do only when it
                // truly had nothing to rearrange.
                VolumeAutoPack.Result tidied = VolumeAutoPack.tidy(container);
                if (tidied.nothingHappened()) return "NO_CAPACITY";
                return tidied.complete() ? null : "PACK_INCOMPLETE";
            }
            case REMOVE:
                return container.remove(request.subject()) ? null : "UNKNOWN_LIMB";
            default:
                return "UNSUPPORTED_INTENT";
        }
    }

    // ---------------------------------------------------------------- pushing

    private static void pushSnapshot(ServerPlayer player, IVolumeContainer container) {
        CompoundTag tag = container instanceof dev.utf28.corpunk.volume.VolumeContainer concrete
                ? concrete.toTag() : new CompoundTag();
        CorpunkChannel.sendToPlayer(new S2CVolumeSnapshot(player.getUUID(), container.grid().revision(),
                SnapshotOrder.next(), tag), player);
    }

    private static void pushError(ServerPlayer player, IVolumeContainer container, String code, String subject) {
        int revision = container == null ? 0 : container.grid().revision();
        CorpunkChannel.sendToPlayer(new S2CVolumeError(code, subject == null ? "" : subject, revision), player);
    }

    // ---------------------------------------------------------------- lookups

    /** The bag being edited today is the one in the main hand; the menu (D3) will name its own container. */
    private static IVolumeContainer heldContainer(ServerPlayer player) {
        if (player == null) return null;
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty()) return null;
        var lazy = stack.getCapability(VolumeCaps.VOLUME);
        if (lazy == null || !lazy.isPresent()) return null;
        return lazy.orElse(null);
    }

    private static ServerPlayer playerOf(Slot slot) {
        for (ServerPlayer player : server().getPlayerList().getPlayers()) {
            if (player.getUUID().equals(slot.editor)) return player;
        }
        return null;
    }

    private static net.minecraft.server.MinecraftServer server() {
        return net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
    }

    private static Slot slotFor(ServerPlayer player, String storageKey) {
        String key = player.getUUID() + "|" + storageKey;
        return SLOTS.computeIfAbsent(key, k -> new Slot(player.getUUID(), storageKey));
    }

    private static LimbInstance looseOf(IVolumeContainer container, String subject) {
        for (LimbInstance limb : container.loose()) {
            if (limb.id().toString().equals(subject)) return limb;
        }
        return container.limbs().get(subject);
    }

    /** The geometry the subject actually occupies, which is not always the shape its id names. */
    private static LimbShape shapeOf(IVolumeContainer container, String key) {
        return container.shapeOf(container.limbs().get(key));
    }

    private static Voxel pos(Request request) {
        return new Voxel(request.x(), request.y(), request.z());
    }

    private static Orientation orientation(Request request) {
        return Orientation.byIndex(Math.max(0, Math.min(Orientation.count() - 1, request.orientation())));
    }

    private static Voxel nextOrigin(IVolumeContainer container, Request request) {
        var placement = container instanceof dev.utf28.corpunk.volume.VolumeContainer concrete
                ? concrete.placementOf(request.subject()) : null;
        return placement == null ? Voxel.ZERO : placement.origin();
    }

    private static Orientation rotateTarget(IVolumeContainer container, Request request) {
        var placement = container instanceof dev.utf28.corpunk.volume.VolumeContainer concrete
                ? concrete.placementOf(request.subject()) : null;
        if (placement == null || request.axis() < 0
                || request.axis() >= dev.utf28.corpunk.core.volume.RotationAxis.values().length) return null;
        return placement.orientation().rotate(dev.utf28.corpunk.core.volume.RotationAxis.values()[request.axis()], 1);
    }

    // ---------------------------------------------------------------- counters

    public static long refusedCount() {
        return REFUSED.get();
    }

    public static long rejectedByRuleCount() {
        return REJECTED_BY_RULE.get();
    }

    /** Editor slots currently holding queued edits, for the debug line. */
    public static int openSlotCount() {
        return SLOTS.size();
    }

    /** How many edits this player has waiting right now, which is what "save pending" should show. */
    public static int pendingFor(ServerPlayer player, String storageKey) {
        if (player == null) return 0;
        Slot slot = SLOTS.get(player.getUUID() + "|" + storageKey);
        return slot == null ? 0 : slot.queue.pendingCount();
    }

    /** Drop everything: a world unload must not carry one dimension's queues into the next. */
    public static void resetAll() {
        SLOTS.clear();
    }
}
