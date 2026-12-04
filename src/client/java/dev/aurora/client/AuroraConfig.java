package dev.aurora.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.aurora.Aurora;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * User-facing configuration. Every runtime feature is represented here so a
 * pack author can disable it without rebuilding the mod.
 */
public final class AuroraConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public boolean enabled = true;

	/** Bumped when defaults need a one-time migration for existing files. */
	public int settingsVersion = 4;

	/** Frame rate Aurora tries to protect. */
	public int targetFps = 60;

	/** Number of one-second samples averaged before a decision. */
	public int sampleSeconds = 3;

	/** Time between two quality changes, in seconds. */
	public int cooldownSeconds = 10;

	/** Grace period after entering a world or leaving a menu. */
	public int warmupSeconds = 5;

	/** Below this percentage of target FPS, lower one tier. */
	public int lowerThresholdPercent = 90;

	/** Above this percentage of target FPS, raise one tier. */
	public int raiseThresholdPercent = 108;

	/** Below this FPS, use emergencyTierJump instead of one tier. */
	public int emergencyFps = 25;

	public int emergencyTierJump = 1;

	/** Hard cap on adaptive quality tiers. */
	public int maxTier = 8;

	/** Chunks removed/added per render-distance tier. */
	public int renderDistanceStep = 2;

	/** Never reduce render distance below this many chunks. */
	public int minRenderDistance = 4;

	public boolean adaptRenderDistance = true;
	public boolean adaptEntityDistance = true;
	public boolean adaptParticles = true;

	/** Apply changes immediately. Disable only for diagnostics. */
	public boolean autoApply = true;

	/**
	 * Keep the full baseline ViewArea and cull the draw list incrementally.
	 * When false, vanilla's full section reload path is used.
	 */
	public boolean incrementalChunkUpdates = true;

	/**
	 * Keep the integrated server's chunk radius at the baseline so lowering
	 * the client distance does not unload chunks that could be revealed again.
	 */
	public boolean keepServerChunksLoaded = true;

	/** Use Sodium's own culling path instead of only the vanilla path. */
	public boolean sodiumCompatibility = true;

	/** Temporarily restore baseline values around Options.save(). */
	public boolean protectOptionsFile = true;

	/** Restore the original video settings when leaving a world or the game. */
	public boolean restoreOnExit = true;

	/** Show a short action-bar message when the tier changes. */
	public boolean notify = true;

	/** Write quality changes to the log. */
	public boolean logChanges = true;

	/** Extra diagnostic messages for compatibility troubleshooting. */
	public boolean debug = false;

	/** Keep sampling while the window is unfocused (useful for AFK/alt-tab). */
	public boolean adaptWhenUnfocused = false;

	/** Show hover descriptions next to the cursor in the config screen. */
	public boolean showDescriptions = true;

	/** Force the Vulkan graphics backend at launch. */
	public boolean forceVulkan = true;

	/** Use the OpenGL-on-Vulkan Zink compatibility runtime. */
	public boolean forceZink = false;

	/** Development/advanced override for the extracted Zink runtime directory. */
	public String zinkRuntimePath = "";

	/**
	 * Verify the Mesa runtime in a separate JVM before it is injected. With this
	 * off Aurora refuses to load the runtime at all, because an unverified Mesa
	 * build can freeze the game inside wglMakeCurrent.
	 */
	public boolean zinkProbe = true;

	/** Upper bound for a single probe run, in seconds. */
	public int zinkProbeTimeoutSeconds = 45;

	/** "auto", or a concrete profile id: zink, zink-lazy, zink-no-timelines, d3d12. */
	public String zinkProfile = "auto";

	/** Allow Mesa's D3D12 driver when no Vulkan profile produces a context. */
	public boolean zinkAllowD3d12 = true;

	/** Allow CPU rendering as an absolute last resort. */
	public boolean zinkAllowSoftware = false;

	/** Ignore the cached probe result once and probe the runtime again. */
	public boolean zinkReprobe = false;

	/** Keep Mesa's pipeline cache inside the instance instead of %LOCALAPPDATA%. */
	public boolean mesaShaderCache = true;

	/** Budget for that cache, in megabytes. Larger keeps more pipelines warm. */
	public int mesaShaderCacheMb = 2048;

	/** Mesa GL threading: fewer render-thread stalls, but some programs dislike it. */
	public boolean mesaGlThread = false;

	/** Fall back to OpenGL/Zink when Vulkan is unavailable or crashes. */
	public boolean backendFallback = true;

	/** Enable the bundled Zink OpenGL-on-Vulkan compatibility runtime. */
	public boolean zinkCompatibility = true;

	/** Scan installed mods and choose Native Vulkan or Zink accordingly. */
	public boolean backendScan = true;

	/**
	 * Also route manual render-distance changes through the incremental draw-list
	 * path instead of letting vanilla rebuild the complete ViewArea.
	 */
	public boolean manualDistanceIncremental = true;

	public static AuroraConfig load() {
		Path path = configPath();
		AuroraConfig config = new AuroraConfig();

		if (Files.exists(path)) {
			try {
				String json = Files.readString(path, StandardCharsets.UTF_8);
				AuroraConfig loaded = GSON.fromJson(json, AuroraConfig.class);
				if (loaded != null) {
					config = loaded;
					// Gson leaves the field initializer intact for a missing
					// field; use the raw JSON to detect pre-migration files.
					if (!json.contains("\"settingsVersion\"")) {
						config.settingsVersion = 0;
					}
				}
			} catch (IOException | RuntimeException exception) {
				Aurora.LOGGER.warn("Could not read {}; using built-in defaults", path, exception);
			}
		} else {
			try {
				Files.createDirectories(path.getParent());
				Files.writeString(path, GSON.toJson(config), StandardCharsets.UTF_8);
				Aurora.LOGGER.info("Created default configuration at {}", path);
			} catch (IOException exception) {
				Aurora.LOGGER.warn("Could not create default configuration at {}", path, exception);
			}
		}

		int versionBefore = config.settingsVersion;
		config.migrate();
		if (versionBefore != config.settingsVersion) {
			save(config);
		}
		config.validate(path);
		return config;
	}

	private void migrate() {
		if (this.settingsVersion < 2) {
			// 2.0/2.1 shipped with these conservative defaults. They capped
			// adaptation after only a couple of emergency jumps.
			if (this.maxTier == 4 && this.minRenderDistance == 6 && this.emergencyTierJump == 2) {
				this.maxTier = 8;
				this.minRenderDistance = 4;
				this.emergencyTierJump = 1;
			}
			this.settingsVersion = 2;
		}
		if (this.settingsVersion < 3) {
			// 2.1.6 verifies the Mesa runtime before injecting it; nothing to
			// migrate, but the marker keeps future defaults trackable.
			this.settingsVersion = 3;
		}
		if (this.settingsVersion < 4) {
			// 2.1.7 adds Mesa tuning; defaults are picked up automatically.
			this.settingsVersion = 4;
		}
	}

	public static void save(AuroraConfig config) {
		Path path = configPath();
		try {
			config.validate(path);
			Files.createDirectories(path.getParent());
			Files.writeString(path, GSON.toJson(config), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			Aurora.LOGGER.error("Could not save Aurora configuration to {}", path, exception);
		}
	}

	public static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("aurora.json");
	}

	/** Restore every configurable field to the current defaults. */
	public void resetToDefaults() {
		AuroraConfig defaults = new AuroraConfig();
		this.settingsVersion = defaults.settingsVersion;
		this.enabled = defaults.enabled;
		this.targetFps = defaults.targetFps;
		this.sampleSeconds = defaults.sampleSeconds;
		this.cooldownSeconds = defaults.cooldownSeconds;
		this.warmupSeconds = defaults.warmupSeconds;
		this.lowerThresholdPercent = defaults.lowerThresholdPercent;
		this.raiseThresholdPercent = defaults.raiseThresholdPercent;
		this.emergencyFps = defaults.emergencyFps;
		this.emergencyTierJump = defaults.emergencyTierJump;
		this.maxTier = defaults.maxTier;
		this.renderDistanceStep = defaults.renderDistanceStep;
		this.minRenderDistance = defaults.minRenderDistance;
		this.adaptRenderDistance = defaults.adaptRenderDistance;
		this.adaptEntityDistance = defaults.adaptEntityDistance;
		this.adaptParticles = defaults.adaptParticles;
		this.autoApply = defaults.autoApply;
		this.incrementalChunkUpdates = defaults.incrementalChunkUpdates;
		this.keepServerChunksLoaded = defaults.keepServerChunksLoaded;
		this.sodiumCompatibility = defaults.sodiumCompatibility;
		this.protectOptionsFile = defaults.protectOptionsFile;
		this.restoreOnExit = defaults.restoreOnExit;
		this.notify = defaults.notify;
		this.logChanges = defaults.logChanges;
		this.debug = defaults.debug;
		this.adaptWhenUnfocused = defaults.adaptWhenUnfocused;
		this.showDescriptions = defaults.showDescriptions;
		this.forceVulkan = defaults.forceVulkan;
		this.forceZink = defaults.forceZink;
		this.zinkRuntimePath = defaults.zinkRuntimePath;
		this.zinkProbe = defaults.zinkProbe;
		this.zinkProbeTimeoutSeconds = defaults.zinkProbeTimeoutSeconds;
		this.zinkProfile = defaults.zinkProfile;
		this.zinkAllowD3d12 = defaults.zinkAllowD3d12;
		this.zinkAllowSoftware = defaults.zinkAllowSoftware;
		this.zinkReprobe = defaults.zinkReprobe;
		this.mesaShaderCache = defaults.mesaShaderCache;
		this.mesaShaderCacheMb = defaults.mesaShaderCacheMb;
		this.mesaGlThread = defaults.mesaGlThread;
		this.backendFallback = defaults.backendFallback;
		this.zinkCompatibility = defaults.zinkCompatibility;
		this.backendScan = defaults.backendScan;
		this.manualDistanceIncremental = defaults.manualDistanceIncremental;
	}

	private void validate(Path path) {
		int oldTarget = targetFps;
		int oldSample = sampleSeconds;
		int oldCooldown = cooldownSeconds;
		int oldWarmup = warmupSeconds;
		int oldLower = lowerThresholdPercent;
		int oldRaise = raiseThresholdPercent;
		int oldEmergency = emergencyFps;
		int oldJump = emergencyTierJump;
		int oldTiers = maxTier;
		int oldStep = renderDistanceStep;
		int oldMin = minRenderDistance;

		targetFps = clamp(targetFps, 30, 240);
		sampleSeconds = clamp(sampleSeconds, 2, 6);
		cooldownSeconds = clamp(cooldownSeconds, 3, 60);
		warmupSeconds = clamp(warmupSeconds, 0, 30);
		lowerThresholdPercent = clamp(lowerThresholdPercent, 50, 100);
		raiseThresholdPercent = clamp(raiseThresholdPercent, 100, 150);
		emergencyFps = clamp(emergencyFps, 5, Math.max(5, targetFps - 1));
		emergencyTierJump = clamp(emergencyTierJump, 1, 4);
		maxTier = clamp(maxTier, 1, QualityPlan.HARD_MAX_TIER);
		renderDistanceStep = clamp(renderDistanceStep, 1, 4);
		minRenderDistance = clamp(minRenderDistance, 2, 16);

		if (oldTarget != targetFps || oldSample != sampleSeconds || oldCooldown != cooldownSeconds
				|| oldWarmup != warmupSeconds || oldLower != lowerThresholdPercent
				|| oldRaise != raiseThresholdPercent || oldEmergency != emergencyFps
				|| oldJump != emergencyTierJump || oldTiers != maxTier
				|| oldStep != renderDistanceStep || oldMin != minRenderDistance) {
			Aurora.LOGGER.warn("Configuration values in {} were out of range and have been clamped in memory", path);
		}

		int oldProbeTimeout = zinkProbeTimeoutSeconds;
		zinkProbeTimeoutSeconds = clamp(zinkProbeTimeoutSeconds, 15, 300);
		if (oldProbeTimeout != zinkProbeTimeoutSeconds) {
			Aurora.LOGGER.warn("Zink probe timeout in {} was out of range and has been clamped in memory", path);
		}
		if (zinkProfile == null || zinkProfile.isBlank()) {
			zinkProfile = "auto";
		} else if (!"auto".equalsIgnoreCase(zinkProfile.trim())
				&& dev.aurora.client.backend.ZinkProfile.byId(zinkProfile) == null) {
			Aurora.LOGGER.warn("Unknown Zink profile '{}' in {}; using auto", zinkProfile, path);
			zinkProfile = "auto";
		}

		int oldCacheMb = mesaShaderCacheMb;
		mesaShaderCacheMb = clamp(mesaShaderCacheMb, 256, 8192);
		if (oldCacheMb != mesaShaderCacheMb) {
			Aurora.LOGGER.warn("Mesa shader cache size in {} was out of range and has been clamped in memory", path);
		}

		if (!adaptRenderDistance && !adaptEntityDistance && !adaptParticles) {
			Aurora.LOGGER.warn("All adaptive options are disabled; Aurora will not change anything");
		}
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
