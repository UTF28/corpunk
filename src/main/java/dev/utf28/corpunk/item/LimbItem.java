package dev.utf28.corpunk.item;

import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.limb.LimbDisplay;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.registry.ModItems;
import dev.utf28.corpunk.util.LimbNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * One limb as an item. The limb's own identity lives in stack NBT under {@link LimbNbt#TAG_KEY}, so there
 * is a single {@code corpunk:limb} registry entry rather than one item per body part: a datapack adding a
 * dragon wing gets a name, a tooltip and a volume for free, with no code and no registration.
 *
 * <p>Two consequences a reader should not have to discover in game. {@code stacksTo(1)} is required, not
 * stylistic - the item stack's identity is its tag, so two limbs that happen to carry identical numbers
 * would merge into one stack and one of the two uuids would have to be a lie. And every read goes through
 * {@link LimbNbt#unwrap}, which returns {@code null} instead of throwing: see the javadoc there.
 */
public final class LimbItem extends Item {

    private static final Rarity[] RANKS = {Rarity.COMMON, Rarity.UNCOMMON, Rarity.RARE, Rarity.EPIC};

    public LimbItem() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.COMMON));
    }

    public static ItemStack stackFor(LimbInstance limb) {
        ItemStack stack = new ItemStack(ModItems.LIMB.get());
        stack.setTag(LimbNbt.wrap(limb));
        return stack;
    }

    /** {@code null} for a stack that carries no limb, or one this build cannot read. */
    @Nullable
    public static LimbInstance read(@Nullable CompoundTag tag) {
        return LimbNbt.unwrap(tag);
    }

    @Nullable
    public static LimbInstance ofStack(ItemStack stack) {
        return stack.isEmpty() ? null : read(stack.getTag());
    }

    public static boolean hasBrokenLimb(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.contains(LimbNbt.TAG_KEY) && read(tag) == null;
    }

    @Override
    public Component getName(ItemStack stack) {
        LimbInstance limb = ofStack(stack);
        if (limb == null) return super.getName(stack);
        // The fallback is the raw id, so a compat limb nobody localised reads "othermod:chrome_arm"
        // rather than the lang key. Vanilla prints the key itself, which reads as a broken mod.
        return Component.translatableWithFallback(LimbDisplay.nameKey(limb.limbId()),
                LimbDisplay.nameFallback(limb.limbId()));
    }

    @Override
    public Rarity getRarity(ItemStack stack) {
        LimbInstance limb = ofStack(stack);
        return RANKS[limb == null ? 0 : LimbDisplay.rarityRank(asOfNow(limb))];
    }

    /**
     * The limb as it reads right now. A hover is a read, not an edit: the stored vitality is a reading
     * from whenever the server last settled the limb, and the client prices the span since then with the
     * same pure function instead of asking for a packet every frame. The clock is the player's, so a
     * skewed one shows a skewed number until a server time reference rides along with a later sync.
     */
    private static LimbInstance asOfNow(LimbInstance limb) {
        return limb.settle(System.currentTimeMillis(), DecayCurves.resolve(DecayCurves.DEFAULT), false);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip,
                                TooltipFlag flag) {
        LimbInstance limb = ofStack(stack);
        if (limb == null) {
            tooltip.add(Component.translatable(hasBrokenLimb(stack) ? "item.corpunk.limb.corrupt"
                    : "item.corpunk.limb.empty"));
            return;
        }
        // Every line is a key plus pre-formatted values; the wording, and its language, is the pack's.
        for (LimbDisplay.Line line : LimbDisplay.tooltip(asOfNow(limb))) {
            tooltip.add(Component.translatable(line.key(), line.args().toArray()));
        }
    }
}
