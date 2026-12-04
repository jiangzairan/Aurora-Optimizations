package dev.aurora.client.gui;

import dev.aurora.client.AuroraClient;
import dev.aurora.client.AuroraConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Scrollable, resolution-aware configuration screen exposed through Mod Menu.
 *
 * <p>Numeric options use real sliders; booleans are one-click toggles. The
 * vanilla selection list supplies mouse-wheel scrolling, a scrollbar, clipping
 * and keyboard navigation at any window size. Hover descriptions are drawn at
 * the top-right of the cursor and can be disabled from the General page.</p>
 */
public final class AuroraConfigScreen extends Screen {
	private static final int PAGE_GENERAL = 0;
	private static final int PAGE_ADAPTIVE = 1;
	private static final int PAGE_RENDER = 2;
	private static final int PAGE_BACKEND = 3;
	private static final int ROW_HEIGHT = 26;

	private final Screen parent;
	private final AuroraConfig config;
	private final long openedAt = Util.getMillis();
	private final Map<AbstractWidget, Component> descriptions = new IdentityHashMap<>();
	private int page = PAGE_GENERAL;
	private SettingsList list;
	private Button resetButton;
	private Component hoveredDescription;

	public AuroraConfigScreen(Screen parent) {
		super(Component.translatable("aurora.config.title"));
		this.parent = parent;
		this.config = AuroraClient.config();
	}

