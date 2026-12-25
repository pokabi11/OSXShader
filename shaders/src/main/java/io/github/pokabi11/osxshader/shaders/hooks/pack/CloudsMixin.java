// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Packs with their own clouds turn the game's off. */
@Mixin(CloudRenderer.class)
public abstract class CloudsMixin {
	@WrapMethod(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V")
	private void osxshader$clouds(CloudStatus kind, RenderPass pass, Operation<Void> draw) {
		if (ActivePack.wants("clouds")) draw.call(kind, pass);
	}
}
