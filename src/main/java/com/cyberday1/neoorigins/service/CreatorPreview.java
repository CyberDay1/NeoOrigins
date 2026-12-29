package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/** Draft file bodies. The world writer resolves collisions and merges existing layer additions. */
public final class CreatorPreview {
    private CreatorPreview() {}

    public record File(String path, JsonObject body) {}

    public static List<File> files(OriginDraft draft) {
        var files = new ArrayList<File>();
        var id = draft.originId();
        files.add(new File("data/" + id.getNamespace() + "/origins/origins/" + id.getPath() + ".json",
            CustomPackSerializer.originJson(draft)));
        addPowers(files, draft.powers);
        addPowers(files, draft.tierPowers);
        var layer = draft.layerId;
        files.add(new File("data/" + layer.getNamespace() + "/origins/layer_additions/" + layer.getPath() + ".json",
            CustomPackSerializer.layerPatch(null, id.toString())));
        return List.copyOf(files);
    }

    public static List<File> files(MobOriginDraft draft) {
        var files = new ArrayList<File>();
        var id = draft.originId();
        files.add(new File("data/" + id.getNamespace() + "/origins/mob_origins/" + id.getPath() + ".json",
            MobCustomPackSerializer.mobOriginJson(draft)));
        addPowers(files, draft.powers);
        return List.copyOf(files);
    }

    private static void addPowers(List<File> files, List<OriginDraft.PowerDraft> powers) {
        for (var power : powers) {
            String path = power.powerId != null ? power.powerId.getPath() : "(unsaved)";
            files.add(new File("data/" + OriginDraft.CUSTOM_NAMESPACE + "/origins/powers/" + path + ".json",
                power.bodyOrNull() == null ? null : CustomPackSerializer.powerJson(power)));
        }
    }
}
