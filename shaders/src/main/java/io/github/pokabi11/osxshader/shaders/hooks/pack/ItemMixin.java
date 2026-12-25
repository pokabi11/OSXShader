// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pokabi11.osxshader.shaders.mobs.ItemNumber;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemStackRenderState.class)
public abstract class ItemMixin implements ItemNumber {
	@Unique private int osxshader$number;

	@Override
	public void osxshader$number(int number) {
		this.osxshader$number = number;
	}

	@Inject(method = "clear", at = @At("RETURN"))
	private void osxshader$forget(CallbackInfo call) {
		this.osxshader$number = 0;
	}

	@WrapMethod(method = "submit")
	private void osxshader$numbered(PoseStack pose, SubmitNodeCollector out, int light, int overlay, int outline, Operation<Void> draw) {
		if (this.osxshader$number == 0 || !ActivePack.drawing()) {
			draw.call(pose, out, light, overlay, outline);
			return;
		}
		var before = ItemNumber.begin(this.osxshader$number);
		draw.call(pose, out, light, overlay, outline);
		ItemNumber.end(before);
	}
}
