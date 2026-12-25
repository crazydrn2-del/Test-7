package ua.rpkingdom.guild;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

final class Commands implements CommandExecutor, TabCompleter {
    private final GuildPlugin pl;
    private final Guild g;

    Commands(GuildPlugin pl) {
        this.pl = pl;
        this.g = pl.guild;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        switch (c.getName().toLowerCase()) {
            case "guildboard": return board(s, a);
            case "gadmin": return admin(s, a);
            case "lic": return lic(s, a);
            case "guildnpc": return npc(s, a);
            case "exchange": return exchange(s, a);
            case "guildyes":
                if (s instanceof Player p) g.acceptInvite(p);
                return true;
            case "guildno":
                if (s instanceof Player p) g.declineInvite(p);
                return true;
            default: return false;
        }
    }

    private boolean board(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage("Лише для гравців.");
            return true;
        }
        if (a.length == 0) {
            Msg.say(p, "&e/guildboard set &7- зробити блок дошкою, &e/guildboard remove &7- прибрати, &e/guildboard cancel &7- відмінити, &e/guildboard open &7- відкрити меню");
            return true;
        }
        UUID u = p.getUniqueId();
        switch (a[0].toLowerCase()) {
            case "set":
                pl.adminMode.put(u, "board_set");
                Msg.say(p, "Тепер клікни ПКМ по блоку, який стане дошкою (це блок за моделькою, у який потрапляє клік).");
                break;
            case "remove":
                pl.adminMode.put(u, "board_remove");
                Msg.say(p, "Тепер клікни ПКМ по блоку дошки, щоб прибрати її.");
                break;
            case "cancel":
                pl.adminMode.remove(u);
                Msg.say(p, "&7Відмінено.");
                break;
            case "open":
                pl.menus.openBoard(p, g.rankOf(u));
                break;
            default:
                Msg.say(p, "&e/guildboard set|remove|cancel|open");
                break;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean lic(CommandSender s, String[] a) {
        if (a.length == 0) {
            s.sendMessage("§e/lic info <нік> | revoke <нік> [причина] | restore <нік> | reset <нік> | blacklist");
            return true;
        }
        String sub = a[0].toLowerCase();
        if (sub.equals("blacklist")) {
            boolean any = false;
            s.sendMessage("§e[Гільдія] Чорний список:");
            for (java.util.Map.Entry<UUID, PlayerData> en : g.players.entrySet()) {
                if (!en.getValue().lic.equals("blacklist")) continue;
                any = true;
                s.sendMessage(" §7- §f" + g.nameOf(en.getKey()) + " §7(" + en.getValue().licReason + ")");
            }
            if (!any) s.sendMessage("§7Порожній.");
            return true;
        }
        if (a.length < 2) {
            s.sendMessage("§c/lic " + sub + " <нік>");
            return true;
        }
        OfflinePlayer t = Bukkit.getOfflinePlayer(a[1]);
        UUID u = t.getUniqueId();
        PlayerData d = g.pd(u);
        switch (sub) {
            case "info":
                s.sendMessage("§e[Гільдія] Гравець §f" + a[1] + " §7| статус: §f" + d.lic);
                if (!d.lic.equals("none")) {
                    s.sendMessage(" §7Ім'я: §f" + d.first + " " + d.last + " §7| видано: §f" + d.licDate);
                    s.sendMessage(" §7Ранг: " + Ranks.letter(Ranks.idx(d.xp)) + " §7| досвід: §b" + d.xp);
                }
                if (d.lic.equals("blacklist")) {
                    s.sendMessage(" §cПричина: §f" + d.licReason + " §7(" + d.licBlDate + ", " + d.licBy + ")");
                }
                break;
            case "revoke":
                if (d.lic.equals("none")) {
                    s.sendMessage("§cУ гравця нема ліцензії.");
                    return true;
                }
                if (d.lic.equals("blacklist")) {
                    s.sendMessage("§cГравець уже в чорному списку.");
                    return true;
                }
                StringBuilder why = new StringBuilder();
                for (int i = 2; i < a.length; i++) {
                    if (why.length() > 0) why.append(' ');
                    why.append(a[i]);
                }
                g.revoke(u, why.length() == 0 ? "не вказано" : why.toString(), s.getName());
                g.save();
                s.sendMessage("§a[Гільдія] Ліцензію анульовано, гравця внесено до чорного списку.");
                break;
            case "reset":
                d.lic = "none";
                d.licDate = "";
                d.first = "";
                d.last = "";
                d.licReason = "";
                d.licBy = "";
                d.licBlDate = "";
                Player on = Bukkit.getPlayer(u);
                if (on != null) g.removeLicenses(on);
                g.save();
                s.sendMessage("§a[Гільдія] Ліцензію гравця скинуто. Ранг і досвід збережено, форму можна заповнити знову.");
                break;
            case "restore":
                if (!d.lic.equals("blacklist")) {
                    s.sendMessage("§cГравця нема в чорному списку.");
                    return true;
                }
                d.lic = "resigned";
                g.save();
                g.msg(u, "&aТебе знято з чорного списку. Оформити ліцензію знову можна у " + g.npcName() + ".");
                s.sendMessage("§a[Гільдія] Гравця знято з чорного списку.");
                break;
            default:
                s.sendMessage("§e/lic info <нік> | revoke <нік> [причина] | restore <нік> | reset <нік> | blacklist");
        }
        return true;
    }

    private boolean npc(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) return true;
        if (!g.nearNpc(p)) {
            Msg.say(p, "&7Підійди ближче до " + g.npcName() + ".");
            return true;
        }
        if (a.length == 0) pl.dialog.start(p);
        else pl.dialog.action(p, a[0].toLowerCase());
        return true;
    }

