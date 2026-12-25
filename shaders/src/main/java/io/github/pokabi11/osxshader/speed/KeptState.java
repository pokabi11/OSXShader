// Original code of this project.
package io.github.pokabi11.osxshader.speed;

import io.github.pokabi11.osxshader.shaders.library.FrameTimes;
import java.util.function.Supplier;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

/**
 * What the game notes down about an entity in order to draw it. It makes a new note for every entity in every frame, a few kilobytes each;
 * here each entity's note is written over in the next frame. A second one in the same frame (the player, in the world and in the inventory)
 * is a new one, as the first is still to be drawn.
 */
public final class KeptState {
  /** Entities hold one of these. */
  public interface Holder {
    KeptState osxshader$kept();
  }

  private Object renderer;
  private EntityRenderState state;
  private long frame = -1;

  public EntityRenderState get(Object renderer, Supplier<EntityRenderState> fresh) {
    long now = FrameTimes.count();
    if (frame == now) return fresh.get();
    frame = now;
    if (state == null || this.renderer != renderer) {
      this.renderer = renderer;
      state = fresh.get();
    }
    return state;
  }
}
