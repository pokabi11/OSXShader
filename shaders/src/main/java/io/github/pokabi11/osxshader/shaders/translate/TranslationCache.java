// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import com.google.gson.Gson;
import io.github.pokabi11.osxshader.start.CacheFolder;
import io.github.pokabi11.osxshader.start.Fingerprint;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.ref.SoftReference;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Translated pack programs, kept: in memory as long as there is room, so that shaders go off and on at once, and on disk for the next start. */
public final class TranslationCache {
  public static final CacheFolder DISK = new CacheFolder("translated", 256L << 20);
  private static final Map<String, SoftReference<Translated>> MEMORY = new ConcurrentHashMap<>();
  private static final Gson TEXT = new Gson();

  private TranslationCache() {}

  /** What came of these inputs before, or else what the translation makes of them now. */
  static Translated get(Object[] inputs, Supplier<Translated> translation) {
    Fingerprint print = new Fingerprint(TranslationCache.class);
    for (Object input : inputs) print.add(input);
    String name = print.toString();
    SoftReference<Translated> held = MEMORY.get(name);
    Translated program = held == null ? null : held.get();
    if (program != null) return program;
    program = unpacked(DISK.get(name));
    if (program == null) {
      program = translation.get();
      DISK.put(name, packed(program));
    }
    MEMORY.put(name, new SoftReference<>(program));
    return program;
  }

  private static byte[] packed(Translated program) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (Writer out = new OutputStreamWriter(new GZIPOutputStream(bytes), StandardCharsets.UTF_8)) {
      TEXT.toJson(program, out);
    } catch (IOException e) {
      throw new IllegalStateException(e); // (memory does not fail)
    }
    return bytes.toByteArray();
  }

  private static Translated unpacked(byte[] kept) {
    if (kept == null) return null;
    try (Reader in = new InputStreamReader(new GZIPInputStream(new ByteArrayInputStream(kept)), StandardCharsets.UTF_8)) {
      return TEXT.fromJson(in, Translated.class);
    } catch (IOException | RuntimeException e) {
      return null; // (damaged: translated again)
    }
  }
}
