// Original code of this project.
package io.github.pokabi11.osxshader.hooks.speed;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pokabi11.osxshader.speed.Box;
import io.github.pokabi11.osxshader.speed.EntityBuffer;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.texture.UvMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ModelPart.class)
abstract class ModelPartMixin {
  @WrapOperation(
      method = "compile",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/geom/ModelPart$Cube;compile(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
  private void osxshader$write(
      ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer receiver, int light, int overlay, int colour, Operation<Void> game) {
    VertexConsumer behind = receiver;
    UvMapping picture = null;
    // (a model whose picture is a part of a bigger one)
    if (receiver instanceof SpriteCoordinateExpander part) {
      behind = part.delegate();
      picture = part.mapping();
    }
    EntityBuffer buffer = EntityBuffer.of(behind);
    if (buffer == null || !RenderSystem.isOnRenderThread() || !((Box.Holder) cube).osxshader$box().write(buffer, pose, picture, light, overlay, colour))
      game.call(cube, pose, receiver, light, overlay, colour);
  }
}
