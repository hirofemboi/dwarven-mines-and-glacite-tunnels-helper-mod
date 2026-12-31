package io.github.miningcomms;

import io.github.miningcomms.core.Advisor;
import io.github.miningcomms.core.Tracker;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class Hud {
	private static final int LINE_HEIGHT = 10;
	private static final int TITLE = 0xFF55FFFF;
	private static final int TEXT = 0xFFFFFFFF;
	private static final int MUTED = 0xFFAAAAAA;
	private static final int GOOD = 0xFF55FF55;
	private static final int TIP = 0xFFFFFF55;

	private record Line(String text, int color) {
	}

	private final Tracker tracker;
	private final Navigator navigator;

	Hud(Tracker tracker, Navigator navigator) {
		this.tracker = tracker;
		this.navigator = navigator;
	}

	void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null || !tracker.data.hudEnabled || !tracker.inMines()) return;

		List<Line> lines = lines(client);
		Font font = client.font;
		int width = 0;
		for (Line line : lines) width = Math.max(width, font.width(line.text));

		int height = lines.size() * LINE_HEIGHT;
		// Keep the panel on screen after the window or GUI scale changes.
		int x = Math.clamp(tracker.data.hudX, 0, Math.max(0, graphics.guiWidth() - width - 8));
		int y = Math.clamp(tracker.data.hudY, 0, Math.max(0, graphics.guiHeight() - height - 6));
		graphics.fill(x, y, x + width + 8, y + height + 6, 0x90000000);
		for (Line line : lines) {
			graphics.text(font, line.text, x + 4, y + 4, line.color);
			y += LINE_HEIGHT;
		}
	}

	private List<Line> lines(Minecraft client) {
		List<Line> out = new ArrayList<>();
		Tracker t = tracker;
		out.add(new Line("Commissions " + duration(t.activeMillis()) + (t.paused ? " (paused)" : ""), TITLE));
		out.add(new Line("Done: " + t.commissions + "  (" + rate(t.perHour(t.commissions)) + "/h)", TEXT));
		out.add(new Line("HotM XP: ~" + number(t.totalXp()) + "  (" + rate(t.perHour(t.totalXp())) + "/h)", TEXT));
		out.add(new Line("XP per commission: ~" + number(Math.round(t.xpPerCommission())), TEXT));
		if (t.data.goalXp > 0) out.add(new Line("To goal: " + number(t.data.goalXp) + " XP" + eta(), TEXT));
		t.powderGained.forEach((type, amount) -> out.add(new Line(
				name(type.name()) + " powder: +" + number(amount) + "  (" + rate(t.perHour(amount)) + "/h)", TEXT)));
		if (!t.corpses.isEmpty()) {
			List<String> parts = new ArrayList<>();
			t.corpses.forEach((type, count) -> parts.add(type + " " + count));
			out.add(new Line("Corpses: " + String.join(", ", parts), TEXT));
		}

		String best = Advisor.best(t);
		t.active.forEach((name, progress) -> {
			boolean done = progress >= 1;
			String mark = name.equals(best) ? "> " : "- ";
			out.add(new Line(mark + name + ": " + (done ? "DONE" : Math.round(progress * 100) + "%"),
					done ? GOOD : name.equals(best) ? TIP : MUTED));
		});

		if (navigator.isActive()) out.add(new Line(navigator.hudLine(client.player), GOOD));
		if (t.data.showTips) {
			List<String> tips = Advisor.tips(t, System.currentTimeMillis());
			// One tip at a time, changing every 8 seconds.
			if (!tips.isEmpty()) out.add(new Line(tips.get((int) (System.currentTimeMillis() / 8000 % tips.size())), TIP));
		}
		return out;
	}

	private String eta() {
		double perHour = tracker.perHour(tracker.totalXp());
		return perHour <= 0 ? "" : "  (" + duration((long) (tracker.data.goalXp / perHour * 3_600_000)) + ")";
	}

	static String rate(double value) {
		if (value < 0) return "--";
		return value < 100 ? String.format(Locale.US, "%.1f", value) : number(Math.round(value));
	}

	static String number(long value) {
		return String.format(Locale.US, "%,d", value);
	}

	static String duration(long millis) {
		long minutes = millis / 60_000;
		return minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : minutes + "m " + millis / 1000 % 60 + "s";
	}

	private static String name(String value) {
		return value.charAt(0) + value.substring(1).toLowerCase(Locale.ROOT);
	}
}
