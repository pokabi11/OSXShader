// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import io.github.pokabi11.osxshader.shaders.mobs.Who;
import io.github.pokabi11.osxshader.shaders.library.PackIds;
import io.github.pokabi11.osxshader.shaders.library.pack.Formulas;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import io.github.pokabi11.osxshader.shaders.library.pack.PassConstants;
import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

/**
 * What packs' programs and formulas can ask about the game, by the names of OptiFine and Iris (their documentation says what each
 * means). A value is only worked out when someone asks for it, and then once a frame. Only what the player's own screen shows or
 * the game tells its player anyway.
 */
public final class Values {
	/** One of them: a number, or several that belong together. */
	static class Value {
		private final double[] numbers;
		private final Consumer<double[]> find;
		private final Values all;
		/** Different for each thing that is drawn. */
		private final boolean ofDraw;
		/** Packs know it as an int. */
		final boolean whole;
		private long when = -1;

		private Value(Values all, int size, boolean whole, boolean ofDraw, Consumer<double[]> find) {
			this.all = all;
			this.numbers = new double[size];
			this.whole = whole;
			this.ofDraw = ofDraw;
			this.find = find;
		}

		int size() {
			return this.numbers.length;
		}

		double[] now() {
			if (this.ofDraw || this.when != this.all.turn) {
				this.when = this.all.turn;
				this.find.accept(this.numbers);
			}
			return this.numbers;
		}
	}

	/**
	 * What is being drawn.
	 *
	 * @param stage for renderStage
	 * @param alpha for alphaTestRef
	 * @param sheet width and height of the sheet that its picture is on, -1 for that of the blocks
	 * @param screen it covers the whole screen
	 * @param shadow it goes into the shadow map
	 */
	record Draw(int stage, float alpha, Who who, long sheet, boolean screen, boolean shadow) {
		static final Draw NOTHING = new Draw(0, 0, Who.OTHER, -1, false, false);
	}

	private static final Pattern OF_MATRIX = Pattern.compile("(\\w+)\\.([0-3])\\.([0-3])");
	private static final int TICKS = 20, DAY = 24000, SECONDS_OF_DAY = 86400;
	/** The number OpenGL has for fog that gets thicker evenly. */
	private static final int EVEN_FOG = 9729;
	/** The sun and the moon are put this far away. */
	private static final float FAR_AWAY = 100;
	/** The counter of seconds starts again after an hour: a float would become too coarse. */
	private static final int LONGEST_COUNT = 3600;
	/** After such a pause, or such a way within a frame (blocks), nothing is as it was. */
	private static final double PAUSE = 1, JUMP = 64;
	private static final double FIRST_FRAME = 1.0 / 60, SHORTEST_FRAME = 1e-4;
	private static final Matrix4fc SCREEN = new Matrix4f().setOrtho(0, 1, 0, 1, 0, 1);

	private final Map<String, Value> table = new HashMap<>();
	private final PackIds numbers;
	/** The pack wants shadows from the flashes in the End. */
	private final boolean flashShadows;
	private @Nullable Formulas formulas;
	private @Nullable Map<String, Integer> biomes;
	private @Nullable Registry<Biome> biomesOf;

	/** Goes up when values are different from before. */
	private long turn;
	private Draw draw = Draw.NOTHING;
	private final long started = System.nanoTime();
	private long last;
	private int count;
	private double seconds;
	private boolean fresh, any;
	private int width, height;

	// what this frame shows (let go of when the player leaves the world)
	private @Nullable Minecraft game;
	private @Nullable ClientLevel level;
	private LevelRenderState world;
	private CameraRenderState camera;
	private EnvironmentAttributeProbe around;
	private @Nullable Entity entity;
	private @Nullable LivingEntity living;
	private @Nullable LocalPlayer player;
	private float partial;
	private Vec3 at = Vec3.ZERO, before = Vec3.ZERO;
	private PassConstants wishes = PassConstants.NONE;

