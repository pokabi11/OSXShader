// Original code of this project.
package io.github.pokabi11.osxshader.hooks.speed;

import io.github.pokabi11.osxshader.speed.Box;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ModelPart.Cube.class)
abstract class BoxMixin implements Box.Holder {
  @Shadow @Final public ModelPart.Polygon[] polygons;
  @Unique private Box osxshader$box;

  @Override
  public Box osxshader$box() {
    if (osxshader$box == null) osxshader$box = new Box(polygons);
    return osxshader$box;
  }
}
