// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

/**
 * Render passes and pipelines of one subpass in 26.4's terms. A pass has a layout made of its attachments' formats, and a pipeline
 * is compiled for a layout and only draws in passes of an equal one: both sides take it from here, by formats.
 */
public final class Passes {
  public static final GpuFormat DEPTH = GpuFormat.D32_FLOAT;

  private record Key(List<@Nullable GpuFormat> colors, @Nullable GpuFormat depth) {}

  private static final Map<Key, RenderPassLayout> LAYOUTS = new ConcurrentHashMap<>();
  private static @Nullable PipelineBuilder builder;
  private static @Nullable GpuDevice builderDevice;

  private Passes() {}

  /** colors: the format of each fragment output, null for an output that goes nowhere. */
  public static RenderPassLayout layout(List<@Nullable GpuFormat> colors, @Nullable GpuFormat depth) {
    return LAYOUTS.computeIfAbsent(
        new Key(Collections.unmodifiableList(new ArrayList<>(colors)), depth),
        key -> {
          RenderPassLayout.Builder b = RenderPassLayout.builder("OSXShader " + key);
          List<RenderPassLayout.Builder.Attachment> attachments = new ArrayList<>();
          for (GpuFormat format : key.colors) attachments.add(format == null ? null : b.withAttachment(format));
          RenderPassLayout.Builder.Attachment depthAttachment = key.depth == null ? null : b.withAttachment(key.depth);
          RenderPassLayout.Builder.Subpass subpass = b.withSubpass("main");
          for (int i = 0; i < attachments.size(); i++) subpass.withColorAttachment(attachments.get(i), i);
          if (depthAttachment != null) subpass.withDepthAttachment(depthAttachment);
          return b.build();
        });
  }

  public static RenderPassLayout color(GpuFormat format) {
    return layout(List.of(format), null);
  }

  /** Compiled on the calling thread; null when the device made no pipeline. */
  public static @Nullable CompiledRenderPipeline compile(GpuDevice device, RenderPipeline pipeline, RenderPassLayout layout, ShaderSource source) {
    PipelineBuilder b;
    synchronized (Passes.class) {
      if (builder == null || builderDevice != device) {
        builder = new PipelineBuilder(device);
        builderDevice = device;
      }
      b = builder;
    }
    return b.compilePipeline(pipeline, layout.subpass(0), source).finishCompile();
  }

  public static Builder builder(Supplier<String> label) {
    return new Builder(label);
  }

  public static final class Builder {
    private final Supplier<String> label;
    private final List<@Nullable GpuFormat> colors = new ArrayList<>();
    private final List<RenderPassDescriptor.Attachment> attachments = new ArrayList<>();
    private RenderPassDescriptor.@Nullable Attachment depth;

    private Builder(Supplier<String> label) {
      this.label = label;
    }

    public Builder withColorAttachment(GpuTextureView view) {
      return withColorAttachment(view, Optional.empty());
    }

    public Builder withColorAttachment(GpuTextureView view, Optional<? extends Vector4fc> clear) {
      colors.add(view.texture().getFormat());
      attachments.add(
          new RenderPassDescriptor.Attachment(
              view, true, true,
              clear.<RenderPassDescriptor.Attachment.ClearValue>map(c -> new RenderPassDescriptor.Attachment.ClearValue(c, 0, (byte) 0)).orElse(null)));
      return this;
    }

    public Builder withUnusedColorAttachment() {
      colors.add(null);
      return this;
    }

    public Builder withDepthAttachment(GpuTextureView view) {
      return withDepthAttachment(view, OptionalDouble.empty());
    }

    public Builder withDepthAttachment(GpuTextureView view, OptionalDouble clear) {
      depth =
          new RenderPassDescriptor.Attachment(
              view, true, true,
              clear.isPresent() ? new RenderPassDescriptor.Attachment.ClearValue(new Vector4f(), (float) clear.getAsDouble(), (byte) 0) : null);
      return this;
    }

    public RenderPassDescriptor build() {
      List<RenderPassDescriptor.Attachment> all = new ArrayList<>(attachments);
      if (depth != null) all.add(depth);
      GpuTextureView first = all.getFirst().textureView();
      return new RenderPassDescriptor(
          label,
          layout(colors, depth == null ? null : depth.textureView().texture().getFormat()),
          List.copyOf(all),
          new RenderPass.RenderArea(0, 0, first.getWidth(0), first.getHeight(0)));
    }
  }
}
