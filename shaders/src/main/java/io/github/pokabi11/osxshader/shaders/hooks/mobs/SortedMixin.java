// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.mobs;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where the game makes groups of what can be drawn together. */
@Mixin(targets = "net.minecraft.client.renderer.feature.FeatureRenderDispatcher$PhaseSubmitGrouper")
public abstract class SortedMixin {
	@Shadow
	@Final
	private List<SubmitNode> allSubmits;
	@Shadow
	private FeatureRenderDispatcher.PreparedGroup<?> lastGroup;

	@WrapMethod(method = "acceptFeatureGroup")
	private void osxshader$lots(FeatureRendererType<?> kind, Collection<SubmitNode> parts, boolean ordered, Operation<Void> accept) {
		for (var lot : Drawing.lots(parts, ordered)) accept.call(kind, lot, ordered);
	}

	/** What is new either joins the last group or begins one. */
	@Inject(method = "addOrExtendGroup", at = @At("HEAD"))
	private void osxshader$apart(FeatureRendererType<?> kind, boolean ordered, int from, int to, CallbackInfo call) {
		if (this.lastGroup != null && !Drawing.of(this.allSubmits.get(from)).equals(Drawing.of(this.allSubmits.get(from - 1)))) this.lastGroup = null;
	}
}
