package com.cyberday1.neoorigins.service;

import com.cyberday1.neoorigins.api.mob_origin.MobOrigin;
import com.cyberday1.neoorigins.screen.creator.model.OriginDraft;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.cyberday1.neoorigins.util.CreatorIds;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Server-side gate run before {@link CustomPackWriter#write(net.minecraft.server.MinecraftServer,
 * MobOriginDraft)} — the mob-side analogue of {@link CreatorValidator}. Same
 * strict id-path grammar (C1 path-traversal defense), plus: a target must be
 * set, every power must have a type and well-formed body, and the assembled
 * origin must parse through {@code MobOrigin.CODEC} with the synthetic id
 * injected exactly as {@code MobOriginDataManager} does.
 */
public final class MobCreatorValidator {

    private MobCreatorValidator() {}

    public record Result(boolean ok, List<String> errors) {
        public String message() { return String.join("; ", errors); }
    }

    public static Result validate(MobOriginDraft draft) {
        List<String> errors = new ArrayList<>();

        ResourceLocation originId;
        try {
            originId = draft.originId();
        } catch (RuntimeException e) {
            return new Result(false, List.of("id path \"" + draft.idPath + "\" is not valid"));
        }
        if (!CreatorIds.isSafePath(originId.getPath())) {
            return new Result(false, List.of(
                "id path \"" + draft.idPath + "\" is not allowed "
                + "(lowercase a-z, 0-9, _, - and single / only — no '.', no '..')"));
        }
        // CustomPackWriter writes every local definition under the same namespace.
        var powerPaths = new HashSet<String>();
        for (OriginDraft.PowerDraft p : draft.powers) {
            if (p.powerId == null || !CreatorIds.isSafePath(p.powerId.getPath())) {
                return new Result(false, List.of(
                    "power id \"" + (p.powerId == null ? "(none)" : p.powerId) + "\" is not allowed"));
            }
            if (!powerPaths.add(p.powerId.getPath())) {
                return new Result(false, List.of("Duplicate power file " + p.powerId.getPath() + ".json"));
            }
            if (p.typeId == null || p.typeId.isBlank()) {
                errors.add("a power has no type set");
            }
            if (p.bodyOrNull() == null) {
                errors.add("Power " + p.powerId + " needs a JSON object. Fix it in Powers before saving.");
            }
        }

        int targets = (draft.targetEntityType != null && !draft.targetEntityType.isBlank() ? 1 : 0)
            + (draft.targetEntityTag != null && !draft.targetEntityTag.isBlank() ? 1 : 0)
            + (draft.targetEntityTypes.isEmpty() ? 0 : 1);
        if (targets != 1) {
            errors.add("Choose exactly one target: entity type, entity tag or list of entity types.");
        }

        // Assembled mob origin must parse through MobOrigin.CODEC (id injected
        // as MobOriginDataManager#apply does).
        JsonObject json = MobCustomPackSerializer.mobOriginJson(draft);
        json.addProperty("id", originId.toString());
        MobOrigin.CODEC.parse(JsonOps.INSTANCE, json).error().ifPresent(err ->
            errors.add("mob origin JSON invalid: " + err.message()));

        return new Result(errors.isEmpty(), errors);
    }
}
