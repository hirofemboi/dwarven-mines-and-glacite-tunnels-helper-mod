package io.github.miningcomms.core;

import com.google.gson.Gson;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds walking routes over a pre-made map of the Dwarven Mines and Glacite Tunnels. */
public class Routes {
	public record Point(double x, double y, double z) {
		public double distance(Point o) {
			return Math.sqrt((x - o.x) * (x - o.x) + (y - o.y) * (y - o.y) + (z - o.z) * (z - o.z));
		}
	}

	/** Short field names match routes.json: position, kind, area, neighbours as [id, length]. */
	public static class Node {
		double[] p;
		String k;
		String a;
		double[][] n;

		Point point() {
			// The map stores block corners; routes should run through the middle.
			return new Point(p[0] + 0.5, p[1], p[2] + 0.5);
		}
	}

	/** Where a commission can be done. */
	public record Destination(String label, Predicate<Node> matches) {
	}

	public record Route(int target, List<Point> points, double length) {
	}

	private static final Pattern AREA_ORE = Pattern.compile("(Lava Springs|Cliffside Veins|Rampart's Quarry|Upper Mines|Royal Mines) (Mithril|Titanium)", Pattern.CASE_INSENSITIVE);
	private static final Pattern MATERIAL = Pattern.compile("(Aquamarine|Citrine|Onyx|Peridot|Umber|Tungsten)(?: Gemstone)? Collector", Pattern.CASE_INSENSITIVE);

	private final Node[] nodes;

	public Routes(Reader json) {
		nodes = new Gson().fromJson(json, Node[].class);
	}

	/** @return where to do the commission, or null if it has no fixed place. */
	public static Destination destinationFor(String commission) {
		String name = Tracker.strip(commission).strip();
		Matcher ore = AREA_ORE.matcher(name);
		if (ore.matches()) {
			String area = ore.group(1);
			// Titanium appears in place of mithril, so both use the mithril veins.
			return new Destination(name, n -> n.k.equals("Mithril") && n.a.equalsIgnoreCase(area));
		}
		Matcher material = MATERIAL.matcher(name);
		if (material.matches()) {
			String kind = material.group(1);
			return new Destination(kind + " vein", n -> n.k.equalsIgnoreCase(kind));
		}
		return switch (name.toLowerCase(java.util.Locale.ROOT)) {
			case "mithril miner", "titanium miner" -> new Destination("Mithril vein", n -> n.k.equals("Mithril") && !n.a.isEmpty());
			case "glacite collector" -> new Destination("Great Glacite Lake", n -> n.k.equals("Great Glacite Lake"));
			case "goblin slayer" -> new Destination("Goblins", n -> n.k.equals("Goblin"));
			case "goblin raid", "goblin raid slayer" -> new Destination("Goblin Raid", n -> n.k.equals("Goblin Raid"));
			case "glacite walker slayer" -> new Destination("Glacite Walkers", n -> n.k.equals("Glacite Walker"));
			case "treasure hoarder puncher" -> new Destination("Treasure Hoarders", n -> n.k.equals("Treasure Hoarder"));
			case "mines slayer" -> new Destination("Mobs", n -> n.k.equals("Goblin") || n.k.equals("Glacite Walker"));
			default -> null;
		};
	}

	public static Destination claimPoint() {
		return new Destination("Emissary (claim)", n -> n.k.equals("Emissary"));
	}

	/** Route to the closest matching place by walking distance, ignoring places already skipped. */
	public Route find(Point from, Destination to, Set<Integer> skip, Predicate<Point> visible) {
		return search(from, i -> !skip.contains(i) && to.matches().test(nodes[i]), visible);
	}

	public Route findTo(Point from, int target, Predicate<Point> visible) {
		return search(from, i -> i == target, visible);
	}

	/** How far the player is from a route, and what is left of it from there. */
	public record Progress(double offBy, Point closest, Route rest) {
	}

	public static Progress follow(Route route, Point here) {
		List<Point> points = route.points;
		double best = Double.MAX_VALUE;
		int segment = 1;
		Point closest = points.getFirst();
		for (int i = 1; i < points.size(); i++) {
			Point a = points.get(i - 1);
			Point b = points.get(i);
			double dx = b.x - a.x;
			double dy = b.y - a.y;
			double dz = b.z - a.z;
			double squared = dx * dx + dy * dy + dz * dz;
			double f = squared == 0 ? 0 : ((here.x - a.x) * dx + (here.y - a.y) * dy + (here.z - a.z) * dz) / squared;
			f = Math.clamp(f, 0.0, 1.0);
			Point p = new Point(a.x + dx * f, a.y + dy * f, a.z + dz * f);
			double d = p.distance(here);
			// On a tie, such as standing on a corner, take the later part so the line never points back.
			if (d <= best + 1e-6) {
				best = d;
				segment = i;
				closest = p;
			}
		}
		List<Point> rest = new ArrayList<>();
		rest.add(closest);
		rest.addAll(points.subList(segment, points.size()));
		double length = here.distance(closest);
		for (int i = 1; i < rest.size(); i++) length += rest.get(i - 1).distance(rest.get(i));
		return new Progress(best, closest, new Route(route.target, rest, length));
	}

