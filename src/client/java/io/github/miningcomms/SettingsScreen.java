package io.github.miningcomms;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.miningcomms.core.Data;
import io.github.miningcomms.core.Tracker;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** The /comms menu: every setting in one window, plus the real panel, which can be dragged around. */
final class SettingsScreen extends Screen {
	private static final int WIDTH = 226;
	private static final int PADDING = 9;
	private static final int ROW = 16;
	private static final int MARGIN = 6;

	private static final int ACCENT = 0xFF7CC8FF;
	private static final int TEXT = 0xFFF2F5FA;
	private static final int LABEL = 0xFFA9B4C6;
	private static final int MUTED = 0xFF7A8699;
	private static final int ON = 0xFF5BE08A;
	private static final int OFF = 0xFF3A4558;
	private static final int BUTTON = 0xFF263040;
	private static final int BUTTON_HOVER = 0xFF36445A;
	private static final int DANGER = 0xFFFF7B7B;

	/** Something that can be clicked, in window coordinates. */
	private record Zone(int x, int y, int width, int height, Runnable action) {
		boolean contains(double px, double py) {
			return px >= x && px < x + width && py >= y && py < y + height;
		}
	}

	private interface Element {
		void draw(GuiGraphicsExtractor graphics, int y, double mouseX, double mouseY);
	}

	private record Row(int height, Element element) {
	}

	private final Tracker tracker;
	private final Navigator navigator;
	private final Hud hud;
	private final FossilTracker fossils;
	private final ProfitTracker profits;
	private final List<Row> rows = new ArrayList<>();
	private final List<Zone> zones = new ArrayList<>();
	private int windowHeight;
	private double windowX;
	private boolean placed;
	/** The panel being dragged, or null. */
	private Hud.Box dragging;
	private double grabX;
	private double grabY;
	private boolean confirmReset;

	SettingsScreen(Tracker tracker, Navigator navigator, Hud hud, FossilTracker fossils, ProfitTracker profits) {
		super(Component.literal("Mining Commission Tracker"));
		this.tracker = tracker;
		this.navigator = navigator;
		this.hud = hud;
		this.fossils = fossils;
		this.profits = profits;
		buildRows();
	}

	private void buildRows() {
		Data data = tracker.data;
		heading("DISPLAY");
		toggle("Panel", () -> data.hudEnabled, v -> data.hudEnabled = v);
		toggle("Tips", () -> data.showTips, v -> data.showTips = v);
		toggle("Green overlay on finished", () -> data.highlightCompleted, v -> data.highlightCompleted = v);
		toggle("Highlight corpses", () -> data.highlightCorpses, v -> data.highlightCorpses = v);
		toggle("Announce shaft type", () -> data.announceShaft, v -> data.announceShaft = v);
		toggle("Waypoints", () -> data.showWaypoints, v -> data.showWaypoints = v);
		stepper("Waypoints for each", () -> String.valueOf(data.waypointsEach),
				step -> data.waypointsEach = Math.clamp(data.waypointsEach + Integer.signum(step), 1, 20));
		stepper("Panel size", () -> data.hudScale + "%", step -> data.hudScale = Math.clamp(data.hudScale + step * 5, 50, 200));
		stepper("Route line height", () -> String.format(Locale.US, "%.1f", data.lineHeight / 100.0),
				step -> data.lineHeight = Math.clamp(data.lineHeight + step * 10, 10, 200));
		stepper("Route line width", () -> String.valueOf(data.lineWidth),
				step -> data.lineWidth = Math.clamp(data.lineWidth + Integer.signum(step), 1, 30));
		toggle("Trip meter on screen", () -> data.showMeter, v -> data.showMeter = v);
		stepper("Trip meter height", () -> data.meterHeight + "%",
				step -> data.meterHeight = Math.clamp(data.meterHeight + step * 2, 5, 90));
		stepper("Trip meter size", () -> data.meterScale + "%",
				step -> data.meterScale = Math.clamp(data.meterScale + step * 5, 30, 200));
		heading("TRACKING");
		toggle("Pause session", () -> tracker.paused, v -> tracker.paused = v);
		stepper("Turn off after", () -> data.offDelaySeconds + "s",
				step -> data.offDelaySeconds = Math.clamp(data.offDelaySeconds + step * 5, 0, 3600));
		stepper("HotM tier", () -> data.hotmTier == 0 ? "Not set" : String.valueOf(data.hotmTier),
				step -> data.hotmTier = Math.clamp(data.hotmTier + Integer.signum(step), 0, 10));
		stepper("Commissions done today", () -> String.valueOf(data.dailyCount), step -> {
			tracker.rollDay(System.currentTimeMillis());
			data.dailyCount = Math.clamp(data.dailyCount + step, 0, 1000);
		});
		stepper("XP goal", () -> data.goalXp == 0 ? "Off" : Hud.number(data.goalXp),
				step -> data.goalXp = Math.clamp(data.goalXp + step * 5000L, 0, 10_000_000));
		stepper("Dwarven XP each", () -> xp(data.dwarvenXp), step -> data.dwarvenXp = stepXp(data.dwarvenXp, step));
		stepper("Tunnels XP each", () -> xp(data.tunnelXp), step -> data.tunnelXp = stepXp(data.tunnelXp, step));
		toggle("Fossil profit panel", () -> data.fossilProfit, v -> data.fossilProfit = v);
		toggle("Profit trackers", () -> data.profitPanel, v -> data.profitPanel = v);
		stepper("Profit panel size", () -> data.profitScale + "%",
				step -> data.profitScale = Math.clamp(data.profitScale + step * 5, 40, 200));
		toggle("Auction prices from SkyCofl", () -> data.auctionPrices, v -> data.auctionPrices = v);
		toggle("Use order prices", () -> data.fossilOrders, v -> data.fossilOrders = v);
		rows.add(new Row(6, (g, y, mx, my) -> { }));
		buttons("Reset panel places", () -> TEXT, () -> {
			data.hudX = 4;
			data.hudY = 4;
			data.profitX = -1;
			data.profitY = -1;
		}, () -> "Clear route", () -> navigator.isActive() ? TEXT : MUTED, navigator::stop);
		buttons(() -> confirmReset ? "Click to confirm" : "Reset session", () -> confirmReset ? DANGER : TEXT, () -> {
			if (confirmReset) {
				tracker.resetSession();
				fossils.dig.reset();
				profits.profits.reset();
			}
			confirmReset = !confirmReset;
		}, () -> "Done", () -> ON, this::onClose);
		note("Drag a panel to move it.");
		note("Hold Shift for bigger steps.");

		windowHeight = 24 + PADDING;
		for (Row row : rows) windowHeight += row.height;
	}

