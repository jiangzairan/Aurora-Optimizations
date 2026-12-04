# Changelog

## 2.1.7 — 2026-12-04

### Fixed

- **A "successful" probe could still produce a broken game.** The D3D12 profile creates a valid 3.2 context, so 2.1.6 selected it and injected the runtime — and Minecraft 26.2 then died with a native `0x80070057` while loading resources (font/texture upload), long before the title screen. The probe now also asks for a **4.6 core** context and refuses any profile that cannot provide one, so a driver that only reaches GL 4.1 is rejected instead of injected.
- The status panel could report the probe's driver as the active one. GL strings are now read from the live context and only fall back to probe values when Mesa is actually in use.

### Added

- **Live backend panel** on the 后端 page: active backend, real `GL_RENDERER`, real `GL_VERSION`, whether 4.6 is available, the cached probe verdict with its rejection reason, and the active Mesa tuning.
- **Mesa tuning**: instance-local shader cache (`aurora/mesa-cache`) with a configurable budget (256 MB – 8 GB), and optional Mesa GL threading. The cache directory is created and write-tested before export, because Mesa does not create it and fails hard on a missing path.
- 8 new unit tests (30 total).

### Verified

- Zink is still rejected after five 25 s timeouts (deadlock inside `wglMakeCurrent`), the game boots normally, and `Sound engine started` is reached — previously the D3D12 path never got that far.
- With the runtime rejected, Minecraft runs on the native driver (`GL 3.3.0 - Build 32.0.101.7088`), which is what the panel now shows.

## 2.1.6 — 2026-12-01

### Fixed

- **Game freeze at `glfwCreateWindow` when the Mesa runtime was injected.** The hang was localised with a Vulkan API dump: `wglCreateContext` succeeds, then Mesa blocks forever inside `wglMakeCurrent`, whose last Vulkan call is `vkCreateSwapchainKHR`. Windows never returns, so the whole game froze. Aurora no longer injects an unverified runtime.
- Zink runtime directory no longer points at the removed `26.3.0` folder name.

### Added

- **Pre-flight probe.** `dev.aurora.client.backend.ZinkProbe` runs in a separate JVM, creates a real WGL window, picks a pixel format, creates a context, checks `GL_RENDERER` and a 3.2 core context, and is killed by a watchdog. A deadlock now costs one timeout instead of the session.
- **Profile matrix.** `zink`, `zink-lazy`, `zink-no-timelines`, `zink-fifo`, `zink-no-layers`, `d3d12`, `llvmpipe`; the first profile that produces a matching renderer wins.
- **Probe cache** at `config/aurora/zink-probe.json`, keyed by a runtime fingerprint, so the search runs once per runtime build.
- **Bundled runtime extraction** with SHA-256 verification into `aurora/zink`.
- **Backend page** in the Mod Menu screen: Mesa runtime toggle, use Mesa for OpenGL, probe on/off, probe timeout, profile selector, D3D12/software fallbacks, re-probe, launch fallback.
- 8 unit tests for probe output parsing, profile matching, fallback order and cache round-trip (22 total).

### Changed

- `MESA_GL_VERSION_OVERRIDE=4.6` is only applied to real Vulkan profiles; D3D12 and llvmpipe now report their own capabilities instead of advertising features they lack.

## 1.1.0 — 2026-11-03

### Added

- Incremental section culling for render-distance changes: lowering removes section references from the draw list, raising restores already compiled baseline sections.
- Sodium 0.9.x compatibility bridge with a version-gated Mixin plugin.
- Full JSON configuration for thresholds, timing, tier count, chunk step, server chunk retention, Sodium bridge, save protection, notifications and diagnostics.
- `adaptWhenUnfocused` option.
- Debug diagnostics for incremental culling and Sodium bridge verification.
- 11 unit tests.

### Changed

- Video Settings now shows the adaptive render distance. Opening the screen no longer ends the session or restores the baseline.
- Managed option changes suppress the vanilla full renderer reload instead of rebuilding `ViewArea`.
- The integrated server's view distance is pinned to the baseline while incremental mode is active.
- `Options.save()` temporarily restores the baseline and reapplies the adaptive value afterwards, protecting `options.txt`.
- Manual option changes are detected and adopted as the new baseline.
- Restoring on world exit/shutdown is configurable.

### Fixed

- Render distance was reverting when Video Settings was opened in 1.0.0.
- Repeated full section rebuilds on render-distance changes.
- Save paths could persist temporary adaptive values.

## 1.0.0 — 2026-11-02

- Initial release.
- FPS-driven adaptive render distance, entity distance and particle tier.
- Conservative warmup, sampling and cooldown.
- Restore on exit and options-save protection.
