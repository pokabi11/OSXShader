// Original code of this project.
package io.github.pokabi11.osxshader.hooks.speed;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import io.github.pokabi11.osxshader.speed.EntityBuffer;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.ARGB;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BufferBuilder.class)
abstract class BufferBuilderMixin implements VertexConsumer, EntityBuffer {
  @Unique private static final Vector3f osxshader$moved = new Vector3f();
  @Shadow @Final private static int MAX_VERTEX_COUNT;
  @Shadow @Final private ByteBufferBuilder buffer;
  @Shadow @Final private PrimitiveTopology primitiveTopology;
  @Shadow @Final private boolean entityFormat;
  @Shadow @Final private int vertexSize;
  @Shadow private long vertexPointer;
  @Shadow private int vertices, elementsToFill;
  @Shadow private boolean building;

  @Override
  public long osxshader$take(int count) {
    // (lines write each vertex twice)
    if (!entityFormat || !building || elementsToFill != 0 || vertexSize != SIZE || count == 0 || primitiveTopology == PrimitiveTopology.LINES
        || vertices + count > MAX_VERTEX_COUNT) return 0;
    long start = buffer.reserve(count * SIZE);
    vertices += count;
    vertexPointer = start + (long) (count - 1) * SIZE;
    return start;
  }

  /** Items, and blocks drawn as items. */
  @Override
  public void putBakedQuad(PoseStack.Pose pose, BakedQuad quad, QuadInstance look) {
    long at = RenderSystem.isOnRenderThread() ? osxshader$take(4) : 0;
    if (at == 0) {
      VertexConsumer.super.putBakedQuad(pose, quad, look);
      return;
    }
    int normal = EntityBuffer.normal(pose.transformNormal(quad.direction().getUnitVec3f(), osxshader$moved));
    int glow = quad.materialInfo().lightEmission();
    for (int corner = 0; corner < 4; corner++, at += SIZE) {
      Vector3f place = pose.pose().transformPosition(quad.position(corner), osxshader$moved);
      long uv = quad.packedUV(corner);
      EntityBuffer.write(at, place.x, place.y, place.z, ARGB.toABGR(ARGB.scaleRGB(look.getColor(), look.getBrightness(corner))),
          UVPair.unpackU(uv), UVPair.unpackV(uv), look.overlayCoords(), look.getLightCoordsWithEmission(corner, glow), normal);
    }
  }
}