    private boolean exchange(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) return true;
        if (!pl.currency.nearExchanger(p) && !p.hasPermission("rpguild.admin")) {
            Msg.say(p, "&7Підійди ближче до " + pl.currency.npcName() + ".");
            return true;
        }
        if (a.length >= 2 && a[0].equalsIgnoreCase("out")) {
            long amount;
            try {
                amount = Long.parseLong(a[1]);
            } catch (NumberFormatException ex) {
                Msg.say(p, "&cСума має бути числом: &e/exchange out <сума>");
                return true;
            }
            pl.currency.payOut(p, amount);
            return true;
        }
        pl.currency.open(p);
        return true;
    }

    /** /gadmin pouch [нік] */
    private boolean pouch(CommandSender s, String[] a) {
        Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : (s instanceof Player pp ? pp : null);
        if (t == null) {
            s.sendMessage("§c/gadmin pouch <нік> (гравець має бути онлайн)");
            return true;
        }
        t.getInventory().addItem(pl.currency.makePouch()).values()
                .forEach(r -> t.getWorld().dropItemNaturally(t.getLocation(), r));
        s.sendMessage("§a[Гільдія] Мішечок видано гравцю " + t.getName() + ".");
        return true;
    }

    /** /gadmin coin <copper|silver|gold> <кількість> [нік] */
    private boolean coin(CommandSender s, String[] a) {
        if (a.length < 3) {
            s.sendMessage("§c/gadmin coin <copper|silver|gold> <кількість> [нік]");
            return true;
        }
        Currency.Coin c = null;
        for (Currency.Coin x : Currency.Coin.values()) if (x.key.equalsIgnoreCase(a[1])) c = x;
        if (c == null) {
            s.sendMessage("§cТип: copper, silver або gold.");
            return true;
        }
        int n;
        try {
            n = Integer.parseInt(a[2]);
        } catch (NumberFormatException ex) {
            s.sendMessage("§cКількість має бути числом.");
            return true;
        }
        Player t = a.length > 3 ? Bukkit.getPlayerExact(a[3]) : (s instanceof Player pp ? pp : null);
        if (t == null || n <= 0) {
            s.sendMessage("§cГравця не знайдено або кількість некоректна.");
            return true;
        }
        pl.currency.give(t, c, n);
        s.sendMessage("§a[Гільдія] Видано " + n + " x " + c.key + " гравцю " + t.getName() + ".");
        return true;
    }

    /** /gadmin kingdom [нік]: що бачить плагін (королівство, Vault, ціна створення). */
    private boolean kingdomInfo(CommandSender s, String[] a) {
        Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : (s instanceof Player pp ? pp : null);
        if (t == null) {
            s.sendMessage("§c/gadmin kingdom <нік> (гравець має бути онлайн)");
            return true;
        }
        String k = pl.currency.kingdom(t);
        long cost = pl.getConfig().getLong("kingdom-create-cost.gold", 0) * 10000L
                + pl.getConfig().getLong("kingdom-create-cost.silver", 0) * 100L
                + pl.getConfig().getLong("kingdom-create-cost.copper", 0);
        s.sendMessage("§e[Гільдія] Королівство: §f" + (k.isEmpty() ? "(немає або плейсхолдер порожній)" : k));
        s.sendMessage("§e[Гільдія] Vault: §f" + (pl.currency.hasEconomy() ? "підключено" : "НЕ підключено"));
        s.sendMessage("§e[Гільдія] Ціна створення королівства: §f" + Currency.fmtCoins(cost));
        return true;
    }

    private boolean admin(CommandSender s, String[] a) {
        if (a.length == 0) {
            s.sendMessage("§e[Гільдія] npc | form | coin | pouch | kingdom | rotate | check | fix | clear <нік> | reset <нік> | setxp <нік> <XP> | reload");
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "npc":
                if (s instanceof Player p) {
                    pl.adminMode.put(p.getUniqueId(), "npc");
                    Msg.say(p, "Тепер клікни ПКМ по істоті або NPC (Citizens), яка буде трактирником. Повторний клік знімає прив'язку.");
                }
                break;
            case "coin": return coin(s, a);
            case "pouch": return pouch(s, a);
            case "kingdom": return kingdomInfo(s, a);
            case "form":
                if (s instanceof Player p) {
                    pl.adminMode.put(p.getUniqueId(), "form");
                    Msg.say(p, "Тепер клікни ПКМ по блоку, на якому стоїть модель форми. Повторний клік по ньому прибирає форму.");
                }
                break;
            case "rotate":
                g.rotate(true);
                s.sendMessage("§a[Гільдія] Щоденні квести оновлено.");
                break;
            case "check":
                int bad = g.checkQuests(s);
                s.sendMessage("§a[Гільдія] Перевірено §e" + g.quests.size() + " §aквестів, помилок: §e" + bad);
                break;
            case "fix":
                if (s instanceof Player p) {
                    g.checkRank(p, false);
                    s.sendMessage("§a[Гільдія] Ранг оновлено.");
                }
                break;
            case "reload":
                pl.reloadConfig();
                g.loadQuests();
                g.rotate(true);
                s.sendMessage("§a[Гільдія] Налаштування й квести перезавантажено.");
                break;
            case "clear":
            case "reset":
            case "setxp":
                return playerCmd(s, a);
            default:
                s.sendMessage("§e[Гільдія] npc | form | coin | pouch | kingdom | rotate | check | fix | clear <нік> | reset <нік> | setxp <нік> <XP> | reload");
        }
        return true;
    }

    private boolean playerCmd(CommandSender s, String[] a) {
        if (a.length < 2) {
            s.sendMessage("§c/gadmin " + a[0] + " <нік>" + (a[0].equals("setxp") ? " <XP>" : ""));
            return true;
        }
        @SuppressWarnings("deprecation")
        OfflinePlayer t = Bukkit.getOfflinePlayer(a[1]);
        UUID u = t.getUniqueId();
        PlayerData d = g.pd(u);
        switch (a[0].toLowerCase()) {
            case "clear":
                wipe(u);
                s.sendMessage("§a[Гільдія] Квести гравця очищено.");
                break;
            case "reset":
                wipe(u);
                d.xp = 0;
                d.total = 0;
                d.lastRank = 1;
                d.done.clear();
                s.sendMessage("§a[Гільдія] Гравця скинуто повністю: ранг F, 0 XP, квести очищено.");
                break;
            default:
                if (a.length < 3) {
                    s.sendMessage("§c/gadmin setxp <нік> <XP>");
                    return true;
                }
                try {
                    d.xp = Math.max(0, Integer.parseInt(a[2]));
                } catch (NumberFormatException ex) {
                    s.sendMessage("§cXP має бути числом.");
                    return true;
                }
                d.lastRank = Ranks.idx(d.xp);
                s.sendMessage("§a[Гільдія] Досвід встановлено: " + d.xp + " XP.");
                break;
        }
        g.save();
        return true;
    }

    private void wipe(UUID u) {
        PlayerData d = g.pd(u);
        Player online = Bukkit.getPlayer(u);
        for (String id : new ArrayList<>(d.active.keySet())) {
            if (online != null) g.removePaper(online, id);
            g.cleanQuest(u, id, null);
        }
        g.invites.remove(u);
        g.groupLeader.remove(u);
        g.groupQuest.remove(u);
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        String n = c.getName().toLowerCase();
        if (a.length == 1) {
            if (n.equals("guildboard")) out.addAll(List.of("set", "remove", "cancel", "open"));
            if (n.equals("lic")) out.addAll(List.of("info", "revoke", "restore", "reset", "blacklist"));
            if (n.equals("gadmin")) out.addAll(List.of("npc", "form", "coin", "pouch", "kingdom", "rotate", "check", "fix", "clear", "reset", "setxp", "reload"));
        } else if (a.length == 2 && (n.equals("lic") || (n.equals("gadmin") && List.of("clear", "reset", "setxp").contains(a[0].toLowerCase())))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String pre = a.length == 0 ? "" : a[a.length - 1].toLowerCase();
        out.removeIf(x -> !x.toLowerCase().startsWith(pre));
        return out;
    }
}
