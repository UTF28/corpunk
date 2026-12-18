package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.body.BodySnapshot;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.data.ValidationIssue;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.common.capabilities.AutoRegisterCapability;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The limbs currently mounted on one living entity. The entity-side counterpart of
 * {@link dev.utf28.corpunk.volume.IVolumeContainer}, and subject to the same rules: the server owns the
 * answer, the client only paints a mirror of it.
 *
 * <p>Socket set comes from the anatomy, so "zombie has no head socket" is a {@link #install} that comes
 * back refused rather than a crash. Sockets are identity-free strings-on-wheels ({@link BodySocket} is a
 * record) because a datapack must be able to invent one without a code change.
 *
 * <p>{@code @AutoRegisterCapability} sits on the interface for the same reason it sits on
 * {@code IVolumeContainer}: FML scans the annotation at mod load and names the capability after the annotated
 * type, and {@code CapabilityManager} keys on that type. The {@code Capability} handle itself is in
 * {@link BodyCaps} so no unit test has to load a class FML rewrites.
 */
@AutoRegisterCapability
public interface ILimbBody {

    /** The entity this body belongs to. Modifier uuids are derived from it, so it is never {@code null}. */
    UUID hostId();

    /** Anatomy id the socket set was resolved from; {@code "unknown"} for a body nothing recognised. */
    String anatomyId();

    /** Sockets this body declares, in anatomy declaration order, occupied or not. */
    Set<BodySocket> sockets();

    /** Mounted limbs, in socket-declaration order - the order attribute aggregation and the GUI use. */
    List<LimbInstance> limbs();

    /** The limb on a socket, or {@code null} when it is empty or undeclared. */
    @Nullable
    LimbInstance at(BodySocket socket);

    /** Where a limb sits; {@code null} for a limb this body does not hold. */
    @Nullable
    BodySocket socketOf(LimbInstance limb);

    /** Bumped once per accepted edit; a client uses it to drop an out-of-order mirror. */
    int revision();

    /**
     * Mount a limb, replacing whatever was on that socket. The limb that was there comes back in the
     * answer instead of being destroyed: a corpse drops what it was carrying, which is C3's job, and an
     * interface that quietly kept a second copy would be a second source of truth.
     *
     * @return {@link MountResult#REFUSED} when the limb is null, the socket is undeclared, or the body is
     *         read-only; otherwise the mounted answer, carrying the displaced limb when there was one
     */
    MountResult install(LimbInstance limb, BodySocket socket);

    /**
     * Whether the host's own part is still on that socket. An empty socket is native until something says
     * otherwise, which is what a save written before the three states existed has to keep meaning.
     */
    boolean isNative(BodySocket socket);

    /**
     * Take the host's own part off a socket, leaving it empty for good. The part itself is not a limb this
     * body holds - whoever asks for it builds the item from the anatomy - so this only moves the state.
     *
     * @return false when the socket is undeclared, already empty, or the body is read-only
     */
    boolean removeNative(BodySocket socket);

    /** Take the limb off a socket and forget it. False when the socket is empty or the body is read-only. */
    boolean detach(BodySocket socket);

    /** Detach by identity, so a caller holding a limb need not know its socket. */
    boolean detach(LimbInstance limb);

    /**
     * Everything grafting credits, which is {@link #limbs()} plus the audit-listed entries a corrupted save
     * refused to mount. Attribute writes must use this and not {@link #limbs()}, or a limb that stopped
     * fitting after a datapack change stays on the host forever.
     */
    List<LimbInstance> graftLimbs();

    /** Derived state: aggregate sums and the per-limb plans behind them. Cheap enough to call per edit. */
    BodySnapshot snapshot();

    /**
     * A body whose stored tag this build could not parse is still readable - the contents can be inspected
     * and carried off by hand - but refuses every mutation, and {@link #write} declines to overwrite the
     * document that disagrees with it.
     */
    boolean isReadOnly();

    /** Non-fatal findings from the last read, e.g. a socket the anatomy no longer declares. */
    List<ValidationIssue> issues();

    /** The first blocking issue, which is what a tooltip or log line should show as "why is this frozen". */
    @Nullable
    ValidationIssue rejectReason();

    /** Register a listener fired after any accepted edit, i.e. after {@link #revision()} has moved. */
    void onChanged(Runnable listener);

    /** Persist into the entity's compound. No-op for a body that never changed and for a read-only one. */
    void write(CompoundTag into);
}
