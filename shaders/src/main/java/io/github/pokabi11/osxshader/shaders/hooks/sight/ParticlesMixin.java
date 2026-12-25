// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.sight;

import io.github.pokabi11.osxshader.shaders.sight.Sight;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Smoke, drips and sparks behind walls. (A redirect: nothing is made on the heap for each of thousands of them.) */
@Mixin(QuadParticleGroup.class)
public abstract class ParticlesMixin {
	@Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/Frustum;pointInFrustum(DDD)Z"))
	private boolean osxshader$inSight(Frustum view, double x, double y, double z) {
		return view.pointInFrustum(x, y, z) && Sight.ofParticle(x, y, z);
	}
}
