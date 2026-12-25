// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPass;
import io.github.pokabi11.osxshader.shaders.shadow.SunView;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.OptionsRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game draws the world. A pack's own steps go in between: shadows first, then the solid world, then light, then water and glass. */
@Mixin(LevelRenderer.class)
public abstract class WorldDrawnMixin {
	@Shadow
	@Final
	private OptionsRenderState optionsRenderState;

	/** Packs have fog of their own; the game's new one would lay a picture of its sky over the land. */
	@Inject(method = "render", at = @At("HEAD"))
	private void osxshader$fog(CallbackInfo call) {
		if (ActivePack.drawing()) this.optionsRenderState.improvedFog = false;
	}

	@Inject(method = "addMainPass", at = @At("HEAD"))
	private void osxshader$shadows(CallbackInfo call, @Local(argsOnly = true) FeatureRenderDispatcher.PreparedFrame mobs, @Local(argsOnly = true) GpuBufferSlice fog) {
		if (ActivePack.drawing()) ShadowPass.draw((LevelRenderer) (Object) this, mobs, fog);
	}

	@ModifyExpressionValue(method = "extractSectionDrawGroups", at = @At(value = "FIELD", target =
		"Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
	private ObjectArrayList<RenderSection> osxshader$forTheSun(ObjectArrayList<RenderSection> player) {
		return ShadowPass.instead(player);
	}

	@Inject(method = "executeClassicTransparency", at = @At("HEAD"))
	private void osxshader$light(CallbackInfo call, @Local(argsOnly = true) FeatureRenderDispatcher.PreparedFrame mobs, @Local(argsOnly = true) RenderPass pass,
		@Local(argsOnly = true) boolean boats) {
		if (!ActivePack.drawing()) return;
		ActivePack.get().solidDone();
		if (boats) mobs.executeWaterMask(pass);  // (no water inside them)
	}

	@Inject(method = {"close", "resetLevelRenderData", "invalidateCompiledGeometry"}, at = @At("HEAD"))
	private void osxshader$gone(CallbackInfo call) {
		SunView.forget();
	}
}
