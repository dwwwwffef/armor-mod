package wardenchests;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.Vec3d;

/** 3D lines drawn on the screen, so that blocks never hide them. */
final class Draw3d {
    private static final double NEAR = 0.1;

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final DrawContext context;
    private final Vec3d eye;
    private final Vec3d look;

    Draw3d(DrawContext context, float tickProgress) {
        this.context = context;
        this.eye = client.player.getCameraPosVec(tickProgress);
        this.look = client.player.getRotationVec(tickProgress);
    }

    private double depth(Vec3d point) {
        return point.subtract(eye).dotProduct(look);
    }

    /** Where a point of the world is on the screen, or null when it is behind the camera. */
    double[] screen(Vec3d point) {
        if (depth(point) < NEAR * 0.99) {
            return null;
        }
        Vec3d p = client.gameRenderer.project(point);
        return new double[] {(p.x + 1.0) / 2.0 * context.getScaledWindowWidth(),
                (1.0 - p.y) / 2.0 * context.getScaledWindowHeight()};
    }

    /** A line between two points of the world, cut off where it goes behind the camera. */
    void segment(Vec3d from, Vec3d to, int thickness, int color) {
        double a = depth(from);
        double b = depth(to);
        if (a < NEAR && b < NEAR) {
            return;
        }
        if (a < NEAR) {
            from = from.lerp(to, (NEAR - a) / (b - a));
        } else if (b < NEAR) {
            to = to.lerp(from, (NEAR - b) / (a - b));
        }
        double[] p = screen(from);
        double[] q = screen(to);
        if (p != null && q != null) {
            line(context, p[0], p[1], q[0], q[1], thickness, color);
        }
    }

    /**
     * A wireframe box. Returns its bounds on the screen as {minX, minY, maxX, maxY},
     * or null when none of it is in view.
     */
    double[] box(Vec3d min, Vec3d max, int thickness, int color) {
        Vec3d[] corners = new Vec3d[8];
        double[] bounds = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 8; i++) {
            corners[i] = new Vec3d((i & 1) == 0 ? min.x : max.x, (i & 2) == 0 ? min.y : max.y,
                    (i & 4) == 0 ? min.z : max.z);
            double[] p = screen(corners[i]);
            if (p != null) {
                bounds[0] = Math.min(bounds[0], p[0]);
                bounds[1] = Math.min(bounds[1], p[1]);
                bounds[2] = Math.max(bounds[2], p[0]);
                bounds[3] = Math.max(bounds[3], p[1]);
            }
        }
        if (bounds[2] < 0 || bounds[0] > context.getScaledWindowWidth()
                || bounds[3] < 0 || bounds[1] > context.getScaledWindowHeight()) {
            return null;
        }
        for (int i = 0; i < 8; i++) {
            // An edge joins two corners that differ along exactly one axis.
            for (int axis = 1; axis <= 4; axis <<= 1) {
                if ((i & axis) == 0) {
                    segment(corners[i], corners[i | axis], thickness, color);
                }
            }
        }
        return bounds;
    }

    static void line(DrawContext context, double x1, double y1, double x2, double y2, int thickness, int color) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        int length = (int) Math.min(4000, Math.ceil(Math.hypot(dx, dy)));
        context.getMatrices().pushMatrix();
        context.getMatrices().translate((float) x1, (float) y1);
        context.getMatrices().rotate((float) Math.atan2(dy, dx));
        context.fill(0, -(thickness / 2), length, thickness - thickness / 2, color);
        context.getMatrices().popMatrix();
    }

    /** An arrow around the crosshair pointing the way to turn towards a place, with a caption. */
    static void arrow(DrawContext context, Vec3d target, int radius, int color, String caption) {
        MinecraftClient client = MinecraftClient.getInstance();
        double dx = target.x - client.player.getX();
        double dz = target.z - client.player.getZ();
        double angle = Math.atan2(-dx, dz) - Math.toRadians(client.player.getYaw());
        double sin = Math.sin(angle);
        double cos = -Math.cos(angle);
        double cx = context.getScaledWindowWidth() / 2.0;
        double cy = context.getScaledWindowHeight() / 2.0;
        double tipX = cx + sin * radius;
        double tipY = cy + cos * radius;
        for (int side = -1; side <= 1; side += 2) {
            line(context, tipX, tipY, tipX - sin * 9 - cos * 7 * side, tipY - cos * 9 + sin * 7 * side, 3, color);
        }
        line(context, tipX - sin * 14, tipY - cos * 14, tipX, tipY, 3, color);
        context.drawCenteredTextWithShadow(client.textRenderer, net.minecraft.text.Text.literal(caption),
                (int) (cx + sin * (radius + 12)), (int) (cy + cos * (radius + 12)) - 4, color);
    }
}
