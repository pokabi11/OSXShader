// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.frontend.shaders.SPIRVModule;
import com.mojang.renderpearl.api.pipeline.SpvModule;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A pack's own images and buffers are in the second set (PackLink). The game knows only one set and would not accept them. */
@Mixin(SPIRVModule.class)
public abstract class PackPartsMixin {
	@ModifyReturnValue(method = "generateDescriptorList", at = @At("RETURN"))
	private static List<SpvModule.Reflection.Descriptor> osxshader$firstSet(List<SpvModule.Reflection.Descriptor> all) {
		return all.stream().filter(one -> one.descriptorSetIndex() == 0).toList();
	}
}
