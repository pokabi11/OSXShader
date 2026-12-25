// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.pokabi11.osxshader.shaders.chunk.BuildNotes;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own notes hold a hundred places and forget the rest. While ours are open, its are off. */
@Mixin(BlockModelLighter.Cache.class)
public abstract class LightMixin {
	@Unique private BuildNotes osxshader$notes;

	@Inject(method = "enable", at = @At("HEAD"), cancellable = true)
	private void osxshader$ours(CallbackInfo call) {
		this.osxshader$notes = BuildNotes.current();
		if (this.osxshader$notes != null) call.cancel();
	}

	@Inject(method = "disable", at = @At("HEAD"))
	private void osxshader$done(CallbackInfo call) {
		this.osxshader$notes = null;
	}

	@ModifyExpressionValue(method = "getLightCoords", at = @At(value = "FIELD", target =
		"Lnet/minecraft/util/LightCoordsUtil$BrightnessGetter;DEFAULT:Lnet/minecraft/util/LightCoordsUtil$BrightnessGetter;"))
	private LightCoordsUtil.BrightnessGetter osxshader$light(LightCoordsUtil.BrightnessGetter theirs) {
		return this.osxshader$notes != null ? this.osxshader$notes : theirs;
	}

	@Redirect(method = "getShadeBrightness", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/world/level/block/state/BlockState;getShadeBrightness(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"))
	private float osxshader$shade(BlockState block, BlockGetter world, BlockPos at) {
		return this.osxshader$notes != null ? this.osxshader$notes.shade(block, world, at) : block.getShadeBrightness(world, at);
	}
}
