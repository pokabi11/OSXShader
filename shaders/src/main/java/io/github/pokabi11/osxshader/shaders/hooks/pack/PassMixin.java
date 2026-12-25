// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.frame.WorldPass;
import org.spongepowered.asm.mixin.Mixin;

/** With a pack the world isn't drawn into the game's picture, but into those of the pack. */
@Mixin(FrontendCommandEncoder.class)
public abstract class PassMixin {
	@WrapMethod(method = "createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;")
	private RenderPass osxshader$intoPack(RenderPassDescriptor wanted, Operation<RenderPass> create) {
		ActivePack pack = ActivePack.get();
		return pack != null && pack.takes(wanted) ? new WorldPass(pack, wanted.layout()) : create.call(wanted);
	}
}
