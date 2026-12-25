// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.pokabi11.osxshader.shaders.chunk.BuildNotes;
import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import io.github.pokabi11.osxshader.shaders.library.TranslucentOrder;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A thread builds one chunk section. */
@Mixin(SectionCompiler.class)
public abstract class BuildMixin {
	@WrapMethod(method = "compile")
	private SectionCompiler.Results osxshader$notes(SectionPos section, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers,
		Operation<SectionCompiler.Results> build) {
		BuildNotes notes = BuildNotes.begin(section, region);
		try {
			return build.call(section, region, sorting, buffers);
		} finally {
			notes.end();
		}
	}

	/** The first thing it does with each block is to look which one it is. */
	@ModifyArg(method = "compile", at = @At(value = "INVOKE", ordinal = 0, target =
		"Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockPos osxshader$at(BlockPos block) {
		BuildNotes notes = BuildNotes.current();
		if (notes != null) notes.at(block);
		return block;
	}

	/** Glass and water are sorted from far to near. */
	@WrapOperation(method = "compile", at = @At(value = "INVOKE", target =
		"Lcom/mojang/blaze3d/vertex/MeshData;sortQuads(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;)Lcom/mojang/blaze3d/vertex/MeshData$SortState;"))
	private MeshData.SortState osxshader$sort(MeshData faces, ByteBufferBuilder out, VertexSorting sorting, ChunkSectionLayer layer, Operation<MeshData.SortState> theirs) {
		return BuildNotes.current().pack() != null ? TranslucentOrder.sort(faces, PackChunks.CORNER, sorting, out) : theirs.call(faces, out, sorting, layer);
	}
}