	private final Matrix4f projection = new Matrix4f(), view = new Matrix4f(), rotation = new Matrix4f(), swaying = new Matrix4f();
	private final Matrix4f projectionBefore = new Matrix4f(), viewBefore = new Matrix4f(), shadowProjection = new Matrix4f(), shadowView = new Matrix4f();
	/** The last blocks in front of the eyes that are not drawn. */
	private double near;
	private float sunAngle;
	private final Vector3f sun = new Vector3f(), moon = new Vector3f(), light = new Vector3f(), flash = new Vector3f();

	// what follows slowly
	private double wet, eyeBlock, eyeSky, centre;
	private float centreNow = 1, flashBefore;

	public Values(PackIds numbers, boolean flashShadows) {
		this.numbers = numbers;
		this.flashShadows = flashShadows;
		this.time();
		this.cameras();
		this.sky();
		this.air();
		this.body();
		this.hands();
		this.surroundings();
		this.drawn();
	}

	// ---- the table ----

	private void add(String name, int size, boolean whole, boolean ofDraw, Consumer<double[]> find) {
		this.table.put(name, new Value(this, size, whole, ofDraw, find));
	}

	private void number(String name, DoubleSupplier find) {
		this.add(name, 1, false, false, into -> into[0] = find.getAsDouble());
	}

	/** One that Iris hands over as an int: a pack that declares it as a float gets nothing there, and is made for that. */
	private void whole(String name, DoubleSupplier find) {
		this.add(name, 1, true, false, into -> into[0] = find.getAsDouble());
	}

	private void flag(String name, BooleanSupplier find) {
		this.number(name, () -> find.getAsBoolean() ? 1 : 0);
	}

	private void several(String name, int size, Supplier<double[]> find) {
		this.add(name, size, false, false, into -> System.arraycopy(find.get(), 0, into, 0, size));
	}

	private void place(String name, Supplier<Vec3> find) {
		this.several(name, 3, () -> numbers(find.get()));
	}

	/** A direction in the world, as seen by the player, for {@link #FAR_AWAY} blocks. */
	private void direction(String name, Vector3fc inWorld) {
		this.several(name, 3, () -> {
			Vector3f seen = this.view.transformDirection(inWorld, new Vector3f()).normalize(FAR_AWAY);
			return new double[] {seen.x, seen.y, seen.z};
		});
	}

	private void matrix(String name, Supplier<Matrix4fc> find) {
		this.add(name, 16, false, false, into -> put(find.get(), into));
	}

	private void withInverse(String name, Matrix4fc matrix) {
		this.matrix(name, () -> matrix);
		this.matrix(name + "Inverse", () -> matrix.invert(new Matrix4f()));
	}

	private void ofDraw(String name, DoubleSupplier find) {
		this.add(name, 1, true, true, into -> into[0] = find.getAsDouble());
	}

	private static void put(Matrix4fc from, double[] into) {
		for (int i = 0; i < 16; i++) into[i] = from.get(i / 4, i % 4);
	}

	private static double[] numbers(Vec3 of) {
		return new double[] {of.x, of.y, of.z};
	}

	private static Vec3 floor(Vec3 of) {
		return new Vec3(Math.floor(of.x), Math.floor(of.y), Math.floor(of.z));
	}

	/** null if nobody knows it. The pack's own come first. */
	@Nullable Value find(String name) {
		if (this.formulas != null && this.formulas.definesUniform(name))
			return new Value(this, this.formulas.size(name), false, false, into -> {
				try {
					this.formulas.work(name, into);
				} catch (PackException e) {
					throw new IllegalStateException(e.getMessage(), e);
				}
			});
		return this.table.get(name);
	}

	/** For formulas, which can also name a part of a matrix (gbufferProjection.1.1: column, row) and the numbers of biomes. */
	private double @Nullable [] forFormula(String name) {
		Value value = this.table.get(name);
		if (value != null) return value.now();
		if (name.startsWith("BIOME_")) return new double[] {this.biomes().getOrDefault(name.substring("BIOME_".length()), BiomeNumbers.UNKNOWN)};
		Matcher part = OF_MATRIX.matcher(name);
		if (!part.matches() || (value = this.table.get(part.group(1))) == null || value.size() != 16) return null;
		return new double[] {value.now()[Integer.parseInt(part.group(2)) * 4 + Integer.parseInt(part.group(3))]};
	}

