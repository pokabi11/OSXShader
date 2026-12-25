// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.mobs;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import io.github.pokabi11.osxshader.shaders.sight.Sight;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Chests, signs, bells... */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class ChestHandedInMixin {
	@ModifyReturnValue(method = "tryExtractRenderState", at = @At("RETURN"))
	private BlockEntityRenderState osxshader$forWhom(BlockEntityRenderState made, @Local(argsOnly = true) BlockEntity chest, @Local(argsOnly = true) boolean farReaching) {
		if (made != null) ((Drawing.Seen) made).osxshader$note(Sight.ofBlock(chest.getBlockPos(), farReaching), false);
		return made;
	}

	@Inject(method = "submit", at = @At("HEAD"))
	private void osxshader$begin(CallbackInfo call, @Local(argsOnly = true) BlockEntityRenderState chest, @Share("before") LocalRef<Who> before) {
		before.set(Drawing.begin(Drawing.of(chest)));
	}

	@Inject(method = "submit", at = @At("RETURN"))
	private void osxshader$end(CallbackInfo call, @Share("before") LocalRef<Who> before) {
		Drawing.end(before.get());
	}
}
