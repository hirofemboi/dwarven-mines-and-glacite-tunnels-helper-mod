package io.github.miningcomms;

import io.github.miningcomms.core.Advisor;
import io.github.miningcomms.core.Excavation;
import io.github.miningcomms.core.Prices;
import io.github.miningcomms.core.Profits;
import io.github.miningcomms.core.Rewards;
import io.github.miningcomms.core.Shaft;
import io.github.miningcomms.core.Tracker;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
	private static final long ANNOUNCE_MILLIS = 4500;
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
	private static final int FOSSIL = 0xFFE8B46A;
	private static final int RED = 0xFFFF7B7B;
	private static final int NUCLEUS = 0xFFB58CFF;
	private static final int MAX_LOOT = 8;
	private static final int MAX_PROFIT_LOOT = 5;

	private interface Painter {
		void paint(GuiGraphicsExtractor graphics, Font font, int x, int y);
	}

	private record Row(int height, Painter painter) {
	}

	private final Tracker tracker;
	private final Navigator navigator;
	private final FossilTracker fossils;
	private final ProfitTracker profits;
	private Shaft announced;
	private long announcedAt;

	/** Where a panel was last drawn, in screen coordinates. */
	static final class Box {
		float x;
		float y;
		float width = WIDTH;
		float height;

		boolean contains(double px, double py) {
			return px >= x && px < x + width && py >= y && py < y + height;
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
	}

	final Box main = new Box();
	final Box profit = new Box();

	Hud(Tracker tracker, Navigator navigator, FossilTracker fossils, ProfitTracker profits) {
		this.tracker = tracker;
		this.navigator = navigator;
		this.fossils = fossils;
		this.profits = profits;
	}

	void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		// The menu draws the panel itself so it can be dragged.
		if (client.gui.screen() instanceof SettingsScreen) return;
		if (client.player == null) return;
		announcement(graphics, client.font);
		boolean panelHasRoute = tracker.data.hudEnabled && tracker.inMines() && !fossils.isHere();
		if (navigator.isActive() && tracker.data.showMeter && !panelHasRoute) meter(graphics, client);
		Profits.Place place = profits.showing();
		if (place != null) drawProfit(graphics, client, place);
		if (!tracker.data.hudEnabled) return;
		// Stay visible for a whole trip, even one longer than the turn-off delay.
		if (!fossils.isHere() && !tracker.isOn() && !(navigator.isActive() && tracker.inMines())) return;
		draw(graphics, client);
	}

	/** Shows the kind of mineshaft in big letters for a few seconds. */
	void announce(Shaft shaft) {
		announced = shaft;
		announcedAt = System.currentTimeMillis();
	}

	private void announcement(GuiGraphicsExtractor g, Font font) {
		if (announced == null) return;
		long age = System.currentTimeMillis() - announcedAt;
		if (age >= ANNOUNCE_MILLIS || tracker.shaft == null) {
			announced = null;
			return;
		}
		double visible = Math.min(1, Math.min(age / 250.0, (ANNOUNCE_MILLIS - age) / 700.0));
		// Nearly invisible text is drawn solid by the game, so stop just before that.
		int alpha = (int) (visible * 255);
		if (alpha < 8) return;

		// Big, but never wider than the screen.
		float scale = Math.min(3, (g.guiWidth() - 20f) / font.width(announced.name()));
		big(g, font, announced.name(), g.guiHeight() * 0.25f, scale, announced.color() & 0xFFFFFF | alpha << 24);
		if (!announced.detail().isEmpty()) {
			big(g, font, announced.detail(), g.guiHeight() * 0.25f + 10 * scale + 2, 1.3f, TEXT & 0xFFFFFF | alpha << 24);
		}
	}

	private static void big(GuiGraphicsExtractor g, Font font, String text, float y, float scale, int color) {
		g.pose().pushMatrix();
		g.pose().translate(g.guiWidth() / 2f, y);
		g.pose().scale(scale, scale);
		g.text(font, text, -font.width(text) / 2, 0, color);
		g.pose().popMatrix();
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
		float scale = tracker.data.meterScale / 100f;
		g.pose().pushMatrix();
		g.pose().translate(g.guiWidth() / 2f, Math.min(g.guiHeight() * tracker.data.meterHeight / 100f, g.guiHeight() - 40 * scale));
		g.pose().scale(scale, scale);
		int left = -width / 2;
		int top = 0;

		g.fill(left - 6, top - 5, left + width + 6, top + 31, METER_BACKGROUND);
		g.fill(left - 6, top - 5, left + width + 6, top - 4, GREEN);
		g.text(font, label, left, top, GREEN);
		right(g, font, direction, left + width, top, TEXT);
		g.fill(left, top + 12, left + width, top + 16, TRACK);
		g.fill(left, top + 12, left + (int) Math.round(width * progress), top + 16, GREEN);
		g.text(font, percent, left + (width - font.width(percent)) / 2, top + 20, TEXT);
		g.pose().popMatrix();
	}

	void draw(GuiGraphicsExtractor graphics, Minecraft client) {
		boolean fossil = fossils.isHere();
		int accent = fossil ? FOSSIL : tracker.inTunnels || tracker.island.contains("Mineshaft") ? GLACITE : MITHRIL;
		List<Row> rows = fossil ? fossilRows(client.font) : rows(client.font, client.player, accent);
		panel(graphics, client.font, rows, accent, main, tracker.data.hudScale, tracker.data.hudX, tracker.data.hudY);
	}

	void drawProfit(GuiGraphicsExtractor graphics, Minecraft client, Profits.Place place) {
		panel(graphics, client.font, profitRows(place), color(place), profit, tracker.data.profitScale, tracker.data.profitX, tracker.data.profitY);
	}

	/** @param left where to draw it, or a negative number for the right edge. The same goes for top and the bottom edge */
	private static void panel(GuiGraphicsExtractor graphics, Font font, List<Row> rows, int accent, Box box, int percent, int left, int top) {
		int rowsHeight = PADDING * 2 - 2;
		for (Row row : rows) rowsHeight += row.height;

		// Shrink to fit rather than run off the bottom of a small window.
		float scale = Math.min(percent / 100f, (graphics.guiHeight() - MARGIN * 2f) / rowsHeight);
		box.width = WIDTH * scale;
		box.height = rowsHeight * scale;
		float maxX = Math.max(0, graphics.guiWidth() - box.width);
		float maxY = Math.max(0, graphics.guiHeight() - box.height);
		box.x = left < 0 ? Math.max(0, maxX - MARGIN) : Math.min(left, maxX);
		box.y = top < 0 ? Math.max(0, maxY - MARGIN) : Math.min(top, maxY);
		graphics.pose().pushMatrix();
		graphics.pose().translate(box.x, box.y);
		graphics.pose().scale(scale, scale);

		background(graphics, WIDTH, rowsHeight, accent);
		int rowY = PADDING;
		for (Row row : rows) {
			row.painter.paint(graphics, font, PADDING, rowY);
			rowY += row.height;
		}
		graphics.pose().popMatrix();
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

		int placeColor = t.shaft != null ? t.shaft.color() : TEXT;
		String place = t.shaft != null ? t.shaft.name().toUpperCase(Locale.ROOT) : t.inMineshaft() ? "GLACITE MINESHAFT" : t.inTunnels ? "GLACITE TUNNELS" : "DWARVEN MINES";
		rows.add(new Row(15, (g, f, x, y) -> {
			g.text(f, place, x, y, placeColor);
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

	private List<Row> fossilRows(Font font) {
		Excavation dig = fossils.dig;
		Prices prices = fossils.bazaar.prices();
		boolean orders = tracker.data.fossilOrders;
		boolean priced = !prices.isEmpty();
		double value = Excavation.value(dig.loot, prices, orders);
		double cost = Excavation.cost(dig.digs, prices, orders);
		double profit = value - cost;
		List<Row> rows = new ArrayList<>();

		rows.add(new Row(15, (g, f, x, y) -> {
			g.text(f, "FOSSIL EXCAVATION", x, y, TEXT);
			right(g, f, tracker.paused ? "PAUSED" : clock(dig.activeMillis()), x + INNER, y, tracker.paused ? GOLD : FOSSIL);
		}));
		rows.add(new Row(ROW, (g, f, x, y) -> {
			g.text(f, "SESSION", x, y, FOSSIL);
			right(g, f, "TOTAL", x + 140, y, MUTED);
			right(g, f, "PER HOUR", x + INNER, y, MUTED);
		}));
		rows.add(stat("Excavations", TEXT, String.valueOf(dig.digs), hourly(dig, dig.digs)));
		rows.add(stat("Loot value", TEXT, priced ? coins(value, false) : "--", priced ? hourlyCoins(dig.perHour(value), false) : "--"));
		rows.add(stat("Scrap used", RED, priced ? coins(-cost, false) : "--", priced ? hourlyCoins(dig.perHour(-cost), false) : "--"));
		int color = profit < 0 ? RED : GREEN;
		rows.add(stat("Profit", color, priced ? coins(profit, true) : "--", priced ? hourlyCoins(dig.perHour(profit), true) : "--"));
		rows.add(stat("Profit per dig", color, priced && dig.digs > 0 ? coins(profit / dig.digs, true) : "--", ""));
		rows.add(stat("Glacite powder", GLACITE, number(dig.powder()), hourly(dig, dig.powder())));
		rows.add(stat("Fossils found", GOLD, String.valueOf(dig.fossils),
				dig.digs == 0 ? "" : Math.round(dig.fossils * 100.0 / dig.digs) + "%"));

		if (dig.digs > 0) {
			double latest = Excavation.value(dig.last, prices, orders) - Excavation.cost(1, prices, orders);
			rows.add(stat("Last dig", latest < 0 ? RED : GREEN, priced ? coins(latest, true) : "--", ""));
		}

		loot(rows, dig.loot, MAX_LOOT, FOSSIL, "Nothing yet. Start digging!", prices, orders);

		rows.add(divider());
		rows.add(new Row(10, (g, f, x, y) -> g.text(f, fossils.bazaar.status(), x, y, MUTED)));
		credit(rows, dig.loot, prices);
		rows.add(new Row(10, (g, f, x, y) -> g.text(f, orders ? "Using buy and sell orders" : "Buying and selling instantly", x, y, MUTED)));
		return rows;
	}

	/** Adds the most valuable items to a panel. */
	private static void loot(List<Row> rows, Map<String, Long> all, int most, int accent, String empty, Prices prices, boolean orders) {
		rows.add(divider());
		rows.add(heading("LOOT", accent));
		List<Map.Entry<String, Long>> items = all.entrySet().stream().filter(e -> !Excavation.isPowder(e.getKey()))
				.sorted((a, b) -> Double.compare(Excavation.value(b.getKey(), b.getValue(), prices, orders),
						Excavation.value(a.getKey(), a.getValue(), prices, orders))).toList();
		if (items.isEmpty()) rows.add(new Row(ROW, (g, f, x, y) -> g.text(f, empty, x, y, MUTED)));
		for (Map.Entry<String, Long> item : items.subList(0, Math.min(most, items.size()))) {
			double worth = Excavation.value(item.getKey(), item.getValue(), prices, orders);
			String price = worth < 0 ? "no price" : coins(worth, false);
			String amount = "x" + number(item.getValue());
			boolean rare = item.getKey().endsWith(" Fossil");
			rows.add(new Row(ROW, (g, f, x, y) -> {
				g.text(f, fit(f, item.getKey().replace(" Gemstone", ""), 118), x, y, rare ? GOLD : LABEL);
				right(g, f, amount, x + 150, y, MUTED);
				right(g, f, price, x + INNER, y, worth < 0 ? MUTED : TEXT);
			}));
		}
		if (items.size() > most) {
			double rest = 0;
			for (Map.Entry<String, Long> item : items.subList(most, items.size())) {
				rest += Math.max(0, Excavation.value(item.getKey(), item.getValue(), prices, orders));
			}
			double others = rest;
			rows.add(new Row(ROW, (g, f, x, y) -> {
				g.text(f, (items.size() - most) + " more", x, y, MUTED);
				right(g, f, coins(others, false), x + INNER, y, MUTED);
			}));
		}
	}

	/** SkyCofl asks to be named wherever its prices are shown. */
	private static void credit(List<Row> rows, Map<String, Long> loot, Prices prices) {
		if (!prices.usesAuctions(loot.keySet())) return;
		rows.add(new Row(10, (g, f, x, y) -> g.text(f, "Auction prices provided by SkyCofl", x, y, MUTED)));
	}

	private static int color(Profits.Place place) {
		return switch (place) {
			case DWARVEN -> MITHRIL;
			case TUNNELS -> GLACITE;
			case NUCLEUS -> NUCLEUS;
			case GEMS -> GEMSTONE;
		};
	}

	private List<Row> profitRows(Profits.Place place) {
		Profits.Ledger ledger = profits.profits.ledger(place);
		Prices prices = profits.bazaar.prices();
		boolean orders = tracker.data.fossilOrders;
		boolean priced = !prices.isEmpty();
		double value = Excavation.value(ledger.loot, prices, orders);
		double cost = Profits.cost(ledger.costs, prices, orders);
		double profit = value - cost;
		int accent = color(place);
		int color = profit < 0 ? RED : GREEN;
		List<Row> rows = new ArrayList<>();

		rows.add(new Row(15, (g, f, x, y) -> {
			g.text(f, place.title, x, y, TEXT);
			right(g, f, tracker.paused ? "PAUSED" : clock(ledger.activeMillis()), x + INNER, y, tracker.paused ? GOLD : accent);
		}));
		rows.add(new Row(ROW, (g, f, x, y) -> {
			g.text(f, "SESSION", x, y, accent);
			right(g, f, "TOTAL", x + 140, y, MUTED);
			right(g, f, "PER HOUR", x + INNER, y, MUTED);
		}));
		double countRate = ledger.perHour(ledger.count);
		rows.add(stat(place.counts, TEXT, number(ledger.count), Double.isNaN(countRate) ? "--" : rate(countRate)));
		if (place.hasCosts) {
			rows.add(stat("Loot value", TEXT, priced ? coins(value, false) : "--", priced ? hourlyCoins(ledger.perHour(value), false) : "--"));
			rows.add(stat(place == Profits.Place.NUCLEUS ? "Keys and parts" : "Keys used", RED,
					priced ? coins(-cost, false) : "--", priced ? hourlyCoins(ledger.perHour(-cost), false) : "--"));
		}
		rows.add(stat("Profit", color, priced ? coins(profit, true) : "--", priced ? hourlyCoins(ledger.perHour(profit), true) : "--"));
		// Costs are paid during a run, so compare finished runs with the loot they gave.
		if (!place.each.isEmpty()) rows.add(stat(place.each, color, priced && ledger.count > 0 ? coins(profit / ledger.count, true) : "--", ""));
		Profits.Bundle last = profits.profits.last(place);
		if (last != null) {
			double latest = Profits.profit(last.loot(), last.costs(), prices, orders);
			rows.add(stat(place == Profits.Place.NUCLEUS ? "Last run" : "Last corpse", latest < 0 ? RED : GREEN, priced ? coins(latest, true) : "--", ""));
		}

		loot(rows, ledger.loot, MAX_PROFIT_LOOT, accent, "Nothing yet", prices, orders);

		rows.add(divider());
		if (place != Profits.Place.NUCLEUS && !profits.profits.sacksSeen && ledger.activeMillis() > 90_000) {
			rows.add(new Row(10, (g, f, x, y) -> g.text(f, "No [Sacks] messages yet. Turn on", x, y, GOLD)));
			rows.add(new Row(10, (g, f, x, y) -> g.text(f, "sack notifications in SkyBlock.", x, y, GOLD)));
		} else {
			rows.add(new Row(10, (g, f, x, y) -> g.text(f, profits.bazaar.status(), x, y, MUTED)));
		}
		credit(rows, ledger.loot, prices);
		return rows;
	}

	private static String hourly(Excavation dig, double amount) {
		double rate = dig.perHour(amount);
		return Double.isNaN(rate) ? "--" : rate(rate);
	}

	private static String hourlyCoins(double rate, boolean plus) {
		return Double.isNaN(rate) ? "--" : coins(rate, plus);
	}

	/** Short coin amounts, such as 950, 12.3k or -1.25M. */
	static String coins(double value, boolean plus) {
		double size = Math.abs(value);
		String text = size >= 999_950_000 ? String.format(Locale.US, "%.2fB", size / 1e9)
				: size >= 999_950 ? String.format(Locale.US, "%.2fM", size / 1e6)
				: size >= 1000 ? String.format(Locale.US, "%.1fk", size / 1e3) : String.valueOf(Math.round(size));
		if (text.equals("0")) return text;
		return (value < 0 ? "-" : plus ? "+" : "") + text;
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
