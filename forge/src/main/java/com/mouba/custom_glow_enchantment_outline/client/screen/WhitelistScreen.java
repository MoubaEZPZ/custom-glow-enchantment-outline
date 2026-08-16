package com.mouba.custom_glow_enchantment_outline.client.screen;

import com.mouba.custom_glow_enchantment_outline.util.OutlineConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The whitelist editor, opened from {@code OutlineConfigScreen}: which items may be outlined at
 * all. Each row shows the item's inventory icon and display name, plus two per-row buttons -- an
 * enchanted book that waives the enchantment requirement for that item, and a cross that removes
 * it. Items are added by typing a registry id, with command-style suggestions so modded gear can
 * be found without knowing its exact id.
 * <p>
 * The list is hand-rolled rather than built on vanilla's {@code ObjectSelectionList}: rows carry
 * two clickable icons each, which that widget would have made harder to hit-test than simply
 * drawing the rows and testing the clicks here -- and it matches how the rest of this mod's GUI is
 * written.
 */
public class WhitelistScreen extends Screen {

    private static final int ROW_HEIGHT = 20;
    private static final int VISIBLE_ROWS = 8;
    private static final int LIST_WIDTH = 280;
    private static final int LIST_TOP = 46;
    private static final int ICON_SIZE = 16;
    /** Width reserved on the right of a row for the two action buttons. */
    private static final int ACTION_SIZE = 18;
    private static final int MAX_SUGGESTIONS = 7;
    /** How long a feedback line stays up before clearing itself. */
    private static final long FEEDBACK_MS = 1500L;
    private static final int SUGGESTION_HEIGHT = 12;

    private static final int COLOR_ROW = 0x50000000;
    private static final int COLOR_FRAME = 0xFF8B8B8B;
    private static final int COLOR_NAME = 0xFFFFFFFF;
    private static final int COLOR_NAME_WAIVED = 0xFFFFD08A;
    private static final int COLOR_ERROR = 0xFFFF5555;
    private static final int COLOR_COUNTER = 0xFFAAAAAA;

    private final Screen parent;
    private final OutlineConfig config = OutlineConfig.INSTANCE;

    private EditBox idBox;
    private Component feedback = Component.empty();
    private int feedbackColor = COLOR_ERROR;
    private long feedbackUntil;
    private int scroll;

    /** Rebuilt on every change so the drawn rows and the config never drift apart. */
    private final List<Row> rows = new ArrayList<>();
    /** Command-style completions for what is currently typed. */
    private final List<String> suggestions = new ArrayList<>();
    private int suggestionIndex;

    private record Row(OutlineConfig.WhitelistEntry entry, ItemStack icon, Component name, boolean known) {
    }

    private WhitelistScreen(Screen parent) {
        super(Component.translatable("screen.custom_glow_enchantment_outline.whitelist.title"));
        this.parent = parent;
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreen(new WhitelistScreen(parent));
    }

    private int listLeft() {
        return (width - LIST_WIDTH) / 2;
    }

    private int listBottom() {
        return LIST_TOP + VISIBLE_ROWS * ROW_HEIGHT;
    }

    private int inputY() {
        return listBottom() + 6;
    }

    private int feedbackY() {
        return listBottom() + 34;
    }

    /** Where Done used to sit, now taken by the held-item shortcut. */
    private int addHandY() {
        return listBottom() + 50;
    }

    private int doneY() {
        return listBottom() + 74;
    }

