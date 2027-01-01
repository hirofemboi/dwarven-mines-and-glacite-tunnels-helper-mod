package io.github.miningcomms;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.miningcomms.core.Routes.Point;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;

/** Draws the route as a solid ribbon on the ground, with a beam at the destination. */
final class RouteRenderer {
	private static final int EDGE = 0xFF0B3D22;
	private static final int FILL = 0xFF35E07A;
	private static final int PULSE = 0xFFD8FFE6;
	private static final int BEAM = 0xFF35E07A;
	private static final double EDGE_HALF_WIDTH = 0.24;
	private static final double FILL_HALF_WIDTH = 0.16;
	private static final double HEIGHT = 0.08;
	/** Points between the light bands that run along the line, and how many points each covers. */
	private static final int PULSE_GAP = 14;
	private static final int PULSE_LENGTH = 2;

	private final Navigator navigator;

	RouteRenderer(Navigator navigator) {
		this.navigator = navigator;
	}

	void render(LevelRenderContext context) {
		if (!navigator.isActive()) return;
		List<Point> line = navigator.line();
		Point target = navigator.target();
		int phase = (int) (System.currentTimeMillis() / 60 % PULSE_GAP);

		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack poses = context.poseStack();
		poses.pushPose();
		context.submitNodeCollector().submitCustomGeometry(poses, RenderTypes.debugFilledBox(), (pose, buffer) -> {
			ribbon(pose, buffer, camera, line, EDGE_HALF_WIDTH, HEIGHT, -1);
			ribbon(pose, buffer, camera, line, FILL_HALF_WIDTH, HEIGHT + 0.03, phase);
			beam(pose, buffer, camera, target);
		});
		poses.popPose();
	}

	/** @param phase where the light bands are, or -1 for a plain dark edge */
	private static void ribbon(PoseStack.Pose pose, VertexConsumer buffer, Vec3 camera, List<Point> line,
			double halfWidth, double height, int phase) {
		double sideX = halfWidth;
		double sideZ = 0;
		double lastX = 0;
		double lastZ = 0;
		for (int i = 0; i + 1 < line.size(); i++) {
			Point a = line.get(i);
			Point b = line.get(i + 1);
			double dx = b.x() - a.x();
			double dz = b.z() - a.z();
			double flat = Math.sqrt(dx * dx + dz * dz);
			if (flat > 0.01) {
				sideX = -dz / flat * halfWidth;
				sideZ = dx / flat * halfWidth;
			}
			if (i == 0) {
				lastX = sideX;
				lastZ = sideZ;
			}
			int color = phase < 0 ? EDGE : Math.floorMod(i - phase, PULSE_GAP) < PULSE_LENGTH ? PULSE : FILL;
			// Share the previous edge so bends have no gaps.
			quad(pose, buffer, camera, color,
					a.x() - lastX, a.y() + height, a.z() - lastZ,
					a.x() + lastX, a.y() + height, a.z() + lastZ,
					b.x() + sideX, b.y() + height, b.z() + sideZ,
					b.x() - sideX, b.y() + height, b.z() - sideZ);
			lastX = sideX;
			lastZ = sideZ;
		}
	}

	private static void beam(PoseStack.Pose pose, VertexConsumer buffer, Vec3 camera, Point at) {
		double r = 0.12;
		double bottom = at.y();
		double top = at.y() + 12;
		double[][] corners = {{-r, -r}, {r, -r}, {r, r}, {-r, r}};
		for (int i = 0; i < 4; i++) {
			double[] a = corners[i];
			double[] b = corners[(i + 1) % 4];
			quad(pose, buffer, camera, BEAM,
					at.x() + a[0], bottom, at.z() + a[1], at.x() + b[0], bottom, at.z() + b[1],
					at.x() + b[0], top, at.z() + b[1], at.x() + a[0], top, at.z() + a[1]);
		}
	}

	/** Drawn from both sides, so it shows whichever way the player is looking at it. */
	private static void quad(PoseStack.Pose pose, VertexConsumer buffer, Vec3 camera, int color, double... xyz) {
		for (int i = 0; i < 4; i++) vertex(pose, buffer, camera, color, xyz, i);
		for (int i = 3; i >= 0; i--) vertex(pose, buffer, camera, color, xyz, i);
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, Vec3 camera, int color, double[] xyz, int i) {
		buffer.addVertex(pose, (float) (xyz[i * 3] - camera.x), (float) (xyz[i * 3 + 1] - camera.y),
				(float) (xyz[i * 3 + 2] - camera.z)).setColor(color);
	}
}
