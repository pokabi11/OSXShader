// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.mobs;

import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import net.minecraft.client.renderer.feature.BlockModelFeatureRenderer;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Everything that can be handed in. */
@Mixin(targets = {
	"net.minecraft.client.renderer.feature.BlockModelFeatureRenderer$Submit", "net.minecraft.client.renderer.feature.CustomFeatureRenderer$Submit",
	"net.minecraft.client.renderer.feature.FlameFeatureRenderer$Submit", "net.minecraft.client.renderer.feature.ItemFeatureRenderer$Submit",
	"net.minecraft.client.renderer.feature.LeashFeatureRenderer$Submit", "net.minecraft.client.renderer.feature.ModelFeatureRenderer$Submit",
	"net.minecraft.client.renderer.feature.MovingBlockFeatureRenderer$Submit", "net.minecraft.client.renderer.feature.ShadowFeatureRenderer$Submit",
	"net.minecraft.client.renderer.feature.TextFeatureRenderer$Submit"})
public abstract class PartMixin implements Drawing.Part {
	@Unique private Who osxshader$who;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void osxshader$whose(CallbackInfo call) {
		Who who = Drawing.handingIn();
		this.osxshader$who = switch ((Object) this) {
			case ModelFeatureRenderer.Submit<?> model -> who.withFlash(model.overlayCoords());
			case ItemFeatureRenderer.Submit item -> who.withFlash(item.overlayCoords());
			case BlockModelFeatureRenderer.Submit block -> who.withFlash(block.overlayCoords());
			default -> who;
		};
	}

	@Override
	public Who osxshader$who() {
		return this.osxshader$who;
	}
}
