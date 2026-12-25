// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import io.github.pokabi11.osxshader.shaders.library.mixin.MeshIndexAccess;

/**
 * Orders a section's see-through faces from far to near when a pack has given terrain its own vertex layout. The game's sort
 * for terrain expects the game's layout; this one asks the game for the face centres using the layout really in the buffer.
 */
public final class TranslucentOrder {
  private static final int CORNERS = 4;

  private TranslucentOrder() {}

  /** Writes the ordered indices into {@code target}; the result re-sorts the section when the camera has moved. */
  public static MeshData.SortState sort(MeshData mesh, VertexFormat layout, VertexSorting order, ByteBufferBuilder target) {
    int corners = mesh.drawState().vertexCount();
    var centres = new CompactVectorArray(corners / CORNERS);
    MeshData.decodeQuadCentroids(mesh.vertexBuffer(), corners, layout, centres, 0);
    var state = new MeshData.SortState(centres, mesh.drawState().indexType());
    ((MeshIndexAccess) mesh).osxshader$indices(state.buildSortedIndexBuffer(target, order));
    return state;
  }
}
