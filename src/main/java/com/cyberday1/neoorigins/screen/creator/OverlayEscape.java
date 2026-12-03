package com.cyberday1.neoorigins.screen.creator;

import java.util.ArrayList;
import java.util.List;

/**
 * Escape routing for a creator screen: the screen forgets every overlay on each
 * rebuild, each open overlay re-registers as it builds, and Escape cancels the
 * newest one still open. Only with none open does Escape close the screen.
 */
public final class OverlayEscape {

    /** A picker that can be dismissed the way its Cancel button dismisses it. */
    public interface Overlay {
        boolean isOpen();
        void cancel();
    }

    private final List<Overlay> built = new ArrayList<>();

    /** Call at the start of a rebuild, before any overlay builds. */
    public void reset() { built.clear(); }

    public void track(Overlay overlay) {
        built.remove(overlay);
        built.add(overlay);
    }

    /** Cancels the newest open overlay; false when none is open. */
    public boolean closeTop() {
        for (int i = built.size() - 1; i >= 0; i--) {
            Overlay o = built.get(i);
            if (o.isOpen()) {
                o.cancel();
                return true;
            }
        }
        return false;
    }
}
