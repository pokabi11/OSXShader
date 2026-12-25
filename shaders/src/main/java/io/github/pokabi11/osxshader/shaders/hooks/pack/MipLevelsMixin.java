// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 26.4 refuses to sample a texture the pass draws into, comparing whole textures. A mipmap pass reads one level and draws the
 * next, which is legal: refused only when the levels overlap.
 */
@Mixin(FrontendRenderPass.class)
public abstract class MipLevelsMixin {
  @Shadow @Final private List<GpuTextureView> attachmentTextureViews;

  @WrapOperation(
      method = "setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V",
      at = @At(value = "INVOKE", target = "Ljava/util/List;contains(Ljava/lang/Object;)Z"))
  private boolean osxshader$overlappingLevels(List<?> textures, Object texture, Operation<Boolean> original,
      @Local(argsOnly = true) GpuTextureView view) {
    if (!original.call(textures, texture)) return false;
    for (GpuTextureView attachment : attachmentTextureViews)
      if (attachment.texture() == texture && attachment.baseMipLevel() < view.baseMipLevel() + view.mipLevels()
          && view.baseMipLevel() < attachment.baseMipLevel() + attachment.mipLevels()) return true;
    return false;
  }
}