	private Map<String, Integer> biomes() {
		Registry<Biome> now = this.level.registryAccess().lookupOrThrow(Registries.BIOME);
		if (this.biomes == null || this.biomesOf != now) this.biomes = BiomeNumbers.all(now);
		this.biomesOf = now;
		return this.biomes;
	}

	// ---- what there is ----

	private void time() {
		this.number("frameTime", () -> this.seconds);
		this.number("frameTimeCounter", () -> (this.last - this.started) / 1e9 % LONGEST_COUNT);
		this.whole("frameCounter", () -> this.count);
		this.whole("worldTime", () -> Math.floorMod(this.level.getOverworldClockTime(), DAY));
		this.whole("worldDay", () -> Math.floorDiv(this.level.getOverworldClockTime(), DAY));
		this.several("currentDate", 3, () -> {
			LocalDateTime now = LocalDateTime.now();
			return new double[] {now.getYear(), now.getMonthValue(), now.getDayOfMonth()};
		});
		this.several("currentTime", 3, () -> {
			LocalDateTime now = LocalDateTime.now();
			return new double[] {now.getHour(), now.getMinute(), now.getSecond()};
		});
		this.several("currentYearTime", 2, () -> {
			LocalDateTime now = LocalDateTime.now();
			double gone = (now.getDayOfYear() - 1.0) * SECONDS_OF_DAY + now.toLocalTime().toSecondOfDay();
			return new double[] {gone, (double) now.toLocalDate().lengthOfYear() * SECONDS_OF_DAY - gone};
		});
	}

	private void cameras() {
		this.number("viewWidth", () -> this.width);
		this.number("viewHeight", () -> this.height);
		this.number("aspectRatio", () -> (double) this.width / this.height);
		this.number("near", () -> this.near);
		this.number("far", () -> this.game.gameRenderer.gameRenderState().optionsRenderState.renderDistance * 16);
		this.withInverse("gbufferProjection", this.projection);
		this.withInverse("gbufferModelView", this.view);
		this.matrix("gbufferPreviousProjection", () -> this.projectionBefore);
		this.matrix("gbufferPreviousModelView", () -> this.viewBefore);
		this.withInverse("shadowProjection", this.shadowProjection);
		this.withInverse("shadowModelView", this.shadowView);
		this.place("cameraPosition", () -> this.at);
		this.place("cameraPositionInt", () -> floor(this.at));
		this.place("cameraPositionFract", () -> this.at.subtract(floor(this.at)));
		this.place("previousCameraPosition", () -> this.before);
		this.place("previousCameraPositionInt", () -> floor(this.before));
		this.place("previousCameraPositionFract", () -> this.before.subtract(floor(this.before)));
		this.number("velocity", () -> this.at.distanceTo(this.before));
		this.number("centerDepthSmooth", () -> this.centre);
		this.number("screenBrightness", () -> this.game.options.gamma().get());
		this.flag("firstPersonCamera", () -> this.game.options.getCameraType().isFirstPerson());
		this.whole("hideGUI", () -> this.game.gui.hud.isHidden() ? 1 : 0);
		this.whole("currentColorSpace", () -> 0);
		this.number("textureFilteringMode", () -> 0);
		this.several("blendFunc", 4, () -> new double[4]);
		// for what the translator puts into programs
		this.withInverse("osx_Sway", this.swaying);
		this.matrix("osx_FromSun", () -> this.shadowView.mul(this.view.invert(new Matrix4f()), new Matrix4f()).mul(this.swaying));
	}

