// Original code of this project.
package io.github.pokabi11.osxshader.hooks.speed;

import io.github.pokabi11.osxshader.speed.KeptState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Entity.class)
abstract class EntityMixin implements KeptState.Holder {
  @Unique private KeptState osxshader$kept;

  @Override
  public KeptState osxshader$kept() {
    if (osxshader$kept == null) osxshader$kept = new KeptState();
    return osxshader$kept;
  }
}
