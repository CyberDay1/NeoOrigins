package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.network.payload.OpenOriginScreenPayload;
import com.cyberday1.neoorigins.screen.PickerScreen;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

/**
 * Tracks the server's initial picker request without retaining a screen, player or connection.
 * Another mod can run a multi-page setup either before or after the request arrives (#187).
 */
final class JoinPicker {
    enum View { AVAILABLE, PICKER, BUSY }
    private enum Phase { IDLE, WAITING, SHOWING }

    private Phase phase = Phase.IDLE;

    static View classify(@Nullable Screen screen) {
        if (screen instanceof PickerScreen) return View.PICKER;
        // Dragon Survival already has a dedicated policy for its species picker.
        if (screen == null || DragonAltarSuppressor.handlesSpeciesScreen(screen)) return View.AVAILABLE;
        return View.BUSY;
    }

    boolean active() {
        return phase != Phase.IDLE;
    }

    void clear() {
        phase = Phase.IDLE;
    }

    /** True to forward the original packet immediately, including a server correction after a refused pick. */
    boolean request(OpenOriginScreenPayload request, boolean alreadyChosen, View view) {
        if (alreadyChosen || request.isOrb() || request.forceReselect() || !request.scopedLayers().isEmpty()) {
            clear();
            return true;
        }
        phase = view == View.BUSY ? Phase.WAITING : Phase.SHOWING;
        return phase == Phase.SHOWING;
    }

    /** True exactly when a pending, unscoped walk can resume from the latest synced choices. */
    boolean tick(View view) {
        if (!active()) return false;
        if (view == View.BUSY) {
            // A setup screen can also replace an already visible picker without calling onClose.
            phase = Phase.WAITING;
        } else if (view == View.PICKER) {
            phase = Phase.SHOWING;
        } else if (phase == Phase.WAITING) {
            phase = Phase.SHOWING;
            return true;
        } else {
            // An external close or a cancelled open must not trigger an endless reopen loop.
            clear();
        }
        return false;
    }
}
