package com.cyberday1.neoorigins.screen.mobcreator;

import com.cyberday1.neoorigins.client.ClientCreatorState;
import com.cyberday1.neoorigins.screen.creator.CreatorStyle;
import com.cyberday1.neoorigins.screen.creator.widget.ItemPickerOverlay;
import com.cyberday1.neoorigins.screen.creator.widget.LabeledField;
import com.cyberday1.neoorigins.screen.creator.widget.SearchPickerOverlay;
import com.cyberday1.neoorigins.screen.mobcreator.model.MobOriginDraft;
import com.cyberday1.neoorigins.util.CreatorIds;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import com.cyberday1.neoorigins.screen.creator.widget.ScrollPanel;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Identity tab — id / name / description / icon and the entity target
 * (single type id or a tag). Multi-type targets are supported by the model /
 * on-disk codec but not this v1 UI (use the JSON tab for that rare case).
 */
public final class MobIdentityTab implements MobCreatorTab {

    private static final int LABEL_DX = 8, FIELD_DX = 110, ROW_H = 24, BOX_H = 16;

    private final LabeledField idPath = new LabeledField("id path");
    private final LabeledField name = new LabeledField("name");
    private final LabeledField description = new LabeledField("description");
    private final LabeledField icon = new LabeledField("icon");
    private final LabeledField targetType = new LabeledField("target entity");
    private final LabeledField targetTag = new LabeledField("target tag");
    private final ItemPickerOverlay itemPicker = new ItemPickerOverlay();
    private final SearchPickerOverlay entityPicker = new SearchPickerOverlay();
    private final SearchPickerOverlay targetPicker = new SearchPickerOverlay();

    private MobOriginCreatorScreen parent;
    private record Row(AbstractWidget widget, int offset) {}
    private final java.util.List<Row> rows = new java.util.ArrayList<>();
    private final ScrollPanel scroll = new ScrollPanel();
    private int rowY, left, right;
    private Button egg;
    private Button targetTypeBtn;
    private Button targetTagBtn;
    /** Guard so that {@code setValue} from inside a responder doesn't recurse. */
    private boolean mutexSyncing;

    @Override public Component title() {
        return Component.translatable("gui.neoorigins.mob_creator.tab.identity");
    }
    @Override public Component help() {
        return Component.literal("Name, icon, and which mob(s) this origin rolls onto.");
    }

    @Override
    public void init(MobOriginCreatorScreen parent, int x, int y, int w, int h) {
        this.parent = parent;
        if (itemPicker.isOpen()) {
            int pw = Math.min(w - 20, 340), ph = h - 16;
            itemPicker.build(parent, x + (w - pw) / 2, y + 8, pw, ph);
            return;
        }
        if (entityPicker.isOpen()) {
            int pw = Math.min(w - 20, 340), ph = h - 16;
            entityPicker.build(parent, x + (w - pw) / 2, y + 8, pw, ph);
            return;
        }
        if (targetPicker.isOpen()) {
            int pw = Math.min(w - 20, 340), ph = h - 16;
            targetPicker.build(parent, x + (w - pw) / 2, y + 8, pw, ph);
            return;
        }
        scroll.setViewport(x, y, w, h);
        scroll.setContentHeight(14 + ROW_H * 7 + 8 + BOX_H + 10);
        left = x;
        right = x + w;
        rows.clear();
        rowY = y + 14;
        int fieldW = Math.min(w - FIELD_DX - 8, 240);
        Font font = parent.font();
        int fx = x + FIELD_DX;
        place(idPath.build(font, fx, rowY, fieldW, BOX_H));
        place(name.build(font, fx, rowY + ROW_H, fieldW, BOX_H));
        place(description.build(font, fx, rowY + ROW_H * 2, fieldW, BOX_H));
        place(icon.build(font, fx, rowY + ROW_H * 3, fieldW - 44, BOX_H));
        place(Button.builder(Component.literal("pick"), b -> openPicker())
            .bounds(fx + fieldW - 40, rowY + ROW_H * 3 - 2, 40, BOX_H + 4).build());

        // Target rows. Each row owns a dual-purpose button that opens the
        // picker when its field is empty and clears the field (re-enabling
        // the sibling) when it's populated. Mutual exclusion is also enforced
        // on direct typing via setResponder → applyMutex.
        place(targetType.build(font, fx, rowY + ROW_H * 4, fieldW - 44, BOX_H));
        targetTypeBtn = Button.builder(Component.literal("pick"), b -> toggleTargetEntity())
            .bounds(fx + fieldW - 40, rowY + ROW_H * 4 - 2, 40, BOX_H + 4).build();
        place(targetTypeBtn);

        place(targetTag.build(font, fx, rowY + ROW_H * 5, fieldW - 44, BOX_H));
        targetTagBtn = Button.builder(Component.literal("pick"), b -> toggleTargetTag())
            .bounds(fx + fieldW - 40, rowY + ROW_H * 5 - 2, 40, BOX_H + 4).build();
        place(targetTagBtn);

        targetType.setResponder(s -> onTargetChanged(true));
        targetTag.setResponder(s -> onTargetChanged(false));
        applyMutex();

        egg = Button.builder(Component.literal("Give Spawn Egg"), b -> requestEgg())
            .bounds(fx, rowY + ROW_H * 7 + 8, Math.min(fieldW, 120), BOX_H + 4).build();
        egg.setTooltip(Tooltip.create(Component.translatable("gui.neoorigins.mob_creator.egg_hint")));
        place(egg);
        idPath.setResponder(value -> updateEgg());
        layout();
    }

