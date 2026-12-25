// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The faces of an end portal tell where they look (a layout without that passes over it). */
@Mixin(AbstractEndPortalRenderer.class)
public abstract class PortalMixin {
	@ModifyExpressionValue(method = "lambda$submitCube$1", at = @At(value = "INVOKE", target =
		"Lcom/mojang/blaze3d/vertex/VertexConsumer;addVertex(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lorg/joml/Vector3fc;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
	private static VertexConsumer osxshader$side(VertexConsumer corner, @Local Direction side, @Local(argsOnly = true) PoseStack.Pose pose) {
		return corner.setNormal(pose, side.getUnitVec3f());
	}
}
