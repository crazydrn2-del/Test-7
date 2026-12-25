package ua.rpkingdom.guild;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Уся логіка гільдії та сховище даних. */
final class Guild {
    final GuildPlugin pl;
    final Map<String, Quest> quests = new LinkedHashMap<>();
    final Map<Integer, List<String>> byRank = new HashMap<>();
    final Map<Integer, List<String>> daily = new HashMap<>();
    String dailyDate = "";

    final Map<UUID, PlayerData> players = new HashMap<>();
    final Map<UUID, UUID> groupLeader = new HashMap<>();
    final Map<UUID, String> groupQuest = new HashMap<>();
    final Map<UUID, Invite> invites = new HashMap<>();
    final Map<UUID, Long> combat = new HashMap<>();
    final Map<UUID, Await> await = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, Step> steps = new HashMap<>();
    final Set<String> boards = new HashSet<>();
    final Set<UUID> npcs = new HashSet<>();
    final Set<String> placed = new HashSet<>();

    final NamespacedKey keyQuest;
    final NamespacedKey keyOwner;
    final NamespacedKey keyLic;
    final Set<String> forms = new HashSet<>();
    private final File dataFile;

    Guild(GuildPlugin pl) {
        this.pl = pl;
        this.keyQuest = new NamespacedKey(pl, "quest");
        this.keyOwner = new NamespacedKey(pl, "owner");
        this.keyLic = new NamespacedKey(pl, "license");
        this.dataFile = new File(pl.getDataFolder(), "data.yml");
    }

    // ================= налаштування =================

    ZoneId zone() {
        try {
            return ZoneId.of(pl.getConfig().getString("timezone", "Europe/Kyiv"));
        } catch (Exception ex) {
            return ZoneId.of("Europe/Kiev");
        }
    }

    String today() { return LocalDate.now(zone()).toString(); }

    int minutesLeft() {
        ZonedDateTime t = ZonedDateTime.now(zone());
        return (23 - t.getHour()) * 60 + (60 - t.getMinute());
    }

    int maxActive() { return pl.getConfig().getInt("max-active", 5); }
    double groupFactor() { return pl.getConfig().getDouble("group-factor", 0.75); }
    int minShare() { return pl.getConfig().getInt("group-min-share", 5); }
    int dailyCount() { return Math.min(21, pl.getConfig().getInt("daily-count", 21)); }
    String npcName() { return pl.getConfig().getString("npc-name", "Трактирник"); }

    int money(Quest q) { return (int) Math.round(q.money * pl.getConfig().getDouble("money-mult", 1.0)); }
    int xp(Quest q) { return (int) Math.round(q.xp * pl.getConfig().getDouble("xp-mult", 1.0)); }

    // ================= квести =================