    private void place(AbstractWidget widget) {
        rows.add(new Row(widget, widget.getY() - rowY));
        parent.register(widget);
    }

    private void layout() {
        rowY = scroll.contentTop() + 14;
        for (var row : rows) {
            var widget = row.widget();
            int top = rowY + row.offset();
            widget.setY(top);
            widget.visible = top >= scroll.viewTop() && top + widget.getHeight() <= scroll.viewBottom();
            if (!widget.visible && widget.isFocused()) parent.setFocused(null);
        }
        updateEgg();
    }

    private static boolean validEggPath(String path) {
        // RequestMobOriginEggPayload caps the full namespaced id at 256 characters.
        return CreatorIds.pathError(path) == null
            && com.cyberday1.neoorigins.screen.creator.model.OriginDraft.CUSTOM_NAMESPACE.length() + 1 + path.length() <= 256;
    }

    private void updateEgg() {
        egg.active = egg.visible && validEggPath(idPath.value().trim());
    }

    private void toggleTargetEntity() {
        if (!targetType.value().trim().isEmpty()) {
            targetType.setValue(""); // responder → applyMutex re-enables the tag row
        } else {
            openTargetEntityPicker();
        }
    }

    private void toggleTargetTag() {
        if (!targetTag.value().trim().isEmpty()) {
            targetTag.setValue("");
        } else {
            openTargetTagPicker();
        }
    }

    private void openTargetEntityPicker() {
        pushToDraft();
        targetPicker.open("pick target entity",
            () -> BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                .map(Object::toString).sorted().toList(),
            id -> {
                parent.draft().targetEntityType = id;
                parent.draft().targetEntityTag = "";
            },
            parent::requestRebuild);
        parent.requestRebuild();
    }

    private void openTargetTagPicker() {
        pushToDraft();
        targetPicker.open("pick target tag",
            () -> BuiltInRegistries.ENTITY_TYPE.getTagNames()
                .map(tk -> tk.location().toString()).sorted().toList(),
            id -> {
                parent.draft().targetEntityTag = id;
                parent.draft().targetEntityType = "";
            },
            parent::requestRebuild);
        parent.requestRebuild();
    }

