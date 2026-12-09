package dev.utf28.corpunk.client.gui;

import dev.utf28.corpunk.menu.VolumeMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

import java.util.Objects;

/**
 * The specimen bag's screen: three pile rows and one tool-bar row over the player's own 36 slots.
 *
 * <p><b>Without this class the bag opens nothing.</b> A {@code MenuType} is only half a registration - the client
 * looks the type up in {@code MenuScreens} and, finding no constructor, logs
 * {@code Failed to create screen for menu type: corpunk:specimen_bag} and leaves the player staring at the
 * world with a locked cursor. The server side of D3 was correct the whole time; the client half was missing.
 *
 * <p><b>The background is vanilla's {@code generic_54}, drawn as two blits.</b> That texture is 6 rows tall but
 * every chest in the game crops it to its own row count, so the honest way to draw 4 rows is the same two-blit
 * split vanilla uses - top piece of {@code rows * 18 + 17} pixels, then the 96-pixel tail. That is also why
 * {@code VolumeMenu} keeps its slot rows at vanilla's exact offsets: one pixel of drift shows as a limb icon
 * sitting on the slot border.
 *
 * <p>The tool bar is tinted rather than relabelled because the three regions have to be told apart at a
 * glance and D4 replaces this screen wholesale anyway; a new lang key would be one more thing to keep in
 * sync with the datagen provider for a screen that is about to go.
 *
 * <p>Deliberately not a 3D preview: the layered grid view is D4, and this class exists so the bag can be opened,
 * filled and emptied at all.
 */
public final class VolumeScreen extends AbstractContainerScreen<VolumeMenu> {

    private static final ResourceLocation BACKGROUND = Objects.requireNonNull(
            ResourceLocation.tryParse("minecraft:textures/gui/container/generic_54.png"));
    private static final int ROWS = VolumeMenu.ROW_COUNT;

    public VolumeScreen(VolumeMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageHeight = 114 + ROWS * 18;
        this.inventoryLabelY = this.imageHeight - 94;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int left = (this.width - this.imageWidth) / 2;
        int top = (this.height - this.imageHeight) / 2;
        graphics.blit(BACKGROUND, left, top, 0, 0, this.imageWidth, ROWS * 18 + 17);
        graphics.blit(BACKGROUND, left, top + ROWS * 18 + 17, 0, 126, this.imageWidth, 96);
        graphics.fill(left + 7, top + VolumeMenu.TOOL_Y - 1, left + 169, top + VolumeMenu.TOOL_Y + 17,
                0x40000000);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        this.renderTooltip(graphics, mouseX, mouseY);
    }
}
