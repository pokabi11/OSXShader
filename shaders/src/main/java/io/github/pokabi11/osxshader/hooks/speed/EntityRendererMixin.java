// Original code of this project.
package io.github.pokabi11.osxshader.hooks.speed;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pokabi11.osxshader.speed.KeptState;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderer.class)
abstract class EntityRendererMixin {
  @WrapOperation(
      method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState()Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
  private EntityRenderState osxshader$keep(EntityRenderer<?, ?> renderer, Operation<EntityRenderState> game, Entity entity, float partOfTick) {
    if (!RenderSystem.isOnRenderThread() || !(entity instanceof KeptState.Holder holder)) return game.call(renderer);
    return holder.osxshader$kept().get(renderer, () -> game.call(renderer));
  }
}
