package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.anatomy.AnatomyIndex;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.data.ValidationIssue;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.INBTSerializable;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The capability handle for "this living thing has limbs mounted on it", plus the provider that gives an
 * entity one and persists it.
 *
 * <p>Like {@link dev.utf28.corpunk.volume.VolumeCaps}, the {@code Capability} constant lives in a class no
 * unit test loads: {@code CapabilityToken} subclasses are rewritten by FML's class transformer and blow up in
 * a plain JVM. Everything else about a body - assembly, refusal rules, the audit list - is reachable without
 * touching this class, which is what keeps {@code LimbBody} testable.
 *
 * <p><b>Where the save lands.</b> On Forge 1.20.1 an entity's serializable providers are written by
 * {@code Entity#saveWithoutId} into {@code ForgeCaps}, keyed by the capability's own resource location -
 * {@code <entity>.ForgeCaps["corpunk:limb_body"].corpunk_body}. {@code EntityEvent.WriteSaveData}, which
 * tutorials reach for to append a key to the entity root, does not exist on this version (verified with
 * {@code javap} on {@code recompiled.jar}); the row in docs/dev/接口契约.md §9 is the note for whoever writes
 * the next persistence hook.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BodyCaps {

    public static final Capability<ILimbBody> BODY = CapabilityManager.get(new CapabilityToken<>() {
    });

    /** The name inside {@code ForgeCaps}; changing it is a save migration, not a rename. */
    public static final ResourceLocation KEY = ResourceLocation.fromNamespaceAndPath(CP.MODID, "limb_body");

    private BodyCaps() {
    }

    @SubscribeEvent
    public static void attach(AttachCapabilitiesEvent<Entity> event) {
        if (!(event.getObject() instanceof LivingEntity living)) return;
        event.addCapability(KEY, new EntityBodyProvider(living));
    }

    /** The body, or {@code null} for an entity that has none - every caller must survive that answer. */
    @Nullable
    public static ILimbBody of(@Nullable Entity entity) {
        if (entity == null) return null;
        return entity.getCapability(BODY).resolve().orElse(null);
    }

    /** A body the caller can edit; {@code null} when the entity is dead, unloaded, or read-only-frozen. */
    @Nullable
    public static LimbBody mutable(@Nullable Entity entity) {
        ILimbBody body = of(entity);
        return body instanceof LimbBody editable ? editable : null;
    }

    /**
     * One provider per entity instance. The body itself is built on first use, because {@code attach} runs for
     * every entity in the level and most of them will never be looked at: an unpoked cow should not pay for an
     * anatomy resolution or a socket list.
     */
    static final class EntityBodyProvider implements ICapabilityProvider, INBTSerializable<CompoundTag> {

        private final LivingEntity entity;
        @Nullable
        private LimbBody body;
        @Nullable
        private CompoundTag stored;
        private boolean frozen;

        EntityBodyProvider(LivingEntity entity) {
            this.entity = entity;
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable net.minecraft.core.Direction side) {
            return cap == BODY ? LazyOptional.of(this::body).cast() : LazyOptional.empty();
        }

        /**
         * The one place a body is assembled from data. Anatomy resolution can fail into the procedural
         * fallback, which still yields usable sockets, so a body always exists for a living entity - the
         * alternative is every caller null-checking a system that is supposed to be universal.
         */
        LimbBody body() {
            if (body == null) {
                AnatomyIndex.Result result = EntityAnatomyProbe.detect(entity);
                body = LimbBody.load(entity.getUUID(), result.entityTypeId(), socketsOf(result.spec()), stored);
                if (body.isReadOnly()) frozen = true;
            }
            return body;
        }

        /**
         * Three cases, and the distinction between them is the point: never touched (hand back the loaded tag
         * so an untouched entity round-trips byte for byte), edited (write it), or frozen by an unreadable tag
         * (hand back the original rather than overwriting a document this build cannot represent).
         */
        @Override
        public CompoundTag serializeNBT() {
            CompoundTag root = new CompoundTag();
            LimbBody current = frozen || body == null ? null : body;
            if (current != null) {
                current.write(root);
                current.markClean();
                return root;
            }
            if (stored != null && stored.contains(BodyNbt.KEY)) {
                root.put(BodyNbt.KEY, stored.getCompound(BodyNbt.KEY).copy());
            }
            return root;
        }

        @Override
        public void deserializeNBT(CompoundTag root) {
            if (root == null) return;
            stored = root;
            // A body already assembled means the entity was live while this arrived (reload after /data, a
            // spawn-egg applied to an existing mob): refresh it in place, because callers hold the reference
            // they were given and a swapped object would graft onto the previous body.
            if (body != null) body.reload(root);
        }
    }

    /** Sockets in anatomy declaration order, deduplicated, since a part list may reuse one. */
    public static List<BodySocket> socketsOf(@Nullable AnatomySpec spec) {
        List<BodySocket> out = new ArrayList<>();
        if (spec == null) return out;
        for (AnatomySpec.LimbSpec part : spec.parts()) {
            if (part.socket() != null && !out.contains(part.socket())) out.add(part.socket());
        }
        return out;
    }

    /** Used by {@code /corpunk stats} and the future {@code /corpunk debug body} to explain a frozen body. */
    public static List<ValidationIssue> issuesOf(@Nullable Entity entity) {
        ILimbBody body = of(entity);
        return body == null ? List.of() : body.issues();
    }
}