    /** Called by the EditBox responder on either target row. The {@code isEntity}
     *  flag picks which sibling to clear when the just-edited row becomes
     *  non-blank. The {@link #mutexSyncing} guard prevents the recursive
     *  setValue("") from re-firing into this same handler. */
    private void onTargetChanged(boolean isEntity) {
        if (mutexSyncing) return;
        mutexSyncing = true;
        try {
            if (isEntity && !targetType.value().trim().isEmpty()) {
                targetTag.setValue("");
            } else if (!isEntity && !targetTag.value().trim().isEmpty()) {
                targetType.setValue("");
            }
            applyMutex();
        } finally {
            mutexSyncing = false;
        }
    }

    private void applyMutex() {
        boolean entityHas = !targetType.value().trim().isEmpty();
        boolean tagHas = !targetTag.value().trim().isEmpty();
        targetType.setEditable(!tagHas);
        targetTag.setEditable(!entityHas);
        if (targetTypeBtn != null) {
            targetTypeBtn.setMessage(Component.literal(entityHas ? "clear" : "pick"));
            // Disabled when the *other* row is set (so this row is locked empty).
            targetTypeBtn.active = !tagHas;
        }
        if (targetTagBtn != null) {
            targetTagBtn.setMessage(Component.literal(tagHas ? "clear" : "pick"));
            targetTagBtn.active = !entityHas;
        }
    }

    private void requestEgg() {
        pushToDraft();
        MobOriginDraft d = parent.draft();
        if (!validEggPath(d.idPath)) return;
        ResourceLocation originId = d.originId();
        if (!d.targetEntityType.isBlank()) {
            sendEggRequest(originId, "");
            return;
        }
        // Multi-type target (tag or list) — prompt for an entity type.
        entityPicker.open("pick entity type",
            () -> BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                .map(Object::toString).sorted().toList(),
            id -> sendEggRequest(originId, id),
            parent::requestRebuild);
        parent.requestRebuild();
    }