	private void sky() {
		this.number("sunAngle", () -> this.sunAngle);
		this.number("shadowAngle", () -> this.sunAngle > 0.5f ? this.sunAngle - 0.5f : this.sunAngle);
		this.direction("sunPosition", this.sun);
		this.direction("moonPosition", this.moon);
		this.direction("shadowLightPosition", this.light);
		this.direction("upPosition", new Vector3f(0, 1, 0));
		this.whole("moonPhase", () -> this.around.getValue(EnvironmentAttributes.MOON_PHASE, this.partial).index());
		this.several("skyColor", 3, () -> {
			Vector3fc colour = this.around.getValue(EnvironmentAttributes.SKY_COLOR, this.partial);
			return new double[] {colour.x(), colour.y(), colour.z()};
		});
		this.number("cloudHeight", () -> this.world.cloudHeight);
		this.number("rainStrength", () -> this.level.getRainLevel(this.partial));
		this.number("thunderStrength", () -> this.level.getThunderLevel(this.partial));
		this.number("wetness", () -> this.wet);
		this.several("lightningBoltPosition", 4, () -> new double[4]);
		this.direction("endFlashPosition", this.flash);
		this.number("endFlashIntensity", () -> this.world.skyRenderState.endFlashIntensity);
		this.number("previousEndFlashIntensity", () -> this.flashBefore);
	}

	/**
	 * Fog. The game has two at once: that of the air, which is thick in water and lava, and that at the end of the view. Packs know one,
	 * so they get the one that hides everything first.
	 */
	private void air() {
		this.several("fogColor", 3, () -> {
			Vector4fc colour = this.fog().color;
			return new double[] {colour.x(), colour.y(), colour.z()};
		});
		this.number("fogStart", this::fogStart);
		this.number("fogEnd", this::fogEnd);
		this.number("fogDensity", () -> 1);
		this.whole("fogMode", () -> EVEN_FOG);
		this.whole("fogShape", () -> this.thickAir() ? 0 : 1);
		this.whole("isEyeInWater", () -> switch (this.camera.fogType) {
			case WATER -> 1;
			case LAVA -> 2;
			case POWDER_SNOW -> 3;
			default -> 0;
		});
		this.flag("heavyFog", () -> this.game.gui.hud.getBossOverlay().shouldCreateWorldFog());
		// (gl_Fog, of old packs)
		this.several("gl_Fog_color", 4, () -> {
			Vector4fc colour = this.fog().color;
			return new double[] {colour.x(), colour.y(), colour.z(), colour.w()};
		});
		this.number("gl_Fog_start", this::fogStart);
		this.number("gl_Fog_end", this::fogEnd);
		this.number("gl_Fog_scale", () -> 1 / (this.fogEnd() - this.fogStart()));
		this.number("gl_Fog_density", () -> 1);
	}

	private FogData fog() {
		return this.camera.fogData;
	}

	private boolean thickAir() {
		return this.fog().environmentalEnd < this.fog().renderDistanceEnd;
	}

	private double fogStart() {
		return this.thickAir() ? this.fog().environmentalStart : this.fog().renderDistanceStart;
	}

	private double fogEnd() {
		// (packs divide by the difference)
		return Math.max(this.fogStart() + 0.001, this.thickAir() ? this.fog().environmentalEnd : this.fog().renderDistanceEnd);
	}

	/** Of an entity, or a mob, that the game is seen through: 0 if there is none. */
	private void ofEntity(String name, Predicate<Entity> is) {
		this.flag(name, () -> this.entity != null && is.test(this.entity));
	}

	private void ofLiving(String name, double without, ToDoubleFunction<LivingEntity> find) {
		this.number(name, () -> this.living == null ? without : find.applyAsDouble(this.living));
	}

	private void ofPlayer(String name, double without, ToDoubleFunction<LocalPlayer> find) {
		this.number(name, () -> this.player == null ? without : find.applyAsDouble(this.player));
	}

