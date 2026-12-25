// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.commands.RenderPass;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.world.level.MoonPhase;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Packs with their own sun, moon or stars turn the game's off; the others may have them cross the sky on a slant. */
@Mixin(SkyRenderer.class)
public abstract class SkyMixin {
	@WrapMethod(method = "renderSun")
	private void osxshader$sun(RenderPass pass, float strength, PoseStack pose, Operation<Void> draw) {
		if (ActivePack.wants("sun")) draw.call(pass, strength, pose);
	}

	@WrapMethod(method = "renderMoon")
	private void osxshader$moon(RenderPass pass, MoonPhase phase, float strength, PoseStack pose, Operation<Void> draw) {
		if (!ActivePack.wants("moon")) return;
		ActivePack.moon(true);
		draw.call(pass, phase, strength, pose);
		ActivePack.moon(false);
	}

	@WrapMethod(method = "renderStars")
	private void osxshader$stars(RenderPass pass, float strength, PoseStack pose, Operation<Void> draw) {
		if (ActivePack.wants("stars")) draw.call(pass, strength, pose);
	}

	/** The dark below the horizon: a pack's sky goes all the way down. */
	@WrapMethod(method = "renderSkyOccluder")
	private void osxshader$below(RenderPass pass, Vector4f colour, Operation<Void> draw) {
		if (!ActivePack.drawing()) draw.call(pass, colour);
	}

	@Inject(method = "renderSunMoonAndStars", at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER, target =
		"Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V"))
	private void osxshader$slant(CallbackInfo call, @Local(argsOnly = true) PoseStack pose) {
		if (ActivePack.drawing()) pose.rotateDegrees(Axis.ZP, ActivePack.get().sunPathDegrees());
	}
}