    void loadQuests() {
        quests.clear();
        byRank.clear();
        File f = new File(pl.getDataFolder(), "quests.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        ConfigurationSection s = y.getConfigurationSection("quests");
        if (s == null) return;
        for (String id : s.getKeys(false)) {
            ConfigurationSection c = s.getConfigurationSection(id);
            if (c == null) continue;
            List<String> targets = new ArrayList<>();
            for (String t : c.getString("target", "").split("\\|")) {
                if (!t.isBlank()) targets.add(t.trim().toLowerCase().replace(' ', '_'));
            }
            int rank = Ranks.ofLetter(c.getString("rank", "F"));
            Quest q = new Quest(id, c.getString("name", id), c.getString("type", "kill").toLowerCase(), rank,
                    c.getInt("amount", 1), c.getInt("money", 0), c.getInt("xp", 0), targets);
            quests.put(id, q);
            byRank.computeIfAbsent(rank, k -> new ArrayList<>()).add(id);
        }
    }

    /** Повертає true, якщо добірку оновлено. */
    boolean rotate(boolean force) {
        if (quests.isEmpty()) return false;
        if (!force && today().equals(dailyDate) && !daily.isEmpty()) return false;
        dailyDate = today();
        daily.clear();
        for (int r = 1; r <= 7; r++) {
            List<String> pool = new ArrayList<>(byRank.getOrDefault(r, new ArrayList<>()));
            Collections.shuffle(pool);
            int n = Math.min(dailyCount(), pool.size());
            daily.put(r, new ArrayList<>(pool.subList(0, n)));
        }
        return true;
    }

    // ================= гравці =================

    PlayerData pd(UUID u) { return players.computeIfAbsent(u, k -> new PlayerData()); }

    int rankOf(UUID u) { return Ranks.idx(pd(u).xp); }

    void checkRank(Player p, boolean announce) {
        PlayerData d = pd(p.getUniqueId());
        int idx = Ranks.idx(d.xp);
        if (announce && idx > d.lastRank) {
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            p.showTitle(Title.title(Msg.chat("&6Новий ранг"), Msg.chat(Ranks.tag(idx))));
            Bukkit.broadcast(Msg.chat(Msg.PREFIX + "&e" + p.getName() + " &fтепер має ранг " + Ranks.tag(idx) + "&f."));
        }
        d.lastRank = idx;
        if (d.lic.equals("active")) refreshLicense(p);
    }

    void msg(UUID u, String s) {
        Player p = Bukkit.getPlayer(u);
        if (p != null) Msg.say(p, s);
    }

    String nameOf(UUID u) {
        OfflinePlayer o = Bukkit.getOfflinePlayer(u);
        return o.getName() == null ? u.toString() : o.getName();
    }

    // ================= бій =================

    void markCombat(UUID u) { combat.put(u, System.currentTimeMillis()); }

    boolean inCombat(UUID u) {
        Long t = combat.get(u);
        if (t == null) return false;
        return System.currentTimeMillis() - t < pl.getConfig().getInt("combat-seconds", 10) * 1000L;
    }

    // ================= папірець =================

    String typeLine(Quest q) {
        switch (q.type) {
            case "kill": return "&8Тип: &cПолювання";
            case "mine": return "&8Тип: &7Видобуток";
            default: return "&8Тип: &6Постачання";
        }
    }

    String goalLine(Quest q, int amt) {
        switch (q.type) {
            case "kill": return "&7Ціль: &fвбити &e" + amt + " &fшт.";
            case "mine": return "&7Ціль: &fдобути &e" + amt + " &fшт.";
            default: return "&7Ціль: &fпринести &e" + amt + " &fшт.";
        }
    }

    boolean isQuestPaper(ItemStack it, String qid, UUID owner) {
        if (it == null || it.getType() != Material.PAPER || !it.hasItemMeta()) return false;
        var pdc = it.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(keyQuest, PersistentDataType.STRING);
        if (id == null) return false;
        if (qid != null && !qid.equals(id)) return false;
        if (owner != null) {
            String o = pdc.get(keyOwner, PersistentDataType.STRING);
            if (!owner.toString().equals(o)) return false;
        }
        return true;
    }

    String paperQuest(ItemStack it) {
        if (it == null || it.getType() != Material.PAPER || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(keyQuest, PersistentDataType.STRING);
    }

    boolean hasPaper(Player p, String qid) {
        for (ItemStack it : p.getInventory().getContents()) {
            if (isQuestPaper(it, qid, p.getUniqueId())) return true;
        }
        return false;
    }

    void removePaper(Player p, String qid) {
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length; i++) {
            if (isQuestPaper(c[i], qid, null)) p.getInventory().setItem(i, null);
        }
    }

    void givePaper(Player p, ActiveQuest a) {
        Quest q = quests.get(a.id);
        if (q == null) return;
        removePaper(p, a.id);
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.displayName(Msg.item("&6Завдання: &e" + q.name));
        List<net.kyori.adventure.text.Component> lore = new ArrayList<>();
        lore.add(Msg.item("&7Ранг квесту: &f" + Ranks.letter(q.rank)));
        lore.add(Msg.item(typeLine(q)));
        lore.add(Msg.item(goalLine(q, a.amount)));
        if (a.group) lore.add(Msg.item("&8(у групі ціль залежить від складу)"));
        lore.add(Msg.item("&7Нагорода: " + Currency.fmtCoins(money(q)) + "&f, &b" + xp(q) + " XP"));
        lore.add(Msg.item(" "));
        if (a.group) lore.add(Msg.item("&7Режим: &6Група: &f" + a.names));
        else lore.add(Msg.item("&7Режим: &aСам"));
        if (a.status == 0) lore.add(Msg.item("&7Статус: &eочікує підтвердження у " + npcName()));
        else if (a.status == 2) lore.add(Msg.item("&7Статус: &a&lвиконано&7, віднеси до " + npcName()));
        else lore.add(Msg.item("&7Статус: &aвиконується"));
        m.lore(lore);
        m.getPersistentDataContainer().set(keyQuest, PersistentDataType.STRING, a.id);
        m.getPersistentDataContainer().set(keyOwner, PersistentDataType.STRING, p.getUniqueId().toString());
        it.setItemMeta(m);
        for (ItemStack left : p.getInventory().addItem(it).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
    }

    // ================= створення, скасування, групи =================

    void releaseGroup(UUID u, String qid, String message) {
        ActiveQuest a = pd(u).active.get(qid);
        if (a == null) return;
        for (UUID m : a.members) {
            groupLeader.remove(m);
            groupQuest.remove(m);
            if (message != null) msg(m, message);
        }
        for (UUID i : a.invited) {
            Invite iv = invites.get(i);
            if (iv != null && iv.leader.equals(u) && iv.quest.equals(qid)) invites.remove(i);
        }
        a.members.clear();
        a.invited.clear();
        a.contrib.clear();
        a.names = "";
    }

    void cleanQuest(UUID u, String qid, String message) {
        releaseGroup(u, qid, message);
        pd(u).active.remove(qid);
    }

    void cancelQuest(Player p, String qid) {
        Quest q = quests.get(qid);
        removePaper(p, qid);
        cleanQuest(p.getUniqueId(), qid, "&7Лідер скасував завдання «" + (q == null ? qid : q.name) + "».");
    }

    void createContract(Player p, Quest q, boolean group, String names) {
        ActiveQuest a = new ActiveQuest();
        a.id = q.id;
        a.status = 0;
        a.group = group;
        a.names = names;
        a.amount = q.amount;
        pd(p.getUniqueId()).active.put(q.id, a);
        givePaper(p, a);
        Msg.say(p, "Тримай папірець. Віднеси його до &e" + npcName() + "&f, щоб підтвердити.");
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1f);
    }

    void toSolo(Player p, String qid) {
        ActiveQuest a = pd(p.getUniqueId()).active.get(qid);
        Quest q = quests.get(qid);
        if (a == null || q == null) return;
        releaseGroup(p.getUniqueId(), qid, "&7Лідер вирішив іти сам, групи більше нема.");
        a.group = false;
        a.amount = q.amount;
        givePaper(p, a);
    }

    void activate(Player p, String qid) {
        UUID u = p.getUniqueId();
        ActiveQuest a = pd(u).active.get(qid);
        Quest q = quests.get(qid);
        if (a == null || q == null) return;
        if (a.group) {
            int n = 1 + a.members.size();
            a.amount = (int) Math.ceil(q.amount * groupFactor() * n);
            for (UUID i : new ArrayList<>(a.invited)) {
                Invite iv = invites.get(i);
                if (iv != null && iv.quest.equals(qid)) {
                    msg(i, "&7Запрошення скасовано: група вже вирушила.");
                    invites.remove(i);
                }
            }
            a.invited.clear();
            for (UUID m : a.members) {
                msg(m, "&fГрупа вирушила на «&e" + q.name + "&f». Разом треба: &e" + a.amount + " &fшт.");
            }
        }
        a.status = 1;
        givePaper(p, a);
    }

    // ================= нагороди й прогрес =================

    void grant(UUID u, Quest q) {
        PlayerData d = pd(u);
        int money = money(q);
        int xp = xp(q);
        d.xp += xp;
        d.total++;
        d.done.put(q.id, today());
        Player p = Bukkit.getPlayer(u);
        if (p != null && money > 0) pl.currency.pay(p, money);
        if (p != null) {
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            Msg.say(p, "Завдання «&e" + q.name + "&f» виконано. Нагорода: " + Currency.fmtCoins(money) + "&f і &b" + xp + " XP&f.");
            checkRank(p, true);
        }
    }

    void complete(Player p, String qid) {
        Quest q = quests.get(qid);
        if (q == null) return;
        grant(p.getUniqueId(), q);
        removePaper(p, qid);
        cleanQuest(p.getUniqueId(), qid, null);
    }

    void finishGroup(UUID owner, Quest q) {
        ActiveQuest a = pd(owner).active.get(q.id);
        if (a == null) return;
        int need = Math.max(1, (int) Math.ceil(a.amount * minShare() / 100.0));
        List<UUID> all = new ArrayList<>();
        all.add(owner);
        all.addAll(a.members);
        for (UUID u : all) {
            Player online = Bukkit.getPlayer(u);
            if (online == null) continue; // вийшов з гри: нагороди нема
            int c = a.contrib.getOrDefault(u, 0);
            if (c >= need) grant(u, q);
            else Msg.say(online, "&7Групу виконано, та ти зробив замало, щоб отримати нагороду (треба хоча б &e" + need + "&7).");
        }
        Player lp = Bukkit.getPlayer(owner);
        if (lp != null) removePaper(lp, q.id);
        cleanQuest(owner, q.id, null);
    }

    void advance(Player p, UUID owner, Quest q) {
        ActiveQuest a = pd(owner).active.get(q.id);
        if (a == null) return;
        a.count++;
        a.contrib.merge(p.getUniqueId(), 1, Integer::sum);
        List<Player> who = new ArrayList<>();
        who.add(p);
        if (a.group) {
            who.clear();
            Player lp = Bukkit.getPlayer(owner);
            if (lp != null) who.add(lp);
            for (UUID m : a.members) {
                Player mp = Bukkit.getPlayer(m);
                if (mp != null) who.add(mp);
            }
        }
        if (a.count >= a.amount) {
            a.status = 2;
            for (Player x : who) {
                Msg.say(x, "Завдання «&e" + q.name + "&f» виконано. "
                        + (x.getUniqueId().equals(owner) ? "Віднеси папірець до &e" + npcName() + "&f." : "Лідер віднесе папірець до &e" + npcName() + "&f."));
                x.playSound(x.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
            }
            Player lp = Bukkit.getPlayer(owner);
            if (lp != null) givePaper(lp, a);
        } else {
            Component bar = Msg.chat("&e" + q.name + "&7: &f" + a.count + " &7/ &f" + a.amount);
            for (Player x : who) x.sendActionBar(bar);
        }
    }

    /** Здача завдання трактирнику. Повертає true, якщо нагороду видано. */
    boolean turnIn(Player p, String qid) {
        UUID u = p.getUniqueId();
        ActiveQuest a = pd(u).active.get(qid);
        Quest q = quests.get(qid);
        if (a == null || q == null) return false;
        if (a.status == 2) {
            if (a.group) {
                finishGroup(u, q);
            } else {
                complete(p, qid);
            }
            return true;
        }
        if (a.status == 1 && q.type.equals("item")) {
            Material m = itemMaterial(q);
            if (m == null) {
                Msg.say(p, "&cЩось не так із цим завданням. Скажи адміну.");
                return false;
            }
            int have = countItems(p, m);
            if (have < a.amount) {
                Msg.say(p, "&cТреба &e" + a.amount + " &cшт., а в тебе &e" + have + "&c.");
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                return false;
            }
            takeItems(p, m, a.amount);
            complete(p, qid);
            return true;
        }
        return false;
    }

    void track(Player p, String type, String key) {
        UUID u = p.getUniqueId();
        for (ActiveQuest a : new ArrayList<>(pd(u).active.values())) {
            if (a.status != 1) continue;
            Quest q = quests.get(a.id);
            if (q != null && q.type.equals(type) && q.matches(key)) advance(p, u, q);
        }
        UUID leader = groupLeader.get(u);
        if (leader != null) {
            String gq = groupQuest.get(u);
            ActiveQuest a = pd(leader).active.get(gq);
            Quest q = quests.get(gq);
            if (a != null && q != null && a.status == 1 && q.type.equals(type) && q.matches(key)) advance(p, leader, q);
        }
    }

    // ================= предмети для квестів на постачання =================

    Material itemMaterial(Quest q) {
        if (q.targets.isEmpty()) return null;
        return Material.matchMaterial(q.targets.get(0));
    }

    int countItems(Player p, Material m) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && it.getType() == m) n += it.getAmount();
        }
        return n;
    }

    void takeItems(Player p, Material m, int amount) {
        int left = amount;
        ItemStack[] c = p.getInventory().getStorageContents();
        for (int i = 0; i < c.length && left > 0; i++) {
            ItemStack it = c[i];
            if (it == null || it.getType() != m) continue;
            int take = Math.min(left, it.getAmount());
            left -= take;
            if (take == it.getAmount()) p.getInventory().setItem(i, null);
            else it.setAmount(it.getAmount() - take);
        }
    }

    // ================= групи =================

    void invite(Player leader, Player target, Quest q) {
        Invite iv = new Invite();
        iv.leader = leader.getUniqueId();
        iv.leaderName = leader.getName();
        iv.quest = q.id;
        invites.put(target.getUniqueId(), iv);
        ActiveQuest a = pd(leader.getUniqueId()).active.get(q.id);
        if (a != null) a.invited.add(target.getUniqueId());
        Msg.say(leader, "Запрошення для &e" + target.getName() + " &fвідправлено.");
        if (!inCombat(target.getUniqueId())) deliver(target);
    }

    void deliver(Player t) {
        Invite iv = invites.get(t.getUniqueId());
        if (iv == null) return;
        iv.held = false;
        Quest q = quests.get(iv.quest);
        Msg.say(t, "&e" + iv.leaderName + " &fкличе тебе в групу на «&6" + (q == null ? iv.quest : q.name) + "&f».");
        Msg.buttons(t,
                Msg.button("Приєднатись", NamedTextColor.GREEN, "/guildyes", "Піти в групу"),
                Msg.button("Відмовитись", NamedTextColor.RED, "/guildno", "Відмовитись"));
    }

    /** Викликається щодві секунди: доставка відкладених запрошень і прострочка. */
    void tickInvites() {
        long exp = pl.getConfig().getInt("invite-expire-seconds", 120) * 1000L;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Invite> e : new ArrayList<>(invites.entrySet())) {
            Invite iv = e.getValue();
            if (now - iv.created > exp) {
                invites.remove(e.getKey());
                ActiveQuest a = pd(iv.leader).active.get(iv.quest);
                if (a != null) a.invited.remove(e.getKey());
                msg(e.getKey(), "&7Запрошення вже протухло.");
                continue;
            }
            if (iv.held) {
                Player t = Bukkit.getPlayer(e.getKey());
                if (t != null && !inCombat(t.getUniqueId())) deliver(t);
            }
        }
    }

    void acceptInvite(Player p) {
        UUID u = p.getUniqueId();
        Invite iv = invites.get(u);
        if (iv == null || iv.held) {
            Msg.say(p, "&7Тебе ніхто не кликав.");
            return;
        }
        ActiveQuest a = pd(iv.leader).active.get(iv.quest);
        if (a == null || a.status != 0 || !a.group) {
            invites.remove(u);
            Msg.say(p, "&7Це запрошення вже не діє.");
            return;
        }
        if (groupLeader.containsKey(u)) {
            Msg.say(p, "&cТи вже в іншій групі.");
            return;
        }
        if (a.members.size() >= 3) {
            invites.remove(u);
            Msg.say(p, "&cВ групі вже нема місць.");
            return;
        }
        groupLeader.put(u, iv.leader);
        groupQuest.put(u, iv.quest);
        a.members.add(u);
        a.invited.remove(u);
        invites.remove(u);
        Msg.say(p, "Ти в групі. Далі лідер домовляється з " + npcName() + ".");
        msg(iv.leader, "&e" + p.getName() + " &fу вашій групі (&e" + (1 + a.members.size()) + "&f/4).");
    }

    void declineInvite(Player p) {
        UUID u = p.getUniqueId();
        Invite iv = invites.remove(u);
        if (iv == null) {
            Msg.say(p, "&7Тебе ніхто не кликав.");
            return;
        }
        ActiveQuest a = pd(iv.leader).active.get(iv.quest);
        if (a != null) a.invited.remove(u);
        Msg.say(p, "&7Ти відмовився.");
        msg(iv.leader, "&e" + p.getName() + " &7не хоче в групу.");
    }

    /** Обробка ніків, які лідер написав у чат. */
    void handleNames(Player p, String qid, String text) {
        Quest q = quests.get(qid);
        if (q == null) {
            await.remove(p.getUniqueId());
            return;
        }
        String cleaned = text.replace(";", ",").replace(" ", "");
        List<Player> ok = new ArrayList<>();
        int err = 0;
        for (String nm : cleaned.split(",")) {
            if (nm.isEmpty()) continue;
            Player t = Bukkit.getPlayerExact(nm);
            if (t == null) {
                Msg.say(p, "&cНаразі гравця &e" + nm + " &cнемає в цьому світі.");
                err++;
            } else if (t.equals(p)) {
                Msg.say(p, "&cСебе не треба, ти й так лідер.");
                err++;
            } else if (groupLeader.containsKey(t.getUniqueId())) {
                Msg.say(p, "&e" + t.getName() + " &cвже в іншій групі.");
                err++;
            } else if (rankOf(t.getUniqueId()) < q.rank) {
                Msg.say(p, "&e" + t.getName() + " &cще зарано для такого завдання (малий ранг).");
                err++;
            } else if (!ok.contains(t)) {
                ok.add(t);
            }
        }
        Await aw = await.get(p.getUniqueId());
        if (err > 0) {
            Msg.say(p, "&7Напиши ніки ще раз (або «відміна»).");
            if (aw != null) aw.at = System.currentTimeMillis();
            return;
        }
        if (ok.isEmpty()) {
            Msg.say(p, "&cТреба від 1 до 3 ніків (або «відміна»).");
            if (aw != null) aw.at = System.currentTimeMillis();
            return;
        }
        if (ok.size() > 3) {
            Msg.say(p, "&cУсього в групі 4, тобто запросити можна не більше 3. Напиши ще раз.");
            if (aw != null) aw.at = System.currentTimeMillis();
            return;
        }
        await.remove(p.getUniqueId());
        StringBuilder names = new StringBuilder();
        for (Player t : ok) {
            if (names.length() > 0) names.append(", ");
            names.append(t.getName());
        }
        createContract(p, q, true, names.toString());
        for (Player t : ok) invite(p, t, q);
    }

    // ================= квести: клік на дошці =================

    /** Повертає true, якщо відкрито інше меню (дошку перемальовувати не треба). */
    boolean questClick(Player p, String id) {
        UUID u = p.getUniqueId();
        PlayerData d = pd(u);
        Quest q = quests.get(id);
        if (q == null) {
            Msg.say(p, "&cТакого завдання вже нема.");
            return false;
        }
        ActiveQuest a = d.active.get(id);
        if (a != null && a.status == 2) {
            Msg.say(p, "Завдання виконано. Віднеси папірець до &e" + npcName() + "&f, він видасть нагороду.");
            return false;
        }
        if (a != null && a.status == 1) {
            if (q.type.equals("item")) {
                Msg.say(p, "Принеси предмети й папірець до &e" + npcName() + "&f.");
            } else {
                Msg.say(p, "&7Ти вже на цьому завданні.");
            }
            return false;
        }
        if (a != null && a.status == 0) {
            givePaper(p, a);
            Msg.say(p, "Тримай папірець ще раз. Віднеси його до &e" + npcName() + "&f.");
            return false;
        }
        if (today().equals(d.done.get(id))) {
            Msg.say(p, "&7Це ти вже зробив сьогодні. Завтра будуть нові.");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return false;
        }
        List<String> dl = daily.get(q.rank);
        if (dl == null || !dl.contains(id)) {
            Msg.say(p, "&cЦе завдання вже зняли з дошки.");
            return false;
        }
        if (d.active.size() >= maxActive()) {
            Msg.say(p, "&cТи не потягнеш більше " + maxActive() + " завдань. Закінчи або скасуй якесь (кнопка «Мої квести»).");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return false;
        }
        if (q.type.equals("kill")) {
            pl.menus.openMode(p, q);
            return true;
        }
        createContract(p, q, false, "");
        return false;
    }

    void abandon(Player p, String id) {
        ActiveQuest a = pd(p.getUniqueId()).active.get(id);
        if (a == null) return;
        if (a.status == 2) {
            Msg.say(p, "Це вже зроблено. Забери нагороду.");
            return;
        }
        cancelQuest(p, id);
        Msg.say(p, "&7Завдання скасовано.");
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
    }

    // ================= NPC =================

    boolean isNpc(Entity e) {
        if (npcs.contains(e.getUniqueId())) return true;
        if (!e.hasMetadata("NPC")) return false;
        String n = org.bukkit.ChatColor.stripColor(e.getName());
        return n != null && n.toLowerCase().contains(npcName().toLowerCase());
    }

    boolean nearNpc(Player p) {
        double r = pl.getConfig().getDouble("npc-radius", 8);
        for (Entity e : p.getNearbyEntities(r, r, r)) {
            if (isNpc(e)) return true;
        }
        return false;
    }

    // ================= дошки =================

    static String key(Block b) {
        return b.getWorld().getName() + ";" + b.getX() + ";" + b.getY() + ";" + b.getZ();
    }

    // ================= перевірка квестів =================

    int checkQuests(org.bukkit.command.CommandSender s) {
        int bad = 0;
        for (Quest q : quests.values()) {
            for (String t : q.targets) {
                boolean ok;
                if (q.type.equals("kill")) {
                    try {
                        EntityType.valueOf(t.toUpperCase());
                        ok = true;
                    } catch (IllegalArgumentException ex) {
                        ok = false;
                    }
                } else {
                    ok = Material.matchMaterial(t) != null;
                }
                if (!ok) {
                    bad++;
                    s.sendMessage("§c" + q.id + ": невідома ціль «" + t + "»");
                }
            }
        }
        return bad;
    }

    // ================= збереження =================

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("daily.date", dailyDate);
        for (Map.Entry<Integer, List<String>> e : daily.entrySet()) y.set("daily.r" + e.getKey(), e.getValue());
        y.set("boards", new ArrayList<>(boards));
        y.set("forms", new ArrayList<>(forms));
        List<String> ns = new ArrayList<>();
        for (UUID u : npcs) ns.add(u.toString());
        y.set("npcs", ns);
        for (Map.Entry<UUID, PlayerData> e : players.entrySet()) {
            String b = "players." + e.getKey();
            PlayerData d = e.getValue();
            y.set(b + ".xp", d.xp);
            y.set(b + ".total", d.total);
            y.set(b + ".rank", d.lastRank);
            y.set(b + ".lic", d.lic);
            y.set(b + ".licDate", d.licDate);
            y.set(b + ".first", d.first);
            y.set(b + ".last", d.last);
            y.set(b + ".licReason", d.licReason);
            y.set(b + ".licBy", d.licBy);
            y.set(b + ".licBlDate", d.licBlDate);
            for (Map.Entry<String, String> x : d.done.entrySet()) y.set(b + ".done." + x.getKey(), x.getValue());
            for (ActiveQuest a : d.active.values()) {
                String c = b + ".active." + a.id;
                y.set(c + ".status", a.status);
                y.set(c + ".count", a.count);
                y.set(c + ".amount", a.amount);
                y.set(c + ".group", a.group);
                y.set(c + ".names", a.names);
                for (Map.Entry<UUID, Integer> k : a.contrib.entrySet()) y.set(c + ".contrib." + k.getKey(), k.getValue());
                List<String> mem = new ArrayList<>();
                for (UUID m : a.members) mem.add(m.toString());
                y.set(c + ".members", mem);
            }
        }
        try {
            y.save(dataFile);
        } catch (IOException ex) {
            pl.getLogger().warning("Не вдалося зберегти data.yml: " + ex.getMessage());
        }
    }

    void load() {
        players.clear();
        groupLeader.clear();
        groupQuest.clear();
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        dailyDate = y.getString("daily.date", "");
        daily.clear();
        for (int r = 1; r <= 7; r++) {
            List<String> l = y.getStringList("daily.r" + r);
            if (!l.isEmpty()) daily.put(r, new ArrayList<>(l));
        }
        boards.clear();
        boards.addAll(y.getStringList("boards"));
        forms.clear();
        forms.addAll(y.getStringList("forms"));
        npcs.clear();
        for (String s : y.getStringList("npcs")) {
            try {
                npcs.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
                // пропускаємо зіпсований запис
            }
        }
        ConfigurationSection ps = y.getConfigurationSection("players");
        if (ps == null) return;
        for (String us : ps.getKeys(false)) {
            UUID u;
            try {
                u = UUID.fromString(us);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            ConfigurationSection c = ps.getConfigurationSection(us);
            if (c == null) continue;
            PlayerData d = new PlayerData();
            d.xp = c.getInt("xp");
            d.total = c.getInt("total");
            d.lastRank = c.getInt("rank", Ranks.idx(d.xp));
            d.lic = c.getString("lic", "none");
            d.licDate = c.getString("licDate", "");
            d.first = c.getString("first", "");
            d.last = c.getString("last", "");
            d.licReason = c.getString("licReason", "");
            d.licBy = c.getString("licBy", "");
            d.licBlDate = c.getString("licBlDate", "");
            ConfigurationSection dn = c.getConfigurationSection("done");
            if (dn != null) for (String k : dn.getKeys(false)) d.done.put(k, dn.getString(k));
            ConfigurationSection ac = c.getConfigurationSection("active");
            if (ac != null) {
                for (String id : ac.getKeys(false)) {
                    ConfigurationSection s = ac.getConfigurationSection(id);
                    if (s == null) continue;
                    ActiveQuest a = new ActiveQuest();
                    a.id = id;
                    a.status = s.getInt("status");
                    a.count = s.getInt("count");
                    a.amount = s.getInt("amount");
                    a.group = s.getBoolean("group");
                    a.names = s.getString("names", "");
                    ConfigurationSection ct = s.getConfigurationSection("contrib");
                    if (ct != null) {
                        for (String k : ct.getKeys(false)) {
                            try {
                                a.contrib.put(UUID.fromString(k), ct.getInt(k));
                            } catch (IllegalArgumentException ignored) {
                                // пропускаємо
                            }
                        }
                    }
                    for (String m : s.getStringList("members")) {
                        try {
                            UUID mu = UUID.fromString(m);
                            a.members.add(mu);
                            groupLeader.put(mu, u);
                            groupQuest.put(mu, id);
                        } catch (IllegalArgumentException ignored) {
                            // пропускаємо
                        }
                    }
                    d.active.put(id, a);
                }
            }
            players.put(u, d);
        }
    }

    Location blockLoc(Block b) { return b.getLocation(); }

    // ================= ліцензія авантюриста =================

    private java.lang.reflect.Method papiMethod;
    private boolean papiTried;

    /** Підставляє PlaceholderAPI (якщо він є). Нерозкриті плейсхолдери дають "". */
    String papi(Player p, String text) {
        if (text == null || text.isEmpty()) return "";
        String out = text;
        if (!papiTried) {
            papiTried = true;
            try {
                if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
                    papiMethod = Class.forName("me.clip.placeholderapi.PlaceholderAPI")
                            .getMethod("setPlaceholders", Player.class, String.class);
                }
            } catch (Exception ex) {
                papiMethod = null;
            }
        }
        if (papiMethod != null) {
            try {
                out = (String) papiMethod.invoke(null, p, text);
            } catch (Exception ex) {
                out = text;
            }
        }
        out = out.trim();
        if (out.contains("%") || out.equalsIgnoreCase("Unknown")) return "";
        return out;
    }

    String liveFirst(Player p) { return papi(p, pl.getConfig().getString("first-name-placeholder", "%rrpnames_firstname%")); }
    String liveLast(Player p) { return papi(p, pl.getConfig().getString("last-name-placeholder", "%rrpnames_lastname%")); }

    /** Раса з плагіна RacesPlugin (через рефлексію). Порожній рядок, якщо раси нема. */
    private String racesPluginRace(Player p) {
        try {
            org.bukkit.plugin.Plugin rp = Bukkit.getPluginManager().getPlugin("RacesPlugin");
            if (rp == null || !rp.isEnabled()) return "";
            Object pdm = rp.getClass().getMethod("getPlayerDataManager").invoke(rp);
            Object data = pdm.getClass().getMethod("getPlayerData", UUID.class).invoke(pdm, p.getUniqueId());
            if (data == null) return "";
            Object race = data.getClass().getMethod("getRace").invoke(data);
            if (race == null) return "";
            String id = (String) race.getClass().getMethod("getId").invoke(race);
            if (id == null || id.equalsIgnoreCase("none")) return "";
            String name = (String) race.getClass().getMethod("getDisplayName").invoke(race);
            if (name == null) return "";
            name = org.bukkit.ChatColor.translateAlternateColorCodes('&', name);
            return org.bukkit.ChatColor.stripColor(name).trim();
        } catch (Exception ex) {
            return "";
        }
    }

    String liveRace(Player p) {
        String r = racesPluginRace(p);
        if (r.isEmpty()) r = papi(p, pl.getConfig().getString("race-placeholder", "%luckperms_meta_race%"));
        return r.isEmpty() ? "не обрано" : r;
    }

    boolean isLicense(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(keyLic, PersistentDataType.STRING);
    }

    boolean hasLicense(Player p) {
        for (ItemStack it : p.getInventory().getContents()) {
            if (isLicense(it)) return true;
        }
        return false;
    }

    void removeLicenses(Player p) {
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length; i++) {
            if (isLicense(c[i])) p.getInventory().setItem(i, null);
        }
    }

    ItemStack buildLicense(Player p) {
        PlayerData d = pd(p.getUniqueId());
        String mat = pl.getConfig().getString("license-material", "BOOK");
        Material m = Material.matchMaterial(mat);
        if (m == null) m = Material.BOOK;
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.item("&6&lЛіцензія авантюриста"));
        int rk = Ranks.idx(d.xp);
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.item("&7Ім'я: &f" + d.first));
        lore.add(Msg.item("&7Прізвище: &f" + d.last));
        lore.add(Msg.item("&7Раса: &f" + liveRace(p)));
        lore.add(Msg.item("&7Ранг: " + Ranks.tag(rk)));
        lore.add(Msg.item("&7Досвід: &b" + d.xp + " XP"));
        lore.add(Msg.item("&7Видано: &f" + d.licDate));
        lore.add(Msg.item(" "));
        lore.add(Msg.item("&8Власник: " + p.getName()));
        meta.lore(lore);
        int cmd = pl.getConfig().getInt("license-model-data", 1001);
        if (cmd > 0) meta.setCustomModelData(cmd);
        meta.getPersistentDataContainer().set(keyLic, PersistentDataType.STRING, p.getUniqueId().toString());
        it.setItemMeta(meta);
        return it;
    }

    /** Видає ліцензію або оновлює ту, що вже є, на тому ж місці. */
    void giveLicense(Player p) {
        PlayerData d = pd(p.getUniqueId());
        String f = liveFirst(p);
        String l = liveLast(p);
        if (!f.isEmpty()) d.first = f;
        if (!l.isEmpty()) d.last = l;
        ItemStack it = buildLicense(p);
        boolean done = false;
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length; i++) {
            if (!isLicense(c[i])) continue;
            if (done) p.getInventory().setItem(i, null);
            else {
                p.getInventory().setItem(i, it);
                done = true;
            }
        }
        if (!done) {
            for (ItemStack left : p.getInventory().addItem(it).values()) {
                p.getWorld().dropItem(p.getLocation(), left);
            }
        }
    }

    /** Діюча ліцензія оновлюється, інакше предмет забирається. */
    void refreshLicense(Player p) {
        if (pd(p.getUniqueId()).lic.equals("active")) giveLicense(p);
        else removeLicenses(p);
    }

    /** Чи може гравець користуватись дошкою. Інакше пояснює чому. */
    boolean licOk(Player p) {
        String st = pd(p.getUniqueId()).lic;
        if (st.equals("active")) return true;
        if (st.equals("blacklist")) Msg.say(p, "&cГільдія відмовляє тобі в завданнях. Звертайся до майстра гри.");
        else if (st.equals("resigned")) Msg.say(p, "&7Ти склав ліцензію. Відновити її можна у " + npcName() + ".");
        else Msg.say(p, "&7Завдання видають лише з ліцензією. Оформи її у " + npcName() + ".");
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
        return false;
    }

    /** Знімає всі активні квести гравця (історію виконаних лишає). */
    void suspend(UUID u, String message) {
        Player online = Bukkit.getPlayer(u);
        PlayerData d = pd(u);
        for (String id : new ArrayList<>(d.active.keySet())) {
            if (online != null) removePaper(online, id);
            cleanQuest(u, id, message);
        }
        UUID leader = groupLeader.remove(u);
        String gq = groupQuest.remove(u);
        if (leader != null && gq != null) {
            ActiveQuest a = pd(leader).active.get(gq);
            if (a != null) a.members.remove(u);
        }
        invites.remove(u);
    }

    /** Оформлення ліцензії. false, якщо нема імені. */
    boolean issueLicense(Player p) {
        PlayerData d = pd(p.getUniqueId());
        String f = liveFirst(p);
        String l = liveLast(p);
        if (f.isEmpty() || l.isEmpty()) return false;
        d.first = f;
        d.last = l;
        d.lic = "active";
        d.licDate = today();
        giveLicense(p);
        return true;
    }

    void resign(Player p) {
        PlayerData d = pd(p.getUniqueId());
        d.lic = "resigned";
        removeLicenses(p);
        suspend(p.getUniqueId(), "&7Лідер склав ліцензію, групове завдання скасовано.");
    }

    void restoreLicense(Player p) {
        pd(p.getUniqueId()).lic = "active";
        giveLicense(p);
    }

    /** Анулювання адміном: чорний список, досвід 0, ранг F. */
    void revoke(UUID u, String reason, String by) {
        PlayerData d = pd(u);
        d.lic = "blacklist";
        d.licReason = reason;
        d.licBy = by;
        d.licBlDate = today();
        d.xp = 0;
        d.lastRank = 1;
        Player p = Bukkit.getPlayer(u);
        if (p != null) removeLicenses(p);
        suspend(u, "&7Лідер втратив ліцензію, групове завдання скасовано.");
        msg(u, "&cТвою ліцензію анульовано. Причина: &f" + reason);
    }
}
