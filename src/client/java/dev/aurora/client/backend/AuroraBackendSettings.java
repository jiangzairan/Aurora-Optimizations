package dev.aurora.client.backend;

import dev.aurora.Aurora;
import dev.aurora.client.AuroraConfig;
import net.minecraft.client.Options;

/**
 * Pre-launch state holder. Fabric's preLaunch entrypoint runs before Minecraft
 * constructs Options, which is the only point where the graphics backend can
 * still be selected without a restart.
 *
 * <p>The Zink fields mirror {@link AuroraConfig}: the config is loaded once here
 * and the decision is frozen for the whole session, because re-reading the file
 * after the runtime was injected would only produce an inconsistent state.</p>
 */
public final class AuroraBackendSettings {
	private static volatile boolean initialized;
	private static volatile boolean forceVulkan;
	private static volatile boolean forceZink;
	private static volatile boolean fallback;
	private static volatile String zinkRuntimePath = "";
	private static volatile boolean zinkProbe = true;
	private static volatile int zinkProbeTimeout = 45;
	private static volatile String zinkProfile = "auto";
	private static volatile boolean zinkAllowD3d12 = true;
	private static volatile boolean zinkAllowSoftware;
	private static volatile boolean zinkReprobe;
	private static volatile boolean mesaShaderCache = true;
	private static volatile int mesaShaderCacheMb = 2048;
	private static volatile boolean mesaGlThread;
	private static volatile boolean zinkApplied;

	private AuroraBackendSettings() {
	}

	public static void load() {
		try {
			AuroraConfig config = AuroraConfig.load();
			forceZink = config.zinkCompatibility && config.forceZink;
			forceVulkan = !forceZink && config.enabled && config.forceVulkan;
			fallback = config.backendFallback;
			zinkRuntimePath = config.zinkRuntimePath;
			zinkProbe = config.zinkProbe;
			zinkProbeTimeout = config.zinkProbeTimeoutSeconds;
			zinkProfile = config.zinkProfile;
			zinkAllowD3d12 = config.zinkAllowD3d12;
			zinkAllowSoftware = config.zinkAllowSoftware;
			zinkReprobe = config.zinkReprobe;
			mesaShaderCache = config.mesaShaderCache;
			mesaShaderCacheMb = config.mesaShaderCacheMb;
			mesaGlThread = config.mesaGlThread;
			initialized = true;
			Aurora.LOGGER.info("Aurora backend bootstrap: forceVulkan={}, forceZink={}, profile={}, fallback={}",
					forceVulkan, forceZink, zinkProfile, fallback);
		} catch (RuntimeException exception) {
			forceVulkan = false;
			forceZink = false;
			fallback = true;
			initialized = true;
			Aurora.LOGGER.warn("Aurora could not load backend settings; leaving the graphics API unchanged", exception);
		}
	}

	public static boolean initialized() {
		return initialized;
	}

	public static boolean forceVulkan() {
		return initialized && forceVulkan;
	}

	public static boolean forceZink() {
		return initialized && forceZink;
	}

	public static String zinkRuntimePath() {
		return zinkRuntimePath;
	}

	public static boolean zinkProbe() {
		return zinkProbe;
	}

	public static int zinkProbeTimeout() {
		return zinkProbeTimeout;
	}

	public static String zinkProfile() {
		return zinkProfile;
	}

	public static boolean zinkAllowD3d12() {
		return zinkAllowD3d12;
	}

	public static boolean zinkAllowSoftware() {
		return zinkAllowSoftware;
	}

	public static boolean zinkReprobe() {
		return zinkReprobe;
	}

	public static boolean mesaShaderCache() {
		return mesaShaderCache;
	}

	public static int mesaShaderCacheMb() {
		return mesaShaderCacheMb;
	}

	public static boolean mesaGlThread() {
		return mesaGlThread;
	}

	public static boolean zinkApplied() {
		return zinkApplied;
	}

	public static void markZinkApplied() {
		zinkApplied = true;
	}

	public static boolean fallback() {
		return fallback;
	}

	public static void disableZink() {
		forceZink = false;
		zinkApplied = false;
		forceVulkan = false;
	}

	/**
	 * Never force Vulkan after an unclean launch. Minecraft's normal safe-start
	 * logic resets an experimental Vulkan choice; overriding it again would make
	 * a driver crash loop impossible to escape.
	 */
	public static boolean shouldForceVulkan(Options options) {
		if (!forceVulkan()) {
			return false;
		}
		if (!options.startedCleanly) {
			Aurora.LOGGER.warn("Aurora skipped forced Vulkan after an unclean launch; using safe graphics mode");
			return false;
		}
		return true;
	}
}