	/** The player's own. */
	private void body() {
		this.place("eyePosition", this::eyes);
		this.number("eyeAltitude", () -> this.eyes().y);
		this.place("relativeEyePosition", () -> this.at.subtract(this.eyes()));
		this.place("playerLookVector", this::look);
		this.place("playerBodyVector", () -> this.living == null ? this.look() : Vec3.directionFromRotation(0, this.living.yBodyRot));
		this.several("eyeBrightness", 2, () -> new double[] {this.lightAtEyes(LightLayer.BLOCK), this.lightAtEyes(LightLayer.SKY)});
		this.several("eyeBrightnessSmooth", 2, () -> new double[] {Math.round(this.eyeBlock), Math.round(this.eyeSky)});
		this.ofLiving("blindness", 0, mob -> {
			var effect = mob.getEffect(MobEffects.BLINDNESS);
			// (it goes away within its last second; one without an end has a length below zero)
			return effect == null ? 0 : effect.getDuration() < 0 ? 1 : Math.min(1, effect.getDuration() / (double) TICKS);
		});
		this.ofLiving("darknessFactor", 0, mob -> mob.getEffectBlendFactor(MobEffects.DARKNESS, this.partial));
		this.number("darknessLightFactor", () -> this.game.gameRenderer.gameRenderState().lightmapRenderState.darknessEffectScale);
		this.number("nightVision", () -> this.game.gameRenderer.gameRenderState().lightmapRenderState.nightVisionEffectIntensity);
		this.ofPlayer("playerMood", 0, LocalPlayer::getCurrentMood);
		this.ofPlayer("constantMood", 0, LocalPlayer::getCurrentMood);
		// how much of the most there can be; -1 for nobody
		this.ofLiving("currentPlayerHealth", -1, mob -> mob.getHealth() / Math.max(0.001, mob.getMaxHealth()));
		this.ofLiving("maxPlayerHealth", -1, LivingEntity::getMaxHealth);
		this.number("currentPlayerAir", () -> this.entity == null ? -1 : (double) this.entity.getAirSupply() / Math.max(1, this.entity.getMaxAirSupply()));
		this.number("maxPlayerAir", () -> this.entity == null ? -1 : this.entity.getMaxAirSupply());
		this.ofLiving("currentPlayerArmor", -1, mob -> mob.getArmorValue() / 50.0);
		this.number("maxPlayerArmor", () -> 50);
		this.ofPlayer("currentPlayerHunger", -1, own -> own.getFoodData().getFoodLevel() / 20.0);
		this.number("maxPlayerHunger", () -> 20);
		this.ofPlayer("isSpectator", 0, own -> own.isSpectator() ? 1 : 0);
		this.ofPlayer("isRightHanded", 1, own -> own.getMainArm() == HumanoidArm.RIGHT ? 1 : 0);
		this.ofLiving("isElytraFlying", 0, mob -> mob.isFallFlying() ? 1 : 0);
		this.ofEntity("vehicleInWater", one -> one.getVehicle() != null && one.getVehicle().isInWater());
		this.ofEntity("inSwimmingAnimation", Entity::isVisuallySwimming);
		this.ofEntity("feetInWater", Entity::isInWater);
		this.ofEntity("isRiding", Entity::isPassenger);
		// and with the names that OptiFine has for formulas
		this.ofEntity("is_alive", Entity::isAlive);
		this.ofEntity("is_burning", Entity::isOnFire);
		this.ofLiving("is_child", 0, mob -> mob.isBaby() ? 1 : 0);
		this.ofEntity("is_glowing", Entity::isCurrentlyGlowing);
		this.ofLiving("is_hurt", 0, mob -> mob.hurtTime > 0 ? 1 : 0);
		this.ofEntity("is_in_lava", Entity::isInLava);
		this.ofEntity("is_in_water", Entity::isInWater);
		this.ofEntity("is_invisible", Entity::isInvisible);
		this.ofEntity("is_on_ground", Entity::onGround);
		this.ofEntity("is_ridden", Entity::isVehicle);
		this.ofEntity("is_riding", Entity::isPassenger);
		this.ofEntity("is_sneaking", Entity::isCrouching);
		this.ofEntity("is_sprinting", Entity::isSprinting);
		this.ofEntity("is_wet", Entity::isInWaterOrRain);
	}

	private Vec3 eyes() {
		return this.entity == null ? this.at : this.entity.getEyePosition(this.partial);
	}