	@Override
	protected void init() {
		this.clearWidgets();
		this.descriptions.clear();

		int contentWidth = Math.min(420, Math.max(180, this.width - 24));
		int left = (this.width - contentWidth) / 2;
		int titleWidth = Math.max(80, contentWidth - 92);

		this.addRenderableOnly(new StringWidget(left, 8, titleWidth, 20,
				Component.translatable("aurora.config.title"), this.font));

		this.resetButton = new RedButton(
				left + contentWidth - 84, 8, 84, 20,
				Component.translatable("aurora.config.reset"),
				button -> this.confirmReset());
		this.resetButton.active = this.config.enabled;
		this.descriptions.put(this.resetButton, Component.translatable("aurora.desc.reset"));
		this.addRenderableWidget(this.resetButton);

		int tabWidth = Math.max(52, Math.min(96, (this.width - 56) / 4));
		int tabGap = 4;
		int tabsWidth = tabWidth * 4 + tabGap * 3;
		int tabsLeft = (this.width - tabsWidth) / 2;
		this.addTab(tabsLeft, tabWidth, 30, "aurora.config.page.general", PAGE_GENERAL);
		this.addTab(tabsLeft + (tabWidth + tabGap), tabWidth, 30, "aurora.config.page.adaptive", PAGE_ADAPTIVE);
		this.addTab(tabsLeft + (tabWidth + tabGap) * 2, tabWidth, 30, "aurora.config.page.render", PAGE_RENDER);
		this.addTab(tabsLeft + (tabWidth + tabGap) * 3, tabWidth, 30, "aurora.config.page.backend", PAGE_BACKEND);

		int listTop = 58;
		int listHeight = Math.max(50, this.height - 36 - listTop);
		this.list = new SettingsList(this.minecraft, contentWidth, listHeight, listTop, this);
		this.list.updateSizeAndPosition(contentWidth, listHeight, left, listTop);
		this.addRenderableWidget(this.list);

		switch (this.page) {
			case PAGE_GENERAL -> this.addGeneral();
			case PAGE_ADAPTIVE -> this.addAdaptive();
			case PAGE_RENDER -> this.addRender();
			case PAGE_BACKEND -> this.addBackend();
			default -> {
			}
		}

		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
				.bounds(left, this.height - 28, contentWidth, 20)
				.build());
	}

	private void addTab(int x, int width, int y, String translationKey, int pageIndex) {
		Button button = Button.builder(Component.translatable(translationKey), pressed -> {
			this.commitChanges();
			this.page = pageIndex;
			this.rebuildWidgets();
		}).bounds(x, y, width, 20).build();
		button.active = this.page != pageIndex;
		this.addRenderableWidget(button);
	}

	private void addGeneral() {
		this.addToggle("aurora.option.enabled", "aurora.desc.enabled", this.config.enabled,
				value -> this.config.enabled = value);
		this.addToggle("aurora.option.auto_apply", "aurora.desc.auto_apply", this.config.autoApply,
				value -> this.config.autoApply = value);
		this.addToggle("aurora.option.notify", "aurora.desc.notify", this.config.notify,
				value -> this.config.notify = value);
		this.addToggle("aurora.option.log_changes", "aurora.desc.log_changes", this.config.logChanges,
				value -> this.config.logChanges = value);
		this.addToggle("aurora.option.debug", "aurora.desc.debug", this.config.debug,
				value -> this.config.debug = value);
		this.addToggle("aurora.option.adapt_unfocused", "aurora.desc.adapt_unfocused", this.config.adaptWhenUnfocused,
				value -> this.config.adaptWhenUnfocused = value);
		this.addToggle("aurora.option.restore_on_exit", "aurora.desc.restore_on_exit", this.config.restoreOnExit,
				value -> this.config.restoreOnExit = value);
		this.addToggle("aurora.option.protect_options", "aurora.desc.protect_options", this.config.protectOptionsFile,
				value -> this.config.protectOptionsFile = value);
		this.addToggle("aurora.option.show_descriptions", "aurora.desc.show_descriptions", this.config.showDescriptions,
				value -> this.config.showDescriptions = value);
		this.addToggle("aurora.option.manual_incremental", "aurora.desc.manual_incremental",
				this.config.manualDistanceIncremental, value -> this.config.manualDistanceIncremental = value);
	}

	private void addAdaptive() {
		this.addSlider("aurora.option.target_fps", "aurora.desc.target_fps", this.config.targetFps,
				30, 240, 10, value -> this.config.targetFps = value);
		this.addSlider("aurora.option.sample_seconds", "aurora.desc.sample_seconds", this.config.sampleSeconds,
				2, 6, 1, value -> this.config.sampleSeconds = value);
		this.addSlider("aurora.option.cooldown_seconds", "aurora.desc.cooldown_seconds", this.config.cooldownSeconds,
				3, 60, 1, value -> this.config.cooldownSeconds = value);
		this.addSlider("aurora.option.warmup_seconds", "aurora.desc.warmup_seconds", this.config.warmupSeconds,
				0, 30, 1, value -> this.config.warmupSeconds = value);
		this.addSlider("aurora.option.lower_threshold", "aurora.desc.lower_threshold",
				this.config.lowerThresholdPercent, 50, 100, 1, value -> this.config.lowerThresholdPercent = value);
		this.addSlider("aurora.option.raise_threshold", "aurora.desc.raise_threshold",
				this.config.raiseThresholdPercent, 100, 150, 1, value -> this.config.raiseThresholdPercent = value);
		this.addSlider("aurora.option.emergency_fps", "aurora.desc.emergency_fps", this.config.emergencyFps,
				5, Math.max(5, this.config.targetFps - 1), 1, value -> this.config.emergencyFps = value);
		this.addSlider("aurora.option.emergency_jump", "aurora.desc.emergency_jump",
				this.config.emergencyTierJump, 1, 4, 1, value -> this.config.emergencyTierJump = value);
		this.addSlider("aurora.option.max_tier", "aurora.desc.max_tier", this.config.maxTier,
				1, 12, 1, value -> this.config.maxTier = value);
		this.addSlider("aurora.option.render_step", "aurora.desc.render_step", this.config.renderDistanceStep,
				1, 4, 1, value -> this.config.renderDistanceStep = value);
		this.addSlider("aurora.option.min_render_distance", "aurora.desc.min_render_distance",
				this.config.minRenderDistance, 2, 16, 1, value -> this.config.minRenderDistance = value);
	}

	private void addRender() {
		this.addToggle("aurora.option.adapt_render_distance", "aurora.desc.adapt_render_distance",
				this.config.adaptRenderDistance, value -> this.config.adaptRenderDistance = value);
		this.addToggle("aurora.option.adapt_entity_distance", "aurora.desc.adapt_entity_distance",
				this.config.adaptEntityDistance, value -> this.config.adaptEntityDistance = value);
		this.addToggle("aurora.option.adapt_particles", "aurora.desc.adapt_particles",
				this.config.adaptParticles, value -> this.config.adaptParticles = value);
		this.addToggle("aurora.option.incremental", "aurora.desc.incremental",
				this.config.incrementalChunkUpdates, value -> this.config.incrementalChunkUpdates = value);
		this.addToggle("aurora.option.keep_server_chunks", "aurora.desc.keep_server_chunks",
				this.config.keepServerChunksLoaded, value -> this.config.keepServerChunksLoaded = value);
		this.addToggle("aurora.option.sodium_compatibility", "aurora.desc.sodium_compatibility",
				this.config.sodiumCompatibility, value -> this.config.sodiumCompatibility = value);
	}

	private void addBackend() {
		this.addBackendStatus();
		this.addToggle("aurora.option.force_vulkan", "aurora.desc.force_vulkan", this.config.forceVulkan,
				value -> this.config.forceVulkan = value);
		this.addToggle("aurora.option.zink_compatibility", "aurora.desc.zink_compatibility",
				this.config.zinkCompatibility, value -> this.config.zinkCompatibility = value);
		this.addToggle("aurora.option.force_zink", "aurora.desc.force_zink", this.config.forceZink,
				value -> this.config.forceZink = value);
		this.addToggle("aurora.option.backend_fallback", "aurora.desc.backend_fallback",
				this.config.backendFallback, value -> this.config.backendFallback = value);
		this.addToggle("aurora.option.zink_probe", "aurora.desc.zink_probe", this.config.zinkProbe,
				value -> this.config.zinkProbe = value);
		this.addToggle("aurora.option.zink_allow_d3d12", "aurora.desc.zink_allow_d3d12",
				this.config.zinkAllowD3d12, value -> this.config.zinkAllowD3d12 = value);
		this.addToggle("aurora.option.zink_allow_software", "aurora.desc.zink_allow_software",
				this.config.zinkAllowSoftware, value -> this.config.zinkAllowSoftware = value);
		this.addToggle("aurora.option.zink_reprobe", "aurora.desc.zink_reprobe", this.config.zinkReprobe,
				value -> this.config.zinkReprobe = value);
		this.addSlider("aurora.option.zink_probe_timeout", "aurora.desc.zink_probe_timeout",
				this.config.zinkProbeTimeoutSeconds, 15, 300, 15, value -> this.config.zinkProbeTimeoutSeconds = value);
		this.addProfileCycle();
		this.addToggle("aurora.option.mesa_shader_cache", "aurora.desc.mesa_shader_cache",
				this.config.mesaShaderCache, value -> this.config.mesaShaderCache = value);
		this.addSlider("aurora.option.mesa_shader_cache_mb", "aurora.desc.mesa_shader_cache_mb",
				this.config.mesaShaderCacheMb, 256, 8192, 256, value -> this.config.mesaShaderCacheMb = value);
		this.addToggle("aurora.option.mesa_gl_thread", "aurora.desc.mesa_gl_thread",
				this.config.mesaGlThread, value -> this.config.mesaGlThread = value);
	}

	/**
	 * Read-only rows describing what is actually running. Values come from the
	 * probe cache plus the GL strings captured after the window opened, so the
	 * player can tell a real Zink session from the D3D12 fallback at a glance.
	 */
	private void addBackendStatus() {
		var result = dev.aurora.client.backend.ZinkRuntime.lastResult();
		boolean applied = dev.aurora.client.backend.ZinkRuntime.applied();
		var profile = dev.aurora.client.backend.ZinkRuntime.appliedProfile();

		String backend = applied && profile != null
				? Component.translatable("aurora.status.mesa", profile.id()).getString()
				: Component.translatable("aurora.status.native").getString();
		this.addStatusLine("aurora.status.backend", backend);

		String renderer = dev.aurora.client.backend.ZinkRuntime.glRenderer();
		if (renderer == null || renderer.isBlank()) {
			// No GL context (Vulkan backend) or the query failed.
			renderer = applied && result != null ? result.renderer() : "-";
		}
		this.addStatusLine("aurora.status.renderer", renderer.isBlank() ? "-" : renderer);

		String version = dev.aurora.client.backend.ZinkRuntime.glVersion();
		if (version == null || version.isBlank()) {
			version = applied && result != null ? result.version() : "-";
		}
		this.addStatusLine("aurora.status.gl", version.isBlank() ? "-" : version);
		if (result != null) {
			this.addStatusLine("aurora.status.gl46",
					Component.translatable(result.supportsModernGl() ? "aurora.value.yes" : "aurora.value.no")
							.getString());
		}

		String probe;
		if (result == null) {
			probe = Component.translatable("aurora.status.probe.none").getString();
		} else if (result.selectable()) {
			probe = Component.translatable("aurora.status.probe.value", result.status().name().toLowerCase(),
					result.profile() == null ? "?" : result.profile().id(), result.millis()).getString();
		} else {
			probe = Component.translatable("aurora.status.probe.rejected",
					result.profile() == null ? "?" : result.profile().id(), result.rejection()).getString();
		}
		this.addStatusLine("aurora.status.probe", probe);

		String tuning = dev.aurora.client.backend.ZinkRuntime.environmentSummary();
		this.addStatusLine("aurora.status.tuning", tuning == null || tuning.isBlank() ? "-" : tuning);

		if (applied && profile != null && profile.kind() == dev.aurora.client.backend.ZinkProfile.Kind.D3D12) {
			this.addStatusNote(Component.translatable("aurora.status.d3d12_note"));
		}
	}

	private void addStatusLine(String key, String value) {
		String text = Component.translatable(key, truncate(value, 44)).getString();
		if (this.config.debug) {
			dev.aurora.Aurora.LOGGER.info("[status] {}", text);
		}
		StringWidget widget = new StringWidget(0, 0, 200, 11, Component.literal(text), this.font);
		this.list.addRow(widget);
	}

	private void addStatusNote(Component note) {
		StringWidget widget = new StringWidget(0, 0, 200, 11, note.copy().withStyle(ChatFormatting.YELLOW),
				this.font);
		this.list.addRow(widget);
	}

	private static String truncate(String value, int limit) {
		if (value == null) {
			return "-";
		}
		return value.length() <= limit ? value : value.substring(0, limit - 1) + "…";
	}

	/** Cycles "auto" plus every concrete Mesa profile id. */
	private void addProfileCycle() {
		List<String> options = new ArrayList<>();
		options.add("auto");
		for (dev.aurora.client.backend.ZinkProfile profile : dev.aurora.client.backend.ZinkProfile.values()) {
			options.add(profile.id());
		}
		Button[] holder = new Button[1];
		holder[0] = Button.builder(profileLabel(this.config.zinkProfile), button -> {
			int index = options.indexOf(this.config.zinkProfile);
			this.config.zinkProfile = options.get((index + 1) % options.size());
			holder[0].setMessage(profileLabel(this.config.zinkProfile));
			this.commitChanges();
		}).bounds(0, 0, 200, 20).build();
		holder[0].active = this.config.enabled;
		this.descriptions.put(holder[0], Component.translatable("aurora.desc.zink_profile"));
		this.list.addRow(holder[0]);
	}

	private static Component profileLabel(String profile) {
		return Component.translatable("aurora.option.zink_profile",
				Component.translatable("aurora.profile." + (profile == null || profile.isBlank() ? "auto" : profile)));
	}

	private void addToggle(String key, String descriptionKey, boolean value, Consumer<Boolean> setter) {
		boolean masterSwitch = "aurora.option.enabled".equals(key);
		Button[] holder = new Button[1];
		holder[0] = Button.builder(toggleLabel(key, value), button -> {
			setter.accept(!value);
			holder[0].setMessage(toggleLabel(key, !value));
			this.commitChanges();
			if (masterSwitch) {
				this.rebuildWidgets();
			}
		}).bounds(0, 0, 200, 20).build();
		holder[0].active = this.config.enabled || masterSwitch;
		this.descriptions.put(holder[0], Component.translatable(descriptionKey));
		this.list.addRow(holder[0]);
	}

	private void addSlider(String key, String descriptionKey, int value, int min, int max, int step,
						   IntConsumer setter) {
		AuroraSlider slider = new AuroraSlider(0, 0, 200, key, min, max, step, value, setter, this);
		slider.active = this.config.enabled;
		this.descriptions.put(slider, Component.translatable(descriptionKey));
		this.list.addRow(slider);
	}

	private static Component toggleLabel(String key, boolean value) {
		return Component.translatable(key, Component.translatable(value ? "aurora.value.on" : "aurora.value.off"));
	}

	private void commitChanges() {
		AuroraConfig.save(this.config);
		AuroraClient.onConfigChanged();
	}

	private void confirmReset() {
		this.minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
			if (confirmed) {
				this.config.resetToDefaults();
				this.commitChanges();
				this.rebuildWidgets();
			}
			this.minecraft.gui.setScreen(this);
		},
				Component.translatable("aurora.reset.title"),
				Component.translatable("aurora.reset.message"),
				Component.translatable("aurora.reset.yes"),
				Component.translatable("aurora.reset.no")));
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		this.hoveredDescription = null;
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);

		if (this.config.showDescriptions
				&& this.resetButton != null
				&& this.resetButton.isMouseOver(mouseX, mouseY)) {
			this.hoveredDescription = this.descriptions.get(this.resetButton);
		}

		if (this.config.showDescriptions && this.hoveredDescription != null) {
			this.drawDescription(graphics, mouseX, mouseY);
		}
	}

	private void drawDescription(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int maxTextWidth = 190;
		List<FormattedCharSequence> lines = this.font.split(this.hoveredDescription, maxTextWidth);
		int textWidth = 0;
		for (FormattedCharSequence line : lines) {
			textWidth = Math.max(textWidth, this.font.width(line));
		}
		int boxWidth = Math.max(60, Math.min(maxTextWidth, textWidth)) + 8;
		int boxHeight = lines.size() * this.font.lineHeight + 8;
		int x = mouseX + 12;
		int y = mouseY - boxHeight - 10;
		if (x + boxWidth > this.width - 4) {
			x = this.width - boxWidth - 4;
		}
		if (x < 4) {
			x = 4;
		}
		if (y < 4) {
			y = mouseY + 16;
		}
		if (y + boxHeight > this.height - 4) {
			y = this.height - boxHeight - 4;
		}

		graphics.fill(x - 2, y - 2, x + boxWidth + 2, y + boxHeight + 2, 0xFF505050);
		graphics.fill(x, y, x + boxWidth, y + boxHeight, 0xF0101010);
		for (int i = 0; i < lines.size(); i++) {
			graphics.text(this.font, lines.get(i), x + 4, y + 4 + i * this.font.lineHeight,
					0xFFE8E8E8, false);
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (this.list != null && this.list.isMouseOver(mouseX, mouseY)) {
			this.list.setScrollAmount(this.list.scrollAmount() - scrollY * 26.0);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// The click that opened this screen can otherwise be delivered to the
		// newly created slider underneath the cursor.
		if (Util.getMillis() - this.openedAt < 250L) {
			return false;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void onClose() {
		this.commitChanges();
		this.minecraft.gui.setScreen(this.parent);
	}

	private void updateHover(AbstractWidget widget, int mouseX, int mouseY) {
		if (this.config.showDescriptions && widget.isMouseOver(mouseX, mouseY)) {
			Component description = this.descriptions.get(widget);
			if (description != null) {
				this.hoveredDescription = description;
			}
		}
	}

	/** Vanilla scroll list: wheel, scrollbar, clipping, focus and narration. */
	private static final class SettingsList extends ContainerObjectSelectionList<SettingsList.Row> {
		private final AuroraConfigScreen screen;

		private SettingsList(Minecraft minecraft, int width, int height, int y, AuroraConfigScreen screen) {
			super(minecraft, width, height, y, ROW_HEIGHT);
			this.screen = screen;
			this.centerListVertically = false;
		}

		private void addRow(AbstractWidget widget) {
			this.addEntry(new Row(widget, this.screen), ROW_HEIGHT);
		}

		@Override
		public int getRowWidth() {
			return Math.max(120, Math.min(400, this.getWidth() - 16));
		}

		private static final class Row extends ContainerObjectSelectionList.Entry<Row> {
			private final AbstractWidget widget;
			private final AuroraConfigScreen screen;

			private Row(AbstractWidget widget, AuroraConfigScreen screen) {
				this.widget = widget;
				this.screen = screen;
			}

			@Override
			public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
									   boolean hovered, float partialTick) {
				this.positionWidget();
				this.widget.extractRenderState(graphics, mouseX, mouseY, partialTick);
				this.screen.updateHover(this.widget, mouseX, mouseY);
			}

			@Override
			public void setX(int x) {
				super.setX(x);
				this.positionWidget();
			}

			@Override
			public void setY(int y) {
				super.setY(y);
				this.positionWidget();
			}

			@Override
			public void setWidth(int width) {
				super.setWidth(width);
				this.positionWidget();
			}

			private void positionWidget() {
				this.widget.setX(this.getContentX());
				this.widget.setY(this.getContentY());
				this.widget.setWidth(this.getContentWidth());
			}

			@Override
			public List<? extends GuiEventListener> children() {
				return List.of(this.widget);
			}

			@Override
			public List<? extends NarratableEntry> narratables() {
				return List.of(this.widget);
			}
		}
	}

	/** A stepped integer slider; commits on release, not on every pixel. */
	private static final class AuroraSlider extends AbstractSliderButton {
		private final String labelKey;
		private final int min;
		private final int max;
		private final int step;
		private final IntConsumer setter;
		private final AuroraConfigScreen screen;

		private AuroraSlider(int x, int y, int width, String labelKey, int min, int max, int step,
							 int initialValue, IntConsumer setter, AuroraConfigScreen screen) {
			super(x, y, width, 20, Component.empty(), toRatio(initialValue, min, max));
			this.labelKey = labelKey;
			this.min = min;
			this.max = max;
			this.step = step;
			this.setter = setter;
			this.screen = screen;
			this.updateMessage();
		}

		@Override
		protected void updateMessage() {
			this.setMessage(Component.translatable(this.labelKey, this.currentValue()));
		}

		@Override
		protected void applyValue() {
			this.setter.accept(this.currentValue());
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			super.onRelease(event);
			this.screen.commitChanges();
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
			return false;
		}

		private int currentValue() {
			int raw = this.min + (int) Math.round(this.value * (this.max - this.min));
			int steps = Math.round((raw - this.min) / (float) this.step);
			return Math.max(this.min, Math.min(this.max, this.min + steps * this.step));
		}

		private static double toRatio(int value, int min, int max) {
			if (max <= min) {
				return 0.0;
			}
			return Math.max(0.0, Math.min(1.0, (value - min) / (double) (max - min)));
		}
	}

	/** Red reset button in the top-right corner. */
	private static final class RedButton extends Button.Plain {
		private RedButton(int x, int y, int width, int height, Component message, Button.OnPress onPress) {
			super(x, y, width, height, message, onPress, Button.DEFAULT_NARRATION);
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
			int background;
			if (!this.active) {
				background = 0xFF4A4A4A;
			} else {
				background = this.isHovered() ? 0xFFB3261E : 0xFF7F1D1D;
			}
			graphics.fill(this.getX(), this.getY(), this.getX() + this.getWidth(),
					this.getY() + this.getHeight(), background);
			graphics.fill(this.getX(), this.getY(), this.getX() + this.getWidth(),
					this.getY() + 1, this.active ? 0xFFFF6B6B : 0xFF777777);
			graphics.centeredText(Minecraft.getInstance().font, this.getMessage(),
					this.getX() + this.getWidth() / 2, this.getY() + 6,
					this.active ? 0xFFFFFFFF : 0xFFB0B0B0);
		}
	}
}
