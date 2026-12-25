// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;

/** Cells under each other, scrolling when there are more than fit. */
final class Rows extends ContainerObjectSelectionList<Rows.Row> {
  private static final int GAP = 2, BAR = 8;

  Rows(int x, int y, int wide, int high) {
    super(Minecraft.getInstance(), wide, high, y, 18);
    updateSizeAndPosition(wide, high, x, y);
  }

  void clear() {
    clearEntries();
  }

  void add(Cell cell) {
    addEntry(new Row(cell), cell.heightAt(getRowWidth()) + GAP);
  }

  Stream<Cell> cells() {
    return children().stream().map(row -> row.cell);
  }

  /** Scrolls to a cell and puts it where it will be drawn. */
  void show(Cell cell) {
    for (Row row : children())
      if (row.cell == cell) {
        centerScrollOn(row);
        cell.setRectangle(row.getWidth(), row.getHeight() - GAP, row.getX(), row.getY());
      }
  }

  @Override
  public int getRowWidth() {
    return width - BAR;
  }

  @Override
  public int getRowLeft() {
    return getX();
  }

  @Override
  protected int scrollBarX() {
    return getRight() - 6;
  }

  /** The heading of the rows in sight, kept at the top once it has scrolled away. */
  @Override
  public void extractWidgetRenderState(GuiGraphicsExtractor g) {
    super.extractWidgetRenderState(g);
    Cell heading = null;
    for (Row row : children()) {
      if (row.getY() >= getY()) break;
      if (row.cell.isHeading()) heading = row.cell;
    }
    if (heading == null) return;
    g.fill(getX(), getY(), getRight(), getY() + 13, 0xF4121315);
    g.text(Minecraft.getInstance().font, heading.getMessage(), getX() + 2, getY() + 2, Look.HEADING);
  }

  // (the screen draws the panel; the game's own list background and lines are left out)
  @Override
  protected void extractListBackground(GuiGraphicsExtractor g) {}

  @Override
  protected void extractListSeparators(GuiGraphicsExtractor g) {}

  static final class Row extends ContainerObjectSelectionList.Entry<Row> {
    private final Cell cell;

    private Row(Cell cell) {
      this.cell = cell;
    }

    @Override
    public void extractContent(GuiGraphicsExtractor g, boolean pointed) {
      cell.setRectangle(getWidth(), getHeight() - GAP, getX(), getY());
      cell.extractRenderState(g);
    }

    @Override
    public List<? extends GuiEventListener> children() {
      return List.of(cell);
    }

    @Override
    public List<? extends NarratableEntry> narratables() {
      return List.of(cell);
    }
  }
}
