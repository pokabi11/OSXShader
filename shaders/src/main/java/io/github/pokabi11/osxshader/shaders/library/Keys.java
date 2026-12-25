// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pokabi11.osxshader.ui.SettingsScreen;
import java.util.stream.Stream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Two keys, the same as in Iris: O opens our settings at the list of shader packs, K turns shaders off and on. Changeable under Controls. */
public final class Keys {
  private static final KeyMapping LIST = key("Shader Packs", InputConstants.KEY_O), ON_OFF = key("Shaders On/Off", InputConstants.KEY_K);

  private Keys() {}

  private static KeyMapping key(String name, int code) {
    return new KeyMapping(name, InputConstants.Type.KEYBOARD, code, KeyMapping.Category.MISC);
  }

  /** The game's keys and ours (before it reads which buttons the player gave them). */
  public static KeyMapping[] with(KeyMapping[] keys) {
    return Stream.concat(Stream.of(keys), Stream.of(LIST, ON_OFF)).distinct().toArray(KeyMapping[]::new);
  }

  /** Every tick while playing, no screen open. */
  public static void tick(Minecraft game) {
    Tell.tick(game);
    boolean list = pressed(LIST), change = pressed(ON_OFF);
    if (!list && !change) return;
    if (!io.github.pokabi11.osxshader.start.Hooks.metal()) Tell.corner("Shaders are off", "Shaders need Metal.");
    else if (list || !Choices.toggle()) game.gui.setScreen(new SettingsScreen(null, SettingsScreen.Tab.PACKS));
  }

  private static boolean pressed(KeyMapping key) {
    boolean any = false;
    while (key.consumeClick()) any = true;
    return any;
  }
}
