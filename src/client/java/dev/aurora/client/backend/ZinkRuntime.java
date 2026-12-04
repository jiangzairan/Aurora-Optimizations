package dev.aurora.client.backend;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.aurora.Aurora;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Mesa OpenGL runtime manager.
 *
 * <p>2.1.5 injected the Mesa runtime and hoped for the best: when Mesa blocked
 * inside {@code wglMakeCurrent} (Vulkan swapchain creation for the window),
 * Minecraft froze at {@code glfwCreateWindow} with no recovery path. Since 2.1.6
 * the runtime is never injected unverified:</p>
 *
 * <ol>
 *   <li>a separate JVM probes candidate {@link ZinkProfile}s with a hard
 *       deadline, so a deadlock costs seconds instead of the whole session;</li>
 *   <li>the first profile that produces a matching 3.2 core context is cached and
 *       reused on later launches;</li>
 *   <li>only a verified profile is applied to the game process;</li>
 *   <li>when nothing works the runtime is not loaded at all and the game keeps
 *       its normal graphics backend.</li>
 * </ol>
 *
 * <p>2.1.7 adds {@link MesaEnvironment} tuning (instance-local shader cache,
 * cache budget, optional GL threading) and a status snapshot the config screen
 * can display.</p>
 */
public final class ZinkRuntime {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String OPENGL_DLL = "opengl32.dll";
	private static final String GALLIUM_DLL = "libgallium_wgl.dll";

	private static volatile ZinkProbeResult lastResult;
	private static volatile ZinkProfile appliedProfile;
	private static volatile String lastRuntimePath = "";
	private static volatile String environmentSummary = "";
	private static volatile String glRenderer = "";
	private static volatile String glVersion = "";
	private static volatile boolean applied;

	private ZinkRuntime() {
	}

	/** Everything the pre-launch step needs, built once from the config. */
	public record Options(Path runtimeDirectory, Path cacheDirectory, int probeTimeoutSeconds,
						  boolean probeEnabled, String forcedProfile, boolean allowD3d12,
						  boolean allowSoftware, boolean reprobe, boolean shaderCache,
						  int shaderCacheMb, boolean glThread) {
	}

	public static ZinkProbeResult lastResult() {
		return lastResult;
	}

	public static ZinkProfile appliedProfile() {
		return appliedProfile;
	}

	public static String lastRuntimePath() {
		return lastRuntimePath;
	}

	public static boolean applied() {
		return applied;
	}

	public static String glRenderer() {
		return glRenderer;
	}

	public static String glVersion() {
		return glVersion;
	}

	public static String environmentSummary() {
		return environmentSummary;
	}

	public static boolean isWindows() {
		return System.getProperty("os.name", "").toLowerCase().contains("win");
	}

	public static Path runtimeDirectory(String configured) {
		if (configured != null && !configured.isBlank()) {
			return Path.of(configured);
		}
		return FabricLoader.getInstance().getGameDir().resolve("aurora").resolve("zink");
	}

	public static Path shaderCacheDirectory() {
		return FabricLoader.getInstance().getGameDir().resolve("aurora").resolve("mesa-cache");
	}

	public static Path cachePath() {
		return FabricLoader.getInstance().getConfigDir().resolve("aurora").resolve("zink-probe.json");
	}

