// Original code of this project.
package io.github.pokabi11.osxshader.hooks.speed;

import java.util.Optional;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.StringDecomposer;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Text is put in the order it is seen in, for languages written from right to left, and that is costly. The first letter written that way
 * is U+0590, in Hebrew; text with nothing from there on is seen in the order it is written in.
 */
@Mixin(ClientLanguage.class)
abstract class ClientLanguageMixin {
  @Shadow @Final private boolean defaultRightToLeft;

  @Inject(method = "getVisualOrder", at = @At("HEAD"), cancellable = true)
  private void osxshader$asWritten(FormattedText text, CallbackInfoReturnable<FormattedCharSequence> result) {
    if (defaultRightToLeft || text.visit(part -> part.chars().allMatch(letter -> letter < 0x590) ? Optional.empty() : FormattedText.STOP_ITERATION, Unit.INSTANCE).isPresent()) return;
    result.setReturnValue(sink -> text.visit(
        (style, part) -> StringDecomposer.iterateFormatted(part, style, sink) ? Optional.empty() : FormattedText.STOP_ITERATION, Unit.INSTANCE, Style.EMPTY).isEmpty());
  }
}
