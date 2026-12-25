// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import io.github.pokabi11.osxshader.shaders.translate.Translated;
import io.github.pokabi11.osxshader.shaders.library.pack.PassConstants;

/**
 * One of a pack's programs.
 *
 * @param vertex the pack's text, to be translated again for each way the game draws; fragment the same
 * @param text translated
 * @param constants what it says in passing: const int colortex0Format = RGBA16F;
 * @param part draws only a part of its pictures: how large, and where from the left and the bottom; null for all
 */
public record Program(String name, String vertex, String fragment, Translated text, PassConstants constants, boolean compute, float[] part) {
	boolean last() {
		return this.name.equals("final");
	}

	/** Works on the shadow map after it is drawn. */
	boolean onShadows() {
		return this.name.startsWith("shadowcomp");
	}
}
