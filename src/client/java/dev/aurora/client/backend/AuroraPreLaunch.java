package dev.aurora.client.backend;

import dev.aurora.Aurora;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

import java.nio.file.Path;

/** Runs before Options/Minecraft select a graphics backend. */
public final class AuroraPreLaunch implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		AuroraBackendSettings.load();
		if (!AuroraBackendSettings.forceZink()) {
			return;
		}

		ZinkRuntime.Options options = new ZinkRuntime.Options(
				ZinkRuntime.runtimeDirectory(AuroraBackendSettings.zinkRuntimePath()),
				ZinkRuntime.shaderCacheDirectory(),
				AuroraBackendSettings.zinkProbeTimeout(),
				AuroraBackendSettings.zinkProbe(),
				AuroraBackendSettings.zinkProfile(),
				AuroraBackendSettings.zinkAllowD3d12(),
				AuroraBackendSettings.zinkAllowSoftware(),
				AuroraBackendSettings.zinkReprobe(),
				AuroraBackendSettings.mesaShaderCache(),
				AuroraBackendSettings.mesaShaderCacheMb(),
				AuroraBackendSettings.mesaGlThread());
		boolean ready = ZinkRuntime.prepare(options);

		if (ready) {
			AuroraBackendSettings.markZinkApplied();
			Aurora.LOGGER.info("Aurora: OpenGL will run on the verified Mesa profile '{}'",
					ZinkRuntime.lastResult() == null ? "?" : ZinkRuntime.lastResult().profile().id());
			return;
		}

		Aurora.LOGGER.warn("Aurora: no verified Mesa profile; falling back to the normal graphics selection");
		AuroraBackendSettings.disableZink();
	}
}
