// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.render;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pokabi11.osxshader.shaders.render.SmallWorld;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = GameRenderer.class, priority = 900)
public abstract class SmallWorldMixin {
	@WrapMethod(method = "renderLevel")
	private void osxshader$small(Operation<Void> draw) {
		GameRenderer game = (GameRenderer) (Object) this;
		SmallWorld.begin(game);
		try {
			draw.call();
		} finally {
			SmallWorld.finish(game);  // (long done, unless something failed)
		}
	}
}
