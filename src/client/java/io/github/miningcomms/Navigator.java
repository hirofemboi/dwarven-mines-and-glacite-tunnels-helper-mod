package io.github.miningcomms;

import io.github.miningcomms.core.Routes;
import io.github.miningcomms.core.Routes.Point;
import io.github.miningcomms.core.Terrain;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Holds the current route, keeps it matched to where the player is, and lays the line on the ground. */
final class Navigator {
	private static final double ARRIVE_DISTANCE = 5;
	/** Further from the route than this means the player has left it. */
	private static final double OFF_ROUTE_DISTANCE = 6;
	private static final int REROUTE_COOLDOWN_TICKS = 10;
	/** How long to wait for a falling or teleporting player to land before rerouting anyway. */
	private static final int LANDING_TICKS = 20;
	/** 64 blocks. */
	private static final int LINE_POINTS = (int) (64 / Routes.STEP);
	private static final int LINE_PADDING = 10;
	/** Measured beyond the end of the line, so it can move forward without measuring every tick. */
	private static final int SCAN_AHEAD = 48;
	private static final int SCAN_TICKS = 10;
	private static final int MAX_DETOURS_PER_SCAN = 4;
	private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

	private final Routes routes;
	private final Set<Integer> skipped = new HashSet<>();
	private String commission;
	private Routes.Destination destination;
	/** The full route as planned. Only replaced when the player leaves it. */
	private Routes.Route route;
	/** The part still ahead of the player. */
	private Routes.Route rest;
	/** Length of the whole trip, kept through reroutes so the percentage does not start over. */
	private double tripLength;
	private double[] floors = new double[0];
	/** Where obstacles have been found on this route. */
	private final List<Point> detours = new ArrayList<>();
	private List<Point> line = List.of();
	private int lineStart;
	private int ticks;
	private int lastReroute;
	private int offRouteTicks;
	private int hiddenChecks;

