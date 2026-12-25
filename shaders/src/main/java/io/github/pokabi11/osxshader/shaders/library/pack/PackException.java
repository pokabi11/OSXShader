// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.io.IOException;

/** Something in a pack we can't use; the message is written for the player. */
public final class PackException extends IOException {
  public PackException(String message) {
    this(message, null);
  }

  public PackException(String message, Throwable cause) {
    super(message, cause);
  }
}
