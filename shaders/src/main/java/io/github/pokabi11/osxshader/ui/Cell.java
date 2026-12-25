// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import java.time.Duration;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The one building block of our settings: a flat field with a name on the left and, for a setting, its value on the right. A name too
 * long for its field goes on in the next line; nothing is cut off. What it is shows in its shape: a switch, arrows, a bar.
 */
final class Cell extends AbstractWidget {
  private static final int SIDE = 6, LINE = 9, ARROW = 9, SWITCH = 16;

  private enum Kind { HEADING, NOTE, BUTTON, SWITCH, CHOICE, SLIDER }

  private final Kind kind;
  private final Component name;
  private Supplier<Component> value = Component::empty;
  private IntConsumer act = number -> {};
  private BooleanSupplier usable = () -> true, marked = () -> false, on = () -> false, changed = () -> false;
  private int valueRoom;
  /** Of a slider: how many stops, which one is set, which one the mouse holds (-1: none). */
  private int stops, held = -1;
  private IntSupplier stop = () -> 0;
  private boolean centred;

  private Cell(Kind kind, Component name) {
    super(0, 0, 100, 16, name);
    this.kind = kind;
    this.name = name;
    this.centred = kind == Kind.BUTTON;
  }

  /** Over a group of settings; stays in sight while they scroll (see {@link Rows}). */
  static Cell heading(String text) {
    Cell cell = new Cell(Kind.HEADING, Component.literal(text).withColor(Look.HEADING & 0xFFFFFF));
    cell.active = false;
    return cell;
  }

  /** Text only. */
  static Cell note(Component text) {
    Cell cell = new Cell(Kind.NOTE, text);
    cell.active = false;
    return cell;
  }

  static Cell button(Component name, Runnable press) {
    Cell cell = new Cell(Kind.BUTTON, name);
    cell.act = direction -> press.run();
    return cell;
  }

  /** {@code step} gets 1 for the next value, -1 for the one before. */
  static Cell choice(Component name, Supplier<Component> value, IntConsumer step) {
    Cell cell = new Cell(Kind.CHOICE, name);
    cell.value = value;
    cell.act = step;
    return cell;
  }

  /** On or off, drawn as a switch. */
  static Cell onOff(Component name, BooleanSupplier on, Runnable change) {
    Cell cell = new Cell(Kind.SWITCH, name);
    cell.on = on;
    cell.act = direction -> change.run();
    return cell;
  }

  /** {@code title} names a stop, {@code set} gets the new stop once the mouse lets go. */
  static Cell slider(Component name, int stops, IntSupplier stop, java.util.function.IntFunction<Component> title, IntConsumer set) {
    Cell cell = new Cell(Kind.SLIDER, name);
    cell.stops = stops;
    cell.stop = stop;
    cell.act = set;
    cell.value = () -> title.apply(cell.at());
    return cell;
  }

  /** The pack author's own words about it, beside the mouse after a moment. */
  Cell help(String words) {
    setTooltip(Tooltip.create(Component.literal(words)));
    setTooltipDelay(Duration.ofMillis(500));
    return this;
  }

  /** While true, the value is shown in amber. */
  Cell changed(BooleanSupplier when) {
    changed = when;
    return this;
  }

  boolean isHeading() {
    return kind == Kind.HEADING;
  }

  private boolean isText() {
    return kind == Kind.NOTE || kind == Kind.HEADING;
  }

  /** Greyed out while this is false. */
  Cell usable(BooleanSupplier when) {
    usable = when;
    active = when.getAsBoolean();
    return this;
  }

  /** Shown as the chosen one while this is true. */
  Cell marked(BooleanSupplier when) {
    marked = when;
    return this;
  }

  /** A button whose name stands on the left, with a word on the right that may change; {@code longest} is kept free for it. */
  Cell row(Supplier<Component> word, String longest) {
    value = word;
    valueRoom = font().width(longest);
    centred = false;
    return this;
  }

  /** Has the keyboard's attention. (A click leaves that behind too; then it is of no interest.) */
  boolean isChosenByKey() {
    return isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
  }

  private static Font font() {
    return Minecraft.getInstance().font;
  }

  private int at() {
    return held >= 0 ? held : Math.clamp(stop.getAsInt(), 0, stops - 1);
  }

  private int valueWidth() {
    if (kind == Kind.SWITCH) return SWITCH + 8;
    int wide = Math.max(valueRoom, font().width(value.get()));
    return wide == 0 ? 0 : wide + 8 + (kind == Kind.CHOICE ? 2 * ARROW : 0);
  }

  private List<FormattedCharSequence> lines(int wide) {
    // (a value longer than half the field may not squeeze the name into nothing)
    return font().split(name, Math.max(wide / 3, wide - 2 * SIDE - valueWidth()));
  }

  int heightAt(int wide) {
    return lines(wide).size() * LINE + (kind == Kind.HEADING ? 6 : kind == Kind.NOTE ? 4 : 8);
  }

  @Override
  public Component getMessage() {
    // (asked for by the superclass constructor too, before there is a name)
    if (name == null) return super.getMessage();
    Component now = kind == Kind.SWITCH ? Component.literal(on.getAsBoolean() ? "On" : "Off") : value.get();
    return now.getString().isEmpty() ? name : name.copy().append(": ").append(now);
  }

