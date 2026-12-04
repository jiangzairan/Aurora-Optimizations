package dev.aurora.client.mixin;

import dev.aurora.client.AuroraClient;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
	@Inject(method = "prepareChunkRenders", at = @At("HEAD"))
	private void aurora$cullSeparate(Matrix4fc modelViewMatrix,
									 CallbackInfoReturnable<ChunkSectionsToRender> callbackInfo) {
		AuroraClient.applySectionCulling();
	}

	@Inject(method = "resetLevelRenderData", at = @At("HEAD"))
	private void aurora$resetCulling(CallbackInfo callbackInfo) {
		AuroraClient.resetSectionCulling();
	}
}
