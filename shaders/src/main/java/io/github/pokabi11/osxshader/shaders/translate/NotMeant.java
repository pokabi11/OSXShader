// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

/** The program says itself, by #error, that it isn't meant to run with these settings. */
public final class NotMeant extends UnsupportedOperationException {
	NotMeant(String message) {
		super(message);
	}
}
