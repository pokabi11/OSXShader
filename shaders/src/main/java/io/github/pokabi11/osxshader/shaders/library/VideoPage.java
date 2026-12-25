// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.ui.SettingsScreen;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;

/** Our settings in the place of the game's Video Settings; they hold all of its options. */
public final class VideoPage {
  /** Read by the counter itself (FpsCounterMixin) every frame. */
  public static volatile boolean showFps = Choices.isOn("fpsCounter", true);

  private VideoPage() {}

  /** (Another mod's own page, a class of its own, is left alone.) */
  public static Screen instead(Gui gui, Screen next) {
    return next == null || next.getClass() != VideoSettingsScreen.class ? next : new SettingsScreen(gui.screen(), SettingsScreen.Tab.GRAPHICS);
  }
}
