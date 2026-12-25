package ua.rpkingdom.guild;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.entity.Player;

final class Msg {
    static final String PREFIX = "&6&lГільдія &8|&f ";
    private static final LegacyComponentSerializer L = LegacyComponentSerializer.legacyAmpersand();

    private Msg() {}

    /** Текст для предметів: без курсиву. */
    static Component item(String s) {
        return L.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    /** Текст для чату. */
    static Component chat(String s) {
        return L.deserialize(s);
    }

    static void say(Player p, String s) {
        p.sendMessage(chat(PREFIX + s));
    }

    static Component button(String label, NamedTextColor color, String cmd, String hover) {
        return Component.text("[" + label + "]", color, TextDecoration.BOLD)
                .clickEvent(ClickEvent.runCommand(cmd))
                .hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    static void buttons(Player p, Component... parts) {
        Component out = Component.empty();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out = out.append(Component.text("   "));
            out = out.append(parts[i]);
        }
        p.sendMessage(out);
    }
}
