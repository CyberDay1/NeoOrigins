package com.cyberday1.neoorigins.compat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import java.util.regex.Pattern;

/** Upgrade the quoted JSON text components used by 1.21.1 Apoli books to structured components. */
final class LegacyBookText {
    private static final Pattern LEVELS = Pattern.compile(
        "(,(?:minecraft:)?enchantments=)\\{levels:(\\{[^{}]+})}](\\s*(?:\\d+)?\\s*)$");

    private LegacyBookText() {}

    static String convert(String command) {
        if (!command.contains("written_book[") || !command.contains("written_book_content=")) return command;
        StringReader reader = new StringReader(command);
        StringBuilder result = new StringBuilder(command.length());
        int copied = 0;
        try {
            while (reader.canRead()) {
                char first = reader.peek();
                if (first != '\'' && first != '"') {
                    reader.skip();
                    continue;
                }
                int start = reader.getCursor();
                String text = reader.readQuotedString();
                if (first != '\'' || !text.startsWith("[") || !text.endsWith("]")) continue;
                if (!componentStart(command, start)) continue;
                JsonElement component = JsonParser.parseString(text);
                upgradeEvents(component);
                result.append(command, copied, start).append(component);
                copied = reader.getCursor();
            }
        } catch (CommandSyntaxException | RuntimeException ignored) {
            // Let the game's parser diagnose an unrecognised component without rewriting part of it.
            return command;
        }
        var rewritten = result.append(command, copied, command.length());
        return LEVELS.matcher(rewritten).replaceFirst("$1$2]$3");
    }

    private static boolean componentStart(String command, int index) {
        if (index == 0) return false;
        char previous = command.charAt(index - 1);
        return previous == '[' || previous == ',' || previous == '=';
    }

    private static void upgradeEvents(JsonElement element) {
        if (element.isJsonArray()) {
            for (var child : element.getAsJsonArray()) upgradeEvents(child);
        } else if (element instanceof JsonObject object) {
            for (var entry : object.entrySet()) upgradeEvents(entry.getValue());
            if (object.get("hoverEvent") instanceof JsonObject hover && !object.has("hover_event")
                    && hover.has("contents") && "show_text".equals(hover.get("action").getAsString())) {
                hover.add("value", hover.remove("contents"));
                object.add("hover_event", object.remove("hoverEvent"));
            }
            if (object.get("clickEvent") instanceof JsonObject click && !object.has("click_event") && click.has("value")) {
                switch (click.get("action").getAsString()) {
                    case "run_command", "suggest_command" -> click.add("command", click.remove("value"));
                    case "open_url" -> click.add("url", click.remove("value"));
                    case "change_page" -> click.addProperty("page", click.remove("value").getAsInt());
                    case "copy_to_clipboard" -> { }
                    default -> { return; }
                }
                object.add("click_event", object.remove("clickEvent"));
            }
        }
    }
}