	/**
	 * Verifies and, only if verification succeeds, installs the OpenGL runtime.
	 *
	 * @return true when a verified profile is now active in this process
	 */
	public static boolean prepare(Options options) {
		Path directory = options.runtimeDirectory();
		lastRuntimePath = directory.toAbsolutePath().toString();
		applied = false;
		appliedProfile = null;

		boolean shaderCache = options.shaderCache();
		if (shaderCache && !MesaEnvironment.ensureCacheDirectory(options.cacheDirectory())) {
			Aurora.LOGGER.warn("Aurora: shader cache directory {} is not writable; disabling the Mesa cache",
					options.cacheDirectory());
			shaderCache = false;
		}
		Map<String, String> mesaEnvironment = MesaEnvironment.build(
				options.cacheDirectory(), shaderCache, options.shaderCacheMb(), options.glThread());
		environmentSummary = MesaEnvironment.describe(mesaEnvironment);

		if (!isWindows()) {
			Aurora.LOGGER.warn("Aurora: the Mesa runtime is Windows-only; keeping the default backend");
			lastResult = ZinkProbeResult.error(null, "not-windows");
			return false;
		}

		ensureRuntime(directory);
		if (!hasRuntimeFiles(directory)) {
			Aurora.LOGGER.warn("Aurora: no Mesa runtime at {} ({} and {} are required); keeping the default backend",
					directory.toAbsolutePath(), OPENGL_DLL, GALLIUM_DLL);
			lastResult = ZinkProbeResult.error(null, "missing-runtime");
			return false;
		}

		String fingerprint = fingerprint(directory);
		ZinkProbeResult result = null;

		if (options.probeEnabled() && !options.reprobe()) {
			result = readCache(fingerprint);
			if (result != null) {
				Aurora.LOGGER.info("Aurora: reusing cached Mesa probe result: {}", result.summary());
			}
		}

		if (result == null) {
			if (!options.probeEnabled()) {
				Aurora.LOGGER.warn("Aurora: probe disabled, refusing to inject an unverified Mesa runtime");
				lastResult = ZinkProbeResult.error(null, "probe-disabled");
				return false;
			}
			result = probeAll(options, mesaEnvironment);
			writeCache(result, fingerprint);
		}

		lastResult = result;
		if (!result.selectable()) {
			Aurora.LOGGER.warn("Aurora: no usable Mesa profile at {} ({}); Minecraft keeps its normal backend",
					directory.toAbsolutePath(), result.summary());
			return false;
		}

		if (!applyToProcess(directory, result.profile(), mesaEnvironment)) {
			lastResult = ZinkProbeResult.error(result.profile(), "apply-failed");
			return false;
		}
		applied = true;
		appliedProfile = result.profile();
		Aurora.LOGGER.info("Aurora: Mesa runtime active via profile '{}' (renderer={}, {})",
				result.profile().id(), result.renderer(), environmentSummary);
		return true;
	}

