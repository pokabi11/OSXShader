// Original code of this project.
package io.github.pokabi11.osxshader.start;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A name for finished work, made from everything it was made of: the parts, and the build of the mod that did it (its libraries come with
 * the game version it is for). Something else goes in,
 * another name comes out, so old work can never be taken for new.
 */
public final class Fingerprint {
  private static final Map<Class<?>, byte[]> BUILDS = new ConcurrentHashMap<>();
  private final MessageDigest digest;

  /** For work done by this class and what is packed with it. */
  public Fingerprint(Class<?> worker) {
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
    add(BUILDS.computeIfAbsent(worker, Fingerprint::build));
  }

  /** The mod's file; from a folder of classes (only while developing) the time of the newest one. */
  private static byte[] build(Class<?> worker) {
    try {
      Path home = Path.of(worker.getProtectionDomain().getCodeSource().getLocation().toURI());
      if (Files.isRegularFile(home)) return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(home));
      try (var files = Files.walk(home)) {
        return ByteBuffer.allocate(8).putLong(files.mapToLong(file -> file.toFile().lastModified()).max().orElse(0)).array();
      }
    } catch (java.io.IOException | GeneralSecurityException | java.net.URISyntaxException e) {
      throw new IllegalStateException("Our own file could not be read", e);
    }
  }

  public Fingerprint add(Object part) {
    return add(String.valueOf(part).getBytes(StandardCharsets.UTF_8));
  }

  public Fingerprint add(byte[] part) {
    return add(ByteBuffer.wrap(part));
  }

  /** (its length goes in too: "ab" and "c" are not "a" and "bc") */
  public Fingerprint add(ByteBuffer part) {
    digest.update(ByteBuffer.allocate(4).putInt(0, part.remaining()));
    digest.update(part.duplicate());
    return this;
  }

  @Override
  public String toString() {
    try {
      return HexFormat.of().formatHex(((MessageDigest) digest.clone()).digest(), 0, 20);
    } catch (CloneNotSupportedException e) {
      throw new IllegalStateException(e);
    }
  }
}
