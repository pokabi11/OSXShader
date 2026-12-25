// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import io.github.pokabi11.osxshader.shaders.chunk.BuildNotes;
import io.github.pokabi11.osxshader.shaders.chunk.FacePen;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One layer of a section, while it is built. The faces for a pack go into the same memory, only written differently. */
@Mixin(SectionBufferBuilder.class)
public abstract class FacesMixin implements FacePen.Owner {
	@Unique private BuildNotes osxshader$notes;
	@Unique private FacePen osxshader$pen;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void osxshader$begin(ByteBufferBuilder paper, PrimitiveTopology shape, ChunkSectionLayer layer, CallbackInfo call) {
		this.osxshader$notes = BuildNotes.current();
		if (this.osxshader$notes != null && this.osxshader$notes.pack() != null) this.osxshader$pen = new FacePen(paper, this.osxshader$notes.pack());
	}

	@Override
	public FacePen osxshader$pen(boolean fluid) {
		return this.osxshader$pen == null ? null : this.osxshader$pen.face(this.osxshader$notes.number(fluid));
	}

	@Inject(method = "addQuad(FFFLnet/minecraft/client/resources/model/geometry/BakedQuad;Lcom/mojang/blaze3d/vertex/QuadInstance;)V", at = @At("HEAD"), cancellable = true)
	private void osxshader$block(float x, float y, float z, BakedQuad face, QuadInstance look, CallbackInfo call) {
		FacePen pen = this.osxshader$pen(false);
		if (pen == null) return;
		int glow = face.materialInfo().lightEmission();
		for (int i = 0; i < 4; i++) osxshader$corner(pen, x, y, z, face, i, look.getColor(), look.getBrightness(i), look.getLightCoordsWithEmission(i, glow));
		call.cancel();
	}

	@Inject(method = "addFluidQuad", at = @At("HEAD"), cancellable = true)
	private void osxshader$fluid(float x, float y, float z, BakedQuad face, int color, int shade, int light, CallbackInfo call) {
		FacePen pen = this.osxshader$pen(true);
		if (pen == null) return;
		for (int i = 0; i < 4; i++) osxshader$corner(pen, x, y, z, face, i, color, shade, light);
		call.cancel();
	}

	@Unique
	private static void osxshader$corner(FacePen pen, float x, float y, float z, BakedQuad face, int i, int color, int shade, int light) {
		var at = face.position(i);
		long picture = face.packedUV(i);
		pen.corner(x + at.x(), y + at.y(), z + at.z(), color, shade & 255, UVPair.unpackU(picture), UVPair.unpackV(picture), light);
	}

	@Inject(method = "build", at = @At("HEAD"), cancellable = true)
	private void osxshader$done(CallbackInfoReturnable<MeshData> call) {
		if (this.osxshader$pen != null) call.setReturnValue(this.osxshader$pen.build());
	}
}
