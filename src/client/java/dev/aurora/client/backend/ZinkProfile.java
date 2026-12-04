package dev.aurora.client.backend;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One concrete configuration of the Mesa runtime: which gallium driver to load
 * and which mitigation flags are applied on top of it.
 *
 * <p>Profiles exist because the same Mesa build can behave differently per GPU
 * and driver version. Instead of guessing, Aurora probes the profiles in
 * {@link #autoOrder(boolean, boolean)} order and keeps the first one that
 * produces a working 3.2 core context.</p>
 */
public enum ZinkProfile {
	/** Plain Mesa Zink: OpenGL calls translated to Vulkan. */
	ZINK("zink", Kind.VULKAN, "zink", Map.of()),

	/** Lazy descriptor templates avoid a large up-front pipeline burst. */
	ZINK_LAZY("zink-lazy", Kind.VULKAN, "zink", Map.of("ZINK_DESCRIPTORS", "lazy")),

	/** Some Windows drivers stall on timeline semaphores during context bind. */
	ZINK_NO_TIMELINES("zink-no-timelines", Kind.VULKAN, "zink", Map.of("ZINK_NO_TIMELINES", "true")),

	/** Force FIFO; mailbox/immediate have caused swapchain stalls on Windows. */
	ZINK_FIFO("zink-fifo", Kind.VULKAN, "zink", Map.of("MESA_VK_WSI_PRESENT_MODE", "fifo")),

	/** Skip implicit Vulkan layers (overlays, captures) that hook presentation. */
	ZINK_NO_LAYERS("zink-no-layers", Kind.VULKAN, "zink",
			Map.of("VK_LOADER_LAYERS_DISABLE", "~all~")),

	/**
	 * Mesa's D3D12 gallium driver. Not Vulkan, but it is the same Mesa OpenGL
	 * stack running on the hardware driver, and it is the only hardware path
	 * left when a vendor's Vulkan WSI cannot create a swapchain at all.
	 */
	D3D12("d3d12", Kind.D3D12, "D3D12", Map.of()),

	/** Last resort: CPU rendering. Only used when explicitly allowed. */
	LLVMPIPE("llvmpipe", Kind.SOFTWARE, "llvmpipe", Map.of());

	public enum Kind {
		VULKAN,
		D3D12,
		SOFTWARE
	}

	private final String id;
	private final Kind kind;
	private final String expectedRenderer;
	private final Map<String, String> environment;

	ZinkProfile(String id, Kind kind, String expectedRenderer, Map<String, String> environment) {
		this.id = id;
		this.kind = kind;
		this.expectedRenderer = expectedRenderer;
		this.environment = environment;
	}

	public String id() {
		return this.id;
	}

	public Kind kind() {
		return this.kind;
	}

	public String expectedRenderer() {
		return this.expectedRenderer;
	}

	/** Complete environment applied to the probe process and to the game. */
	public Map<String, String> environment() {
		Map<String, String> result = new LinkedHashMap<>();
		result.put("GALLIUM_DRIVER", this.id.startsWith("zink") ? "zink" : this.id);
		if (this.kind == Kind.VULKAN) {
			// Zink really implements GL 4.6, and some mods check the reported
			// version before enabling their renderer.
			result.put("MESA_GL_VERSION_OVERRIDE", "4.6");
			result.put("MESA_GLSL_VERSION_OVERRIDE", "460");
		}
		// D3D12 and llvmpipe report their real capabilities: forcing 4.6 there
		// would advertise features the driver does not implement.
		result.putAll(this.environment);
		return result;
	}

	/** True when the reported GL_RENDERER really is this profile's driver. */
	public boolean matches(String renderer) {
		if (renderer == null) {
			return false;
		}
		return renderer.toLowerCase(Locale.ROOT).contains(this.expectedRenderer.toLowerCase(Locale.ROOT));
	}

	public static ZinkProfile byId(String id) {
		if (id != null) {
			for (ZinkProfile profile : values()) {
				if (profile.id.equalsIgnoreCase(id.trim())) {
					return profile;
				}
			}
		}
		return null;
	}

	/**
	 * Probe order for {@code zinkProfile=auto}. Hardware paths come first, then
	 * D3D12, and software rendering only when the user opted in.
	 */
	public static List<ZinkProfile> autoOrder(boolean allowD3d12, boolean allowSoftware) {
		List<ZinkProfile> order = new ArrayList<>();
		order.add(ZINK);
		order.add(ZINK_LAZY);
		order.add(ZINK_NO_TIMELINES);
		order.add(ZINK_FIFO);
		order.add(ZINK_NO_LAYERS);
		if (allowD3d12) {
			order.add(D3D12);
		}
		if (allowSoftware) {
			order.add(LLVMPIPE);
		}
		return order;
	}
}
