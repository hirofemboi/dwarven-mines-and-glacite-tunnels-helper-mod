package io.github.miningcomms;

import io.github.miningcomms.core.Advisor;
import io.github.miningcomms.core.Rewards;
import io.github.miningcomms.core.Tracker;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;

/** The on-screen panel. Everything is always shown, in the same place, so nothing jumps around. */
final class Hud {
	private static final int WIDTH = 212;
	private static final int PADDING = 7;
	private static final int INNER = WIDTH - PADDING * 2;
	private static final int ROW = 11;
	private static final int MARGIN = 4;
	private static final int METER_WIDTH = 130;
	private static final int METER_BACKGROUND = 0xA0101620;

	private static final int BACKGROUND_TOP = 0xE0141A26;
	private static final int BACKGROUND_BOTTOM = 0xE00B0F17;
	private static final int TRACK = 0xFF263040;
	private static final int DIVIDER = 0x30FFFFFF;
	private static final int TEXT = 0xFFF2F5FA;
	private static final int LABEL = 0xFFA9B4C6;
	private static final int MUTED = 0xFF7A8699;
	private static final int GREEN = 0xFF5BE08A;
	private static final int GOLD = 0xFFFFC857;
	private static final int MITHRIL = 0xFF4FD6B0;
	private static final int GEMSTONE = 0xFFE68AF0;
	private static final int GLACITE = 0xFF7CC8FF;

	private interface Painter {
		void paint(GuiGraphicsExtractor graphics, Font font, int x, int y);
	}

	private record Row(int height, Painter painter) {
	}

	private final Tracker tracker;
	private final Navigator navigator;

	// Where the panel was last drawn, in screen coordinates.
	private float x;
	private float y;
	private float width = WIDTH;
	private float height;

	Hud(Tracker tracker, Navigator navigator) {
		this.tracker = tracker;
		this.navigator = navigator;
	}

