// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets TranslucentOrder hand a mesh its sorted indices. */
@Mixin(MeshData.class)
public interface MeshIndexAccess {
  @Accessor("indexBuffer")
  void osxshader$indices(ByteBufferBuilder.Result indices);
}
