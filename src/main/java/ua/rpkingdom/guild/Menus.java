package ua.rpkingdom.guild;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Меню дошки, «Мої квести» та вибору режиму. */
final class Menus {
    static final class H implements InventoryHolder {
        final String type; // board, my, mode
        int page = 1;
        String quest;
        final Map<Integer, String> slots = new HashMap<>();
        Inventory inv;

        H(String type) { this.type = type; }

        @Override
        public Inventory getInventory() { return inv; }
    }

    private static final int[] QUEST_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};

    private final GuildPlugin pl;
    private final Guild g;
    private final Map<UUID, String> confirm = new HashMap<>();
    private final Map<UUID, Long> confirmAt = new HashMap<>();
    private final Map<UUID, Integer> lastPage = new HashMap<>();

    Menus(GuildPlugin pl) {
        this.pl = pl;
        this.g = pl.guild;
    }

    private static ItemStack make(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.item(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(Msg.item(s));
        meta.lore(l);
        it.setItemMeta(meta);
        return it;
    }

    private static void fill(Inventory inv, Material m) {
        ItemStack pane = make(m, " ");
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pane);
    }

    // ================= дошка =================

    void openBoard(Player p, int page) {
        UUID u = p.getUniqueId();
        g.rotate(false);
        g.checkRank(p, false);
        int rk = g.rankOf(u);
        if (page > rk) page = rk;
        if (page < 1) page = 1;
        lastPage.put(u, page);
        PlayerData d = g.pd(u);

        H h = new H("board");
        h.page = page;
        Inventory inv = Bukkit.createInventory(h, 54, Msg.chat("&6Квести Гільдії"));
        h.inv = inv;
        fill(inv, Material.BLACK_STAINED_GLASS_PANE);
        ItemStack gray = make(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int row = 1; row <= 4; row++) {
            for (int c = 1; c <= 7; c++) inv.setItem(row * 9 + c, gray);
        }

        // ранг і досвід
        int xp = d.xp;
        double frac = 1;
        String xpLine;
        if (rk < 7) {
            int min = Ranks.min(rk);
            int nx = Ranks.min(rk + 1);
            frac = (xp - min) / (double) (nx - min);
            xpLine = "&7Досвід: &b" + xp + " &8/ &b" + nx + " XP";
        } else {
            xpLine = "&7Досвід: &b" + xp + " XP &8(максимальний ранг)";
        }
        int filled = Math.max(0, Math.min(20, (int) Math.floor(frac * 20)));
        StringBuilder bar = new StringBuilder();
        for (int i = 1; i <= 20; i++) bar.append(i <= filled ? "&a▌" : "&8▌");
        inv.setItem(4, make(Material.BOOK, "&6&lРанг авантюриста", "&7Ранг: " + Ranks.tag(rk), xpLine, bar.toString(),
                "&7Виконано завдань: &f" + d.total));

        int mins = g.minutesLeft();
        inv.setItem(9, make(Material.CLOCK, "&e&lЩоденні квести", "&7Нові квести щодня о 00:00",
                "&7До оновлення: &f" + (mins / 60) + " год " + (mins % 60) + " хв"));
        inv.setItem(27, make(Material.COMPASS, "&6&lМої квести",
                "&7Активних квестів: &f" + d.active.size() + "&7/&f" + g.maxActive(), " ",
                "&7Тут можна переглянути, забрати", "&7нагороду або скасувати взяті квести.",
                "&7Вони не зникають після оновлення.", "&e▶ Натисніть, щоб відкрити"));

        List<String> ids = g.daily.getOrDefault(page, new ArrayList<>());
        int n = 0;
        for (String id : ids) {
            if (n >= QUEST_SLOTS.length) break;
            Quest q = g.quests.get(id);
            if (q == null) continue;
            int slot = QUEST_SLOTS[n++];
            inv.setItem(slot, render(p, q, false));
            h.slots.put(slot, id);
        }

        for (int i = 1; i <= 7; i++) {
            ItemStack t;
            if (i > rk) {
                t = make(Material.BARRIER, "&c&lРанг " + Ranks.letter(i) + " &8(заблоковано)",
                        "&7Потрібно: &b" + Ranks.min(i) + " XP", "&7Ваш досвід: &b" + xp + " XP");
            } else {
                Material m;
                switch (i) {
                    case 1: m = Material.LIGHT_GRAY_CONCRETE; break;
                    case 2: m = Material.LIME_CONCRETE; break;
                    case 3: m = Material.LIGHT_BLUE_CONCRETE; break;
                    case 4: m = Material.YELLOW_CONCRETE; break;
                    case 5: m = Material.ORANGE_CONCRETE; break;
                    case 6: m = Material.RED_CONCRETE; break;
                    default: m = Material.BLACK_CONCRETE; break;
                }
                if (i == page) t = make(m, "&a▶ Квести рангу " + Ranks.tag(i), "&7Ця сторінка відкрита");
                else t = make(m, "&fКвести рангу " + Ranks.tag(i), "&e▶ Натисніть, щоб відкрити");
            }
            inv.setItem(44 + i, t);
        }
        inv.setItem(53, make(Material.BARRIER, "&c&lВИХІД", "&7Натисніть, щоб закрити дошку"));
        p.openInventory(inv);
    }

    private Material icon(Quest q) {
        switch (q.type) {
            case "kill": return Material.SKELETON_SKULL;
            case "mine": return Material.COAL;
            default: return Material.CHEST;
        }
    }

    ItemStack render(Player p, Quest q, boolean mine) {
        UUID u = p.getUniqueId();
        PlayerData d = g.pd(u);
        ActiveQuest a = d.active.get(q.id);
        int amt = a != null ? a.amount : q.amount;
        String tl = g.typeLine(q);
        String goal = g.goalLine(q, amt);
        String reward = "&7Нагорода: " + Currency.fmtCoins(g.money(q)) + "&f, &b" + g.xp(q) + " XP";
        boolean conf = mine && q.id.equals(confirm.get(u)) && System.currentTimeMillis() - confirmAt.getOrDefault(u, 0L) < 5000;
        String cancelLine = conf ? "&c&lНатисніть ще раз, щоб СКАСУВАТИ!" : "&c▶ Натисніть, щоб скасувати квест";
        String ml = a != null && a.group ? "&7Режим: &6З групою" : "&7Режим: &aСам";

        if (a != null && a.status == 2) {
            return make(Material.EMERALD, "&a✔ " + q.name, tl, goal, reward, " ", "&a&lВИКОНАНО!",
                    "&eВіднеси папірець до " + g.npcName());
        }
        if (a != null && a.status == 0) {
            return make(Material.PAPER, "&e⌛ " + q.name, tl, goal, reward, ml, " ",
                    "&eОчікує підтвердження у " + g.npcName(),
                    mine ? cancelLine : "&8Клік - отримати папірець знову");
        }
        if (a != null && a.status == 1) {
            List<String> l = new ArrayList<>(List.of(tl, goal, reward, ml, " "));
            if (q.type.equals("item")) {
                Material m = g.itemMaterial(q);
                int have = m == null ? 0 : g.countItems(p, m);
                l.add("&7У вас: &f" + have + " &7/ &f" + amt);
                l.add("&8Предмети здаються до " + g.npcName());
            } else {
                l.add("&7Прогрес: &c" + a.count + " &f/ &f" + amt);
            }
            if (mine) l.add(cancelLine);
            return make(icon(q), "&6▶ " + q.name, l.toArray(new String[0]));
        }
        if (g.today().equals(d.done.get(q.id))) {
            return make(Material.GRAY_DYE, "&8✔ " + q.name, "&7Виконано сьогодні", "&8Знову буде доступно після оновлення");
        }
        String last = d.active.size() >= g.maxActive()
                ? "&cЛіміт активних квестів: " + g.maxActive() : "&a▶ Натисніть, щоб взяти квест";
        return make(icon(q), "&e" + q.name, tl, goal, reward, " ",
                q.type.equals("kill") ? "&7Можна взяти сам або з групою" : " ", last);
    }

    // ================= Мої квести =================

    void openMy(Player p) {
        UUID u = p.getUniqueId();
        PlayerData d = g.pd(u);
        H h = new H("my");
        Inventory inv = Bukkit.createInventory(h, 27, Msg.chat("&6Мої квести"));
        h.inv = inv;
        fill(inv, Material.BLACK_STAINED_GLASS_PANE);
        ItemStack gray = make(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 1; i <= 7; i++) inv.setItem(9 + i, gray);
        inv.setItem(4, make(Material.PAPER, "&6&lМої квести &7(&f" + d.active.size() + "&7/&f" + g.maxActive() + "&7)",
                "&7Клік по квесту (очікує / виконується) -", "&7скасувати (потрібне підтвердження).",
                "&7Виконане здається трактирнику з папірцем."));
        int n = 0;
        for (ActiveQuest a : d.active.values()) {
            Quest q = g.quests.get(a.id);
            if (q == null || n >= 7) continue;
            int slot = 10 + n++;
            inv.setItem(slot, render(p, q, true));
            h.slots.put(slot, a.id);
        }
        if (n == 0) {
            inv.setItem(13, make(Material.BARRIER, "&7У вас немає активних квестів", "&7Візьміть квест на дошці гільдії."));
        }
        inv.setItem(22, make(Material.ARROW, "&e◀ Назад до дошки квестів"));
        p.openInventory(inv);
    }

    // ================= вибір режиму =================

    void openMode(Player p, Quest q) {
        H h = new H("mode");
        h.quest = q.id;
        Inventory inv = Bukkit.createInventory(h, 27, Msg.chat("&6Режим завдання"));
        h.inv = inv;
        fill(inv, Material.BLACK_STAINED_GLASS_PANE);
        inv.setItem(11, make(Material.EMERALD, "&a&lСам", "&7Виконувати завдання самостійно.",
                "&7Ціль: &f" + q.amount + " шт.", "&7Нагорода: " + Currency.fmtCoins(g.money(q)) + "&f, &b" + g.xp(q) + " XP"));
        inv.setItem(15, make(Material.DIAMOND, "&6&lЗ групою", "&7Група від 2 до 4 гравців", "&7(ви + до 3 запрошених).",
                "&7Ціль більша: &f" + q.amount + " &7* " + g.groupFactor() + " * кількість людей.",
                "&7Нагорода кожному учаснику: " + Currency.fmtCoins(g.money(q)) + "&f, &b" + g.xp(q) + " XP", "&7Прогрес спільний."));
        inv.setItem(22, make(Material.ARROW, "&e◀ Назад до дошки квестів"));
        p.openInventory(inv);
    }

    // ================= форма ліцензії =================

    void openForm(Player p) {
        PlayerData d = g.pd(p.getUniqueId());
        H h = new H("form");
        Inventory inv = Bukkit.createInventory(h, 27, Msg.chat("&6Форма авантюриста"));
        h.inv = inv;
        fill(inv, Material.BLACK_STAINED_GLASS_PANE);
        String f = g.liveFirst(p);
        String l = g.liveLast(p);
        boolean ok = !f.isEmpty() && !l.isEmpty();
        String notSet = "&cне вказано";
        int xp = d.xp;
        inv.setItem(13, make(Material.WRITABLE_BOOK, "&6&lФорма авантюриста",
                "&7Ім'я: &f" + (f.isEmpty() ? notSet : f),
                "&7Прізвище: &f" + (l.isEmpty() ? notSet : l),
                "&7Раса: &f" + g.liveRace(p),
                "&7Ранг: " + Ranks.tag(Ranks.idx(xp)),
                "&7Досвід: &b" + xp + " XP",
                "&7Дата видачі: &f" + g.today(),
                "&7Власник: &f" + p.getName(),
                " ",
                ok ? "&7Перевір дані й підтверди." : "&cСпершу вкажи ім'я й прізвище (при вході або у майстра гри)."));
        inv.setItem(20, make(Material.EMERALD_BLOCK, "&a&lПідтвердити", "&7Оформити ліцензію авантюриста"));
        inv.setItem(24, make(Material.REDSTONE_BLOCK, "&c&lВідмовитись", "&7Закрити форму"));
        p.openInventory(inv);
    }

    private void clickForm(Player p, int s) {
        if (s == 24) {
            p.closeInventory();
            return;
        }
        if (s != 20) return;
        String st = g.pd(p.getUniqueId()).lic;
        if (!st.equals("none")) {
            p.closeInventory();
            Msg.say(p, "&7Форма тобі вже не потрібна.");
            return;
        }
        if (!g.issueLicense(p)) {
            Msg.say(p, "&cНе вказано ім'я й прізвище. Без них ліцензію не оформити.");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        p.closeInventory();
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        pl.dialog.say(p, "Готово. Тепер ти авантюрист. Завдання бери на дошці.");
    }

    // ================= кліки =================

    void click(InventoryClickEvent e, H h) {
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || e.getClickedInventory().getHolder() != h) return;
        int s = e.getSlot();
        UUID u = p.getUniqueId();
        switch (h.type) {
            case "mode": clickMode(p, h, s); break;
            case "form": clickForm(p, s); break;
            case "exch":
            case "exnom":
            case "exout": pl.currency.click(e, h, p); break;
            case "my": clickMy(p, h, s); break;
            default: clickBoard(p, h, s); break;
        }
    }

    private void click(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
    }

    private void clickMode(Player p, H h, int s) {
        Quest q = g.quests.get(h.quest);
        if (q == null) return;
        if (s == 22) {
            click(p);
            Bukkit.getScheduler().runTask(pl, () -> openBoard(p, lastPage.getOrDefault(p.getUniqueId(), 1)));
        } else if (s == 11) {
            p.closeInventory();
            g.createContract(p, q, false, "");
        } else if (s == 15) {
            p.closeInventory();
            Await aw = new Await();
            aw.quest = q.id;
            g.await.put(p.getUniqueId(), aw);
            Msg.say(p, "Напиши в чат ніки напарників через кому, від 1 до 3. Наприклад: &eNick1, Nick2");
            Msg.say(p, "&7Передумав - напиши &eвідміна");
        }
    }

    private void clickMy(Player p, H h, int s) {
        UUID u = p.getUniqueId();
        if (s == 22) {
            click(p);
            Bukkit.getScheduler().runTask(pl, () -> openBoard(p, lastPage.getOrDefault(u, 1)));
            return;
        }
        String id = h.slots.get(s);
        if (id == null) return;
        ActiveQuest a = g.pd(u).active.get(id);
        if (a == null) return;
        if (a.status == 2) {
            g.questClick(p, id);
        } else if (id.equals(confirm.get(u)) && System.currentTimeMillis() - confirmAt.getOrDefault(u, 0L) < 5000) {
            confirm.remove(u);
            g.abandon(p, id);
        } else {
            confirm.put(u, id);
            confirmAt.put(u, System.currentTimeMillis());
            click(p);
            Bukkit.getScheduler().runTaskLater(pl, () -> {
                if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() instanceof H hh && hh.type.equals("my")) {
                    openMy(p);
                }
            }, 102L);
        }
        Bukkit.getScheduler().runTask(pl, () -> openMy(p));
    }

    private void clickBoard(Player p, H h, int s) {
        UUID u = p.getUniqueId();
        if (s == 53) {
            p.closeInventory();
            return;
        }
        if (s == 27) {
            confirm.remove(u);
            click(p);
            Bukkit.getScheduler().runTask(pl, () -> openMy(p));
            return;
        }
        if (s >= 45 && s <= 51) {
            int pg = s - 44;
            if (pg > g.rankOf(u)) {
                Msg.say(p, "&cЦя сторінка ще закрита. Потрібен ранг " + Ranks.tag(pg) + "&c.");
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                return;
            }
            if (pg == h.page) return;
            click(p);
            Bukkit.getScheduler().runTask(pl, () -> openBoard(p, pg));
            return;
        }
        String id = h.slots.get(s);
        if (id == null) return;
        boolean other = g.questClick(p, id);
        if (!other) Bukkit.getScheduler().runTask(pl, () -> openBoard(p, h.page));
    }
}
