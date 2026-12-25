// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pokabi11.osxshader.shaders.chunk.Leaves;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.LeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LeavesBlock.class)
public abstract class LeavesMixin {
	@ModifyReturnValue(method = "skipRendering", at = @At("RETURN"))
	private boolean osxshader$inside(boolean leftOut, @Local(argsOnly = true) Direction side) {
		return leftOut || Leaves.inside(side);
	}
}
