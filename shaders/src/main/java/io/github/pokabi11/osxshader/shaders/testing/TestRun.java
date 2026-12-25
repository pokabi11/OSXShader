// Original code of this project.
package io.github.pokabi11.osxshader.shaders.testing;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pokabi11.osxshader.metal.backend.GpuMemory;
import io.github.pokabi11.osxshader.metal.backend.Measure;
import io.github.pokabi11.osxshader.shaders.chunk.BuildNotes;
import io.github.pokabi11.osxshader.shaders.chunk.FaceOrder;
import io.github.pokabi11.osxshader.shaders.chunk.Leaves;
import io.github.pokabi11.osxshader.shaders.occlusion.Occlusion;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.shadow.SunView;
import io.github.pokabi11.osxshader.shaders.library.PackSwitch;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPace;
import io.github.pokabi11.osxshader.shaders.shadow.FarShadows;
import io.github.pokabi11.osxshader.shaders.sight.Sight;
import io.github.pokabi11.osxshader.shaders.library.Choices;
import io.github.pokabi11.osxshader.shaders.library.FrameTimes;
import io.github.pokabi11.osxshader.shaders.library.WorldSize;
import io.github.pokabi11.osxshader.ui.SettingsScreen;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.server.IntegratedServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Plays a plan by itself, for our tests; never in a normal game. -Dosxshader.selftest=STEP,STEP: each step is
 * "name=value", or the file name of a shader pack, or "off". After every step it waits -Dosxshader.selftest.settle seconds,
 * logs the speed and takes a picture; after the last one it closes the game. The scripts read these lines.
 */
public final class TestRun {
	private static final Logger LOG = LoggerFactory.getLogger("osxshader-selftest");
	private static final String PLAN = System.getProperty("osxshader.selftest", "");
	private static final int SETTLE = Integer.getInteger("osxshader.selftest.settle", 3);
	private static final long SECOND = 1_000_000_000L;

	private final Minecraft game = Minecraft.getInstance();
	/** What a step's name does with its value. Runs on the thread of the test, which may wait. */
	private final Map<String, Consumer<String>> steps = new TreeMap<>();
	/** What can be switched while the game runs: "NAME=on", "NAME=off", and "ab=NAME:SECONDS" measures the difference. */
	private final Map<String, Consumer<Boolean>> switches = new TreeMap<>();

