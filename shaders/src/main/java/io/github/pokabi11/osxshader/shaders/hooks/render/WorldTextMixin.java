// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.render;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import io.github.pokabi11.osxshader.shaders.render.SmallWorld;
import java.util.List;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRendererMap;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Name tags and holograms wait for the full-size picture. (Not those of Improved Transparency: they are drawn into its own.) */
@Mixin(targets = "net.minecraft.client.renderer.feature.FeatureRenderDispatcher$PreparedGroup")
public abstract class WorldTextMixin {
	@Shadow @Final private FeatureRendererType<?> featureType;

	@WrapMethod(method = "execute")
	private void osxshader$later(FeatureFrameContext frame, OitStage stage, RenderPass pass, FeatureRendererMap renderers, List<SubmitNode> texts, Operation<Void> draw) {
		if (SmallWorld.drawing() && stage == null && this.featureType == TextFeatureRenderer.TYPE)
			SmallWorld.later(fullSize -> draw.call(frame, null, fullSize, renderers, texts));
		else draw.call(frame, stage, pass, renderers, texts);
	}
}
