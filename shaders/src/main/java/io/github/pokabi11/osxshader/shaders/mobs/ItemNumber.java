// Original code of this project.
package io.github.pokabi11.osxshader.shaders.mobs;

/**
 * An item that is about to be drawn keeps the number the pack has for it (item.properties), as a pack may let torches glow in the
 * hand and diamonds shine.
 */
public interface ItemNumber {
	void osxshader$number(int number);

	/** From here on what is drawn is this item, until {@link #end}. */
	static Who begin(int number) {
		return Drawing.begin(Drawing.handingIn().withItem(number));
	}

	static void end(Who before) {
		Drawing.end(before);
	}
}
