// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import io.github.pokabi11.osxshader.shaders.library.VideoPage;
import io.github.pokabi11.osxshader.ui.SettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The FPS number in the top-left corner: the game's own count of real frames. Off with F1, F3, or Video Settings > FPS Counter. */
@Mixin(Hud.class)
abstract class FpsCounterMixin {
  @Unique private int osxshader$fps;
  @Unique private String osxshader$text;

  @Inject(method = "extractRenderState", at = @At("RETURN"))
  private void osxshader$showFps(GuiGraphicsExtractor graphics, CallbackInfo ci) {
    if (!VideoPage.showFps) return;
    Minecraft game = Minecraft.getInstance();
    if (((Hud) (Object) this).isHidden() || game.getDebugOverlay().showDebugScreen()) return;
    if (game.gui.screen() instanceof LevelLoadingScreen) return;
    int fps = game.getFps();
    if (osxshader$text == null || fps != osxshader$fps) {
      osxshader$fps = fps;
      osxshader$text = fps + " fps";
    }
    graphics.text(game.font, osxshader$text, SettingsScreen.edge(game.gui.screen()) + 2, 2, 0xFFFFFFFF, true);
  }
}
