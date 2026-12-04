package dev.aurora.client;

import dev.aurora.Aurora;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

public final class AuroraClient implements ClientModInitializer {
	public static final int VIEW_AREA_MAX = 32;

	private static AuroraConfig config = new AuroraConfig();
	private static AdaptiveQualityController controller;
	private static boolean initialized;

	@Override
	public void onInitializeClient() {
		if (!dev.aurora.client.backend.AuroraBackendSettings.initialized()) {
			dev.aurora.client.backend.AuroraBackendSettings.load();
		}
		config = AuroraConfig.load();
		initialized = true;
		String version = FabricLoader.getInstance().getModContainer("aurora")
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("dev");
		Aurora.LOGGER.info(
				"Aurora Optimizations {} loaded (enabled={}, targetFps={}, renderDistance={}, entityDistance={}, particles={}, incremental={}, sodium={})",
				version, config.enabled, config.targetFps, config.adaptRenderDistance,
				config.adaptEntityDistance, config.adaptParticles,
				config.incrementalChunkUpdates, FabricLoader.getInstance().isModLoaded("sodium")
		);
	}

	public static AuroraConfig config() {
		return config;
	}

	/**
	 * Keep the renderer's baseline ViewArea at the maximum supported distance so
	 * manual and automatic distance changes can cull/restore sections instead of
	 * rebuilding every chunk.
	 */
	public static int viewAreaDistance(int original) {
		if (original <= 0) {
			return original;
		}
		int result = config.enabled && config.manualDistanceIncremental
				? Math.max(original, VIEW_AREA_MAX)
				: original;
		if (config.debug && result != original) {
			Aurora.LOGGER.info("Aurora preallocated ViewArea at {} chunks instead of {} for incremental distance changes",
					result, original);
		}
		return result;
	}

	public static int sodiumViewAreaDistance(int original) {
		if (!config.enabled || !config.sodiumCompatibility || !config.manualDistanceIncremental) {
			return original;
		}
		return viewAreaDistance(original);
	}

	public static void onConfigChanged() {
		if (controller != null) {
			controller.onConfigChanged();
		}
	}

	private static int tickCounter;
	private static boolean glStringsCaptured;

	public static void onTick(Minecraft minecraft) {
		tickCounter++;
		// GLFW is only safe to touch once the renderer is up, so the GL strings
		// are read a little after the first tick instead of during mod init.
		if (!glStringsCaptured && tickCounter > 40) {
			glStringsCaptured = true;
			dev.aurora.client.backend.ZinkRuntime.captureGlStrings();
		}
		if (!initialized || !config.enabled) {
			return;
		}
		if (controller == null) {
			controller = new AdaptiveQualityController(minecraft, config);
		}
		controller.tick();
	}

	public static void beforeOptionsSave() {
		if (controller != null) {
			controller.beforeOptionsSave();
		}
	}

	public static void afterOptionsSave() {
		if (controller != null) {
			controller.afterOptionsSave();
		}
	}

	public static void onVisibleSectionsRebuilt() {
		if (controller != null) {
			SectionCulling.capture(Minecraft.getInstance().levelRenderer);
		}
	}

	public static boolean debugEnabled() {
		return config.debug;
	}

	public static void logIncrementalUpdate(int distance) {
		if (config.debug) {
			Aurora.LOGGER.info("Aurora suppressed full renderer reload; incremental culling distance={}", distance);
		}
	}

	public static void logCulling(int full, int visible, int distance) {
		if (config.debug) {
			Aurora.LOGGER.info("Aurora culling pass: fullSections={}, visibleSections={}, distance={}", full, visible, distance);
		}
	}

	private static int lastSodiumCullDistance = Integer.MIN_VALUE;
	private static int lastSodiumReloadDistance = Integer.MIN_VALUE;

	public static int getCullDistanceChunks() {
		return controller == null ? 0 : controller.getCullDistanceChunks();
	}

	public static void logSodiumCull(int distance) {
		if (config.debug && distance != lastSodiumCullDistance) {
			lastSodiumCullDistance = distance;
			Aurora.LOGGER.info("Aurora Sodium culling cap active at {} chunks", distance);
		}
	}

	public static void logSodiumReloadSkip(int distance) {
		if (config.debug && distance != lastSodiumReloadDistance) {
			lastSodiumReloadDistance = distance;
			Aurora.LOGGER.info("Aurora suppressed Sodium renderer reload at {} chunks", distance);
		}
	}

	public static void applySectionCulling() {
		if (controller == null) {
			return;
		}
		SectionCulling.apply(
				Minecraft.getInstance().levelRenderer,
				controller.isIncrementalCullingActive(),
				controller.getCullDistanceChunks()
		);
	}

	public static void resetSectionCulling() {
		SectionCulling.reset();
	}

	public static boolean shouldSuppressVanillaReload() {
		return controller != null && controller.shouldSuppressVanillaReload();
	}

	public static void updateLastViewDistance(Object levelExtractor) {
		if (levelExtractor instanceof dev.aurora.client.mixin.LevelExtractorAccessor accessor) {
			accessor.aurora$setLastViewDistance(Minecraft.getInstance().options.getEffectiveRenderDistance());
		}
	}

	public static boolean shouldKeepServerChunksLoaded() {
		return controller != null && controller.shouldKeepServerChunksLoaded();
	}

	public static int serverViewDistance(int current) {
		return controller == null ? current : controller.serverViewDistance(current);
	}

	public static boolean shouldSkipSodiumReload() {
		return controller != null && controller.shouldSkipSodiumReload();
	}

	public static float capSodiumSearchDistance(float original) {
		if (controller == null) {
			return original;
		}
		float capped = controller.capSodiumSearchDistance(original);
		if (capped < original) {
			logSodiumCull(controller.getCullDistanceChunks());
		}
		return capped;
	}

	public static void onWorldUnload() {
		if (controller != null) {
			controller.onWorldUnload();
		}
		SectionCulling.reset();
	}

	public static void onShutdown() {
		if (controller != null) {
			controller.onShutdown();
		}
		SectionCulling.reset();
	}
}
