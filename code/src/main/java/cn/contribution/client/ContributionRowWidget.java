package cn.contribution.client;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Text is rendered with its table. A real button adds keyboard activation and narration. */
final class ContributionRowWidget extends Button {
    ContributionRowWidget(int x, int y, int width, int height, Runnable click) {
        super(x, y, width, height, Component.empty(), ignored -> click.run(), DEFAULT_NARRATION);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (isHoveredOrFocused()) {
            g.outline(getX(), getY(), width, height, UiKit.GOLD);
            if (isHovered()) g.requestCursor(CursorTypes.POINTING_HAND);
        }
    }
}
