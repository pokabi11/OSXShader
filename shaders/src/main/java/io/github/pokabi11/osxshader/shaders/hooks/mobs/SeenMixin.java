// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.mobs;

import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import io.github.pokabi11.osxshader.shaders.sight.Sight;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin({EntityRenderState.class, BlockEntityRenderState.class})
public abstract class SeenMixin implements Drawing.Seen {
	@Unique private int osxshader$eyes = Sight.PLAYER | Sight.SUN;
	@Unique private boolean osxshader$self;

	@Override
	public void osxshader$note(int eyes, boolean self) {
		this.osxshader$eyes = eyes;
		this.osxshader$self = self;
	}

	@Override
	public Who osxshader$who(Who.Kind kind, int number) {
		return new Who(kind, number, 0, 0, this.osxshader$eyes, this.osxshader$self);
	}
}
