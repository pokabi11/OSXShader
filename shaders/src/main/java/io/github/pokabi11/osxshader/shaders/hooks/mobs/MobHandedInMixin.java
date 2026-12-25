// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.mobs;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
public abstract class MobHandedInMixin {
	@Inject(method = "submit", at = @At("HEAD"))
	private void osxshader$begin(CallbackInfo call, @Local(argsOnly = true) EntityRenderState mob, @Share("before") LocalRef<Who> before) {
		before.set(Drawing.begin(Drawing.of(mob)));
	}

	@Inject(method = "submit", at = @At("RETURN"))
	private void osxshader$end(CallbackInfo call, @Share("before") LocalRef<Who> before) {
		Drawing.end(before.get());
	}
}
