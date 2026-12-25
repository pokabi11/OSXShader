// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.render;

import io.github.pokabi11.osxshader.shaders.render.SmallWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The world is drawn, and the game still holds what its texts are made of. */
@Mixin(LevelRenderer.class)
public abstract class WorldDoneMixin {
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelTargetBundle;clear()V"))
	private void osxshader$fullSize(CallbackInfo call) {
		SmallWorld.finish(Minecraft.getInstance().gameRenderer);
	}
}