	private TestRun() {
		this.switches.put("faceorder", on -> FaceOrder.on = on);
		this.switches.put("buildnotes", on -> BuildNotes.on = on);
		this.switches.put("occlusion", on -> Occlusion.on = on);
		this.switches.put("smartleaves", Leaves::outerOnly);
		this.switches.put("sight", Sight::set);
		this.switches.put("farshadows", FarShadows::set);
		this.switches.put("halfshadows", ShadowPace::half);
		this.switches.put("receiver", on -> SunView.onlySeen = on);
		this.switches.put("clouds", on -> this.game.options.cloudStatus().set(on ? CloudStatus.FANCY : CloudStatus.OFF));
		this.switches.put("hud", on -> {
			if (this.game.gui.hud.isHidden() == on) this.game.gui.hud.toggle();
		});
		this.switches.forEach((name, flip) -> this.steps.put(name, value -> this.game.execute(() -> flip.accept(value.equals("on")))));

		this.steps.put("wait", seconds -> rest(Long.parseLong(seconds) * 1000));
		this.steps.put("ab", value -> this.compare(value.split(":")[0], Integer.parseInt(value.split(":")[1])));
		this.steps.put("cmd", command -> this.commands(List.of(command)));
		this.steps.put("cmds", file -> this.commands(lines(file)));
		this.steps.put("gputrace", none -> Measure.passes());
		this.steps.put("skipprograms", names -> ActivePack.skip = Set.of(names.split("\\+")));
		this.inGame("window", size -> this.game.getWindow().setWindowed(Integer.parseInt(size.split("x")[0]), Integer.parseInt(size.split("x")[1])));
		this.inGame("fullscreen", on -> this.game.options.fullscreen().set(!on.equals("off")));
		this.inGame("rd", chunks -> this.game.options.renderDistance().set(Integer.parseInt(chunks)));
		this.inGame("rebuild", none -> this.game.levelExtractor.allChanged());
		this.inGame("reload", none -> this.game.reloadResourcePacks());
		this.inGame("scale", part -> WorldSize.tryOut(part, null));
		this.inGame("upscaler", kind -> WorldSize.tryOut(null, kind));
		this.inGame("option", text -> {
			String[] nameAndValue = text.split("=", 2);
			System.setProperty("osxshader.shaders.option." + nameAndValue[0], nameAndValue[1]);
			PackSwitch.again();
		});
		this.inGame("break", what -> PackSwitch.frameFailed(new IllegalStateException("broken for a test")));
		this.inGame("leave", none -> this.game.disconnectFromWorld(Component.literal("")));
		this.inGame("join", world -> this.game.createWorldOpenFlows().openWorld(world, () -> say("join: failed")));
		this.inGame("video", none -> this.game.gui.setScreen(new VideoSettingsScreen(null, this.game, this.game.options)));
		this.inGame("pause", none -> this.game.gui.setScreen(new PauseScreen(true)));
		this.inGame("back", none -> this.game.gui.setScreen(null));
		this.inGame("settings", tab -> this.game.gui.setScreen(new SettingsScreen(null, SettingsScreen.Tab.valueOf(tab.toUpperCase(Locale.ROOT)))));
		this.inGame("press", name -> say("press " + name + ": " + SettingsScreen.press(this.game.gui.screen(), name, true, -1)));
		this.inGame("pressback", name -> say("press " + name + ": " + SettingsScreen.press(this.game.gui.screen(), name, false, -1)));
		this.inGame("slide", text -> say("slide " + text + ": "
			+ SettingsScreen.press(this.game.gui.screen(), text.split(":")[0], true, Double.parseDouble(text.split(":")[1]))));
		this.inGame("search", text -> SettingsScreen.search(this.game.gui.screen(), text));
		this.inGame("scroll", clicks -> {
			Screen open = this.game.gui.screen();
			open.mouseScrolled(open.width / 2.0, open.height / 2.0, 0, -Double.parseDouble(clicks));
		});
		this.inGame("uikey", key -> this.game.gui.screen().keyPressed(new KeyEvent(InputConstants.getKey("key.keyboard." + key).getValue(), 0, 0, false)));
		this.inGame("click", label -> {
			Button button = button(this.game.gui.screen().children(), label);
			if (button == null) say("click: no button " + label);
			else button.onPress(null);
		});
	}

	private void inGame(String name, Consumer<String> does) {
		this.steps.put(name, value -> this.game.execute(() -> does.accept(value)));
	}

	/** When the game starts. */
	public static void begin() {
		if (PLAN.isBlank()) return;
		Thread thread = new Thread(() -> new TestRun().play(), "osxshader-selftest");
		thread.setDaemon(true);
		thread.start();
	}

	private void play() {
		byte[] settings = read(Choices.file());
		try {
			while (this.game.level == null || this.game.player == null) rest(500);
			this.commands(List.of("time set 6000", "weather clear", "gamerule advance_time false", "gamerule advance_weather false"));
			int number = 0;
			this.look(number, "start");
			for (String step : PLAN.split(",")) {
				say("step " + ++number + ": " + step);
				this.take(step.strip());
				this.look(number, step.strip());
			}
			say("DONE");
		} catch (RuntimeException e) {
			LOG.info("[selftest] FAIL", e);
		} finally {
			rest(1500);
			if (settings != null) write(Choices.file(), settings);  // (steps choose packs as a player does, which is remembered)
			this.game.execute(this.game::stop);
		}
	}

	private void take(String step) {
		String name = step.split("=", 2)[0], value = step.contains("=") ? step.substring(name.length() + 1) : "";
		if (this.steps.containsKey(name)) {
			this.steps.get(name).accept(value);
			return;
		}
		if (!step.equals("off") && !step.endsWith(".zip")) throw new IllegalArgumentException("There is no step " + step);
		String pack = step.equals("off") ? "" : step;
		this.game.execute(() -> {
			Choices.set("pack", pack);
			PackSwitch.to(pack);
		});
	}

