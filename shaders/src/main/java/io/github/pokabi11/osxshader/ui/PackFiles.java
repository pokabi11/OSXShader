// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import io.github.pokabi11.osxshader.shaders.library.Choices;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import org.slf4j.LoggerFactory;

/** New shader packs, dropped on the window: copied into the packs folder. */
public final class PackFiles {
  public enum Result { ADDED, NEWER, SAME, REFUSED }

  private PackFiles() {}

  /** Under its own name; a zip of that name with other contents is replaced (a newer version), a folder is left alone. */
  public static Result add(Path from) {
    Path name = from.getFileName();
    if (name == null || name.toString().startsWith(".") || !isPack(from)) return Result.REFUSED;
    Path to = Choices.packsFolder().resolve(name.toString());
    try {
      Files.createDirectories(to.getParent());
      boolean there = Files.exists(to);
      if (there && (Files.isDirectory(to) || Files.isDirectory(from) || Files.isSameFile(from, to) || Files.mismatch(from, to) == -1)) return Result.SAME;
      // (first under a hidden name: a copy that stops half way never looks like a pack)
      Path draft = Files.createTempDirectory(to.getParent(), ".adding").resolve(name.toString());
      try {
        copy(from, draft);
        Files.move(draft, to, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        remove(draft.getParent());
      }
      return there ? Result.NEWER : Result.ADDED;
    } catch (IOException e) {
      LoggerFactory.getLogger("osxshader").warn("The shader pack {} could not be added", from, e);
      return Result.REFUSED;
    }
  }

  /** A folder with "shaders" in it, or a zip that has it at the top or one folder down. In resource packs it lies deeper. */
  private static boolean isPack(Path file) {
    if (Files.isDirectory(file)) return Files.isDirectory(file.resolve("shaders"));
    if (!file.toString().toLowerCase().endsWith(".zip")) return false;
    try (ZipFile zip = new ZipFile(file.toFile())) {
      return zip.stream().map(entry -> List.of(entry.getName().split("/")))
          .anyMatch(path -> !path.getFirst().equals("__MACOSX") && path.size() > 1 && path.subList(0, Math.min(2, path.size() - 1)).contains("shaders"));
    } catch (IOException e) {
      return false;
    }
  }

  private static void copy(Path from, Path to) throws IOException {
    try (Stream<Path> all = Files.walk(from)) {
      for (Path file : all.filter(file -> !Files.isSymbolicLink(file)).toList()) {
        Path target = to.resolve(from.relativize(file).toString());
        if (Files.isDirectory(file)) Files.createDirectories(target);
        else Files.copy(file, target);
      }
    }
  }

  /** Our own draft folder. */
  private static void remove(Path folder) throws IOException {
    try (Stream<Path> all = Files.walk(folder)) {
      for (Path file : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(file);
    }
  }
}
