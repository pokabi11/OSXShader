// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import io.github.pokabi11.osxshader.shaders.translate.ValueList;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.LoggerFactory;

/**
 * The numbers that one program reads, as they lie in the memory it gets: which of the {@link Values} goes where is settled once,
 * when the program is made ready.
 */
final class Block {
	/** Numbers of the same value that lie next to each other: all of a vector, or a column of a matrix. */
	private record Run(Values.Value value, int first, int count, int at, boolean whole) {
	}

	private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();
	private static final int NUMBER = 4;

	private final List<Run> runs = new ArrayList<>();
	/** What it is before anything is known: zero, or what the pack has written down as the start. */
	private final ByteBuffer start;

	Block(ValueList list, Values values) {
		this.start = ByteBuffer.allocateDirect(list.size()).order(ByteOrder.nativeOrder());
		for (ValueList.Field field : list.fields()) {
			int columns = field.columns(), rows = field.rows(), elements = Math.max(1, field.length());
			Values.Value value = values.find(field.name());
			// (as with OpenGL: something of another size isn't taken, nor a whole number where a pack has declared another by mistake)
			if (value == null || value.size() != elements * columns * rows || value.whole && field.type().equals("float")) {
				this.keepStart(field, value == null);
				continue;
			}
			for (int element = 0; element < elements; element++)
				for (int column = 0; column < columns; column++)
					this.runs.add(new Run(value, (element * columns + column) * rows, rows, field.at() + element * field.step() + column * ValueList.COLUMN, field.whole()));
		}
	}

	private void keepStart(ValueList.Field field, boolean unknown) {
		float[] start = field.start();
		if (start != null) for (int i = 0; i < start.length; i++) put(this.start, field.at() + i * NUMBER, start[i], field.whole());
		if (TOLD.add(field.name())) LoggerFactory.getLogger("osxshader").info("The pack asks for {} {}, which {}: it is {}", field.type(), field.name(),
			unknown ? "isn't known here" : "is of another type", start == null ? "zero" : "what the pack starts with");
	}

	private static void put(ByteBuffer into, int at, double number, boolean whole) {
		if (whole) into.putInt(at, (int) number);
		else into.putFloat(at, (float) number);
	}

	int size() {
		return this.start.capacity();
	}

	boolean isEmpty() {
		return this.start.capacity() == 0;
	}

	void write(ByteBuffer into) {
		into.order(ByteOrder.nativeOrder()).put(0, this.start, 0, this.start.capacity());
		for (Run run : this.runs) {
			double[] now = run.value.now();
			for (int i = 0; i < run.count; i++) put(into, run.at + i * NUMBER, now[run.first + i], run.whole);
		}
	}
}
