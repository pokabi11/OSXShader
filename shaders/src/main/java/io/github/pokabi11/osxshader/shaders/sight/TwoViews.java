// Original code of this project.
package io.github.pokabi11.osxshader.shaders.sight;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

/** What the player sees and what the sun sees, as one view for the game's own tests; remembers which of the two said yes. */
public final class TwoViews extends Frustum {
	/** Shadows start a little outside of what the sun is asked for. */
	private static final double MARGIN = 16;
	private final Frustum player, sun;
	private int said = -1;

	public TwoViews(Frustum player, Frustum sun) {
		super(player);
		this.player = player;
		this.sun = sun;
	}

	/** Before the next mob, whose renderer may ask for several boxes, or for none. */
	public void forget() {
		this.said = -1;
	}

	@Override
	public boolean isVisible(AABB box) {
		int now = (this.player.isVisible(box) ? Sight.PLAYER : 0) | (this.sun.isVisible(box.inflate(MARGIN)) ? Sight.SUN : 0);
		this.said = Math.max(this.said, 0) | now;
		return now != 0;
	}

	boolean asked() {
		return this.said >= 0;
	}

	boolean player() {
		return (this.said & Sight.PLAYER) != 0;
	}

	boolean sun() {
		return (this.said & Sight.SUN) != 0;
	}
}
