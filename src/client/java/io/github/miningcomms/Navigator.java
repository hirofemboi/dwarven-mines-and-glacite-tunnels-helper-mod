package io.github.miningcomms;

import io.github.miningcomms.core.Routes;
import io.github.miningcomms.core.Routes.Point;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.particles.ParticleTypes;

/** Holds the current destination and draws the trail. Only you can see the particles. */
final class Navigator {
	private static final double ARRIVE_DISTANCE = 5;
	private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

	private final Routes routes;
	private final Set<Integer> skipped = new HashSet<>();
	private String commission;
	private Routes.Destination destination;
	private Routes.Route route;
	private int ticks;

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
		Routes.Route found = routes.find(position(player), to, skipped);
		if (found == null && !skipped.isEmpty()) {
			// Been through them all, so start again from the closest.
			skipped.clear();
			found = routes.find(position(player), to, skipped);
		}
		if (found == null) {
			stop();
			return "I couldn't find a route to " + to.label() + ".";
		}
		commission = name;
		destination = to;
		route = found;
		String message = "Route to " + to.label() + ": " + Math.round(found.length()) + " blocks.";
		if (player.getZ() < 160 && found.points().getLast().z() > 200) message += " /warp base may be faster if you have it unlocked.";
		return message;
	}

	void stop() {
		commission = null;
		destination = null;
		route = null;
		skipped.clear();
	}

	boolean isActive() {
		return route != null;
	}

	/** Ends the route if it was for this commission, which has just been completed. */
	void onCompleted(String name) {
		if (commission != null && commission.equalsIgnoreCase(name)) stop();
	}

	/** @return a message to show the player, or null. */
	String tick(Minecraft client) {
		if (route == null || client.player == null || client.level == null) return null;
		ticks++;
		Point here = position(client.player);
		if (here.distance(route.points().getLast()) < ARRIVE_DISTANCE) {
			String label = destination.label();
			route = null;
			destination = null;
			// Keep commission and skipped cleared so the next click starts fresh.
			commission = null;
			skipped.clear();
			return "You've arrived: " + label + ".";
		}
		if (ticks % 20 == 0) {
			Routes.Route updated = routes.findTo(here, route.target());
			if (updated != null) route = updated;
		}
		if (ticks % 6 == 0) {
			for (Point p : Routes.trail(route, 1.0, 40)) {
				client.level.addParticle(ParticleTypes.HAPPY_VILLAGER, p.x(), p.y() + 0.4, p.z(), 0, 0, 0);
			}
		}
		return null;
	}

	String label() {
		return destination.label();
	}

	/** An arrow relative to where the player is looking, and the walking distance left. */
	String direction(LocalPlayer player) {
		List<Point> ahead = Routes.trail(route, 6, 6);
		Point aim = ahead.isEmpty() ? route.points().getLast() : ahead.getFirst();
		double dx = aim.x() - player.getX();
		double dz = aim.z() - player.getZ();
		double bearing = Math.toDegrees(Math.atan2(-dx, dz)) - player.getYRot();
		int index = Math.floorMod(Math.round((float) (bearing / 45)), 8);
		return ARROWS[index] + " " + Math.round(route.length()) + "m";
	}

	private static Point position(LocalPlayer player) {
		return new Point(player.getX(), player.getY(), player.getZ());
	}
}
