// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

/** A sleep on a system timer that macOS does not delay to save power. */
public final class PreciseWait {
	private PreciseWait() {
	}

	public static void sleep(long nanos) {
		Native.sleep(nanos);
	}
}
