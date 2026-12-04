package dev.aurora.client.backend;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Outcome of one probe run, parsed from the {@link ZinkProbe} stdout protocol.
 */
public record ZinkProbeResult(Status status, ZinkProfile profile, String renderer, String version,
							  String vendor, String phase, int exitCode, long millis, String core32Renderer,
							  String core46Renderer) {
	private static final Pattern FIELD = Pattern.compile("(\\w+)=([^\\s]+)");

	public enum Status {
		/** A 3.2 core context was created and made current. */
		OK,
		/** The probe process had to be killed; a native call never returned. */
		HANG,
		/** The runtime refused the context or a DLL was missing. */
		FAIL,
		/** The probe could not be started at all. */
		ERROR
	}

	public boolean usable() {
		return this.status == Status.OK;
	}

	/**
	 * True when the runtime can also give us a 4.6 core context.
	 *
	 * <p>A 3.2 context only proves that WGL works: a driver capped at GL 4.1
	 * creates one and then takes Minecraft down during the first resource
	 * upload. Requiring 4.6 core is conservative on purpose — 4.1 is known to
	 * fail here and nothing between 4.1 and 4.6 has been validated.</p>
	 */
	public boolean supportsModernGl() {
		return this.core46Renderer != null && !this.core46Renderer.isBlank()
				&& !this.core46Renderer.contains("refused")
				&& !this.core46Renderer.contains("none")
				&& !this.core46Renderer.contains("failed");
	}

	/** A profile is only offered to the game when it passes every check. */
	public boolean selectable() {
		return usable() && supportsModernGl();
	}

	/** Why a usable context was still rejected, for the status panel. */
	public String rejection() {
		if (this.status != Status.OK) {
			return this.status.name().toLowerCase(Locale.ROOT) + " at " + this.phase;
		}
		if (!supportsModernGl()) {
			return "gl46-unavailable";
		}
		if (this.profile != null && !this.profile.matches(this.renderer)) {
			return "renderer-mismatch";
		}
		return "";
	}

	/** True when the runtime produced the driver the profile expected. */
	public boolean matchedProfile() {
		return this.profile != null && this.profile.matches(this.renderer);
	}

	public static ZinkProbeResult error(ZinkProfile profile, String message) {
		return new ZinkProbeResult(Status.ERROR, profile, "", "", "", message, -1, 0L, "", "");
	}

	public static ZinkProbeResult hang(ZinkProfile profile, String lastPhase, long millis) {
		return new ZinkProbeResult(Status.HANG, profile, "", "", "", lastPhase, ZinkProbe.EXIT_HANG, millis, "", "");
	}

	/**
	 * Parses the collected stdout lines. {@code exitCode} is authoritative for
	 * the status because a killed process never emits a final line.
	 */
	public static ZinkProbeResult parse(List<String> lines, ZinkProfile profile, int exitCode, long millis) {
		String phase = "start";
		String renderer = "";
		String version = "";
		String vendor = "";
		String core32 = "";
		String core46 = "";
		String reportedStatus = null;

		for (String line : lines) {
			if (!line.startsWith(ZinkProbe.PREFIX)) {
				continue;
			}
			String payload = line.substring(ZinkProbe.PREFIX.length()).trim();
			Matcher matcher = FIELD.matcher(payload);
			while (matcher.find()) {
				String key = matcher.group(1);
				String value = matcher.group(2);
				switch (key) {
					case "phase" -> phase = value;
					case "result" -> reportedStatus = value.toUpperCase(Locale.ROOT);
					default -> {
						// renderer/version/vendor carry spaces, so they are parsed
						// from their dedicated lines below instead of token by token.
					}
				}
			}
			if (payload.startsWith("renderer=")) {
				String rest = payload.substring("renderer=".length());
				int versionAt = rest.indexOf(" version=");
				if (versionAt >= 0) {
					renderer = rest.substring(0, versionAt);
					int vendorAt = rest.indexOf(" vendor=", versionAt);
					version = vendorAt >= 0
							? rest.substring(versionAt + " version=".length(), vendorAt)
							: rest.substring(versionAt + " version=".length());
				} else {
					renderer = rest;
				}
			}
			if (payload.startsWith("core32=")) {
				core32 = payload.substring("core32=".length());
			}
			if (payload.startsWith("core46=")) {
				core46 = payload.substring("core46=".length());
			}
		}

		// The final result line carries the renderer again; prefer the explicit
		// renderer line, but fall back to the result line for truncated output.
		if (renderer.isEmpty()) {
			for (String line : lines) {
				int at = line.indexOf("renderer=");
				if (at >= 0 && line.contains("result=")) {
					String rest = line.substring(at + "renderer=".length()).trim();
					if (!rest.isEmpty()) {
						renderer = rest;
					}
				}
			}
		}

		Status status;
		if (reportedStatus == null) {
			status = exitCode == ZinkProbe.EXIT_OK ? Status.OK : Status.HANG;
		} else {
			status = switch (reportedStatus) {
				case "OK" -> Status.OK;
				case "HANG" -> Status.HANG;
				case "FAIL" -> Status.FAIL;
				default -> Status.ERROR;
			// A killed process should never be trusted as healthy.
			};
		}
		if (status == Status.OK && exitCode != ZinkProbe.EXIT_OK) {
			status = Status.FAIL;
		}

		return new ZinkProbeResult(status, profile, renderer, version, vendor, phase, exitCode, millis, core32,
				core46);
	}

	public String summary() {
		StringBuilder builder = new StringBuilder();
		builder.append(this.profile == null ? "?" : this.profile.id())
				.append(' ').append(this.status);
		if (!this.renderer.isEmpty()) {
			builder.append(" renderer=").append(this.renderer);
		}
		if (this.status != Status.OK) {
			builder.append(" phase=").append(this.phase);
		}
		builder.append(" (").append(this.millis).append(" ms)");
		return builder.toString();
	}

	/** Gson-friendly cache record; kept mutable and field-based on purpose. */
	public static final class Cached {
		public String status = Status.ERROR.name();
		public String profileId = "";
		public String renderer = "";
		public String version = "";
		public String phase = "";
		public String core46 = "";
		public long millis;
		public String fingerprint = "";
		public long timestamp;

		public static Cached of(ZinkProbeResult result, String fingerprint) {
			Cached cached = new Cached();
			cached.status = result.status().name();
			cached.profileId = result.profile() == null ? "" : result.profile().id();
			cached.renderer = result.renderer();
			cached.version = result.version();
			cached.phase = result.phase();
			cached.core46 = result.core46Renderer();
			cached.millis = result.millis();
			cached.fingerprint = fingerprint;
			cached.timestamp = System.currentTimeMillis();
			return cached;
		}

		public ZinkProbeResult toResult() {
			Status parsed;
			try {
				parsed = Status.valueOf(this.status);
			} catch (IllegalArgumentException exception) {
				parsed = Status.ERROR;
			}
			return new ZinkProbeResult(parsed, ZinkProfile.byId(this.profileId), this.renderer, this.version,
					"", this.phase, parsed == Status.OK ? ZinkProbe.EXIT_OK : ZinkProbe.EXIT_HANG, this.millis, "",
					this.core46);
		}
	}
}
