// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.List;

/**
 * A program of a pack in the language that the game compiles, and what it needs to run.
 *
 * @param corners the text for its corners; a compute program's only one
 * @param pixels the text for its pixels
 * @param colours the number of the colour that each of its outputs goes to, or -1
 * @param constants lines like "const int shadowMapResolution = 2048;"
 * @param group for a compute program: how many run together, three numbers
 */
public record Translated(String name, String corners, String pixels, ValueList values, List<Sampler> samplers, List<Extra> extras, List<Integer> colours, String constants, List<Integer> group) {
	/** name: what the pack calls it; it is read somewhere in the program. */
	public record Sampler(String name, String type) {
		/** Its name in the text. */
		public String inShader() {
			return Words.inShader(this.name);
		}

		public boolean compares() {
			return this.type.endsWith("Shadow");
		}
	}

	public enum Kind {
		/** Read and written pixel by pixel. */
		IMAGE,
		/** Read through a sampler, but not one of the game's flat pictures. */
		TEXTURE,
		BUFFER
	}

	/** Something the game's pipelines don't know; the program has it in set 1. number: of a buffer, as the pack counts them. */
	public record Extra(String name, Kind kind, String type, int binding, int number) {
	}

	/** Only its corners count: nothing is drawn but depth. */
	public Translated withoutPixels() {
		List<Sampler> read = this.samplers.stream().filter(sampler -> this.corners.contains(" " + sampler.inShader() + ";")).toList();
		return new Translated(this.name, this.corners, "#version 450\nvoid main() {}\n", this.values, read, this.extras, List.of(), this.constants, this.group);
	}
}
