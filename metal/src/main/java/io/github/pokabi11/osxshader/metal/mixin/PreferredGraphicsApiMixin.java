// Original code of this project.
package io.github.pokabi11.osxshader.metal.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.api.device.GpuBackend;
import io.github.pokabi11.osxshader.metal.backend.MetalBackend;
import net.minecraft.client.PreferredGraphicsApi;
import net.minecraft.network.chat.Component;
import org.apache.commons.lang3.ArrayUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game tries our renderer before its own, and calls its default choice by our name. */
@Mixin(PreferredGraphicsApi.class)
abstract class PreferredGraphicsApiMixin {
	@ModifyReturnValue(method = "getBackendsToTry", at = @At("RETURN"))
	private GpuBackend[] osxshader$oursFirst(GpuBackend[] others) {
		return MetalBackend.wanted() ? ArrayUtils.addFirst(others, new MetalBackend()) : others;
	}

	@ModifyReturnValue(method = "caption", at = @At("RETURN"))
	private Component osxshader$name(Component name) {
		return MetalBackend.wanted() && (Object) this == PreferredGraphicsApi.DEFAULT ? Component.literal("Metal") : name;
	}
}
