// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.pokabi11.osxshader.shaders.render.LeftOvers;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.library.PackSwitch;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game draws one frame of the world, then the hand. */
@Mixin(GameRenderer.class)
public abstract class FrameMixin {
	/** If something goes wrong in a frame with a pack, the pack is what goes, not the game. */
	@WrapMethod(method = "renderLevel")
	private void osxshader$frame(Operation<Void> draw) {
		PackSwitch.newFrame();
		ActivePack pack = ActivePack.get();
		if (pack == null) {
			draw.call();
			return;
		}
		try {
			draw.call();
			pack.endFrame();
		} catch (RuntimeException failure) {
			PackSwitch.frameFailed(failure);
			LeftOvers.ofFrame();
			try {
				pack.abortFrame();
			} catch (RuntimeException more) {
				failure.addSuppressed(more);
			}
		}
	}

	/** Now it is known how the player looks at the world, and nothing is drawn yet. */
	@ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
	private Matrix4f osxshader$begin(Matrix4f projection) {
		ActivePack pack = ActivePack.get();
		if (pack != null) {
			pack.beginFrame(projection);
		}
		return projection;
	}

	@Inject(method = "render3dHud", at = @At("HEAD"))
	private void osxshader$hand(CallbackInfo call) {
		if (ActivePack.get() != null) ActivePack.get().beginHand();
	}

	/** The game's other way to draw glass leaves no place for a pack's programs. */
	@ModifyReturnValue(method = "useImprovedTransparency", at = @At("RETURN"))
	private boolean osxshader$glass(boolean improved) {
		return improved && ActivePack.get() == null;
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void osxshader$close(CallbackInfo call) {
		if (ActivePack.get() != null) ActivePack.get().close();
	}
}
