// Original code of this project.
package io.github.pokabi11.osxshader.start;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.PriorityQueue;
import net.fabricmc.loader.api.FabricLoader;

/** A folder of finished work, kept so that the next start is quick. What has not been used for longest goes first when it grows too big. */
public final class CacheFolder {
  private record Piece(Path file, long size, FileTime used) {}

  private final Path place;
  private final java.util.concurrent.atomic.AtomicInteger found = new java.util.concurrent.atomic.AtomicInteger(), made = new java.util.concurrent.atomic.AtomicInteger();

  /** The folder of this name among ours, and how big it may be. */
  public CacheFolder(String name, long mostBytes) {
    Path game = null;
    try {
      game = FabricLoader.getInstance().getGameDir();
    } catch (RuntimeException e) {
      // (one of our tools, without the game: nothing is kept)
    }
    place = game == null ? null : game.resolve("osxshader-cache").resolve(name);
    if (place != null) Thread.ofPlatform().daemon().priority(Thread.MIN_PRIORITY).name("osxshader cache " + name).start(() -> tidy(mostBytes));
  }

  /** "12 kept, 3 new": what was found here since the start, and what had to be made. */
  @Override
  public String toString() {
    return found + " kept, " + made + " new";
  }

  /** The content, or null if there is none. Marks it as used. */
  public byte[] get(String name) {
    if (place == null) return null;
    Path file = place.resolve(name);
    try {
      byte[] content = Files.readAllBytes(file);
      // (once a day is exact enough, and spares the disk a write for every piece at every start)
      Instant now = Instant.now();
      if (Files.getLastModifiedTime(file).toInstant().isBefore(now.minus(Duration.ofDays(1)))) Files.setLastModifiedTime(file, FileTime.from(now));
      found.incrementAndGet();
      return content;
    } catch (IOException e) {
      return null;
    }
  }

  /** Keeps something. It appears whole or not at all; if it cannot be written, it is made again next time. */
  public void put(String name, byte[] content) {
    made.incrementAndGet();
    if (place == null) return;
    try {
      Files.createDirectories(place);
      Path draft = Files.createTempFile(place, "new", ".part");
      Files.write(draft, content);
      Files.move(draft, place.resolve(name), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      // (made again next time)
    }
  }

  private void tidy(long mostBytes) {
    PriorityQueue<Piece> oldestFirst = new PriorityQueue<>((a, b) -> a.used().compareTo(b.used()));
    try {
      Files.walkFileTree(place, new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes about) throws IOException {
          boolean leftOver = file.toString().endsWith(".part") && about.lastModifiedTime().toInstant().isBefore(Instant.now().minus(Duration.ofHours(1)));
          if (leftOver) Files.delete(file);
          else oldestFirst.add(new Piece(file, about.size(), about.lastModifiedTime()));
          return FileVisitResult.CONTINUE;
        }
      });
      long all = oldestFirst.stream().mapToLong(Piece::size).sum();
      while (all > mostBytes) {
        Piece oldest = oldestFirst.remove();
        Files.deleteIfExists(oldest.file());
        all -= oldest.size();
      }
    } catch (IOException e) {
      // (no folder yet, or another game is tidying too)
    }
  }
}
