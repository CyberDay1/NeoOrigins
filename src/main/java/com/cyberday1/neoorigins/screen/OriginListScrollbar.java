package com.cyberday1.neoorigins.screen;

/** Row-based list geometry. Use the same bounds for drawing, clicking and dragging. */
record OriginListScrollbar(int x, int top, int height, int visible, int total, int offset) {
    static final int WIDTH = 4;

    OriginListScrollbar {
        height = Math.max(2, height);
        visible = Math.max(1, visible);
        offset = Math.max(0, Math.min(offset, total - visible));
    }

    boolean shown() { return total > visible; }

    boolean contains(double mx, double my) {
        return shown() && mx >= x - 2 && mx < x + WIDTH + 2 && my >= top && my < top + height;
    }

    int thumbHeight() {
        if (!shown()) return height;
        return Math.min(height - 1, Math.max(10, (int) ((long) height * visible / total)));
    }

    private double exactTop() {
        if (!shown()) return top;
        return top + (double) offset * (height - thumbHeight()) / (total - visible);
    }

    int thumbTop() { return (int) Math.round(exactTop()); }

    // An off-thumb click centres the thumb. Keep fractional precision on a grab
    // so a long list (many rows per pixel) doesn't jump on the first drag event.
    double grabOffset(double my) {
        return my >= thumbTop() && my < thumbTop() + thumbHeight()
            ? my - exactTop() : thumbHeight() / 2.0;
    }

    int offsetAt(double my, double grab) {
        if (!shown()) return 0;
        double fraction = (my - grab - top) / (height - thumbHeight());
        return (int) Math.round(Math.max(0.0, Math.min(1.0, fraction)) * (total - visible));
    }
}
