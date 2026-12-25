// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.sight;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pokabi11.osxshader.shaders.sight.Sight;
import io.github.pokabi11.osxshader.shaders.sight.TwoViews;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Where the game collects the mobs of a frame. */
@Mixin(LevelExtractor.class)
public abstract class MobsMixin {
	@Inject(method = "extract", at = @At("HEAD"))
	private void osxshader$newFrame(CallbackInfo call) {
		Sight.newFrame();
	}

	@Inject(method = "isEntityVisible", at = @At("HEAD"))
	private void osxshader$nextMob(CallbackInfoReturnable<Boolean> call, @Local(argsOnly = true) Frustum view) {
		if (view instanceof TwoViews two) two.forget();
	}

	@ModifyReturnValue(method = "isEntityVisible", at = @At("RETURN"))
	private boolean osxshader$forWhom(boolean visible, @Local(argsOnly = true) Entity entity, @Local(argsOnly = true) Frustum view,
		@Local(argsOnly = true) float partialTick) {
		return visible && Sight.of(entity, view, partialTick);
	}

	@ModifyReturnValue(method = "extractEntity", at = @At("RETURN"))
	private EntityRenderState osxshader$made(EntityRenderState state, @Local(argsOnly = true) Entity entity) {
		Sight.made(entity, state);
		return state;
	}
}
