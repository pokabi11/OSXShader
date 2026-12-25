// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import io.github.pokabi11.osxshader.start.CacheFolder;
import io.github.pokabi11.osxshader.start.Fingerprint;
import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;

/** What the game's shader compiler made of a pack's programs, kept for the next start. */
public final class SpirvCache {
  public static final CacheFolder DISK = new CacheFolder("spirv", 256L << 20);

  private SpirvCache() {}

  /** The name something is kept under; null for the game's own shaders, which are few. */
  public static String name(String program, Object stage, String source, String defines) {
    return program.startsWith("osxshader:") ? new Fingerprint(SpirvCache.class).add(program).add(stage).add(source).add(defines).toString() : null;
  }

  /** Memory of its own, which whoever takes it gives back; null if there is nothing. */
  public static ByteBuffer get(String name) {
    byte[] kept = name == null ? null : DISK.get(name);
    return kept == null ? null : MemoryUtil.memAlloc(kept.length).put(kept).flip();
  }

  public static void put(String name, ByteBuffer code) {
    if (name == null || code == null) return;
    byte[] copy = new byte[code.remaining()];
    code.get(code.position(), copy);
    DISK.put(name, copy);
  }
}
