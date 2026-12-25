// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.sight;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What a mob's renderer tells the game before it is drawn. */
@Mixin(EntityRenderer.class)
public interface CullBox {
	@Invoker("affectedByCulling")
	boolean osxshader$canBeCulled(Entity entity);

	@Invoker("getBoundingBoxForCulling")
	AABB osxshader$box(Entity entity, float partialTick);
}
