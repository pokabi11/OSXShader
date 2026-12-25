// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/** What we ask of macOS itself, apart from drawing. */
public final class Mac {
	/** How much a thread matters: what the player waits for, what they will soon need, and work that can take its time. */
	public enum Urgency {
		NOW(0x21), SOON(0x19), LATER(0x11);

		private final int number;

		Urgency(int number) {
			this.number = number;
		}
	}

	private static final Linker LINKER = Linker.nativeLinker();
	private static final MethodHandle SYSCTL = system("sysctlbyname", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
		ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
	private static final MethodHandle SET_URGENCY = system("pthread_set_qos_class_self_np", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
	private static boolean awake;

	private Mac() {
	}

	private static MethodHandle system(String name, FunctionDescriptor form) {
		return LINKER.downcallHandle(LINKER.defaultLookup().findOrThrow(name), form);
	}

	/** The thread that calls this gets processor time, and the faster cores, accordingly. */
	public static void urgency(Urgency urgency) {
		try {
			int unused = (int) SET_URGENCY.invokeExact(urgency.number, 0);
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}

	/** A number macOS knows about this computer ("hw.physicalcpu"), 0 if it doesn't. */
	public static int number(String name) {
		try (Arena arena = Arena.ofConfined()) {
			MemorySegment value = arena.allocate(ValueLayout.JAVA_LONG), size = arena.allocateFrom(ValueLayout.JAVA_LONG, Long.BYTES);
			int problem = (int) SYSCTL.invokeExact(arena.allocateFrom(name), value, size, MemorySegment.NULL, 0L);
			return problem != 0 ? 0 : (int) value.get(ValueLayout.JAVA_LONG, 0);
		} catch (Throwable t) {
			throw new IllegalStateException(t);
		}
	}

	/** While on, macOS lets the game run at full speed behind other windows. */
	public static void stayAwake(boolean on) {
		if (on != awake) Native.stayAwake(on);
		awake = on;
	}

	/** The refresh rate of the screen the game is on. */
	public static int screenRate() {
		return Native.screenRate();
	}

	/** Whether that screen has several pixels to a point. */
	public static boolean fineScreen() {
		return Native.screenScale() >= 150;
	}
}
