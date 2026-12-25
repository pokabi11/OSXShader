// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.system;

import io.github.pokabi11.osxshader.shaders.render.LeftOvers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class LeaveWorldMixin {
	/** First: no more chunks are built for a world about to close (with thousands waiting, saving would have to wait for them). */
	@Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
	private void osxshader$stopBuilding(CallbackInfo call) {
		var chunks = ((Minecraft) (Object) this).levelRenderer.sectionRenderDispatcher();
		if (chunks != null) chunks.clearCompileQueue();
	}

	@Inject(method = "updateLevelInEngines(Lnet/minecraft/client/multiplayer/ClientLevel;Z)V", at = @At("RETURN"))
	private void osxshader$left(ClientLevel now, boolean stopSounds, CallbackInfo call) {
		if (now == null) LeftOvers.ofWorld();
	}
}
