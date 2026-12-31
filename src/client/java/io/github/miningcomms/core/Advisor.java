package io.github.miningcomms.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Works out what to do next, from the player's own numbers where there are any. */
public final class Advisor {
	/** Starting guess for commissions the player has not been timed on yet. */
	private static final long DEFAULT_MILLIS = 5 * 60_000;

	private Advisor() {
	}

	/** The active commission with the most reward for the least remaining time, or null. */
	public static String best(Tracker t) {
		return t.active.entrySet().stream()
				.filter(e -> e.getValue() < 1)
				.max(Comparator.comparingDouble(e -> score(t, e)))
				.map(Map.Entry::getKey).orElse(null);
	}

	private static double score(Tracker t, Map.Entry<String, Double> e) {
		Data.Timing timing = t.data.timings.get(e.getKey().toLowerCase(Locale.ROOT));
		long full = timing == null || timing.count == 0 ? DEFAULT_MILLIS : Math.max(10_000, timing.average());
		double remaining = Math.max(5_000, full * (1 - e.getValue()));
		// At tier 10 commissions give no HotM XP, so rank by powder instead.
		double reward = t.data.hotmTier >= 10
				? Rewards.powder(Rewards.areaOf(e.getKey(), t.island), 10) : t.xpFor(e.getKey());
		return reward / remaining;
	}

	public static List<String> tips(Tracker t, long now) {
		List<String> tips = new ArrayList<>();
		int tier = t.data.hotmTier;

		if (!t.commissionWidgetSeen && t.inMines()) {
			tips.add("Turn on the Commissions widget with /widget so I can see your progress.");
		}
		if (!t.powderWidgetSeen && t.inMines()) {
			tips.add("Turn on the Powders widget with /widget to track powder.");
		}
		if (tier == 0) tips.add("Set your HotM tier for correct XP: /comms hotm 7");

		long done = t.active.values().stream().filter(p -> p >= 1).count();
		if (done > 0) tips.add("Claim " + done + " finished commission" + (done > 1 ? "s" : "") + " now to free the slot.");

		String best = best(t);
		if (best != null) tips.add("Best next: " + best + " (" + Math.round(t.active.get(best) * 100) + "%)");

		int bonus = t.dailyBonusLeft(now);
		if (bonus > 0) {
			tips.add(tier >= 10
					? bonus + " daily bonus commissions left: extra powder each."
					: bonus + " daily bonus commissions left: +900 XP each. Do quick ones first.");
		}
		if (t.doublePowder) tips.add("2x Powder is on: mine as much as you can right now.");

		if (tier > 0 && tier < 7) {
			tips.add("Glacite Tunnels open at HotM 7: 750 XP per commission instead of 400.");
		} else if (tier >= 7 && tier < 10) {
			tips.add("Tunnels give 750 XP + 1,500 Glacite Powder each; Dwarven gives 400 XP + 500 Mithril.");
		} else if (tier >= 10) {
			tips.add("HotM 10: no XP, but double powder. Tunnels 3,000 Glacite, Dwarven 1,000 Mithril.");
		}
		if (tier >= 7) {
			boolean looter = t.active.entrySet().stream()
					.anyMatch(e -> e.getKey().equalsIgnoreCase("Corpse Looter") && e.getValue() < 1);
			if (looter || t.island.contains("Mineshaft")) {
				tips.add("Lapis corpses need no key (100 XP). Umber/Tungsten: 1,000 XP and 5-10k powder with a key.");
				if (tier < 10) tips.add("Leave the mineshaft by its exit portal or an Ascension Rope for 500 XP.");
			}
		}
		if (tier >= 5) tips.add("Core of the Mountain level 3 adds a commission slot.");
		return tips;
	}
}
