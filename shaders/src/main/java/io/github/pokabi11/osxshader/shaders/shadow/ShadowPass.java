// Original code of this project.
package io.github.pokabi11.osxshader.shaders.shadow;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import io.github.pokabi11.osxshader.shaders.chunk.FaceOrder;
import io.github.pokabi11.osxshader.shaders.frame.WorldPass;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.jspecify.annotations.Nullable;

/** Draws the shadow map: the world once more, from the sun, with the pack's program "shadow". Before the world itself. */
public final class ShadowPass {
	/** What is only light, writing or a mark, by a part of its name. */
	private static final Pattern NO_SHADOW = Pattern.compile("entity_shadow|crumbling|text|outline|line_?s|debug|particle|beacon_beam|additive_visual_effect|water_mask|weather|world_border|sky|cloud");
	private static final Set<String> NO_SHADOW_SHADERS = Set.of("core/glint");

	private static @Nullable ObjectArrayList<RenderSection> sections;

	private ShadowPass() {
	}

	/** While the shadow map is prepared the game goes through these instead of what the player sees. */
	public static ObjectArrayList<RenderSection> instead(ObjectArrayList<RenderSection> player) {
		return sections != null ? sections : player;
	}

	public static void draw(LevelRenderer world, FeatureRenderDispatcher.PreparedFrame mobs, GpuBufferSlice fog) {
		ActivePack pack = ActivePack.get();
		if (ShadowPace.keeping() || world.viewArea() == null || !pack.hasShadows()) {
			pack.endShadows(false);
			return;
		}
		pack.beginShadows();
		try {
			FarShadows far = FarShadows.get();
			ChunkSectionsToRender chunks = prepare(world, pack, far);
			var game = Minecraft.getInstance();
			var blocks = game.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
			var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
			RenderSystem.setShaderFog(fog);
			try (WorldPass pass = new WorldPass(pack)) {
				RenderSystem.bindDefaultUniforms(pass);
				chunks.renderGroup(ChunkSectionLayerGroup.OPAQUE, pass, sampler, blocks, null, false, false);
				if (far != null) far.draw(pass, chunks, sampler, blocks);
				mobs.executeSolid(pass);
				pass.suspend();
				// (shadowtex1 is the map without water and glass)
				if (pack.programs().reads("shadowtex1")) pack.pictures().keepSolidShadows();
				if (pack.programs().properties.get("shadowTranslucent", "true").equals("false")) return;
				chunks.renderGroup(ChunkSectionLayerGroup.TRANSLUCENT, pass, sampler, blocks, null, false, false);
				mobs.executeTranslucent(pass);
				mobs.executeTranslucentAfterTerrain(pass);
			}
		} finally {
			pack.endShadows(true);
		}
	}

	private static ChunkSectionsToRender prepare(LevelRenderer world, ActivePack pack, @Nullable FarShadows far) {
		sections = SunView.toDraw(world.viewArea());
		if (far != null) sections = far.takeOver(sections, Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos);
		FaceOrder.lookFrom(pack.values().light());
		try {
			var rotation = pack.values().rotation();
			ChunkSectionsToRender chunks = world.isChunkRenderingUsingMultiDrawIndirect() ? world.prepareChunkRendersIndirect(rotation, false) : world.prepareChunkRenders(rotation, false);
			// (the game has done this for the frame already; a larger section may have come since)
			RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).resizeToRequestedIndexCount();
			return chunks;
		} finally {
			FaceOrder.lookFrom(null);
			sections = null;
		}
	}

	/** Whether what is drawn this way has no shadow. */
	public static boolean leavesOut(RenderPipeline pipeline) {
		String name = pipeline.getLocation().getPath();
		return NO_SHADOW.matcher(name.substring(name.lastIndexOf('/') + 1)).find()
			|| pipeline.getShaders().values().stream().anyMatch(shader -> NO_SHADOW_SHADERS.contains(shader.getPath()));
	}
}
