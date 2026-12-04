package dev.aurora.client;

import dev.aurora.Aurora;
import dev.aurora.client.mixin.OptionsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ParticleStatus;

/**
 * Closed-loop, conservative quality governor.
 *
 * <p>The full baseline ViewArea is kept alive while only the draw list is
 * culled. That is what allows a distance change to be applied without a full
 * renderer reload; it also means increasing the distance can reveal already
 * compiled sections immediately.</p>
 */
public final class AdaptiveQualityController {
	private static final int TICKS_PER_SECOND = 20;
	private static final long NOTIFY_INTERVAL_NANOS = 12_000_000_000L;

	private final Minecraft minecraft;
	private final AuroraConfig config;
	private final int[] fpsSamples;

	private boolean session;
	private boolean suspended = true;
	private boolean saveTemporarilyRestored;
	private int tier;
	private int maxTier;
	private int tickCounter;
	private int warmupTicks;
	private int cooldownTicks;
	private int fpsCount;

	private int baseRenderDistance;
	private double baseEntityDistance;
	private ParticleStatus baseParticles;

	private int appliedRenderDistance;
	private double appliedEntityDistance;
	private ParticleStatus appliedParticles;

	private long lastNotifyNanos;

	public AdaptiveQualityController(Minecraft minecraft, AuroraConfig config) {
		this.minecraft = minecraft;
		this.config = config;
		this.fpsSamples = new int[6];
	}

	public void tick() {
		if (!config.enabled) {
			return;
		}

		if (minecraft.level == null || minecraft.player == null) {
			endSession(config.restoreOnExit, false);
			return;
		}

		if (session && hasExternalManagedChange()) {
			int currentDistance = minecraft.options.renderDistance().get();
			boolean manualRenderDistance = currentDistance != appliedRenderDistance;
			if (config.manualDistanceIncremental && manualRenderDistance) {
				adoptManualDistance(currentDistance);
				return;
			}
			// A user or another mod changed a managed option outside our writes.
			// Adopt it as the new baseline instead of fighting over the value.
			endSession(false, false);
			return;
		}

		if (minecraft.gui.screen() != null || minecraft.isPaused()
				|| (!minecraft.isWindowActive() && !config.adaptWhenUnfocused)) {
			suspend();
			return;
		}

		if (!session) {
			beginSession();
		}

		if (suspended) {
			suspended = false;
			tickCounter = 0;
			clearSamples();
			warmupTicks = Math.max(warmupTicks, 2 * TICKS_PER_SECOND);
		}

		if (warmupTicks > 0) {
			warmupTicks--;
			return;
		}

		if (cooldownTicks > 0) {
			cooldownTicks--;
		}

		if (++tickCounter < TICKS_PER_SECOND) {
			return;
		}
		tickCounter = 0;

		int fps = minecraft.getFps();
		if (fps <= 0) {
			return;
		}

		fpsSamples[fpsCount++] = fps;
		if (fpsCount < Math.min(config.sampleSeconds, fpsSamples.length)) {
			return;
		}

		double average = averageFps(fpsCount);
		fpsCount = 0;

		if (cooldownTicks > 0 || average <= 0.0) {
			return;
		}

		evaluate(average);
	}

	private void evaluate(double averageFps) {
		if (maxTier <= 0) {
			return;
		}

		double lowerBound = config.targetFps * (config.lowerThresholdPercent / 100.0);
		double upperBound = config.targetFps * (config.raiseThresholdPercent / 100.0);

		if (averageFps < lowerBound) {
			int step = averageFps < config.emergencyFps ? config.emergencyTierJump : 1;
			int next = Math.min(maxTier, tier + step);
			if (next > tier) {
				applyTier(next, averageFps, false);
			}
		} else if (tier > 0 && averageFps >= upperBound) {
			applyTier(tier - 1, averageFps, true);
		}
	}

	private void beginSession() {
		Options options = minecraft.options;
		baseRenderDistance = options.renderDistance().get();
		baseEntityDistance = options.entityDistanceScaling().get();
		baseParticles = options.particles().get();
		appliedRenderDistance = baseRenderDistance;
		appliedEntityDistance = baseEntityDistance;
		appliedParticles = baseParticles;

		maxTier = Math.min(config.maxTier, QualityPlan.maxTierFor(
				baseRenderDistance,
				config.minRenderDistance,
				baseEntityDistance,
				baseParticles,
				config.adaptRenderDistance,
				config.adaptEntityDistance,
				config.adaptParticles,
				config.renderDistanceStep,
				config.maxTier
		));
		tier = 0;
		tickCounter = 0;
		fpsCount = 0;
		cooldownTicks = 0;
		warmupTicks = Math.max(0, config.warmupSeconds) * TICKS_PER_SECOND;
		suspended = true;
		session = true;
		lastNotifyNanos = 0L;

		if (config.logChanges || config.debug) {
			Aurora.LOGGER.info(
					"Aurora started: base render distance={}, entity distance={}, particles={}, max tier={}, incremental={}",
					baseRenderDistance, baseEntityDistance, baseParticles, maxTier,
					config.incrementalChunkUpdates
			);
		}
	}