    @Override
    protected void init() {
        rebuildRows();

        idBox = new EditBox(font, listLeft(), inputY(), LIST_WIDTH - 64, 20,
                Component.translatable("screen.custom_glow_enchantment_outline.whitelist.add_hint"));
        idBox.setMaxLength(120);
        idBox.setHint(Component.translatable("screen.custom_glow_enchantment_outline.whitelist.add_hint"));
        idBox.setResponder(this::updateSuggestions);
        addRenderableWidget(idBox);

        addRenderableWidget(Button.builder(
                        Component.translatable("screen.custom_glow_enchantment_outline.whitelist.add"),
                        b -> {
                            addTyped();
                            clearFocusRing();
                        })
                .bounds(listLeft() + LIST_WIDTH - 60, inputY(), 60, 20)
                .build());

        addRenderableWidget(Button.builder(
                        Component.translatable("screen.custom_glow_enchantment_outline.whitelist.add_hand"),
                        b -> {
                            addHeldItem();
                            clearFocusRing();
                        })
                .bounds(width / 2 - 100, addHandY(), 200, 20)
                .build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 100, doneY(), 200, 20)
                .build());
    }

    private void rebuildRows() {
        rows.clear();
        for (OutlineConfig.WhitelistEntry entry : config.whitelist) {
            ResourceLocation id = ResourceLocation.tryParse(entry.id);
            Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (item == null) {
                // Kept, not dropped: the item may belong to a mod that is simply not loaded right
                // now, and silently deleting the entry would lose the user's setting.
                rows.add(new Row(entry, ItemStack.EMPTY, Component.literal(entry.id), false));
            } else {
                ItemStack stack = new ItemStack(item);
                rows.add(new Row(entry, stack, stack.getHoverName(), true));
            }
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - VISIBLE_ROWS)));
    }

    // ------------------------------------------------------------------ suggestions

    /** Command-style completion: matches the full id first, then the path alone, so typing
     *  "diamond_pi" finds minecraft:diamond_pickaxe the way the chat would. Items already on the
     *  list are left out -- they cannot be added twice. */
    private void updateSuggestions(String typed) {
        suggestions.clear();
        suggestionIndex = 0;
        String needle = typed.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            return;
        }
        List<String> pathMatches = new ArrayList<>();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            String full = id.toString();
            if (config.isWhitelisted(full)) {
                continue;
            }
            if (full.startsWith(needle)) {
                suggestions.add(full);
            } else if (id.getPath().startsWith(needle)) {
                pathMatches.add(full);
            }
            if (suggestions.size() >= MAX_SUGGESTIONS) {
                break;
            }
        }
        for (String match : pathMatches) {
            if (suggestions.size() >= MAX_SUGGESTIONS) {
                break;
            }
            suggestions.add(match);
        }
        suggestions.sort(String::compareTo);
    }

    private void applySuggestion() {
        if (suggestions.isEmpty()) {
            return;
        }
        String chosen = suggestions.get(Math.floorMod(suggestionIndex, suggestions.size()));
        idBox.setValue(chosen); // fires the responder, which refreshes the suggestions
        idBox.moveCursorToEnd();
    }

    /** Above the input, the way the chat draws its completions -- below it the box sat on top of
     *  the two buttons, which then reacted to the pointer through it however the click was
     *  swallowed. Over the list there is nothing but rows this screen hit-tests itself. */
    private int suggestionsTop() {
        return inputY() - suggestions.size() * SUGGESTION_HEIGHT - 2;
    }

    /** True while the pointer is over the open suggestion box. */
    private boolean overSuggestions(double mouseX, double mouseY) {
        if (suggestions.isEmpty() || !idBox.isFocused()) {
            return false;
        }
        int top = suggestionsTop();
        return mouseX >= idBox.getX() && mouseX < idBox.getX() + idBox.getWidth()
                && mouseY >= top && mouseY < top + suggestions.size() * SUGGESTION_HEIGHT;
    }

    // ------------------------------------------------------------------ actions

    private void addTyped() {
        String raw = idBox.getValue().trim().toLowerCase(Locale.ROOT);
        if (raw.isEmpty()) {
            return;
        }
        // A bare name is assumed to be vanilla, the way commands treat it.
        String normalized = raw.contains(":") ? raw : "minecraft:" + raw;
        ResourceLocation id = ResourceLocation.tryParse(normalized);
        if (id == null) {
            feedback("invalid", normalized, COLOR_ERROR);
            return;
        }
        if (BuiltInRegistries.ITEM.getOptional(id).isEmpty()) {
            feedback("unknown", normalized, COLOR_ERROR);
            return;
        }
        if (config.isWhitelisted(normalized)) {
            feedback("already", normalized, COLOR_ERROR);
            return;
        }
        config.addToWhitelist(normalized);
        idBox.setValue("");
        rebuildRows();
        scroll = Math.max(0, rows.size() - VISIBLE_ROWS); // show what was just added
        feedback("added", normalized, COLOR_NAME_WAIVED);
    }

    /** Whatever is in the main hand right now -- the quickest way to whitelist a modded item
     *  without knowing its id at all. */
    private void addHeldItem() {
        Minecraft minecraft = Minecraft.getInstance();
        ItemStack held = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
        if (held.isEmpty()) {
            feedback(Component.translatable(
                    "screen.custom_glow_enchantment_outline.whitelist.empty_hand"), COLOR_ERROR);
            return;
        }
        String id = com.mouba.custom_glow_enchantment_outline.client.OutlineRenderer.itemId(held);
        if (config.isWhitelisted(id)) {
            feedback("already", id, COLOR_ERROR);
            return;
        }
        config.addToWhitelist(id);
        rebuildRows();
        scroll = Math.max(0, rows.size() - VISIBLE_ROWS);
        updateSuggestions(idBox.getValue());
        feedback("added", id, COLOR_NAME_WAIVED);
    }

    private void feedback(String key, String argument, int color) {
        feedback(Component.translatable(
                "screen.custom_glow_enchantment_outline.whitelist." + key, argument), color);
    }

    private void feedback(Component message, int color) {
        this.feedback = message;
        this.feedbackColor = color;
        this.feedbackUntil = net.minecraft.Util.getMillis() + FEEDBACK_MS;
    }

    /** A clicked button keeps keyboard focus, and a focused widget is drawn with a white ring
     *  that then sits there until something else is clicked. Nothing here needs to stay focused
     *  after its press, so the focus is dropped straight away. */
    private void clearFocusRing() {
        setFocused(null);
    }

    private void playClick() {
        Minecraft.getInstance().getSoundManager()
                .play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Suggestions float over everything else, so they get first refusal on a click.
        if (overSuggestions(mouseX, mouseY)) {
            suggestionIndex = (int) ((mouseY - suggestionsTop()) / SUGGESTION_HEIGHT);
            applySuggestion();
            playClick();
            return true;
        }
        int left = listLeft();
        for (int visible = 0; visible < VISIBLE_ROWS; visible++) {
            int index = scroll + visible;
            if (index >= rows.size()) {
                break;
            }
            int top = LIST_TOP + visible * ROW_HEIGHT;
            if (mouseY < top || mouseY >= top + ROW_HEIGHT) {
                continue;
            }
            Row row = rows.get(index);
            if (inside(mouseX, waiveX(left), mouseY, top)) {
                row.entry().ignoreEnchantment = !row.entry().ignoreEnchantment;
                playClick();
                return true;
            }
            if (inside(mouseX, removeX(left), mouseY, top)) {
                config.removeFromWhitelist(row.entry().id);
                rebuildRows();
                updateSuggestions(idBox.getValue()); // the removed item can be offered again
                playClick();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean inside(double mouseX, int x, double mouseY, int rowTop) {
        int y = rowTop + (ROW_HEIGHT - ACTION_SIZE) / 2;
        return mouseX >= x && mouseX < x + ACTION_SIZE && mouseY >= y && mouseY < y + ACTION_SIZE;
    }

    private int waiveX(int left) {
        return left + LIST_WIDTH - 2 * ACTION_SIZE - 6;
    }

    private int removeX(int left) {
        return left + LIST_WIDTH - ACTION_SIZE - 2;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        int max = Math.max(0, rows.size() - VISIBLE_ROWS);
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(delta)));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (idBox.isFocused() && !suggestions.isEmpty()) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_TAB -> {
                    applySuggestion();
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    suggestionIndex = Math.floorMod(suggestionIndex + 1, suggestions.size());
                    return true;
                }
                case GLFW.GLFW_KEY_UP -> {
                    suggestionIndex = Math.floorMod(suggestionIndex - 1, suggestions.size());
                    return true;
                }
                default -> { }
            }
        }
        if (idBox.isFocused()
                && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            addTyped();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        config.save();
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ rendering

    /** 1.20.1 has no four-argument background hook: the screen draws its own, from render(). */
    private void drawBackground(GuiGraphics graphics) {
        renderBackground(graphics);
        int left = listLeft();
        graphics.fill(left, LIST_TOP, left + LIST_WIDTH, listBottom(), 0xA0000000);
        graphics.renderOutline(left, LIST_TOP, LIST_WIDTH, VISIBLE_ROWS * ROW_HEIGHT, COLOR_FRAME);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        drawBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        int left = listLeft();
        graphics.drawCenteredString(font, title, width / 2, 16, COLOR_NAME);
        if (!rows.isEmpty()) {
            graphics.drawCenteredString(font, Component.literal((scroll + 1) + "-"
                            + Math.min(rows.size(), scroll + VISIBLE_ROWS) + "/" + rows.size()),
                    width / 2, 30, COLOR_COUNTER);
        }

        Component hovered = null;
        for (int visible = 0; visible < VISIBLE_ROWS; visible++) {
            int index = scroll + visible;
            if (index >= rows.size()) {
                break;
            }
            Row row = rows.get(index);
            int top = LIST_TOP + visible * ROW_HEIGHT;
            boolean overRow = mouseY >= top && mouseY < top + ROW_HEIGHT
                    && mouseX >= left && mouseX < left + LIST_WIDTH
                    && !overSuggestions(mouseX, mouseY);
            graphics.fill(left + 1, top + 1, left + LIST_WIDTH - 1, top + ROW_HEIGHT - 1,
                    overRow ? 0x30FFFFFF : COLOR_ROW);

            if (row.known()) {
                graphics.renderItem(row.icon(), left + 4, top + (ROW_HEIGHT - ICON_SIZE) / 2);
            }
            graphics.drawString(font, row.name(), left + 26, top + 6,
                    row.entry().ignoreEnchantment ? COLOR_NAME_WAIVED : COLOR_NAME, false);

            Component tip = drawWaiveButton(graphics, row, waiveX(left), top, mouseX, mouseY);
            if (tip != null) {
                hovered = tip;
            }
            tip = drawRemoveButton(graphics, removeX(left), top, mouseX, mouseY);
            if (tip != null) {
                hovered = tip;
            }
        }

        if (rows.isEmpty()) {
            graphics.drawCenteredString(font,
                    Component.translatable("screen.custom_glow_enchantment_outline.whitelist.empty"),
                    width / 2, LIST_TOP + 8, COLOR_ERROR);
        }
        // The line clears itself rather than lingering over the buttons below it.
        if (net.minecraft.Util.getMillis() < feedbackUntil) {
            graphics.drawString(font, feedback, left, feedbackY(), feedbackColor, false);
        }

        // Drawn last so it floats over the input, the message and the Done button.
        drawSuggestions(graphics, mouseX, mouseY);

        if (hovered != null) {
            graphics.renderTooltip(font, hovered, mouseX, mouseY);
        }
    }

    private void drawSuggestions(GuiGraphics graphics, int mouseX, int mouseY) {
        if (suggestions.isEmpty() || !idBox.isFocused()) {
            return;
        }
        // Minecraft batches GUI text and flushes it at the very end, so a plain fill drawn later
        // still ends up UNDER the buttons' labels no matter how opaque it is. Lifting the whole
        // box in Z is how vanilla puts tooltips above everything, and it settles the layering for
        // the box's own text at the same time.
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        int x = idBox.getX();
        int top = suggestionsTop();
        int boxWidth = idBox.getWidth();
        int boxHeight = suggestions.size() * SUGGESTION_HEIGHT;
        // Fully opaque: the box floats over the two buttons below, and at anything less their
        // labels read straight through the suggestions.
        graphics.fill(x, top, x + boxWidth, top + boxHeight, 0xFF0C0C0C);
        graphics.renderOutline(x, top, boxWidth, boxHeight, COLOR_FRAME);
        for (int i = 0; i < suggestions.size(); i++) {
            int y = top + i * SUGGESTION_HEIGHT;
            boolean hover = mouseX >= x && mouseX < x + boxWidth && mouseY >= y && mouseY < y + SUGGESTION_HEIGHT;
            boolean selected = i == Math.floorMod(suggestionIndex, suggestions.size());
            if (hover || selected) {
                graphics.fill(x + 1, y, x + boxWidth - 1, y + SUGGESTION_HEIGHT, 0x40FFFFFF);
            }
            graphics.drawString(font, suggestions.get(i), x + 3, y + 2,
                    selected ? 0xFFFFFF55 : 0xFFBBBBBB, false);
        }
        graphics.pose().popPose();
    }

    /** Enchanted book: full colour while the item must be enchanted, drained of colour once the
     *  requirement is waived. The greying is a uniform darkening applied through the shader colour
     *  (flushed before it is reset, since GUI items are batched) -- a true per-pixel desaturation
     *  would need a dedicated shader. Returns its tooltip when hovered. */
    private Component drawWaiveButton(GuiGraphics graphics, Row row, int x, int rowTop, int mouseX, int mouseY) {
        int y = rowTop + (ROW_HEIGHT - ACTION_SIZE) / 2;
        boolean hover = mouseX >= x && mouseX < x + ACTION_SIZE && mouseY >= y && mouseY < y + ACTION_SIZE;
        boolean waived = row.entry().ignoreEnchantment;
        graphics.fill(x, y, x + ACTION_SIZE, y + ACTION_SIZE, hover ? 0x60FFFFFF : 0x40000000);
        if (waived) {
            graphics.setColor(0.32F, 0.32F, 0.32F, 1.0F);
        }
        graphics.renderItem(new ItemStack(Items.ENCHANTED_BOOK), x + 1, y + 1);
        if (waived) {
            graphics.flush(); // the tint applies at flush time, so flush before clearing it
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
        return hover ? Component.translatable(waived
                ? "screen.custom_glow_enchantment_outline.whitelist.enchant_waived"
                : "screen.custom_glow_enchantment_outline.whitelist.enchant_required") : null;
    }

    private Component drawRemoveButton(GuiGraphics graphics, int x, int rowTop, int mouseX, int mouseY) {
        int y = rowTop + (ROW_HEIGHT - ACTION_SIZE) / 2;
        boolean hover = mouseX >= x && mouseX < x + ACTION_SIZE && mouseY >= y && mouseY < y + ACTION_SIZE;
        graphics.fill(x, y, x + ACTION_SIZE, y + ACTION_SIZE, hover ? 0x60FF6060 : 0x40000000);
        graphics.drawCenteredString(font, Component.literal("✖"),
                x + ACTION_SIZE / 2, y + 5, hover ? 0xFFFF8080 : 0xFFCCCCCC);
        return hover
                ? Component.translatable("screen.custom_glow_enchantment_outline.whitelist.remove")
                : null;
    }
}
