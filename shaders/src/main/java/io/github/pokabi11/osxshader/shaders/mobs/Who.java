// Original code of this project.
package io.github.pokabi11.osxshader.shaders.mobs;

import io.github.pokabi11.osxshader.shaders.sight.Sight;

/**
 * What is being drawn, as far as a pack asks: it may treat a creeper or a chest differently, let an item glow, and it paints what
 * was hurt red.
 *
 * @param number the pack's number for the mob or the block, -1 if it has none
 * @param item the pack's number for the item, 0 if it is none
 * @param flash how white it flashes, up to 15 (a creeper about to go off); {@link #HURT} for red
 * @param eyes for whom it is drawn: Sight.PLAYER, Sight.SUN or both
 * @param self the player's own body
 */
public record Who(Kind kind, int number, int item, int flash, int eyes, boolean self) {
	public enum Kind { OTHER, MOB, BLOCK }

	public static final int HURT = -1;
	public static final Who OTHER = new Who(Kind.OTHER, -1, 0, 0, Sight.PLAYER | Sight.SUN, false);
	/** How much of the red the game mixes in, and of the white at most. */
	private static final float RED = 77 / 255f, WHITE = 0.75f;

	public Who withItem(int item) {
		return item == this.item ? this : new Who(this.kind, this.number, item, this.flash, this.eyes, this.self);
	}

	/** {@code overlay}: where in the game's picture of such colours the right one is found: the rows up to 7 are red, in the others it gets whiter to the right. */
	public Who withFlash(int overlay) {
		int flash = this.kind == Kind.OTHER ? 0 : overlay >>> 16 < 8 ? HURT : Math.min(overlay & 0xffff, 15);
		return flash == this.flash ? this : new Who(this.kind, this.number, this.item, flash, this.eyes, this.self);
	}

	public int mob() {
		return this.kind == Kind.MOB ? this.number : -1;
	}

	public int block() {
		return this.kind == Kind.BLOCK ? this.number : -1;
	}

	/** Red, green and blue of the flash, and how much of it: entityColor. */
	public float[] color() {
		if (this.flash == HURT) return new float[] {1, 0, 0, RED};
		if (this.flash == 0) return new float[4];
		return new float[] {1, 1, 1, 1 - (int) ((1 - this.flash / 15f * WHITE) * 255) / 255f};
	}
}