	/**
	 * Reads the real GL strings once the game has a context. Kept separate from
	 * {@link #prepare} because the context only exists after the window is up.
	 */
	public static void captureGlStrings() {
		try {
			if (org.lwjgl.glfw.GLFW.glfwGetCurrentContext() != 0L) {
				String renderer = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER);
				String version = org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_VERSION);
				if (renderer != null && !renderer.isBlank()) {
					glRenderer = renderer;
				}
				if (version != null && !version.isBlank()) {
					glVersion = version;
				}
			}
		} catch (Throwable throwable) {
			// The Vulkan backend has no GL context, and a failed query must never
			// take the game down; the probe result is still available.
			Aurora.LOGGER.debug("Aurora: could not read GL strings", throwable);
		}
		// Only fall back to the probe values when this session really runs on
		// Mesa; otherwise the panel would show a driver the game is not using.
		if (applied) {
			if (glRenderer.isEmpty() && lastResult != null) {
				glRenderer = lastResult.renderer();
			}
			if (glVersion.isEmpty() && lastResult != null) {
				glVersion = lastResult.version();
			}
		}
		if (!glRenderer.isEmpty()) {
			Aurora.LOGGER.info("Aurora: GL renderer '{}' version '{}'", glRenderer, glVersion);
		}
	}

	private static boolean hasRuntimeFiles(Path directory) {
		return Files.isRegularFile(directory.resolve(OPENGL_DLL))
				&& Files.isRegularFile(directory.resolve(GALLIUM_DLL));
	}

	/**
	 * Extracts the Mesa runtime that ships inside the jar.
	 *
	 * <p>Shipping the DLLs inside the mod is the only way the feature works
	 * without asking players to download a 70 MB archive by hand. Extraction is
	 * idempotent and verified: a file is only accepted when its recorded
	 * SHA-256 still matches, so a half-written or tampered DLL is replaced
	 * instead of being loaded.</p>
	 *
	 * @return true when both DLLs are present and verified afterwards
	 */
	public static boolean ensureRuntime(Path directory) {
		if (hasRuntimeFiles(directory) && hashesMatch(directory)) {
			return true;
		}
		try {
			Files.createDirectories(directory);
			for (String name : new String[]{OPENGL_DLL, GALLIUM_DLL}) {
				if (!extractBundled(directory, name)) {
					return false;
				}
			}
			return hashesMatch(directory);
		} catch (IOException exception) {
			Aurora.LOGGER.warn("Aurora: could not extract the bundled Mesa runtime to {}", directory, exception);
			return false;
		}
	}

	private static boolean extractBundled(Path directory, String name) throws IOException {
		String resource = "/assets/aurora/native/windows-x64/" + name;
		try (var stream = ZinkRuntime.class.getResourceAsStream(resource)) {
			if (stream == null) {
				// Not bundled in this build; an existing on-disk runtime is still
				// usable and is checked by hashesMatch instead.
				return Files.isRegularFile(directory.resolve(name));
			}
			Path target = directory.resolve(name);
			Path temporary = directory.resolve(name + ".tmp");
			Files.deleteIfExists(temporary);
			Files.copy(stream, temporary, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			writeHash(target);
			Aurora.LOGGER.info("Aurora: extracted bundled {} to {}", name, target);
			return true;
		}
	}

	private static Path hashFile(Path runtimeFile) {
		return runtimeFile.resolveSibling(runtimeFile.getFileName() + ".sha256");
	}

	private static void writeHash(Path runtimeFile) throws IOException {
		Files.writeString(hashFile(runtimeFile), sha256(runtimeFile), StandardCharsets.UTF_8);
	}

	private static boolean hashesMatch(Path directory) {
		for (String name : new String[]{OPENGL_DLL, GALLIUM_DLL}) {
			Path file = directory.resolve(name);
			Path recorded = hashFile(file);
			if (!Files.isRegularFile(file) || !Files.isRegularFile(recorded)) {
				return false;
			}
			try {
				String expected = Files.readString(recorded, StandardCharsets.UTF_8).trim();
				if (!expected.equalsIgnoreCase(sha256(file))) {
					Aurora.LOGGER.warn("Aurora: {} does not match its recorded hash; re-extracting", name);
					return false;
				}
			} catch (IOException exception) {
				return false;
			}
		}
		return true;
	}

	private static String sha256(Path file) throws IOException {
		try {
			java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
			try (var input = Files.newInputStream(file)) {
				byte[] buffer = new byte[1 << 16];
				int read;
				while ((read = input.read(buffer)) > 0) {
					digest.update(buffer, 0, read);
				}
			}
			StringBuilder hex = new StringBuilder();
			for (byte value : digest.digest()) {
				hex.append(String.format("%02x", value));
			}
			return hex.toString();
		} catch (java.security.NoSuchAlgorithmException exception) {
			throw new IOException("SHA-256 is unavailable", exception);
		}
	}

	/**
	 * Tries the requested profile first, then the automatic order. A hanging
	 * profile shortens the deadline for the ones after it: a healthy context
	 * appears within seconds, so waiting the full budget several times would only
	 * delay a launch that cannot work.
	 */
	private static ZinkProbeResult probeAll(Options options, Map<String, String> mesaEnvironment) {
		int budget = Math.max(15, options.probeTimeoutSeconds());
		List<ZinkProfile> order = new ArrayList<>();
		ZinkProfile requested = ZinkProfile.byId(options.forcedProfile());
		if (requested != null) {
			order.add(requested);
		}
		for (ZinkProfile profile : ZinkProfile.autoOrder(options.allowD3d12(), options.allowSoftware())) {
			if (!order.contains(profile)) {
				order.add(profile);
			}
		}

		// One-time cost, but five deadlocked profiles in a row would keep the
		// player staring at a black screen. Once the budget is spent, remaining
		// Vulkan profiles are skipped and the fallbacks get their turn.
		long startedAt = System.currentTimeMillis();
		long totalBudget = Math.min(120_000L, (long) budget * 3_000L);

		ZinkProbeResult lastFailure = ZinkProbeResult.error(null, "no-profile");
		for (int index = 0; index < order.size(); index++) {
			ZinkProfile profile = order.get(index);
			boolean explicitlyRequested = requested != null && profile == requested;
			if (!explicitlyRequested
					&& profile.kind() == ZinkProfile.Kind.VULKAN
					&& System.currentTimeMillis() - startedAt > totalBudget) {
				Aurora.LOGGER.warn("Aurora: probe budget reached, skipping profile '{}'", profile.id());
				continue;
			}
			int timeout = index == 0 ? budget : Math.min(budget, 30);
			Aurora.LOGGER.info("Aurora: probing Mesa profile '{}' (timeout {}s, {})",
					profile.id(), timeout, environmentSummary);
			ZinkProbeResult result = runProbe(options.runtimeDirectory(), profile, timeout, mesaEnvironment);
			Aurora.LOGGER.info("Aurora: probe '{}' -> {}", profile.id(), result.summary());
			lastFailure = result;
			if (result.selectable() && result.matchedProfile()) {
				return result;
			}
			if (result.usable()) {
				// A context exists but the profile cannot carry the game: either
				// the renderer is not the requested one, or the driver stops
				// below the GL level Blaze3D needs.
				Aurora.LOGGER.warn("Aurora: profile '{}' rejected ({}) renderer='{}' gl46='{}'",
						profile.id(), result.rejection(), result.renderer(), result.core46Renderer());
			}
		}
		return lastFailure;
	}

	private static ZinkProbeResult runProbe(Path directory, ZinkProfile profile, int timeoutSeconds,
											Map<String, String> mesaEnvironment) {
		List<String> command = new ArrayList<>();
		command.add(javaExecutable());
		command.add("--enable-native-access=ALL-UNNAMED");
		command.add("-cp");
		command.add(classpath());
		command.add(ZinkProbe.class.getName());
		command.add(directory.toAbsolutePath().toString());
		command.add(Integer.toString(timeoutSeconds));
		command.add("show,big");
		command.add(profile.id());

		Process process = null;
		long startedAt = System.currentTimeMillis();
		List<String> lines = new ArrayList<>();
		try {
			ProcessBuilder builder = new ProcessBuilder(command);
			builder.redirectErrorStream(true);
			Map<String, String> environment = builder.environment();
			environment.putAll(mesaEnvironment);
			environment.putAll(profile.environment());
			environment.put("AURORA_ZINK_PROBE", "1");

			process = builder.start();
			Process running = process;
			Thread reader = new Thread(() -> {
				try (BufferedReader buffered = new BufferedReader(
						new InputStreamReader(running.getInputStream(), StandardCharsets.UTF_8))) {
					String line;
					while ((line = buffered.readLine()) != null) {
						synchronized (lines) {
							lines.add(line);
						}
					}
				} catch (IOException ignored) {
					// The process was killed; whatever arrived is enough.
				}
			}, "aurora-zink-probe-reader");
			reader.setDaemon(true);
			reader.start();

			// Give the child a small grace period over its own watchdog.
			boolean finished = process.waitFor(timeoutSeconds + 10L, TimeUnit.SECONDS);
			long millis = System.currentTimeMillis() - startedAt;
			if (!finished) {
				process.destroyForcibly();
				process.waitFor(5, TimeUnit.SECONDS);
				reader.join(500);
				synchronized (lines) {
					return ZinkProbeResult.parse(List.copyOf(lines), profile, ZinkProbe.EXIT_HANG, millis);
				}
			}
			reader.join(500);
			int exit = process.exitValue();
			synchronized (lines) {
				return ZinkProbeResult.parse(List.copyOf(lines), profile, exit, millis);
			}
		} catch (IOException exception) {
			Aurora.LOGGER.warn("Aurora: could not start the Mesa probe process", exception);
			return ZinkProbeResult.error(profile, "spawn-failed");
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			if (process != null) {
				process.destroyForcibly();
			}
			return ZinkProbeResult.error(profile, "interrupted");
		}
	}

	private static String javaExecutable() {
		String executable = isWindows() ? "java.exe" : "java";
		Path candidate = Path.of(System.getProperty("java.home"), "bin", executable);
		return Files.isRegularFile(candidate) ? candidate.toString() : executable;
	}

	private static String classpath() {
		try {
			var location = ZinkRuntime.class.getProtectionDomain().getCodeSource().getLocation();
			Path path = Path.of(location.toURI());
			// In a production install this is the mod jar, which is all the probe
			// needs. In a development run it is a class directory, so the full
			// runtime classpath is the safer choice.
			if (Files.isRegularFile(path) && path.toString().endsWith(".jar")) {
				return path.toString();
			}
		} catch (Exception ignored) {
			// Fall through to the runtime classpath.
		}
		return System.getProperty("java.class.path", ".");
	}

	/**
	 * Applies the profile environment to this process and preloads the runtime so
	 * GLFW resolves Mesa's opengl32.dll instead of the system driver.
	 */
	private static boolean applyToProcess(Path directory, ZinkProfile profile, Map<String, String> mesaEnvironment) {
		try {
			Linker linker = Linker.nativeLinker();
			Arena arena = Arena.ofShared();
			SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", arena);
			SymbolLookup ucrt = SymbolLookup.libraryLookup("ucrtbase", arena);

			MethodHandle setEnvironment = linker.downcallHandle(
					kernel32.find("SetEnvironmentVariableW").orElseThrow(),
					FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
			MethodHandle putEnv = linker.downcallHandle(
					ucrt.find("_putenv_s").orElseThrow(),
					FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
			MethodHandle addDllDirectory = linker.downcallHandle(
					kernel32.find("AddDllDirectory").orElseThrow(),
					FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
			MethodHandle setDefaultDllDirectories = linker.downcallHandle(
					kernel32.find("SetDefaultDllDirectories").orElseThrow(),
					FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
			MethodHandle loadLibrary = linker.downcallHandle(
					kernel32.find("LoadLibraryW").orElseThrow(),
					FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));

			// Keep the normal search order and add the runtime directory as an
			// extra user directory instead of replacing system paths.
			int ignored = (int) setDefaultDllDirectories.invokeExact(0x00000200 | 0x00000800 | 0x00001000);
			MemorySegment directoryWide = arena.allocateFrom(directory.toAbsolutePath().toString(),
					StandardCharsets.UTF_16LE);
			MemorySegment cookie = (MemorySegment) addDllDirectory.invokeExact(directoryWide);

			Map<String, String> combined = new LinkedHashMap<>(mesaEnvironment);
			combined.putAll(profile.environment());
			for (Map.Entry<String, String> entry : combined.entrySet()) {
				MemorySegment name = arena.allocateFrom(entry.getKey(), StandardCharsets.UTF_16LE);
				MemorySegment value = arena.allocateFrom(entry.getValue(), StandardCharsets.UTF_16LE);
				ignored = (int) setEnvironment.invokeExact(name, value);
				MemorySegment narrowName = arena.allocateFrom(entry.getKey());
				MemorySegment narrowValue = arena.allocateFrom(entry.getValue());
				ignored = (int) putEnv.invokeExact(narrowName, narrowValue);
			}

			MemorySegment opengl = arena.allocateFrom(
					directory.resolve(OPENGL_DLL).toAbsolutePath().toString(), StandardCharsets.UTF_16LE);
			MemorySegment module = (MemorySegment) loadLibrary.invokeExact(opengl);
			if (module.address() == 0L) {
				Aurora.LOGGER.warn("Aurora: could not preload Mesa {} from {}", OPENGL_DLL, directory);
				return false;
			}
			Aurora.LOGGER.info("Aurora: preloaded Mesa {} (profile '{}', {})",
					OPENGL_DLL, profile.id(), environmentSummary);
			return true;
		} catch (Throwable throwable) {
			Aurora.LOGGER.warn("Aurora: could not apply the Mesa runtime environment", throwable);
			return false;
		}
	}

	/** Identity of the runtime files, so a replaced build triggers a new probe. */
	private static String fingerprint(Path directory) {
		StringBuilder builder = new StringBuilder("v1");
		for (String name : new String[]{OPENGL_DLL, GALLIUM_DLL}) {
			Path file = directory.resolve(name);
			try {
				builder.append('|').append(name).append(':').append(Files.size(file))
						.append(':').append(Files.getLastModifiedTime(file).toMillis());
			} catch (IOException exception) {
				builder.append('|').append(name).append(":missing");
			}
		}
		return Integer.toHexString(builder.toString().hashCode());
	}

	private static ZinkProbeResult readCache(String fingerprint) {
		Path path = cachePath();
		if (!Files.isRegularFile(path)) {
			return null;
		}
		try {
			ZinkProbeResult.Cached cached = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8),
					ZinkProbeResult.Cached.class);
			if (cached == null || !fingerprint.equals(cached.fingerprint)) {
				return null;
			}
			return cached.toResult();
		} catch (IOException | RuntimeException exception) {
			Aurora.LOGGER.warn("Aurora: could not read the Mesa probe cache at {}", path, exception);
			return null;
		}
	}

	private static void writeCache(ZinkProbeResult result, String fingerprint) {
		Path path = cachePath();
		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, GSON.toJson(ZinkProbeResult.Cached.of(result, fingerprint)),
					StandardCharsets.UTF_8);
		} catch (IOException exception) {
			Aurora.LOGGER.warn("Aurora: could not write the Mesa probe cache at {}", path, exception);
		}
	}
}
