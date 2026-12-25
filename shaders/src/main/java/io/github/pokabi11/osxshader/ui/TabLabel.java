// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The top of one tab. */
final class TabLabel extends AbstractWidget {
  private final boolean open;
  private final Runnable choose;

  TabLabel(int x, int y, int wide, int high, String text, boolean open, boolean usable, Runnable choose) {
    super(x, y, wide, high, Component.literal(text));
    this.open = open;
    this.choose = choose;
    active = usable;
  }

  @Override
  protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
    Font font = Minecraft.getInstance().font;
    g.fill(getX(), getY(), getRight(), getBottom(), open ? Look.PANEL : isHovered() ? Look.TAB_POINTED : Look.TAB);
    if (open || isFocused()) g.fill(getX(), getY(), getRight(), getY() + 2, Look.HEADING);
    g.centeredText(font, getMessage(), getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2 + 1, open ? Look.HEADING : !active ? Look.IDLE & 0x80FFFFFF : isHovered() ? Look.TEXT : Look.NOTE);
    if (isHovered()) handleCursor(g);
  }

  @Override
  public void onClick(MouseButtonEvent event, boolean twice) {
    if (!open) choose.run();
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (!event.isSelection() || open || !active) return false;
    playButtonClickSound(Minecraft.getInstance().getSoundManager());
    choose.run();
    return true;
  }

  @Override
  protected void updateWidgetNarration(NarrationElementOutput out) {
    defaultButtonNarrationText(out);
  }
}