	private static String xp(int value) {
		return value < 0 ? "Auto" : Hud.number(value);
	}

	/** Going below zero returns to automatic. */
	private static int stepXp(int value, int step) {
		if (value < 0) return step > 0 ? 0 : -1;
		return Math.clamp(value + step * 50, -1, 100_000);
	}

	private void heading(String text) {
		rows.add(new Row(15, (g, y, mx, my) -> g.text(font, text, PADDING, y + 4, ACCENT)));
	}

	private void note(String text) {
		rows.add(new Row(11, (g, y, mx, my) -> g.text(font, text, PADDING, y + 2, MUTED)));
	}

	private void toggle(String label, BooleanSupplier value, Consumer<Boolean> set) {
		rows.add(new Row(ROW, (g, y, mx, my) -> {
			Zone zone = zone(PADDING, y, WIDTH - PADDING * 2, ROW, () -> set.accept(!value.getAsBoolean()));
			boolean on = value.getAsBoolean();
			g.text(font, label, PADDING, y + 4, zone.contains(mx, my) ? TEXT : LABEL);
			int x = WIDTH - PADDING - 22;
			g.fill(x + 1, y + 3, x + 21, y + 13, on ? ON : OFF);
			g.fill(x, y + 4, x + 22, y + 12, on ? ON : OFF);
			int knob = on ? x + 13 : x + 1;
			g.fill(knob, y + 4, knob + 8, y + 12, TEXT);
		}));
	}

	private void stepper(String label, Supplier<String> value, IntConsumer step) {
		rows.add(new Row(ROW, (g, y, mx, my) -> {
			g.text(font, label, PADDING, y + 4, LABEL);
			int right = WIDTH - PADDING;
			small(g, "-", right - 84, y + 2, mx, my, () -> step.accept(shift() ? -10 : -1));
			small(g, "+", right - 13, y + 2, mx, my, () -> step.accept(shift() ? 10 : 1));
			String shown = value.get();
			g.text(font, shown, right - 42 - font.width(shown) / 2, y + 4, TEXT);
		}));
	}

	private void small(GuiGraphicsExtractor g, String text, int x, int y, double mx, double my, Runnable action) {
		Zone zone = zone(x, y, 13, 12, action);
		g.fill(x, y, x + 13, y + 12, zone.contains(mx, my) ? BUTTON_HOVER : BUTTON);
		g.text(font, text, x + 7 - font.width(text) / 2, y + 2, ACCENT);
	}

	private void buttons(String left, Supplier<Integer> leftColor, Runnable leftAction,
			Supplier<String> right, Supplier<Integer> rightColor, Runnable rightAction) {
		buttons(() -> left, leftColor, leftAction, right, rightColor, rightAction);
	}

	private void buttons(Supplier<String> left, Supplier<Integer> leftColor, Runnable leftAction,
			Supplier<String> right, Supplier<Integer> rightColor, Runnable rightAction) {
		rows.add(new Row(20, (g, y, mx, my) -> {
			int half = (WIDTH - PADDING * 2 - 4) / 2;
			int wide = half + 14;
			button(g, left.get(), leftColor.get(), PADDING, y, wide, mx, my, leftAction);
			button(g, right.get(), rightColor.get(), PADDING + wide + 4, y, half * 2 - wide, mx, my, rightAction);
		}));
	}

