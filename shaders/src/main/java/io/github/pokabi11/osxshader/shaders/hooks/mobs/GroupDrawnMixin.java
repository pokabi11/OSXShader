// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.mobs;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import java.util.List;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.renderer.feature.FeatureRenderDispatcher$PreparedGroup")
public abstract class GroupDrawnMixin {
	@Shadow
	@Final
	private int fromInclusive;

	@Inject(method = "execute", at = @At("HEAD"), cancellable = true)
	private void osxshader$start(CallbackInfo call, @Local(argsOnly = true) List<SubmitNode> parts) {
		if (!Drawing.start(parts.get(this.fromInclusive))) call.cancel();
	}

	@Inject(method = "execute", at = @At("RETURN"))
	private void osxshader$done(CallbackInfo call) {
		Drawing.done();
	}
}
