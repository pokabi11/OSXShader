// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.pokabi11.osxshader.shaders.mobs.ItemNumber;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemModelResolver.class)
public abstract class ItemLookedUpMixin {
	@Inject(method = "appendItemLayers", at = @At("RETURN"))
	private void osxshader$number(CallbackInfo call, @Local(argsOnly = true) ItemStackRenderState drawn, @Local(argsOnly = true) ItemStack item) {
		ActivePack pack = ActivePack.get();
		if (pack != null && !item.isEmpty()) ((ItemNumber) drawn).osxshader$number(pack.values().numbers().item(item));
	}
}
