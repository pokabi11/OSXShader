// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import io.github.pokabi11.osxshader.shaders.mobs.ItemNumber;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What someone wears has its item's number, and the pattern on it that of the material it is made of. */
@Mixin(EquipmentLayerRenderer.class)
public abstract class ArmourMixin {
	private static final String LAYERS = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)I";

	@Inject(method = LAYERS, at = @At("HEAD"))
	private void osxshader$piece(CallbackInfoReturnable<Integer> call, @Local(argsOnly = true) ItemStack item, @Share("before") LocalRef<Who> before) {
		if (ActivePack.drawing() && !item.isEmpty()) before.set(ItemNumber.begin(ActivePack.get().values().numbers().item(item)));
	}

	@Inject(method = LAYERS, at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorTrim(Lnet/minecraft/resources/Identifier;Z)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
	private void osxshader$pattern(CallbackInfoReturnable<Integer> call, @Local(argsOnly = true) ItemStack item, @Share("before") LocalRef<Who> before) {
		var trim = before.get() == null ? null : item.get(DataComponents.TRIM);
		if (trim != null) trim.material().unwrapKey().ifPresent(material -> ItemNumber.begin(ActivePack.get().values().numbers().trim(material.identifier().getPath())));
	}

	@Inject(method = LAYERS, at = @At("RETURN"))
	private void osxshader$done(CallbackInfoReturnable<Integer> call, @Share("before") LocalRef<Who> before) {
		if (before.get() != null) ItemNumber.end(before.get());
	}
}
