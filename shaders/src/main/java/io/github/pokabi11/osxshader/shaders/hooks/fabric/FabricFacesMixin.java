// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.fabric;

import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import io.github.pokabi11.osxshader.shaders.chunk.FacePen;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With Fabric API all blocks come this way, in a method it has added (so this one has to go in after it). */
@Mixin(value = SectionBufferBuilder.class, priority = 1500)
public abstract class FabricFacesMixin {
	@Inject(method = "addQuad(FFFLnet/fabricmc/fabric/api/client/renderer/v1/mesh/QuadView;Lcom/mojang/blaze3d/vertex/QuadInstance;)V", at = @At("HEAD"), cancellable = true)
	private void osxshader$block(float x, float y, float z, QuadView face, QuadInstance look, CallbackInfo call) {
		FacePen pen = ((FacePen.Owner) this).osxshader$pen(false);
		if (pen == null) return;
		for (int i = 0; i < 4; i++)
			pen.corner(x + face.x(i), y + face.y(i), z + face.z(i), ARGB.multiply(look.getColor(), face.color(i)), look.getBrightness(i) & 255, face.u(i), face.v(i), face.lightmap(i));
		call.cancel();
	}
}