	private void button(GuiGraphicsExtractor g, String text, int color, int x, int y, int width, double mx, double my, Runnable action) {
		Zone zone = zone(x, y, width, 16, action);
		g.fill(x, y, x + width, y + 16, zone.contains(mx, my) ? BUTTON_HOVER : BUTTON);
		g.text(font, text, x + (width - font.width(text)) / 2, y + 4, color);
	}

	private Zone zone(int x, int y, int width, int height, Runnable action) {
		Zone zone = new Zone(x, y, width, height, action);
		zones.add(zone);
		return zone;
	}

	@Override
	protected void init() {
		placed = false;
	}

	/** Puts the window on the right, left or middle of the screen, wherever it covers the least of the panels. */
	private void chooseSide() {
		placed = true;
		double wide = WIDTH * scale();
		double best = Double.MAX_VALUE;
		for (double x : new double[] {width - MARGIN - wide, MARGIN, (width - wide) / 2}) {
			double covered = 0;
			if (tracker.data.hudEnabled) covered += overlap(x, wide, hud.main);
			if (tracker.data.profitPanel) covered += overlap(x, wide, hud.profit);
			if (covered < best) {
				best = covered;
				windowX = x;
			}
		}
	}

	private static double overlap(double x, double wide, Hud.Box box) {
		return Math.max(0, Math.min(x + wide, box.x + box.width) - Math.max(x, box.x));
	}

	private float scale() {
		return Math.min(1, (height - MARGIN * 2f) / windowHeight);
	}

	private double windowX() {
		return windowX;
	}

	private double windowY() {
		return (height - windowHeight * scale()) / 2;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		graphics.fill(0, 0, width, height, 0x80000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		Minecraft client = Minecraft.getInstance();
		if (tracker.data.hudEnabled && client.player != null) {
			hud.draw(graphics, client);
			hud.main.outline(graphics, dragging == hud.main ? ON : ACCENT);
		}
		if (tracker.data.profitPanel && client.player != null) {
			hud.drawProfit(graphics, client, profits.latest());
			hud.profit.outline(graphics, dragging == hud.profit ? ON : ACCENT);
		}
		if (!placed) chooseSide();

		double localX = (mouseX - windowX()) / scale();
		double localY = (mouseY - windowY()) / scale();
		graphics.pose().pushMatrix();
		graphics.pose().translate((float) windowX(), (float) windowY());
		graphics.pose().scale(scale(), scale());
		Hud.background(graphics, WIDTH, windowHeight, ACCENT);
		graphics.text(font, "MINING COMMISSIONS", PADDING, 8, TEXT);
		String subtitle = "SETTINGS";
		graphics.text(font, subtitle, WIDTH - PADDING - font.width(subtitle), 8, ACCENT);

		zones.clear();
		int y = 22;
		for (Row row : rows) {
			row.element.draw(graphics, y, localX, localY);
			y += row.height;
		}
		graphics.pose().popMatrix();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubled);
		double localX = (event.x() - windowX()) / scale();
		double localY = (event.y() - windowY()) / scale();
		boolean wasConfirming = confirmReset;
		for (Zone zone : List.copyOf(zones)) {
			if (!zone.contains(localX, localY)) continue;
			zone.action.run();
			// Clicking anything else cancels a reset that was waiting for its second click.
			if (wasConfirming) confirmReset = false;
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 1.6F, 0.2F));
			return true;
		}
		confirmReset = false;
		boolean onWindow = localX >= 0 && localX < WIDTH && localY >= 0 && localY < windowHeight;
		if (onWindow) return true;
		if (tracker.data.profitPanel && hud.profit.contains(event.x(), event.y())) dragging = hud.profit;
		else if (tracker.data.hudEnabled && hud.main.contains(event.x(), event.y())) dragging = hud.main;
		if (dragging != null) {
			grabX = event.x() - dragging.x;
			grabY = event.y() - dragging.y;
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
		if (dragging == null) return super.mouseDragged(event, deltaX, deltaY);
		int x = (int) Math.clamp(event.x() - grabX, 0, Math.max(0, width - dragging.width));
		int y = (int) Math.clamp(event.y() - grabY, 0, Math.max(0, height - dragging.height));
		if (dragging == hud.main) {
			tracker.data.hudX = x;
			tracker.data.hudY = y;
		} else {
			tracker.data.profitX = x;
			tracker.data.profitY = y;
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging == null) return super.mouseReleased(event);
		dragging = null;
		// Choose again once the panel has been drawn in its new place.
		placed = false;
		return true;
	}

	private static boolean shift() {
		return Minecraft.getInstance().hasShiftDown();
	}

	@Override
	public void onClose() {
		MiningCommsClient.save();
		super.onClose();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
