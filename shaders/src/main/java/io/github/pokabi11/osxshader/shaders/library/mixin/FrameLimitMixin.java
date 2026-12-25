// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import io.github.pokabi11.osxshader.metal.backend.PreciseWait;
import net.minecraft.client.FramerateLimiter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Max Framerate, kept with one exact system timer. The game's own limiter sleeps roughly and then spins until the time has come,
 * and macOS may wake a rough sleep late.
 *
 * <p>Frames are due at evenly spaced times, so one frame that is a little late does not push back all later ones. After falling
 * behind by more than a whole frame the schedule starts over: missed frames are not made up for.
 */
@Mixin(FramerateLimiter.class)
abstract class FrameLimitMixin {
  @Unique private static long osxshader$due;

  @Inject(method = "limitDisplayFPS", at = @At("HEAD"), cancellable = true)
  private static void osxshader$waitForDueTime(int limit, CallbackInfo ci) {
    if (limit <= 0) return;
    ci.cancel();
    long frame = 1_000_000_000L / limit, now = System.nanoTime();
    osxshader$due += frame;
    long early = osxshader$due - now;
    // (also when the limit has just been raised or lowered, and on the first frame)
    if (early > frame || early < -frame) osxshader$due = now;
    else if (early > 0) PreciseWait.sleep(early);
  }
}
