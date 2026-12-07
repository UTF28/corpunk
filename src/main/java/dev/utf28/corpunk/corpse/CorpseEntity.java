package dev.utf28.corpunk.corpse;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.corpse.CorpseEntry;
import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * A body left where something died (ADR-0003). The entity is the <b>authority for its own death time</b>;
 * the ledger row beside it is derived bookkeeping whose only job is to keep that time readable while this
 * chunk is dark.
 *
 * <p><b>Why an entity at all.</b> A corpse has to be somewhere - the player walks to it, cuts a limb off it,
 * and the world has to remember it between visits. Blocks cannot hold a uuid that a specimen bag refers to
 * without becoming a tile entity per body, and a fake block cannot be picked or rendered by the model layer.
 * Extending {@code Entity} directly rather than {@code Mob} is what makes it inert: {@code Entity} has three
 * abstract methods, no AI, no pathfinder, and - verified on 47.4.29 - an <b>empty</b> {@code checkDespawn()}.
 * That last fact is the erratum to ADR-0003's {@code removeWhenFarAway() -> false}: that override is a
 * {@code Mob} hook, and a plain entity never despawns because the base implementation does nothing at all.
 *
 * <p><b>Why it stores a vitality-free document.</b> {@code addAdditionalSaveData} writes the death stamp, not
 * the rot. A stored rot value would be a second claim about the same fact and would go stale the moment the
 * chunk unloaded, which is the failure {@link CorpseLedger} exists to avoid.
 *
 * <p><b>Why removal is the eviction signal.</b> {@code Entity#setRemoved(RemovalReason)} is {@code final}, so
 * the reason cannot be read from a hook on it; {@code remove(RemovalReason)} is not, and
 * {@code RemovalReason#shouldSave()} is exactly the distinction the ledger needs - {@code UNLOADED_TO_CHUNK}
 * and {@code UNLOADED_WITH_PLAYER} mean "this body is coming back", while {@code KILLED} and
 * {@code DISCARDED} mean it is gone. Forgetting a row on the first group is how a corpse's loot disappears
 * when a player walks away, so only the second group is allowed to write.
 */
public class CorpseEntity extends Entity {

    public static final String F_VERSION = "V";
    /** What died here, as a registry id; the limb definitions and the GUI headline both read this. */
    public static final String F_SOURCE = "S";
    /** Game time of the death. Same letter as the ledger's {@code C/i.T}, because it is the same fact. */
    public static final String F_AT = "T";
    /** Decay curve key, same letter as the ledger's {@code K}. */
    public static final String F_CURVE = "K";
    /** Limbs harvested off this body so far; same letter as the ledger's {@code L}. */
    public static final String F_LIMBS = "L";
    /** Player who owns the body, for a player corpse; absent for a mob's. */
    public static final String F_OWNER = "O";

    private long deathGameTime;
    private String sourceTypeId = "";
    private String paramsKey = DecayCurves.DEFAULT;
    private final List<String> limbIds = new ArrayList<>();

    @Nullable
    private UUID owner;

    public CorpseEntity(EntityType<? extends CorpseEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    /**
     * A body where {@code victim} fell. Returns null when the level cannot hold it (a client-side call, or a
     * type that was never registered), which callers must treat as "no corpse", not as an error to throw:
     * a death event that throws takes the rest of the loot with it.
     */
    @Nullable
    public static CorpseEntity spawn(ServerLevel level, LivingEntity victim, String paramsKey,
                                     @Nullable UUID owner) {
        if (level == null || victim == null) return null;
        EntityType<CorpseEntity> type = ModEntities.corpseType();
        if (type == null) return null;
        CorpseEntity corpse = new CorpseEntity(type, level);
        corpse.setPos(victim.position());
        corpse.setRot(victim.getYRot(), victim.getXRot());
        corpse.setDeltaMovement(Vec3.ZERO);
        corpse.sourceTypeId = normalize(typeId(victim));
        corpse.paramsKey = DecayCurves.keyOrDefault(paramsKey);
        corpse.deathGameTime = level.getGameTime();
        corpse.owner = owner;
        if (!level.addFreshEntity(corpse)) {
            CP.log().warn("corpunk could not place a corpse for {} at {}", corpse.sourceTypeId,
                    victim.blockPosition());
            return null;
        }
        return corpse;
    }

    /**
     * The registry id of an entity's type. {@code getKey} rather than {@code BuiltInRegistries} because the
     * latter's fields are deprecated-for-removal on this Forge, and {@code Entity#getId()} is the network id,
     * an int that means nothing in a log line.
     */
    static String typeId(Entity entity) {
        return ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()).toString();
    }

    /** The world's book, or null on a client and before a server exists. */
    @Nullable
    private CorpseLedger ledger() {
        if (level().isClientSide) return null;
        MinecraftServer server = level().getServer();
        return server == null ? null : CorpseLedger.get(server);
    }

    /** What died here, lowercased with its namespace, e.g. {@code minecraft:zombie}. */
    public String sourceTypeId() {
        return sourceTypeId;
    }

    /** A copy of the ledger row this body implies - what {@code CorpseLedger#absorb} files on load. */
    public CorpseEntry asEntry() {
        return new CorpseEntry(getUUID(), deathGameTime, limbIds, paramsKey);
    }

    public long deathGameTime() {
        return deathGameTime;
    }

    public String paramsKey() {
        return paramsKey;
    }

    public List<String> limbIds() {
        return List.copyOf(limbIds);
    }

    @Nullable
    public UUID ownerId() {
        return owner;
    }

    /** The curve this body rots on, or null when its pack is gone - the same "unpriced" the ledger reports. */
    @Nullable
    public DecayModel.Params params() {
        return DecayCurves.resolve(paramsKey);
    }

    public double vitalityAt(long nowGameTime) {
        return asEntry().vitalityAt(nowGameTime, params());
    }

    public DecayModel.Stage stageAt(long nowGameTime) {
        return asEntry().stageAt(nowGameTime, params());
    }

    /** Recorded when a limb comes off this body, so the ledger and the entity agree about what is left. */
    public void markHarvested(String limbId) {
        if (limbId == null || limbId.isBlank() || limbIds.contains(limbId)) return;
        limbIds.add(limbId);
        CorpseLedger ledger = ledger();
        if (ledger != null) ledger.record(getUUID(), deathGameTime, limbIds, paramsKey);
    }

    // ---------------------------------------------------------------- the inert parts

    /** A corpse has no synced state: nothing about it needs to reach a client except its position. */
    @Override
    protected void defineSynchedData() {
    }

    /**
     * Vanilla {@code Entity#tick()} is {@code baseTick()} and nothing else, so this body still sinks in
     * water, burns if a future change drops {@code fireImmune()}, and dies in the void. What is deliberately
     * <em>not</em> here is any repricing of vitality: {@link DecayService} sweeps the ledger from the clock,
     * and a per-tick write would make a corpse in an unloaded chunk age differently from one that ticked.
     */
    @Override
    public void tick() {
        super.tick();
    }

    /**
     * Interacting with a body is where limb harvesting will live; until that row lands the corpse declines
     * the interaction rather than pretending to handle it, so a hand still swings at what is behind it.
     */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    /**
     * A body cannot be damaged into a different body. Declining damage also stops fire, arrows and a
     * wandering zombie from quietly deleting the loot a player intends to come back for.
     */
    @Override
    public boolean hurt(net.minecraft.world.damagesource.DamageSource source, float amount) {
        return false;
    }

    /** Pickable so a player can aim at it and {@code /corpunk} can take it as an entity argument. */
    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    /**
     * File this body's own row whenever it enters a level, including the moment it is created. That is what
     * makes the ledger recoverable: a row deleted by {@code prune}, lost to a corrupt file, or never written
     * because the server stopped mid-death is repaired the next time the chunk loads, from the entity's own
     * stamp rather than a guess.
     */
    public void rejoinLedger() {
        CorpseLedger ledger = ledger();
        if (ledger != null) ledger.absorb(List.of(asEntry()));
    }

    /**
     * Unloading a chunk is not losing a body: {@code UNLOADED_TO_CHUNK} and {@code UNLOADED_WITH_PLAYER}
     * both answer {@code shouldSave() == true}, and a row deleted for one of those is a corpse that stopped
     * ageing until someone walks back to it. Only a removal that will not be written back may take the row,
     * and even then the damage is bounded - {@link #rejoinLedger()} puts it back if the body turns up.
     */
    @Override
    public void remove(RemovalReason reason) {
        super.remove(reason);
        if (reason.shouldSave()) return;
        CorpseLedger ledger = ledger();
        if (ledger != null && ledger.forget(getUUID())) {
            CP.log().debug("corpunk forgot ledger row {} with the body it described ({})", getUUID(), reason);
        }
    }

    // ---------------------------------------------------------------- the document

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt(F_VERSION, CP.CORPSE_FORMAT_VERSION);
        tag.putString(F_SOURCE, sourceTypeId);
        tag.putLong(F_AT, deathGameTime);
        tag.putString(F_CURVE, paramsKey);
        ListTag limbs = new ListTag();
        for (String limb : limbIds) limbs.add(StringTag.valueOf(limb));
        tag.put(F_LIMBS, limbs);
        if (owner != null) tag.putString(F_OWNER, owner.toString());
    }

    /**
     * Lenient by design, and in the safe direction. A body whose stamp cannot be read is kept with a death
     * time of <em>now</em>, which makes it look fresh: the player loses no limbs and the worst case is meat
     * that rots later than it should. Refusing to load would delete the corpse, and a corpse is the only
     * place some limb ids exist.
     *
     * <p>A newer {@code V} is logged rather than obeyed because the layout has never moved; the stamp is
     * re-written on the next save, so the ambiguity repairs itself the way the ledger's does.
     */
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        int version = tag.contains(F_VERSION) ? tag.getInt(F_VERSION) : 1;
        if (version > CP.CORPSE_FORMAT_VERSION) {
            CP.log().error("corpunk corpse {} was written by format version {} and this build reads {};"
                    + " keeping the body with a fresh stamp", getUUID(), version, CP.CORPSE_FORMAT_VERSION);
        }
        deathGameTime = CorpseEntry.stampOr(tag.getLong(F_AT), level().getGameTime());
        sourceTypeId = normalize(tag.getString(F_SOURCE));
        paramsKey = DecayCurves.keyOrDefault(tag.getString(F_CURVE));
        limbIds.clear();
        if (tag.contains(F_LIMBS, Tag.TAG_LIST)) {
            ListTag limbs = tag.getList(F_LIMBS, Tag.TAG_STRING);
            for (int i = 0; i < limbs.size(); i++) limbIds.add(limbs.getString(i));
        }
        if (tag.contains(F_OWNER)) {
            try {
                owner = UUID.fromString(tag.getString(F_OWNER));
            } catch (IllegalArgumentException e) {
                CP.log().warn("corpunk corpse {} names an owner that is not a uuid; ignored", getUUID());
                owner = null;
            }
        } else {
            owner = null;
        }
    }

    /** The debug line for this body, including where it lies - which the ledger deliberately does not store. */
    public String describe(long nowGameTime) {
        BlockPos at = blockPosition();
        return asEntry().describe(nowGameTime, params())
                + String.format(Locale.ROOT, " source=%s at=[%d,%d,%d] owner=%s",
                sourceTypeId.isEmpty() ? "-" : sourceTypeId, at.getX(), at.getY(), at.getZ(),
                owner == null ? "-" : owner.toString());
    }

    static String normalize(String typeId) {
        return typeId == null ? "" : typeId.trim().toLowerCase(Locale.ROOT);
    }
}