	/**
	 * A user moved the vanilla render-distance control. Keep the larger baseline
	 * ViewArea, remove the current adaptive entity/particle reductions, and use
	 * the new distance as the adaptive baseline. No full ViewArea rebuild is
	 * triggered when the manual-incremental option is enabled.
	 */
	private void adoptManualDistance(int newDistance) {
		Options options = minecraft.options;
		OptionsAccessor accessor = (OptionsAccessor) (Object) options;
		accessor.setApplyingGraphicsPreset(true);
		try {
			options.entityDistanceScaling().set(baseEntityDistance);
			options.particles().set(baseParticles);
		} finally {
			accessor.setApplyingGraphicsPreset(false);
		}

		baseRenderDistance = newDistance;
		appliedRenderDistance = newDistance;
		appliedEntityDistance = options.entityDistanceScaling().get();
		appliedParticles = options.particles().get();
		tier = 0;
		maxTier = Math.min(config.maxTier, QualityPlan.maxTierFor(
				baseRenderDistance,
				config.minRenderDistance,
				baseEntityDistance,
				baseParticles,
				config.adaptRenderDistance,
				config.adaptEntityDistance,
				config.adaptParticles,
				config.renderDistanceStep,
				config.maxTier
		));
		tickCounter = 0;
		fpsCount = 0;
		cooldownTicks = 0;
		warmupTicks = Math.max(0, config.warmupSeconds) * TICKS_PER_SECOND;
		suspended = true;
		lastNotifyNanos = 0L;

		if (config.logChanges || config.debug) {
			Aurora.LOGGER.info(
					"Aurora adopted manual render distance {} without rebuilding the ViewArea (max tier={})",
					newDistance, maxTier
			);
		}
	}

	private void applyTier(int newTier, double averageFps, boolean raising) {
		tier = newTier;

		int renderDistance = QualityPlan.renderDistance(
				baseRenderDistance, config.minRenderDistance, tier, config.renderDistanceStep,
				config.adaptRenderDistance);
		double entityDistance = QualityPlan.entityDistance(
				baseEntityDistance, tier, config.adaptEntityDistance);
		ParticleStatus particles = QualityPlan.particles(
				baseParticles, tier, config.adaptParticles);

		if (config.autoApply) {
			writeOptions(renderDistance, entityDistance, particles);
		}
		cooldownTicks = config.cooldownSeconds * TICKS_PER_SECOND;
		warmupTicks = Math.max(warmupTicks, 2 * TICKS_PER_SECOND);
		clearSamples();

		if (config.logChanges || config.debug) {
			Aurora.LOGGER.info(
					"Aurora {} quality to tier {} (avg {} FPS): render distance={}, entity distance={}, particles={}, applied={}",
					raising ? "raised" : "lowered", tier, Math.round(averageFps),
					renderDistance, entityDistance, particles, config.autoApply
			);
		}

		if (config.notify) {
			long now = System.nanoTime();
			if (now - lastNotifyNanos >= NOTIFY_INTERVAL_NANOS) {
				lastNotifyNanos = now;
				String key = raising ? "aurora.hud.raised" : "aurora.hud.lowered";
				minecraft.gui.hud.setOverlayMessage(
						Component.translatable(key, renderDistance,
								Math.round(entityDistance * 100.0), Math.round(averageFps)),
						false
				);
			}
		}
	}

	private void writeOptions(int renderDistance, double entityDistance, ParticleStatus particles) {
		Options options = minecraft.options;
		OptionsAccessor accessor = (OptionsAccessor) (Object) options;
		accessor.setApplyingGraphicsPreset(true);
		try {
			if (options.renderDistance().get() != renderDistance) {
				options.renderDistance().set(renderDistance);
			}
			if (Double.compare(options.entityDistanceScaling().get(), entityDistance) != 0) {
				options.entityDistanceScaling().set(entityDistance);
			}
			if (options.particles().get() != particles) {
				options.particles().set(particles);
			}
		} finally {
			accessor.setApplyingGraphicsPreset(false);
		}

		appliedRenderDistance = options.renderDistance().get();
		appliedEntityDistance = options.entityDistanceScaling().get();
		appliedParticles = options.particles().get();

		if (config.debug) {
			Aurora.LOGGER.info(
					"Aurora applied options: renderDistance={}, entityDistance={}, particles={}",
					appliedRenderDistance, appliedEntityDistance, appliedParticles
			);
		}
	}