    private void sendEggRequest(ResourceLocation originId, String entityTypeOverride) {
        ClientCreatorState.submit(() ->
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new com.cyberday1.neoorigins.network.payload.RequestMobOriginEggPayload(
                    originId.toString(), entityTypeOverride, 1)));
    }

    private void openPicker() {
        pushToDraft();
        itemPicker.open(false,
            (id, comp) -> {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl != null) parent.draft().icon = rl;
            },
            parent::requestRebuild);
        parent.requestRebuild();
    }

    @Override
    public void pullFromDraft() {
        if (itemPicker.isOpen()) return;
        MobOriginDraft d = parent.draft();
        idPath.setValue(d.idPath);
        name.setValue(d.name);
        description.setValue(d.description);
        icon.setValue(d.icon.toString());
        // Suppress the mutex responder during the bulk load so setting one
        // value doesn't clobber the other before both have been assigned.
        mutexSyncing = true;
        try {
            targetType.setValue(d.targetEntityType);
            targetTag.setValue(d.targetEntityTag);
        } finally {
            mutexSyncing = false;
        }
        applyMutex();
    }

    @Override
    public void pushToDraft() {
        if (itemPicker.isOpen()) return;
        MobOriginDraft d = parent.draft();
        d.idPath = idPath.value().trim();
        d.name = name.value();
        d.description = description.value();
        ResourceLocation ic = ResourceLocation.tryParse(icon.value().trim());
        if (ic != null) d.icon = ic;
        d.targetEntityType = targetType.value().trim();
        d.targetEntityTag = targetTag.value().trim();
    }

    @Override
    public void renderBackdrop(GuiGraphics g) {
        if (itemPicker.isOpen()) itemPicker.renderBackdrop(g);
        else if (entityPicker.isOpen()) entityPicker.renderBackdrop(g);
        else if (targetPicker.isOpen()) targetPicker.renderBackdrop(g);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial,
                       int x, int y, int w, int h) {
        if (itemPicker.isOpen()) { itemPicker.render(g); return; }
        if (entityPicker.isOpen()) { entityPicker.render(g); return; }
        if (targetPicker.isOpen()) { targetPicker.render(g); return; }
        Font font = parent.font();
        int lx = x + LABEL_DX;
        scroll.beginClip(g);
        CreatorStyle.sectionHeader(g, font, "Mob origin basics", lx, scroll.contentTop(), w - LABEL_DX * 2);
        idPath.drawLabel(g, font, lx, rowY + 4);
        name.drawLabel(g, font, lx, rowY + ROW_H + 4);
        description.drawLabel(g, font, lx, rowY + ROW_H * 2 + 4);
        icon.drawLabel(g, font, lx, rowY + ROW_H * 3 + 4);
        targetType.drawLabel(g, font, lx, rowY + ROW_H * 4 + 4);
        targetTag.drawLabel(g, font, lx, rowY + ROW_H * 5 + 4);
        g.drawString(font, "Set ONE of: target entity (e.g. minecraft:zombie) "
                + "or target tag (e.g. minecraft:undead).",
            lx, rowY + ROW_H * 6 + 6, CreatorStyle.TEXT_DIM, false);

        // Inline validation, live from the widgets: compact "✕ reason" to the
        // right of the offending box (glyph prefix → not color-only). Same
        // rules MobCreatorValidator enforces at Save, surfaced at type time.
        int fieldW = Math.min(w - FIELD_DX - 8, 240);
        int errX = x + FIELD_DX + fieldW + 6;
        String idErr = CreatorIds.pathError(idPath.value().trim());
        if (idErr != null) {
            g.drawString(font, "✕ " + idErr, errX, rowY + 4, CreatorStyle.ERR, false);
        }
        if (ResourceLocation.tryParse(icon.value().trim()) == null) {
            g.drawString(font, "✕ invalid item id", errX, rowY + ROW_H * 3 + 4,
                CreatorStyle.ERR, false);
        }
        boolean hasTarget = !targetType.value().trim().isEmpty()
            || !targetTag.value().trim().isEmpty();
        if (!hasTarget) {
            g.drawString(font, "✕ set a target", errX, rowY + ROW_H * 4 + 4,
                CreatorStyle.ERR, false);
        } else {
            String tv = targetType.value().trim();
            String gv = targetTag.value().trim();
            if (!tv.isEmpty() && ResourceLocation.tryParse(tv) == null) {
                g.drawString(font, "✕ invalid entity id", errX, rowY + ROW_H * 4 + 4,
                    CreatorStyle.ERR, false);
            }
            if (!gv.isEmpty() && ResourceLocation.tryParse(
                    gv.startsWith("#") ? gv.substring(1) : gv) == null) {
                g.drawString(font, "✕ invalid tag id", errX, rowY + ROW_H * 5 + 4,
                    CreatorStyle.ERR, false);
            }
        }

        scroll.endClip(g);
        scroll.renderScrollbar(g);
        if (mouseY < scroll.viewTop() || mouseY >= scroll.viewBottom()) return;
        String[] tips = {
            "Datapack id (lowercase a-z/0-9/_). Becomes neoorigins_custom:<id>.",
            "Display name (DM browser only; never shown in-world).",
            "Flavor text for the creator browser.",
            "Item id used as this mob origin's icon. Click Pick to browse.",
            "Exact entity type to roll onto, e.g. minecraft:zombie.",
            "OR an entity-type tag, e.g. minecraft:undead (leave entity blank)."
        };
        for (int i = 0; i < tips.length; i++) {
            int top = rowY + ROW_H * i;
            if (mouseY >= top && mouseY < top + ROW_H && mouseX >= lx && mouseX <= x + w) {
                parent.queueTooltip(java.util.List.of(tips[i]), mouseX, mouseY);
                break;
            }
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (itemPicker.isOpen())   return itemPicker.onScroll(mx, my, sy);
        if (entityPicker.isOpen()) return entityPicker.onScroll(mx, my, sy);
        if (targetPicker.isOpen()) return targetPicker.onScroll(mx, my, sy);
        if (mx < left || mx >= right || my < scroll.viewTop() || my >= scroll.viewBottom()
                || sy == 0 || !scroll.onScroll(sy)) return false;
        layout();
        return true;
    }
}
