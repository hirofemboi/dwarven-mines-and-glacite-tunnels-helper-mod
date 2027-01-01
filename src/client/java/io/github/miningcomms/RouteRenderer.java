package io.github.miningcomms;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miningcomms.core.Data;
import io.github.miningcomms.core.Routes;
import io.github.miningcomms.core.Routes.Point;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;

/** Draws the route as one smooth, solid-colored tube floating above the ground. */
final class RouteRenderer {
	private static final int COLOR = 0xFF55FF7F;
	/** How dark the underside gets. The change is gradual, which is what makes it look round. */
	private static final double SHADE = 0.4;
	private static final int SIDES = 10;
	private static final double RADIUS = 0.045;
	/** Extra thickness per block away, so the far end does not thin out to nothing. */
	private static final double GROWTH = 0.0032;
	/** The line starts this far ahead and takes this long to swing from the player onto the route. */
	private static final double START = 1;
	private static final double JOIN = 7;
	private static final double TAPER = 0.3;

	private final Navigator navigator;
	private final Data data;

	RouteRenderer(Navigator navigator, Data data) {
		this.navigator = navigator;
		this.data = data;
	}

	void render(LevelRenderContext context) {
		if (!navigator.isActive() || navigator.line().size() < 3) return;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		// Everything is worked out here, relative to the camera, because drawing happens later.
		Shape shape = shape(navigator.line(), data.lineHeight / 100.0, camera.x, camera.y, camera.z);
		PoseStack poses = context.poseStack();
		poses.pushPose();
		context.submitNodeCollector().submitCustomGeometry(poses, RenderTypes.debugFilledBox(),
				(pose, buffer) -> draw(pose, buffer, shape));
		poses.popPose();
	}

	/** The centre of the tube at each point, two directions pointing out of it, and its thickness. */
	record Shape(double[] x, double[] y, double[] z, double[][] side, double[][] up, double[] radius) {
	}

	static Shape shape(List<Point> line, double height, double camX, double camY, double camZ) {
		int skip = Math.min(line.size() - 3, (int) (START / Routes.STEP));
		int n = line.size() - skip;
		double[] x = new double[n];
		double[] y = new double[n];
		double[] z = new double[n];
		double[] radius = new double[n];
		// The player is rarely exactly on the route, so bend the near end towards them.
		double pullX = camX - line.getFirst().x();
		double pullZ = camZ - line.getFirst().z();
		double pull = Math.sqrt(pullX * pullX + pullZ * pullZ);
		double limit = pull > 6 ? 6 / pull : 1;
		for (int i = 0; i < n; i++) {
			Point p = line.get(i + skip);
			double along = (i + skip) * Routes.STEP;
			double join = 1 - ease(along / JOIN);
			x[i] = p.x() + pullX * limit * join - camX;
			y[i] = p.y() + height - camY;
			z[i] = p.z() + pullZ * limit * join - camZ;
			double distance = Math.sqrt(x[i] * x[i] + y[i] * y[i] + z[i] * z[i]);
			double taper = ease(i * Routes.STEP / TAPER) * ease((n - 1 - i) * Routes.STEP / TAPER);
			radius[i] = (RADIUS + distance * GROWTH) * taper;
		}

		double[][] side = new double[n][];
		double[][] up = new double[n][];
		double[] last = {1, 0, 0};
		for (int i = 0; i < n; i++) {
			int before = Math.max(0, i - 1);
			int after = Math.min(n - 1, i + 1);
			double dx = x[after] - x[before];
			double dy = y[after] - y[before];
			double dz = z[after] - z[before];
			double flat = Math.sqrt(dx * dx + dz * dz);
			double length = Math.sqrt(flat * flat + dy * dy);
			// Going straight up or down has no sideways direction of its own, so keep the previous one.
			if (flat > 0.02) last = new double[] {-dz / flat, 0, dx / flat};
			side[i] = last;
			if (length < 1e-6) {
				up[i] = new double[] {0, 1, 0};
				continue;
			}
			// Square to both the line and the sideways direction, so the tube stays round on slopes.
			up[i] = new double[] {-last[2] * dy / length, (last[2] * dx - last[0] * dz) / length, last[0] * dy / length};
		}
		return new Shape(x, y, z, side, up, radius);
	}

	/** Goes from 0 to 1 with a soft start and finish. */
	private static double ease(double f) {
		double c = Math.clamp(f, 0.0, 1.0);
		return c * c * (3 - 2 * c);
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Shape s) {
		for (int i = 0; i + 1 < s.x.length; i++) {
			for (int k = 0; k < SIDES; k++) {
				// Both directions, so it shows from wherever the player is.
				corner(pose, buffer, s, i, k);
				corner(pose, buffer, s, i, k + 1);
				corner(pose, buffer, s, i + 1, k + 1);
				corner(pose, buffer, s, i + 1, k);
				corner(pose, buffer, s, i + 1, k);
				corner(pose, buffer, s, i + 1, k + 1);
				corner(pose, buffer, s, i, k + 1);
				corner(pose, buffer, s, i, k);
			}
		}
	}

	private static void corner(PoseStack.Pose pose, VertexConsumer buffer, Shape s, int i, int k) {
		double angle = 2 * Math.PI * k / SIDES;
		double across = Math.cos(angle);
		double above = Math.sin(angle);
		double nx = s.side[i][0] * across + s.up[i][0] * above;
		double ny = s.side[i][1] * across + s.up[i][1] * above;
		double nz = s.side[i][2] * across + s.up[i][2] * above;
		double r = s.radius[i];
		buffer.addVertex(pose, (float) (s.x[i] + nx * r), (float) (s.y[i] + ny * r), (float) (s.z[i] + nz * r))
				.setColor(shade(ny));
	}

	/** @param facingUp from -1 for the underside to 1 for the top */
	private static int shade(double facingUp) {
		double light = SHADE + (1 - SHADE) * Math.pow(0.5 + 0.5 * facingUp, 1.3);
		int out = 0xFF;
		for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | (int) Math.round((COLOR >> shift & 0xFF) * light);
		return out;
	}
}