	private Vec3 look() {
		return this.entity == null ? new Vec3(0, 0, 1) : this.entity.getViewVector(this.partial);
	}

	/** Not at the camera, which can be a few blocks away, outside a cave. 0 to 240. */
	private double lightAtEyes(LightLayer kind) {
		BlockPos eyes = this.entity == null ? this.camera.blockPos : BlockPos.containing(this.entity.getX(), this.entity.getEyeY(), this.entity.getZ());
		return this.level.getBrightness(kind, eyes) * 16;
	}

	private void hands() {
		this.whole("heldItemId", () -> this.itemNumber(this.held(true)));
		this.whole("heldItemId2", () -> this.itemNumber(this.held(false)));
		this.whole("heldBlockLightValue", () -> shine(this.held(true)));
		this.whole("heldBlockLightValue2", () -> shine(this.held(false)));
	}

	private ItemStack held(boolean main) {
		return this.player == null ? ItemStack.EMPTY : main ? this.player.getMainHandItem() : this.player.getOffhandItem();
	}

	private int itemNumber(ItemStack item) {
		return item.isEmpty() ? -1 : this.numbers.item(item);
	}

	private static int shine(ItemStack item) {
		return item.getItem() instanceof BlockItem block ? block.getBlock().defaultBlockState().getLightEmission() : 0;
	}

	private void surroundings() {
		this.whole("biome", () -> BiomeNumbers.of(this.biome(), this.level.registryAccess().lookupOrThrow(Registries.BIOME)));
		this.whole("biome_category", () -> BiomeNumbers.kind(this.biome()));
		this.whole("biome_precipitation", () -> switch (this.biome().value().getPrecipitationAt(this.camera.blockPos, this.level.getSeaLevel())) {
			case NONE -> 0;
			case RAIN -> 1;
			case SNOW -> 2;
		});
		this.number("temperature", () -> this.biome().value().getBaseTemperature());
		this.number("rainfall", () -> this.biome().value().climateSettings.downfall());
		this.whole("heightLimit", () -> this.level.getMaxY() + 1);
		this.whole("bedrockLevel", () -> this.level.getMinY());
		this.whole("logicalHeightLimit", () -> this.level.dimensionType().logicalHeight());
		this.number("seaLevel", () -> this.level.getSeaLevel());
		this.flag("hasCeiling", () -> this.level.dimensionType().hasCeiling());
		this.flag("hasSkylight", () -> this.level.dimensionType().hasSkyLight());
		for (String kind : BiomeNumbers.KINDS) this.number("CAT_" + kind, () -> BiomeNumbers.KINDS.indexOf(kind));
		for (String kind : BiomeNumbers.WEATHER) this.number("PPT_" + kind, () -> BiomeNumbers.WEATHER.indexOf(kind));
		this.number("ambientLight", () -> this.level.dimensionType().ambientLight());
	}

	private Holder<Biome> biome() {
		return this.level.getBiome(this.camera.blockPos);
	}

