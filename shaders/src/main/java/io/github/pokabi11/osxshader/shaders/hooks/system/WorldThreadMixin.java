// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.system;

import io.github.pokabi11.osxshader.shaders.system.Threads;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The thread of a world on this computer. */
@Mixin(MinecraftServer.class)
abstract class WorldThreadMixin {
	@Inject(method = "runServer", at = @At("HEAD"))
	private void osxshader$begins(CallbackInfo info) {
		Threads.world();
	}
}
