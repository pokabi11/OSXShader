// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** The few things the player should hear from the mod: only when something they asked for did not work. */
public final class Tell {
  private static final SystemToast.SystemToastId CORNER = new SystemToast.SystemToastId(6000L);
  private static volatile String waiting;

  private Tell() {}

  /** A note in the corner of the screen. */
  public static void corner(String title, String detail) {
    Minecraft game = Minecraft.getInstance();
    game.execute(() -> SystemToast.addOrUpdate(game.gui.toastManager(), CORNER, Component.literal(title), Component.literal(detail)));
  }

  /** Something that went wrong while the game was starting: said in the chat once a world is open. */
  public static void whenPlaying(String message) {
    waiting = message;
  }

  /** Every tick in a world. */
  static void tick(Minecraft game) {
    String message = waiting;
    if (message == null || game.player == null) return;
    waiting = null;
    game.player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.RED));
  }
}