	private void drawn() {
		this.ofDraw("renderStage", () -> this.draw.stage);
		this.add("alphaTestRef", 1, false, true, into -> into[0] = this.draw.alpha);
		this.ofDraw("entityId", () -> this.draw.who.mob());
		this.ofDraw("blockEntityId", () -> this.draw.who.block());
		this.ofDraw("currentRenderedItemId", () -> this.draw.who.item());
		this.add("entityColor", 4, false, true, into -> {
			for (int i = 0; i < 4; i++) into[i] = this.draw.who.color()[i];
		});
		this.add("atlasSize", 2, false, true, into -> {
			long size = this.draw.sheet;
			if (size < 0) {
				var blocks = this.game.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
				size = (long) blocks.getWidth(0) << 32 | blocks.getHeight(0);
			}
			into[0] = size >>> 32;
			into[1] = (int) size;
		});
		// The matrices of old OpenGL. What covers the screen has corners from 0 to 1, as in Iris.
		this.add("gl_ProjectionMatrix", 16, false, true, into -> put(this.draw.screen ? SCREEN : this.ofView(true), into));
		this.add("gl_ModelViewMatrix", 16, false, true, into -> put(this.draw.screen ? new Matrix4f() : this.ofView(false), into));
		this.add("gl_ModelViewProjectionMatrix", 16, false, true, into -> put(this.draw.screen ? SCREEN : this.ofView(true).mul(this.ofView(false), new Matrix4f()), into));
		this.add("gl_NormalMatrix", 9, false, true, into -> {
			Matrix3f normals = this.draw.screen ? new Matrix3f() : this.ofView(false).normal(new Matrix3f());
			for (int i = 0; i < 9; i++) into[i] = normals.get(i / 3, i % 3);
		});
		// The first is for pictures, which come as they are; the second for light, which comes as 0 to 240 and is read from the middle of 16 fields.
		this.add("gl_TextureMatrix", 8 * 16, false, false, into -> {
			Arrays.fill(into, 0);
			for (int i = 0; i < 8; i++) {
				double[] one = new double[16];
				put(i == 1 ? new Matrix4f().translation(8 / 256f, 8 / 256f, 0).scale(1 / 256f, 1 / 256f, 1) : new Matrix4f(), one);
				System.arraycopy(one, 0, into, i * 16, 16);
			}
		});
	}

	private Matrix4fc ofView(boolean projection) {
		if (projection) return this.draw.shadow ? this.shadowProjection : this.projection;
		return this.draw.shadow ? this.shadowView : this.view;
	}

	// ---- a frame ----

	/** The formulas of the pack, for the dimension the player is in now. Before programs are made ready. */
	void use(Formulas formulas) {
		this.formulas = formulas;
		this.any = false;
	}

	/** drawn: the projection the world is drawn with, with everything that makes the picture sway. */
	void begin(Minecraft game, Matrix4fc drawn, int width, int height, PassConstants wishes) {
		var state = game.gameRenderer.gameRenderState();
		Vec3 position = state.levelRenderState.cameraRenderState.pos;
		long now = System.nanoTime();
		// (never nothing, also in the first: packs divide by it)
		this.seconds = this.last == 0 ? FIRST_FRAME : Math.max(SHORTEST_FRAME, (now - this.last) / 1e9);
		this.fresh = !this.any || this.level != game.level || this.seconds > PAUSE || position.distanceTo(this.before) > JUMP;
		this.last = now;
		this.turn++;
		this.draw = Draw.NOTHING;
		this.width = width;
		this.height = height;
		this.wishes = wishes;
		this.game = game;
		this.level = game.level;
		this.world = state.levelRenderState;
		this.camera = this.world.cameraRenderState;
		this.partial = this.world.worldPartialTicks;
		this.around = game.gameRenderer.mainCamera().attributeProbe();
		this.entity = game.gameRenderer.mainCamera().entity();
		this.living = this.entity instanceof LivingEntity mob ? mob : null;
		this.player = game.player;
		this.at = position;
		this.split(drawn);
		this.lights();
		if (this.fresh) {
			this.before = this.at;
			this.projectionBefore.set(this.projection);
			this.viewBefore.set(this.view);
			this.flashBefore = this.world.skyRenderState.endFlashIntensity;
		}
		float rain = this.level.getRainLevel(this.partial);
		this.wet = this.follow(this.wet, rain, rain > this.wet ? "wetnessHalflife" : "drynessHalflife", rain > this.wet ? 600 : 200);
		this.eyeBlock = this.follow(this.eyeBlock, this.lightAtEyes(LightLayer.BLOCK), "eyeBrightnessHalflife", 10);
		this.eyeSky = this.follow(this.eyeSky, this.lightAtEyes(LightLayer.SKY), "eyeBrightnessHalflife", 10);
		this.centre = this.follow(this.centre, this.centreNow, "centerDepthHalflife", 1);
		if (this.formulas != null) {
			if (this.fresh) this.formulas.reset();
			this.formulas.next(this::forFormula, this.seconds);
		}
	}

