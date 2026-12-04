package dev.aurora.client.mixin;

import dev.aurora.client.AuroraClient;
import net.minecraft.client.renderer.ViewArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Preallocates the renderer's section storage at 32 chunks. This is shared by
 * the OpenGL and Vulkan backends, so manual and automatic distance changes can
 * cull/restore sections instead of rebuilding every chunk.
 */
@Mixin(ViewArea.class)
public class ViewAreaMixin {
	@ModifyVariable(method = "<init>", at = @At("HEAD"), argsOnly = true, index = 6)
	private static int aurora$viewAreaDistance(int renderDistance) {
		return AuroraClient.viewAreaDistance(renderDistance);
	}
}
