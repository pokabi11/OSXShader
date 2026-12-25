// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.shadow;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.shadow.SunView;
import io.github.pokabi11.osxshader.shaders.sight.Sight;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game collects what a frame shows. With a shadow map that is also what the sun sees. */
@Mixin(LevelExtractor.class)
public abstract class WorldReadMixin {
	private static final String SECTIONS = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;";

	@Shadow
	private SectionUpdateTracker sectionUpdateTracker;

	@Inject(method = "extract", at = @At("HEAD"))
	private void osxshader$begin(CallbackInfo call) {
		Drawing.newFrame();
	}

	@ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE", target = SECTIONS))
	private ObjectArrayList<RenderSection> osxshader$toBuild(ObjectArrayList<RenderSection> player) {
		return SunView.toBuild(player, Minecraft.getInstance().levelRenderer.viewArea(), this.sectionUpdateTracker);
	}

	@ModifyExpressionValue(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE", target = SECTIONS))
	private ObjectArrayList<RenderSection> osxshader$withBlocks(ObjectArrayList<RenderSection> player) {
		return SunView.withBlocks(player);
	}

	@ModifyVariable(method = "extractVisibleEntities", at = @At("HEAD"), argsOnly = true)
	private Frustum osxshader$mobs(Frustum player) {
		return SunView.with(player);
	}

	/** The player doesn't see their own body, but its shadow. */
	@Inject(method = "extractVisibleEntities", at = @At("RETURN"))
	private void osxshader$self(CallbackInfo call, @Local(argsOnly = true) Camera camera, @Local(argsOnly = true) DeltaTracker time, @Local(argsOnly = true) LevelRenderState out) {
		var self = camera.entity();
		if (camera.isDetached() || self == null || self.isSpectator() || self instanceof LivingEntity living && living.isSleeping() || !SunView.exists()) return;
		Minecraft game = Minecraft.getInstance();
		var state = game.getEntityRenderDispatcher().extractEntity(self, time.getGameTimeDeltaPartialTick(!game.level.tickRateManager().isEntityFrozen(self)));
		((Drawing.Seen) state).osxshader$note(Sight.SUN, true);
		out.entityRenderStates.add(state);
	}
}
