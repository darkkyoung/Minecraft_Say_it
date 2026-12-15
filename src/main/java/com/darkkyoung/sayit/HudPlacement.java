package com.darkkyoung.sayit;

record HudPlacement(double horizontal, double vertical, double scale, boolean fullScreen) {
    HudPlacement(double horizontal, double vertical, double scale) { this(horizontal, vertical, scale, false); }
    int bottomMargin() { return fullScreen ? 1 : BOTTOM; }
    HudPlacement full() { return new HudPlacement(horizontal, vertical, scale, true); }
    static final int WIDTH = 234;
    static final int HEIGHT = 46;
    static final int TIMER_WIDTH = 86, TIMER_HEIGHT = 14, BOOK_SIZE = 20, SHORTCUT_WIDTH = 64;
    static final int RANK_WIDTH = 148;
    static final int RANK_HEIGHT = 108;
    static final int EDGE = 7;
    static final int BOTTOM = 65;
    static final double MIN_SCALE = 0.65;
    static final double MAX_SCALE = 1.6;
    static final HudPlacement DEFAULT = new HudPlacement(0.5, 0, 1);
    static final HudPlacement DEFAULT_TIMER = new HudPlacement(0.5, 1, 1);
    static final HudPlacement DEFAULT_BOOK = new HudPlacement(1, 1, 1);
    static final HudPlacement DEFAULT_RANK = new HudPlacement(0, 0.42, 0.9);

    HudPlacement {
        horizontal = bound(horizontal, 0, 1, 0.5);
        vertical = bound(vertical, 0, 1, 0);
        scale = bound(scale, MIN_SCALE, MAX_SCALE, 1);
    }

    record Box(int x, int y, int width, int height, float scale) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean contains(double px, double py) { return px >= x && px < right() && py >= y && py < bottom(); }
        Box atY(int newY) { return new Box(x, newY, width, height, scale); }
    }

    Box box(int width, int height) { return box(width, height, WIDTH, HEIGHT); }

    Box box(int width, int height, int baseW, int baseH) {
        float size = (float) Math.min(scale, Math.min(Math.max(1, width - 2 * EDGE) / (double) baseW,
                Math.max(1, height - EDGE - bottomMargin()) / (double) baseH));
        int w = (int) Math.ceil(baseW * (double) size - 1e-4), h = (int) Math.ceil(baseH * (double) size - 1e-4);
        return new Box(EDGE + (int) Math.round(horizontal * Math.max(0, width - 2 * EDGE - w)),
                       EDGE + (int) Math.round(vertical * Math.max(0, height - EDGE - bottomMargin() - h)),
                       w, h, size);
    }

    HudPlacement at(double x, double y, int width, int height) {
        return at(x, y, width, height, WIDTH, HEIGHT);
    }

    HudPlacement at(double x, double y, int width, int height, int baseW, int baseH) {
        var size = box(width, height, baseW, baseH);
        return new HudPlacement((x - EDGE) / Math.max(1, width - 2 * EDGE - size.width()),
                (y - EDGE) / Math.max(1, height - EDGE - bottomMargin() - size.height()), scale, fullScreen);
    }

    HudPlacement snappedAt(double x, double y, int width, int height) {
        return snappedAt(x, y, width, height, WIDTH, HEIGHT);
    }

    HudPlacement snappedAt(double x, double y, int width, int height, int baseW, int baseH) {
        var b = box(width, height, baseW, baseH);
        double horizontalTravel = Math.max(0, width - 2 * EDGE - b.width());
        double verticalTravel = Math.max(0, height - EDGE - bottomMargin() - b.height());
        double nx = snap(x - EDGE, horizontalTravel), ny = snap(y - EDGE, verticalTravel);
        return at(nx + EDGE, ny + EDGE, width, height, baseW, baseH);
    }

    private static double snap(double value, double travel) {
        for (double fraction : new double[]{0, 0.5, 1}) {
            double target = fraction * travel;
            if (Math.abs(value - target) <= 6) return target;
        }
        return value;
    }

    HudPlacement resized(double size, int width, int height) {
        return resized(size, width, height, WIDTH, HEIGHT);
    }

    HudPlacement resized(double size, int width, int height, int baseW, int baseH) {
        var before = box(width, height, baseW, baseH);
        return new HudPlacement(horizontal, vertical, size, fullScreen).at(before.x(), before.y(), width, height, baseW, baseH);
    }

    private static double bound(double v, double min, double max, double fallback) {
        return Double.isFinite(v) ? Math.max(min, Math.min(max, v)) : fallback;
    }
}
