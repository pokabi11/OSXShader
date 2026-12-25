// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.pokabi11.osxshader.shaders.chunk.BuildNotes;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderSectionRegion.class)
public abstract class BlocksMixin {
	@Unique
	private static final CardinalLighting EVEN = new CardinalLighting(1, 1, 1, 1, 1, 1);

	@Redirect(method = {"getBlockState", "getFluidState"}, at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/chunk/SectionCopy;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState osxshader$noted(SectionCopy section, BlockPos at) {
		BuildNotes notes = BuildNotes.current();
		return notes == null ? section.getBlockState(at) : notes.block(section, at);
	}

	/** The game darkens the sides of blocks a little; a pack has a sun for that. */
	@ModifyReturnValue(method = "cardinalLighting", at = @At("RETURN"))
	private CardinalLighting osxshader$even(CardinalLighting theirs) {
		BuildNotes notes = BuildNotes.current();
		return notes == null || notes.pack() == null ? theirs : EVEN;
	}
}