	/** Waits, then logs how fast the game runs and takes a picture. */
	private void look(int number, String step) {
		List<Integer> speeds = new ArrayList<>();
		long begin = System.nanoTime(), built = 0;
		while (System.nanoTime() - begin < SETTLE * SECOND || speeds.isEmpty()) {
			rest(250);
			speeds.add(this.game.getFps());
			var chunks = this.game.levelRenderer.sectionRenderDispatcher();
			if (chunks != null && chunks.getCompileQueueSize() > 0) built = System.nanoTime();
		}
		String what = number + " " + step + ": ";
		var speed = speeds.stream().mapToInt(Integer::intValue).summaryStatistics();
		var now = FrameTimes.last();
		say(what + (built == 0 ? "no chunks built" : String.format(Locale.ROOT, "chunks built for %.1f s", (built - begin) / 1e9)) + "; sections: " + BuildNotes.times());
		say(what + String.format(Locale.ROOT, "fps last %d s min %d avg %.0f max %d (scale %s, interval %.1f ms gpu %.1f ms; far shadows %s; %s)", SETTLE, speed.getMin(), speed.getAverage(),
			speed.getMax(), WorldSize.get(), now.frameMs(), now.gpuMs(), FarShadows.drawn(), FrameTimes.slowest()));
		this.game.execute(() -> {
			say(what + "gpu " + GpuMemory.census(14));
			String file = "selftest-" + number + "-" + step.replaceAll("[^\\w.-]", "_") + ".png";
			Screenshot.grab(this.game.gameDirectory, file, this.game.gameRenderer.mainRenderTarget(), 1, message -> say("screenshot " + message.getString()));
		});
		rest(1000);
	}

	/**
	 * Switches something off and on in turn, two seconds each, and logs what a frame costs either way. In turn, because a Mac that
	 * gets warm or has other work would favour whatever came first. The first half second after each change doesn't count.
	 */
	private void compare(String name, int seconds) {
		Consumer<Boolean> flip = this.switches.get(name);
		if (flip == null) throw new IllegalArgumentException("There is no switch " + name);
		ThreadMXBean threads = ManagementFactory.getThreadMXBean();
		double[][] sums = new double[2][3];
		int rounds = Math.max(seconds / 4, 1);
		for (int half = 0; half < rounds * 2; half++) {
			int on = (half + half / 2) % 2;  // (off on, on off, ...)
			this.game.execute(() -> flip.accept(on == 1));
			rest(500);
			long[] before = this.clocks(threads);
			rest(1500);
			long[] after = this.clocks(threads);
			double frames = 1e6 * (after[0] - before[0]);
			for (int i = 0; i < 3; i++) sums[on][i] += (after[i + 1] - before[i + 1]) / frames / rounds;
		}
		this.game.execute(() -> flip.accept(true));
		String[] kinds = {"frame", "gpu", "render thread"};
		StringBuilder line = new StringBuilder("ab " + name + ": ms off/on");
		for (int i = 0; i < 3; i++) line.append(String.format(Locale.ROOT, " | %s %.2f/%.2f (%+.2f)", kinds[i], sums[0][i], sums[1][i], sums[1][i] - sums[0][i]));
		say(line.toString());
	}

	/** Frames so far, then nanoseconds: the time, the graphics chip's work, the drawing thread's work. */
	private long[] clocks(ThreadMXBean threads) {
		return new long[] {FrameTimes.count(), System.nanoTime(), Measure.busyNanos(), threads.getThreadCpuTime(FrameTimes.thread())};
	}

	/** Commands with a server's rights, one after the other; "@me" is the player. */
	private void commands(List<String> commands) {
		IntegratedServer server = this.game.getSingleplayerServer();
		if (server == null) return;
		String me = this.game.getUser().getName();
		server.execute(() -> commands.stream().filter(c -> !c.isBlank()).forEach(c ->
			server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), c.strip().replace("@me", me))));
	}

	private static Button button(List<? extends GuiEventListener> parts, String label) {
		for (GuiEventListener part : parts) {
			if (part instanceof Button b && b.active && b.getMessage().getString().startsWith(label)) return b;
			Button inside = part instanceof ContainerEventHandler more ? button(more.children(), label) : null;
			if (inside != null) return inside;
		}
		return null;
	}

	private static void say(String line) {
		LOG.info("[selftest] {}", line);
	}

	private static List<String> lines(String file) {
		try {
			return Files.readAllLines(Path.of(file));
		} catch (IOException e) {
			throw new IllegalArgumentException("Can't read " + file, e);
		}
	}

	private static byte[] read(Path file) {
		try {
			return Files.exists(file) ? Files.readAllBytes(file) : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static void write(Path file, byte[] content) {
		try {
			Files.write(file, content);
		} catch (IOException e) {
			say("The settings could not be put back: " + e);
		}
	}

	private static void rest(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}
}