	Navigator() {
		try (InputStream in = Navigator.class.getResourceAsStream("/miningcomms/routes.json")) {
			if (in == null) throw new IOException("routes.json is missing from the jar");
			try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				routes = new Routes(reader);
			}
		} catch (IOException e) {
			throw new IllegalStateException("Could not load the route map", e);
		}
	}

	/** Starts a route. Asking for the same commission again moves on to the next closest place. */
	String start(String name, Routes.Destination to, LocalPlayer player) {
		if (name.equals(commission) && route != null) {
			skipped.add(route.target());
		} else {
			skipped.clear();
		}
		Routes.Route found = routes.find(position(player), to, skipped, p -> canSee(player, p));
		if (found == null && !skipped.isEmpty()) {
			// Been through them all, so start again from the closest.
			skipped.clear();
			found = routes.find(position(player), to, skipped, p -> canSee(player, p));
		}
		if (found == null) {
			stop();
			return "I couldn't find a route to " + to.label() + ".";
		}
		commission = name;
		destination = to;
		setRoute(found);
		tripLength = route.length();
		String message = "Route to " + to.label() + ": " + Math.round(found.length()) + " blocks.";
		if (player.getZ() < 160 && found.points().getLast().z() > 200) message += " /warp base may be faster if you have it unlocked.";
		return message;
	}

	void stop() {
		commission = null;
		destination = null;
		route = null;
		rest = null;
		line = List.of();
		skipped.clear();
	}

	boolean isActive() {
		return route != null;
	}

	/** Points along the ground to draw the line through, nearest first. */
	List<Point> line() {
		return line;
	}

	/** How many points along the whole route the line starts. */
	int lineStart() {
		return lineStart;
	}

	Point target() {
		return route.points().getLast();
	}

	/** Ends the route if it was for this commission, which has just been completed. */
	void onCompleted(String name) {
		if (commission != null && commission.equalsIgnoreCase(name)) stop();
	}

	private void setRoute(Routes.Route newRoute) {
		route = Routes.curve(newRoute);
		rest = route;
		floors = Terrain.unknown(route);
		detours.clear();
		line = List.of();
		lastReroute = ticks;
		offRouteTicks = 0;
		hiddenChecks = 0;
	}

	/** @return a message to show the player, or null. */
	String tick(Minecraft client) {
		LocalPlayer player = client.player;
		if (route == null || player == null || client.level == null) return null;
		ticks++;
		Point here = position(player);
		if (here.distance(target()) < ARRIVE_DISTANCE) {
			String label = destination.label();
			stop();
			return "You've arrived: " + label + ".";
		}

		Routes.Progress progress = Routes.follow(route, here);
		rest = progress.rest();
		if (needsReroute(player, progress)) {
			Routes.Route updated = routes.findTo(here, route.target(), p -> canSee(player, p));
			if (updated != null) {
				setRoute(updated);
				progress = Routes.follow(route, here);
				rest = progress.rest();
			} else {
				lastReroute = ticks;
			}
		}
		// Ending up further away than the start makes the trip longer, rather than going below 0%.
		tripLength = Math.max(tripLength, rest.length());
		if (ticks % SCAN_TICKS == 0 || !isMeasured(progress.index())) {
			fitToTerrain(client.level, player);
			progress = Routes.follow(route, here);
			rest = progress.rest();
			// A detour next to the player can move them to a part that was not measured.
			if (!isMeasured(progress.index())) return null;
		}
		line = lineFrom(progress.index());
		lineStart = progress.index();
		return null;
	}

	private boolean needsReroute(LocalPlayer player, Routes.Progress progress) {
		// Close to the route but with a wall in between is still the wrong side.
		if (ticks % 20 == 0) hiddenChecks = canSee(player, progress.closest()) ? 0 : hiddenChecks + 1;
		boolean lost = progress.offBy() > OFF_ROUTE_DISTANCE || hiddenChecks >= 2;
		if (!lost) {
			offRouteTicks = 0;
			return false;
		}
		offRouteTicks++;
		if (ticks - lastReroute < REROUTE_COOLDOWN_TICKS) return false;
		// Mid-air positions give bad routes, so wait for the landing.
		return player.onGround() || offRouteTicks > LANDING_TICKS;
	}

	private static boolean canSee(LocalPlayer player, Point point) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) return true;
		Vec3 to = new Vec3(point.x(), point.y() + 1.2, point.z());
		return level.clip(new ClipContext(player.getEyePosition(), to, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
	}

	/** Measures the floor along the next stretch of the route, and bends it around anything in the way. */
	private void fitToTerrain(ClientLevel level, LocalPlayer player) {
		Terrain.Ground ground = (x, y, z) -> probe(level, player, x, y, z);
		for (int tries = 0; tries < MAX_DETOURS_PER_SCAN; tries++) {
			int from = Routes.follow(route, position(player)).index();
			int start = Math.max(0, from - LINE_PADDING);
			int end = Math.min(route.points().size(), from + LINE_POINTS + LINE_PADDING + SCAN_AHEAD);
			boolean[] blocked = Terrain.walk(route.points(), floors, start, end, ground);
			route = Terrain.settle(route, floors, blocked, start, end);

			Routes.Route better = null;
			int search = from;
			while (better == null) {
				int first = Terrain.firstBlocked(blocked, search, end);
				if (first < 0) return;
				Point at = route.points().get(first);
				// Each obstacle gets a couple of chances, so a spot with no way around is not searched forever.
				if (detours.stream().filter(p -> p.distance(at) < 3).count() < 2) {
					detours.add(at);
					better = Terrain.avoid(route, floors, blocked, search, end, ground);
				}
				if (better == null) {
					search = first;
					while (search < end && blocked[search]) search++;
				}
			}
			route = better;
			floors = Terrain.unknown(route);
		}
		// The last detour still needs its heights.
		int from = Routes.follow(route, position(player)).index();
		int start = Math.max(0, from - LINE_PADDING);
		int end = Math.min(route.points().size(), from + LINE_POINTS + LINE_PADDING + SCAN_AHEAD);
		boolean[] blocked = Terrain.walk(route.points(), floors, start, end, ground);
		route = Terrain.settle(route, floors, blocked, start, end);
	}

	/** One look straight down from head height: finds the floor, or that something solid is in the way. */
	private static double probe(ClientLevel level, LocalPlayer player, double x, double y, double z) {
		BlockHitResult hit = level.clip(new ClipContext(new Vec3(x, y + 1.7, z), new Vec3(x, y - 4, z),
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		if (hit.getType() == HitResult.Type.MISS) return Terrain.NO_FLOOR;
		double height = hit.getLocation().y;
		return height > y + 1.2 ? Terrain.BLOCKED : height;
	}

	/** The part of the line ahead of the player, with smooth heights. */
	private List<Point> lineFrom(int from) {
		List<Point> points = route.points();
		// Look a little past both ends so the heights there are smooth as well.
		int start = Math.max(0, from - LINE_PADDING);
		int end = Math.min(points.size(), from + LINE_POINTS + LINE_PADDING);
		double[] smooth = Routes.smoothHeights(Arrays.copyOfRange(floors, start, end));
		List<Point> out = new ArrayList<>();
		for (int i = from; i < Math.min(end, from + LINE_POINTS); i++) {
			out.add(new Point(points.get(i).x(), smooth[i - start], points.get(i).z()));
		}
		return out;
	}

	private boolean isMeasured(int from) {
		int end = Math.min(floors.length, from + LINE_POINTS + LINE_PADDING);
		for (int i = Math.max(0, from - LINE_PADDING); i < end; i++) {
			if (Double.isNaN(floors[i])) return false;
		}
		return true;
	}

	/** How much of the trip is done, from 0 to 1. */
	double progress() {
		return tripLength <= 0 ? 0 : Math.clamp(1 - rest.length() / tripLength, 0.0, 1.0);
	}

	String label() {
		return destination.label();
	}

	/** An arrow relative to where the player is looking, and the walking distance left. */
	String direction(LocalPlayer player) {
		List<Point> ahead = Routes.trail(rest, 6, 6);
		Point aim = ahead.isEmpty() ? target() : ahead.getFirst();
		double dx = aim.x() - player.getX();
		double dz = aim.z() - player.getZ();
		double bearing = Math.toDegrees(Math.atan2(-dx, dz)) - player.getYRot();
		int index = Math.floorMod(Math.round((float) (bearing / 45)), 8);
		return ARROWS[index] + " " + Math.round(rest.length()) + "m";
	}

	Routes routes() {
		return routes;
	}

	static Point position(LocalPlayer player) {
		return new Point(player.getX(), player.getY(), player.getZ());
	}
}
