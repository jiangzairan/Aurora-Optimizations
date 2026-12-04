package dev.aurora.client.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mesa-wide environment shared by every profile.
 *
 * <p>These are the knobs that actually change behaviour on the D3D12 fallback,
 * where the driver has no Vulkan-specific tuning to offer:</p>
 *
 * <ul>
 *   <li>an explicit, instance-local shader cache: Mesa's default lives in
 *       {@code %LOCALAPPDATA%} and is shared by every app, so deleting an
 *       instance did not delete its pipelines and the cache could be flushed by
 *       unrelated programs;</li>
 *   <li>a larger cache budget, because a full pipeline cache is what removes the
 *       compile hitch after the first visit to an area;</li>
 *   <li>optionally Mesa's GL threading, which moves driver calls off the render
 *       thread. It helps CPU-bound scenes but is known to break a few programs,
 *       so it stays opt-in.</li>
 * </ul>
 *
 * <p>Deliberately pure: no Fabric, no Minecraft, so it can be unit tested.</p>
 */
public final class MesaEnvironment {
	public static final int MIN_CACHE_MB = 256;
	public static final int MAX_CACHE_MB = 8192;

	private MesaEnvironment() {
	}

	public static Map<String, String> build(Path cacheDirectory, boolean shaderCache, int cacheSizeMb,
											boolean glThread) {
		Map<String, String> environment = new LinkedHashMap<>();
		if (shaderCache && cacheDirectory != null) {
			environment.put("MESA_SHADER_CACHE_DIR", cacheDirectory.toAbsolutePath().toString());
			environment.put("MESA_SHADER_CACHE_MAX_SIZE", clampCacheSize(cacheSizeMb) + "M");
		} else {
			// Never leave a stale half-configured cache in place.
			environment.put("MESA_SHADER_CACHE_DISABLE", "true");
		}
		if (glThread) {
			environment.put("MESA_GLTHREAD", "true");
		}
		return environment;
	}

	/**
	 * Mesa does not create {@code MESA_SHADER_CACHE_DIR} itself; handing it a
	 * missing path makes the driver fail on the first cache write and takes the
	 * process down with a native error. The directory is therefore created and
	 * probed before the variable is exported.
	 */
	public static boolean ensureCacheDirectory(Path directory) {
		if (directory == null) {
			return false;
		}
		try {
			Files.createDirectories(directory);
			Path probe = directory.resolve(".aurora-write-test");
			Files.writeString(probe, "ok", StandardCharsets.UTF_8);
			Files.deleteIfExists(probe);
			return true;
		} catch (IOException | RuntimeException exception) {
			return false;
		}
	}

	public static int clampCacheSize(int megabytes) {
		return Math.max(MIN_CACHE_MB, Math.min(MAX_CACHE_MB, megabytes));
	}

	/** Human readable summary for the status panel and the log. */
	public static String describe(Map<String, String> environment) {
		StringBuilder builder = new StringBuilder();
		String cache = environment.get("MESA_SHADER_CACHE_MAX_SIZE");
		if (cache != null) {
			builder.append("shader-cache=").append(cache);
		} else if ("true".equals(environment.get("MESA_SHADER_CACHE_DISABLE"))) {
			builder.append("shader-cache=off");
		}
		if ("true".equals(environment.get("MESA_GLTHREAD"))) {
			if (builder.length() > 0) {
				builder.append(", ");
			}
			builder.append("glthread=on");
		}
		return builder.length() == 0 ? "defaults" : builder.toString();
	}
}