	private void restoreBaseline() {
		if (!session) {
			return;
		}

		Options options = minecraft.options;
		OptionsAccessor accessor = (OptionsAccessor) (Object) options;
		accessor.setApplyingGraphicsPreset(true);
		try {
			if (options.renderDistance().get() == appliedRenderDistance) {
				options.renderDistance().set(baseRenderDistance);
			}
			if (Double.compare(options.entityDistanceScaling().get(), appliedEntityDistance) == 0) {
				options.entityDistanceScaling().set(baseEntityDistance);
			}
			if (options.particles().get() == appliedParticles) {
				options.particles().set(baseParticles);
			}
		} finally {
			accessor.setApplyingGraphicsPreset(false);
		}

		appliedRenderDistance = baseRenderDistance;
		appliedEntityDistance = baseEntityDistance;
		appliedParticles = baseParticles;
	}

	private void endSession(boolean restore, boolean notify) {
		if (!session) {
			return;
		}

		int previousTier = tier;
		if (restore) {
			restoreBaseline();
			if (notify && tier > 0) {
				minecraft.gui.hud.setOverlayMessage(
						Component.translatable("aurora.hud.restored"), false);
			}
		}

		session = false;
		suspended = true;
		saveTemporarilyRestored = false;
		tier = 0;
		fpsCount = 0;
		tickCounter = 0;
		warmupTicks = 0;
		cooldownTicks = 0;

		if (restore && previousTier > 0 && config.logChanges) {
			Aurora.LOGGER.info("Aurora restored original video settings from tier {}", previousTier);
		}
	}

	private void suspend() {
		if (!session) {
			return;
		}
		suspended = true;
		fpsCount = 0;
		tickCounter = 0;
	}

	private double averageFps(int count) {
		if (count == 0) {
			return 0.0;
		}
		long total = 0L;
		for (int i = 0; i < count; i++) {
			total += fpsSamples[i];
		}
		return (double) total / count;
	}

	private void clearSamples() {
		fpsCount = 0;
	}

	/**
	 * True when the current managed option differs from the last value Aurora
	 * wrote. This means the user or another mod changed it.
	 */
	public boolean hasExternalManagedChange() {
		if (!session) {
			return false;
		}
		Options options = minecraft.options;
		return options.renderDistance().get() != appliedRenderDistance
				|| Double.compare(options.entityDistanceScaling().get(), appliedEntityDistance) != 0
				|| options.particles().get() != appliedParticles;
	}

	/** Distance Aurora is currently presenting to the renderer, in chunks. */
	public int getCullDistanceChunks() {
		if (!session || !config.incrementalChunkUpdates || !config.autoApply) {
			return Integer.MAX_VALUE;
		}
		return appliedRenderDistance;
	}

	public boolean isIncrementalCullingActive() {
		return session && config.incrementalChunkUpdates && config.autoApply;
	}

	public boolean shouldSuppressVanillaReload() {
		if (!config.enabled || !config.autoApply || !config.incrementalChunkUpdates) {
			return false;
		}
		int currentDistance = minecraft.options.renderDistance().get();
		if (config.manualDistanceIncremental && currentDistance <= AuroraClient.VIEW_AREA_MAX) {
			return true;
		}
		return session
				&& currentDistance == appliedRenderDistance;
	}

	public boolean shouldSkipSodiumReload() {
		return shouldSuppressVanillaReload() && config.sodiumCompatibility;
	}

	public boolean shouldKeepServerChunksLoaded() {
		return session
				&& config.keepServerChunksLoaded
				&& config.incrementalChunkUpdates
				&& config.autoApply
				&& minecraft.options.renderDistance().get() == appliedRenderDistance;
	}

	/** Value the integrated server should see for its view-distance check. */
	public int serverViewDistance(int current) {
		return shouldKeepServerChunksLoaded() ? baseRenderDistance : current;
	}

	public float capSodiumSearchDistance(float original) {
		if (!isIncrementalCullingActive()) {
			return original;
		}
		return Math.min(original, getCullDistanceChunks() * 16.0F);
	}

	public void beforeOptionsSave() {
		if (!session || saveTemporarilyRestored || !config.protectOptionsFile) {
			return;
		}

		if (hasExternalManagedChange()) {
			// Preserve the user's manual change and let the next tick rebaseline.
			endSession(false, false);
			return;
		}

		saveTemporarilyRestored = true;
		restoreBaseline();
	}

	public void afterOptionsSave() {
		if (!saveTemporarilyRestored) {
			return;
		}
		saveTemporarilyRestored = false;
		if (!session || !config.autoApply) {
			return;
		}

		writeOptions(
				QualityPlan.renderDistance(baseRenderDistance, config.minRenderDistance, tier,
						config.renderDistanceStep, config.adaptRenderDistance),
				QualityPlan.entityDistance(baseEntityDistance, tier, config.adaptEntityDistance),
				QualityPlan.particles(baseParticles, tier, config.adaptParticles)
		);
	}

	public void onWorldUnload() {
		endSession(config.restoreOnExit, false);
	}

	public void onConfigChanged() {
		// New thresholds/capacity take effect after closing the config screen.
		// Restoring first also handles disabling incremental mode safely.
		if (session) {
			endSession(true, false);
		}
	}

	public void onShutdown() {
		endSession(config.restoreOnExit, false);
	}
}