	void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		// The menu draws the panel itself so it can be dragged.
		if (client.gui.screen() instanceof SettingsScreen) return;
		if (client.player == null) return;
		boolean panelHasRoute = tracker.data.hudEnabled && tracker.inMines();
		if (navigator.isActive() && tracker.data.showMeter && !panelHasRoute) meter(graphics, client);
		if (!tracker.data.hudEnabled) return;
		// Stay visible for a whole trip, even one longer than the turn-off delay.
		if (!tracker.isOn() && !(navigator.isActive() && tracker.inMines())) return;
		draw(graphics, client);
	}

	/** Trip progress just below the crosshair: where to, which way, how far, and how much is done. */
	private void meter(GuiGraphicsExtractor g, Minecraft client) {
		Font font = client.font;
		double progress = navigator.progress();
		String label = fit(font, navigator.label(), 140);
		String direction = navigator.direction(client.player);
		String percent = (int) (progress * 100) + "%";
		int textWidth = font.width(label) + 8 + font.width(direction);
		int width = Math.max(METER_WIDTH, textWidth);
		int left = (g.guiWidth() - width) / 2;
		int top = Math.min(g.guiHeight() * tracker.data.meterHeight / 100, g.guiHeight() - 40);

		g.fill(left - 6, top - 5, left + width + 6, top + 31, METER_BACKGROUND);
		g.fill(left - 6, top - 5, left + width + 6, top - 4, GREEN);
		g.text(font, label, left, top, GREEN);
		right(g, font, direction, left + width, top, TEXT);
		g.fill(left, top + 12, left + width, top + 16, TRACK);
		g.fill(left, top + 12, left + (int) Math.round(width * progress), top + 16, GREEN);
		g.text(font, percent, left + (width - font.width(percent)) / 2, top + 20, TEXT);
	}

	void draw(GuiGraphicsExtractor graphics, Minecraft client) {
		int accent = tracker.inTunnels || tracker.island.contains("Mineshaft") ? GLACITE : MITHRIL;
		List<Row> rows = rows(client.font, client.player, accent);
		int rowsHeight = PADDING * 2 - 2;
		for (Row row : rows) rowsHeight += row.height;

		// Shrink to fit rather than run off the bottom of a small window.
		float scale = Math.min(tracker.data.hudScale / 100f, (graphics.guiHeight() - MARGIN * 2f) / rowsHeight);
		width = WIDTH * scale;
		height = rowsHeight * scale;
		x = Math.min(tracker.data.hudX, Math.max(0, graphics.guiWidth() - width));
		y = Math.min(tracker.data.hudY, Math.max(0, graphics.guiHeight() - height));
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		graphics.pose().scale(scale, scale);

		background(graphics, WIDTH, rowsHeight, accent);
		int rowY = PADDING;
		for (Row row : rows) {
			row.painter.paint(graphics, client.font, PADDING, rowY);
			rowY += row.height;
		}
		graphics.pose().popMatrix();
	}

	void outline(GuiGraphicsExtractor g, int color) {
		int left = (int) x;
		int top = (int) y;
		int right = (int) Math.ceil(x + width);
		int bottom = (int) Math.ceil(y + height);
		g.fill(left, top, right, top + 1, color);
		g.fill(left, bottom - 1, right, bottom, color);
		g.fill(left, top, left + 1, bottom, color);
		g.fill(right - 1, top, right, bottom, color);
	}

	boolean contains(double px, double py) {
		return px >= x && px < x + width && py >= y && py < y + height;
	}

	float x() {
		return x;
	}

	float y() {
		return y;
	}

	float width() {
		return width;
	}

	float height() {
		return height;
	}

	/** A dark panel with clipped corners and a coloured edge along the top. */
	static void background(GuiGraphicsExtractor g, int width, int height, int accent) {
		g.fillGradient(1, 0, width - 1, height, BACKGROUND_TOP, BACKGROUND_BOTTOM);
		g.fillGradient(0, 1, 1, height - 1, BACKGROUND_TOP, BACKGROUND_BOTTOM);
		g.fillGradient(width - 1, 1, width, height - 1, BACKGROUND_TOP, BACKGROUND_BOTTOM);
		g.fill(1, 0, width - 1, 2, accent);
		g.fillGradient(1, 2, width - 1, 20, accent & 0x00FFFFFF | 0x38000000, accent & 0x00FFFFFF);
	}

	private List<Row> rows(Font font, LocalPlayer player, int accent) {
		Tracker t = tracker;
		long now = System.currentTimeMillis();
		List<Row> rows = new ArrayList<>();

		String place = t.island.contains("Mineshaft") ? "GLACITE MINESHAFT" : t.inTunnels ? "GLACITE TUNNELS" : "DWARVEN MINES";
		rows.add(new Row(15, (g, f, x, y) -> {
			g.text(f, place, x, y, TEXT);
			right(g, f, t.paused ? "PAUSED" : clock(t.activeMillis()), x + INNER, y, t.paused ? GOLD : accent);
		}));

		rows.add(new Row(ROW, (g, f, x, y) -> {
			g.text(f, "SESSION", x, y, accent);
			right(g, f, "TOTAL", x + 140, y, MUTED);
			right(g, f, "PER HOUR", x + INNER, y, MUTED);
		}));
		rows.add(stat("Commissions", TEXT, String.valueOf(t.commissions), rate(t.perHour(t.commissions))));
		rows.add(stat("HotM XP", TEXT, "~" + number(t.totalXp()), rate(t.perHour(t.totalXp()))));
		rows.add(stat("XP per commission", TEXT, "~" + number(Math.round(t.xpPerCommission())), ""));
		rows.add(powder("Mithril powder", Tracker.Powder.MITHRIL, MITHRIL));
		rows.add(powder("Gemstone powder", Tracker.Powder.GEMSTONE, GEMSTONE));
		rows.add(powder("Glacite powder", Tracker.Powder.GLACITE, GLACITE));
		if (t.data.goalXp > 0) rows.add(stat("XP to goal", GOLD, number(t.data.goalXp), eta()));

		int bonusDone = Rewards.DAILY_BONUS_COUNT - t.dailyBonusLeft(now);
		rows.add(new Row(ROW, (g, f, x, y) -> {
			g.text(f, "Daily bonus", x, y, LABEL);
			right(g, f, bonusDone + "/" + Rewards.DAILY_BONUS_COUNT, x + 140, y, TEXT);
			for (int i = 0; i < Rewards.DAILY_BONUS_COUNT; i++) {
				int left = x + INNER - (Rewards.DAILY_BONUS_COUNT - i) * 11 + 2;
				g.fill(left, y + 2, left + 9, y + 6, i < bonusDone ? GOLD : TRACK);
			}
		}));

		rows.add(divider());
		rows.add(heading("COMMISSIONS", accent));
		if (t.active.isEmpty()) {
			rows.add(new Row(ROW, (g, f, x, y) -> g.text(f, "Waiting for the tab list...", x, y, MUTED)));
		}
		String best = Advisor.best(t);
		t.active.forEach((name, progress) -> {
			boolean done = progress >= 1;
			boolean isBest = name.equals(best);
			int color = done ? GREEN : isBest ? GOLD : accent;
			rows.add(new Row(15, (g, f, x, y) -> {
				g.text(f, fit(f, name, INNER - 36), x, y, done ? GREEN : isBest ? GOLD : TEXT);
				right(g, f, done ? "DONE" : Math.round(progress * 100) + "%", x + INNER, y, done ? GREEN : LABEL);
				g.fill(x, y + 10, x + INNER, y + 12, TRACK);
				g.fill(x, y + 10, x + (int) Math.round(INNER * progress), y + 12, color);
			}));
		});

		rows.add(divider());
		rows.add(heading("CORPSES LOOTED", accent));
		rows.add(new Row(ROW, (g, f, x, y) -> {
			corpse(g, f, "Lapis", x, y, 0xFF6F8CFF);
			corpse(g, f, "Umber", x + INNER / 2 + 4, y, 0xFFE0935A);
		}));
		rows.add(new Row(ROW, (g, f, x, y) -> {
			corpse(g, f, "Tungsten", x, y, 0xFFC3CAD6);
			corpse(g, f, "Vanguard", x + INNER / 2 + 4, y, 0xFF7FE9F0);
		}));

		if (navigator.isActive()) {
			double progress = navigator.progress();
			String status = navigator.direction(player) + "  " + (int) (progress * 100) + "%";
			String label = navigator.label();
			rows.add(divider());
			rows.add(new Row(15, (g, f, x, y) -> {
				g.text(f, fit(f, label, INNER - f.width(status) - 6), x, y, GREEN);
				right(g, f, status, x + INNER, y, TEXT);
				g.fill(x, y + 10, x + INNER, y + 12, TRACK);
				g.fill(x, y + 10, x + (int) Math.round(INNER * progress), y + 12, GREEN);
			}));
		}

		if (t.data.showTips) {
			List<String> tips = Advisor.tips(t, now);
			if (!tips.isEmpty()) {
				rows.add(divider());
				rows.add(heading("TIPS", accent));
				for (String tip : tips) {
					List<String> lines = wrap(font, tip, INNER - 8);
					for (int i = 0; i < lines.size(); i++) {
						boolean first = i == 0;
						String line = lines.get(i);
						rows.add(new Row(10, (g, f, x, y) -> {
							if (first) g.fill(x + 1, y + 3, x + 3, y + 5, GOLD);
							g.text(f, line, x + 8, y, LABEL);
						}));
					}
				}
			}
		}
		return rows;
	}

	private Row powder(String label, Tracker.Powder type, int color) {
		long gained = tracker.powderGained.getOrDefault(type, 0L);
		return stat(label, color, (gained > 0 ? "+" : "") + number(gained), rate(tracker.perHour(gained)));
	}

	private static Row stat(String label, int color, String total, String perHour) {
		return new Row(ROW, (g, f, x, y) -> {
			g.text(f, label, x, y, LABEL);
			right(g, f, total, x + 140, y, color);
			right(g, f, perHour, x + INNER, y, color);
		});
	}

	private static Row heading(String text, int color) {
		return new Row(12, (g, f, x, y) -> g.text(f, text, x, y, color));
	}

	private static Row divider() {
		return new Row(8, (g, f, x, y) -> g.fill(x, y + 2, x + INNER, y + 3, DIVIDER));
	}

	private void corpse(GuiGraphicsExtractor g, Font f, String type, int x, int y, int color) {
		g.text(f, type, x, y, color);
		right(g, f, String.valueOf(tracker.corpses.getOrDefault(type, 0)), x + INNER / 2 - 4, y, TEXT);
	}

	private static void right(GuiGraphicsExtractor g, Font f, String text, int x, int y, int color) {
		g.text(f, text, x - f.width(text), y, color);
	}

	private static String fit(Font font, String text, int width) {
		if (font.width(text) <= width) return text;
		String cut = text;
		while (!cut.isEmpty() && font.width(cut + "...") > width) cut = cut.substring(0, cut.length() - 1);
		return cut + "...";
	}

	private static List<String> wrap(Font font, String text, int width) {
		List<String> lines = new ArrayList<>();
		String line = "";
		for (String word : text.split(" ")) {
			String longer = line.isEmpty() ? word : line + " " + word;
			if (!line.isEmpty() && font.width(longer) > width) {
				lines.add(line);
				line = word;
			} else {
				line = longer;
			}
		}
		if (!line.isEmpty()) lines.add(line);
		return lines;
	}

	private String eta() {
		double perHour = tracker.perHour(tracker.totalXp());
		return perHour <= 0 ? "--" : duration((long) (tracker.data.goalXp / perHour * 3_600_000));
	}

	static String rate(double value) {
		if (value < 0) return "--";
		if (value == 0) return "0";
		return value < 100 ? String.format(Locale.US, "%.1f", value) : number(Math.round(value));
	}

	static String number(long value) {
		return String.format(Locale.US, "%,d", value);
	}

	private static String clock(long millis) {
		long seconds = millis / 1000;
		return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
	}

	static String duration(long millis) {
		long minutes = millis / 60_000;
		return minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : minutes + "m " + millis / 1000 % 60 + "s";
	}
}
