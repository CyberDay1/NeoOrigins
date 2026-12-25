package com.cyberday1.neoorigins.client;

import com.cyberday1.neoorigins.network.payload.OpenOriginScreenPayload;
import com.cyberday1.neoorigins.api.origin.OriginCondition;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class ClientOriginState {

    private static Map<Identifier, Identifier> origins = new HashMap<>();
    private static boolean hadAllOrigins = false;
    private static Set<String> layerUnlocks = Set.of();
    static final JoinPicker JOIN_PICKER = new JoinPicker();

    public static void setOrigins(Map<Identifier, Identifier> newOrigins, boolean hadAll) {
        origins = new HashMap<>(newOrigins);
        hadAllOrigins = hadAll;
        if (hadAll) JOIN_PICKER.clear();
    }

    public static Map<Identifier, Identifier> getOrigins() {
        return Collections.unmodifiableMap(origins);
    }

    public static Identifier getOrigin(Identifier layerId) {
        return origins.get(layerId);
    }

    public static boolean isHadAllOrigins() { return hadAllOrigins; }

    public static void setLayerUnlocks(Set<String> passed) { layerUnlocks = Set.copyOf(passed); }

    public static boolean isUnlocked(OriginCondition.PlayerCheck check) {
        return layerUnlocks.contains(check.toJson().toString());
    }

    static void endSession() {
        // Never use the last server's completion flag or layers to classify a fresh join.
        JOIN_PICKER.clear();
        origins = Map.of();
        layerUnlocks = Set.of();
        hadAllOrigins = false;
    }

    public static void handleSelectionRequest(OpenOriginScreenPayload payload) {
        if (JOIN_PICKER.request(payload, hadAllOrigins, pickerView())) {
            showSelectionScreen(payload.isOrb(), payload.forceReselect(), payload.scopedLayers());
        }
    }

    private static JoinPicker.View pickerView() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return JoinPicker.View.BUSY;
        return JoinPicker.classify(mc.gui.screen());
    }

    static void tickJoinPicker() {
        if (JOIN_PICKER.active() && JOIN_PICKER.tick(pickerView())) {
            showSelectionScreen(false, false, java.util.List.of());
        }
    }

    public static void onPickerClosed() {
        JOIN_PICKER.clear();
    }

    public static void openSelectionScreen(boolean isOrb, boolean forceReselect) {
        openSelectionScreen(isOrb, forceReselect, java.util.List.of());
    }

    public static void openSelectionScreen(boolean isOrb, boolean forceReselect,
                                           java.util.List<Identifier> scopedLayers) {
        // Direct client calls (including the recovery key) are explicit.
        JOIN_PICKER.clear();
        showSelectionScreen(isOrb, forceReselect, scopedLayers);
    }

    private static void showSelectionScreen(boolean isOrb, boolean forceReselect,
                                            java.util.List<Identifier> scopedLayers) {
        Minecraft mc = Minecraft.getInstance();
        // No default arm, so a new enum value fails the build. This switch must stay
        // in this client-package class: RuntimeDistCleaner walks NEW opcodes in
        // common-side classes, so a Screen reference from NeoOriginsNetwork crashes a
        // dedicated server on boot.
        mc.gui.setScreen(switch (NeoOriginsClientConfig.pickerLayout()) {
            case TWO_PANEL -> new com.cyberday1.neoorigins.screen.OriginSelectionScreen(isOrb, forceReselect, scopedLayers);
            case GRID -> new com.cyberday1.neoorigins.screen.OriginGridSelectionScreen(isOrb, forceReselect, scopedLayers);
            case CAROUSEL -> new com.cyberday1.neoorigins.screen.OriginCarouselSelectionScreen(isOrb, forceReselect, scopedLayers);
        });
    }

    public static void openInfoScreen() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new com.cyberday1.neoorigins.screen.OriginInfoScreen());
    }

    /**
     * Trampoline used by {@code ClientPayloadHandlers.handleOpenEditorScreen} so the
     * `new OriginCreatorScreen(...)` opcode lives in this client-package class
     * instead of in NeoOriginsNetwork. RuntimeDistCleaner walks NEW opcodes in
     * common-side classes during dist verification — referencing a Screen
     * subclass directly from NeoOriginsNetwork forces a Screen class load on
     * dedicated server and the boot crashes. Routing through this method keeps
     * the constant-pool reference in client-side code only.
     *
     * <p>Opens the tabbed {@code OriginCreatorScreen} on the session's kept
     * draft, so work survives a close (see {@link KeptDraft}). The old
     * {@code OriginEditorScreen} is retained in-tree but no longer opened.
     */
    public static void openEditorScreen() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new com.cyberday1.neoorigins.screen.creator.OriginCreatorScreen(
            null, ClientCreatorState.originDraft().open()));
    }
}
