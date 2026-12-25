// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.GlslCompiler;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import io.github.pokabi11.osxshader.shaders.translate.SpirvCache;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.ShaderDefines;
import org.spongepowered.asm.mixin.Mixin;

/** A pack's program that was compiled before comes from the disk. */
@Mixin(GlslCompiler.class)
public abstract class CompiledBeforeMixin {
	@WrapMethod(method = "compileToSpv")
	private ByteBuffer osxshader$keep(String name, String source, ShaderType stage, ShaderDefines defines, ShaderSource includes, DeviceInfo device, Operation<ByteBuffer> compile) {
		String kept = SpirvCache.name(name, stage, source, defines.asSourceDirectives());
		ByteBuffer code = SpirvCache.get(kept);
		if (code == null) SpirvCache.put(kept, code = compile.call(name, source, stage, defines, includes, device));
		return code;
	}
}