  String plainName() {
    return name.getString().replaceAll("§.", "");
  }

  @Override
  protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
    if (!isText()) active = usable.getAsBoolean();
    Font font = font();
    int left = getX(), top = getY(), right = getRight(), bottom = getBottom();
    if (!isText()) {
      boolean on = marked.getAsBoolean();
      g.fill(left, top, right, bottom, !active ? Look.FIELD_IDLE : isHovered() ? Look.FIELD_POINTED : on ? Look.FIELD_CHOSEN : Look.FIELD);
      if (on) g.fill(left, top, left + 2, bottom, Look.HEADING);
      if (kind == Kind.SLIDER) {
        int end = left + (stops < 2 ? 0 : (right - left - 3) * at() / (stops - 1));
        g.fill(left, bottom - 2, end, bottom, 0xFF000000 | Look.ACCENT);
        g.fill(end, bottom - (isHovered() || held >= 0 ? 6 : 4), end + 3, bottom, Look.TEXT);
      }
      if (isChosenByKey()) g.outline(left, top, right - left, bottom - top, Look.HEADING);
      if (isHovered()) handleCursor(g);
    }
    int colour = kind == Kind.NOTE ? Look.NOTE : active || isText() ? Look.TEXT : Look.IDLE;
    List<FormattedCharSequence> lines = lines(getWidth());
    int y = top + (getHeight() - lines.size() * LINE) / 2 + 1, side = isText() ? 2 : SIDE;
    if (kind == Kind.HEADING) y = bottom - lines.size() * LINE - 1;
    for (FormattedCharSequence line : lines) {
      g.text(font, line, centred ? left + (getWidth() - font.width(line)) / 2 : left + side, y, colour);
      y += LINE;
    }
    int middle = top + (getHeight() - LINE) / 2 + 1, tint = 0xFF000000 | (changed.getAsBoolean() ? Look.CHANGED : Look.NEUTRAL);
    if (kind == Kind.SWITCH) {
      boolean now = on.getAsBoolean();
      int x = right - SIDE - SWITCH, up = middle - 1;
      g.fill(x, up, x + SWITCH, up + 9, active ? 0xFF000000 | (now ? Look.ON : Look.IDLE_SWITCH) : Look.IDLE_SWITCH | 0x80000000);
      g.fill(now ? x + SWITCH - 8 : x + 1, up + 1, now ? x + SWITCH - 1 : x + 8, up + 8, Look.TEXT);
      if (changed.getAsBoolean()) g.fill(x - 5, up + 3, x - 2, up + 6, tint);
      return;
    }
    Component now = value.get();
    if (now.getString().isEmpty()) return;
    boolean choice = kind == Kind.CHOICE;
    int at = right - SIDE - (choice ? ARROW : 0) - font.width(now);
    g.text(font, now, at, middle, active ? tint : Look.IDLE);
    if (!choice) return;
    boolean back = isHovered() && overBack(g.mouseX()), next = isHovered() && !back;
    g.text(font, "<", at - ARROW, middle, active && back ? Look.HEADING : Look.IDLE);
    g.text(font, ">", right - SIDE - 5, middle, active && next ? Look.HEADING : Look.IDLE);
  }

  private boolean overBack(double x) {
    int start = getRight() - SIDE - ARROW - font().width(value.get()) - ARROW;
    return kind == Kind.CHOICE && x >= start - 4 && x < start + ARROW - 1;
  }

  private void act(int direction) {
    if (kind == Kind.SLIDER) {
      int next = Math.clamp(at() + direction, 0, stops - 1);
      if (next != at()) act.accept(next);
    } else act.accept(direction);
  }

  @Override
  protected boolean isValidClickButton(MouseButtonInfo button) {
    return button.isLeftMouse() || button.isRightMouse() && kind == Kind.CHOICE;
  }

  boolean isSlider() {
    return kind == Kind.SLIDER;
  }

  @Override
  public void onClick(MouseButtonEvent event, boolean twice) {
    if (kind == Kind.SLIDER) hold(event);
    else act(event.isRightMouse() || event.hasShiftDown() || overBack(event.x()) ? -1 : 1);
  }

  private void hold(MouseButtonEvent event) {
    held = (int) Math.round(Math.clamp((event.x() - getX()) / getWidth(), 0.0, 1.0) * (stops - 1));
  }

  @Override
  protected void onDrag(MouseButtonEvent event, double dx, double dy) {
    if (kind == Kind.SLIDER) hold(event);
  }

  @Override
  public void onRelease(MouseButtonEvent event) {
    int chosen = held;
    held = -1;
    if (chosen >= 0 && chosen != at()) act.accept(chosen);
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (!isActive()) return false;
    boolean slide = kind == Kind.SLIDER && (event.isLeft() || event.isRight());
    if (!slide && !(event.isSelection() && kind != Kind.SLIDER)) return false;
    playButtonClickSound(Minecraft.getInstance().getSoundManager());
    act(slide ? event.isLeft() ? -1 : 1 : event.hasShiftDown() ? -1 : 1);
    return true;
  }

  @Override
  protected void updateWidgetNarration(NarrationElementOutput out) {
    defaultButtonNarrationText(out);
  }
}
