// Original code of this project.
package io.github.pokabi11.osxshader.metal.mixin;

import com.mojang.blaze3d.platform.Window;
import io.github.pokabi11.osxshader.metal.backend.Mac;
import io.github.pokabi11.osxshader.metal.backend.MetalBackend;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** With a quarter of the pixels (Retina off) buttons and text would be twice as large: a chosen size is halved. 0 lets the game choose. */
@Mixin(Window.class)
abstract class RetinaGuiScaleMixin {
	@ModifyVariable(method = "calculateScale", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int osxshader$sameSize(int chosen) {
		return MetalBackend.SHARP || !Mac.fineScreen() ? chosen : Math.ceilDiv(chosen, 2);
	}
}