	/** Goes half of the way in the time that the pack wishes, in ticks. */
	private double follow(double from, double to, String wish, float usual) {
		double half = this.wishes.number(wish, usual);
		return this.fresh || half <= 0 ? to : to + (from - to) * Math.pow(2, -this.seconds * TICKS / half);
	}

	/**
	 * The game puts all that makes the picture sway (steps, nausea, being hurt) into the projection. Packs work out places from the
	 * depth and expect a plain projection there, so for them it belongs to the view. Together it is the same.
	 */
	private void split(Matrix4fc drawn) {
		Matrix4fc plain = this.camera.projectionMatrix;
		// (what is left of the division is rounding: swaying keeps lines parallel)
		plain.invert(this.swaying).mul(drawn).m03(0).m13(0).m23(0).m33(1);
		this.rotation.set(this.camera.viewRotationMatrix);
		this.swaying.mul(this.rotation, this.view);
		// The game's depth goes from 1 (near) to 0, that of packs from -1 to 1: w - 2 z.
		this.projection.scaling(1, 1, -2).m32(1).mul(plain);
		// Its depth is 1 where the distance d is near: m32 - d m22 = d.
		this.near = plain.m32() / (1 + plain.m22());
	}

	/** Where the sun, the moon and the light that makes shadows are. */
	private void lights() {
		double path = Math.toRadians(this.wishes.number("sunPathRotation", 0));
		float angle = this.around.getValue(EnvironmentAttributes.SUN_ANGLE, this.partial);
		above(angle, path, this.sun);
		above(this.around.getValue(EnvironmentAttributes.MOON_ANGLE, this.partial), path, this.moon);
		double turned = angle / 360.0 + 0.25;
		this.sunAngle = (float) (turned - Math.floor(turned));
		var state = this.world.skyRenderState;
		double up = Math.toRadians(state.endFlashXAngle), around = Math.toRadians(state.endFlashYAngle);
		this.flash.set(-Math.sin(around) * Math.cos(up), -Math.sin(up), Math.cos(around) * Math.cos(up));
		boolean flashes = this.flashShadows && this.level.dimension().equals(Level.END) && this.level.endFlashState() != null;
		this.light.set(flashes ? this.flash : this.sunAngle > 0.5f ? this.moon : this.sun);
	}

	/** Straight up, turned by the time of the day (degrees) and tilted by what the pack wants. */
	private static void above(float angle, double path, Vector3f into) {
		into.set(0, 1, 0).rotateZ((float) Math.toRadians(angle)).rotateX((float) -path);
	}

	/** How the sun sees the world. */
	public void sunSees(Matrix4fc projection, Matrix4fc view) {
		this.shadowProjection.set(projection);
		this.shadowView.set(view);
		this.turn++;
	}

	void write(Block block, Draw draw, ByteBuffer into) {
		this.draw = draw;
		block.write(into);
	}

	/** centre: the depth in the middle of the picture, a few frames ago. */
	void end(float centre) {
		this.centreNow = centre;
		this.projectionBefore.set(this.projection);
		this.viewBefore.set(this.view);
		this.before = this.at;
		this.flashBefore = this.world.skyRenderState.endFlashIntensity;
		this.count = this.count + 1 & Integer.MAX_VALUE;
		this.any = true;
	}

	/** The player has left the world: nothing of it may be kept. */
	public void forget() {
		this.any = false;
		this.level = null;
		this.world = null;
		this.camera = null;
		this.around = null;
		this.entity = null;
		this.living = null;
		this.player = null;
		this.biomes = null;
		this.biomesOf = null;
	}

	/** Nothing of the frames before has to do with this one. */
	boolean fresh() {
		return this.fresh;
	}

	public PackIds numbers() {
		return this.numbers;
	}

	public Vector3fc light() {
		return this.light;
	}

	public Matrix4fc projection() {
		return this.projection;
	}

	public Matrix4fc view() {
		return this.view;
	}

	/** Without what makes the picture sway. */
	public Matrix4fc rotation() {
		return this.rotation;
	}

	public Matrix4fc sunProjection() {
		return this.shadowProjection;
	}

	public Matrix4fc sunView() {
		return this.shadowView;
	}
}
