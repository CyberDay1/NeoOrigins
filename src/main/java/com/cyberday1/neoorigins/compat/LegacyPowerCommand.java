package com.cyberday1.neoorigins.compat;

import java.util.regex.Pattern;

/** Only translate component keys on give items. Book text, commands in text and other mods stay intact. */
final class LegacyPowerCommand {
    private static final Pattern GIVE = Pattern.compile(
        "^(\\s*/?(?:minecraft:)?give\\s+\\S+\\s+(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+\\[\\s*)apoli:(?:powers|stack_powers)(?=\\s*=)");

    private LegacyPowerCommand() {}

    static String rewrite(String command) {
        if (!command.contains("apoli:powers") && !command.contains("apoli:stack_powers")) return command;
        var match = GIVE.matcher(command);
        if (!match.find()) return command;
        String updated = match.replaceFirst("$1neoorigins:stack_powers");
        return command.startsWith("apoli:powers", match.end(1)) ? LegacyBookText.convert(updated) : updated;
    }
}