	/** Nodes further away than this are not worth a line-of-sight check. */
	private static final double LOOK_DISTANCE = 30;
	private static final int MAX_LOOKS = 60;
	/** Extra blocks added to a node behind a wall, so one in the open is preferred. */
	private static final double HIDDEN_PENALTY = 25;

	private Route search(Point from, Predicate<Integer> isTarget, Predicate<Point> visible) {
		double nearest = Double.MAX_VALUE;
		double[] gap = new double[nodes.length];
		for (int i = 0; i < nodes.length; i++) {
			Point p = nodes[i].point();
			// Height differences usually mean another floor, so they count for more.
			double dy = Math.abs(p.y - from.y);
			gap[i] = p.distance(from) + dy * 2;
		}
		// After a teleport the closest point is often through a wall or on another floor.
		List<Integer> close = new ArrayList<>();
		for (int i = 0; i < nodes.length; i++) {
			if (gap[i] < LOOK_DISTANCE) close.add(i);
		}
		close.sort((a, b) -> Double.compare(gap[a], gap[b]));
		for (int i = 0; i < close.size(); i++) {
			if (i >= MAX_LOOKS || !visible.test(nodes[close.get(i)].point())) gap[close.get(i)] += HIDDEN_PENALTY;
		}
		for (double g : gap) nearest = Math.min(nearest, g);

		double[] cost = new double[nodes.length];
		int[] previous = new int[nodes.length];
		Arrays.fill(cost, Double.MAX_VALUE);
		Arrays.fill(previous, -1);
		record Entry(double cost, int node) {
		}
		PriorityQueue<Entry> queue = new PriorityQueue<>((a, b) -> Double.compare(a.cost, b.cost));
		for (int i = 0; i < nodes.length; i++) {
			if (gap[i] > nearest + 8) continue;
			cost[i] = gap[i] * 2;
			queue.add(new Entry(cost[i], i));
		}

		Set<Integer> settled = new HashSet<>();
		while (!queue.isEmpty()) {
			Entry e = queue.poll();
			if (!settled.add(e.node)) continue;
			if (isTarget.test(e.node)) return build(from, e.node, previous);
			for (double[] edge : nodes[e.node].n) {
				int next = (int) edge[0];
				double c = e.cost + edge[1];
				if (c < cost[next]) {
					cost[next] = c;
					previous[next] = e.node;
					queue.add(new Entry(c, next));
				}
			}
		}
		return null;
	}

	private Route build(Point from, int target, int[] previous) {
		List<Point> points = new ArrayList<>();
		for (int i = target; i >= 0; i = previous[i]) points.add(nodes[i].point());
		points.add(from);
		Collections.reverse(points);
		double length = 0;
		for (int i = 1; i < points.size(); i++) length += points.get(i - 1).distance(points.get(i));
		return new Route(target, points, length);
	}

	/** Taller changes than this are ledges, where the line should drop straight down instead. */
	private static final double MAX_STEP = 1.3;

	/** Raises each point to its highest neighbour, so the line is already up before it reaches a step. */
	public static List<Point> clearSteps(List<Point> line) {
		List<Point> out = new ArrayList<>();
		for (int i = 0; i < line.size(); i++) {
			Point p = line.get(i);
			double y = p.y;
			for (int j = Math.max(0, i - 1); j <= Math.min(line.size() - 1, i + 1); j++) {
				double other = line.get(j).y;
				if (other - p.y <= MAX_STEP) y = Math.max(y, other);
			}
			out.add(new Point(p.x, y, p.z));
		}
		return out;
	}

	/** Evenly spaced points along the start of a route. */
	public static List<Point> trail(Route route, double spacing, double maxLength) {
		List<Point> out = new ArrayList<>();
		double walked = 0;
		double next = spacing;
		for (int i = 1; i < route.points.size() && walked < maxLength; i++) {
			Point a = route.points.get(i - 1);
			Point b = route.points.get(i);
			double length = a.distance(b);
			while (length > 0 && next <= walked + length && next <= maxLength) {
				double f = (next - walked) / length;
				out.add(new Point(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.z + (b.z - a.z) * f));
				next += spacing;
			}
			walked += length;
		}
		return out;
	}
}
