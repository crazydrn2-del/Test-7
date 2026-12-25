package ua.rpkingdom.guild;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;

/** Фізичні крони (мідна, срібна, золота), Обмінник, зв'язок з Vault і KingdomsX. */
final class Currency implements Listener {
    enum Coin {
        COPPER("copper", "COPPER_INGOT", "&6Мідна крона", 1L, 2001),
        SILVER("silver", "IRON_NUGGET", "&fСрібна крона", 100L, 2002),
        GOLD("gold", "GOLD_NUGGET", "&eЗолота крона", 10000L, 2003);

        final String key;
        final String defMat;
        final String defName;
        final long value;
        final int defModel;

        Coin(String key, String defMat, String defName, long value, int defModel) {
            this.key = key;
            this.defMat = defMat;
            this.defName = defName;
            this.value = value;
            this.defModel = defModel;
        }
    }

    private final GuildPlugin pl;
    private final NamespacedKey coinKey;
    private final NamespacedKey pouchKey;
    private final NamespacedKey pcKey;
    private final NamespacedKey psKey;
    private final NamespacedKey pgKey;

    private Object econ;
    private Method mBal;
    private Method mWithdraw;
    private Method mDeposit;
    private Method mOk;

    Currency(GuildPlugin pl) {
        this.pl = pl;
        this.coinKey = new NamespacedKey(pl, "coin");
        this.pouchKey = new NamespacedKey(pl, "pouch");
        this.pcKey = new NamespacedKey(pl, "pouch_c");
        this.psKey = new NamespacedKey(pl, "pouch_s");
        this.pgKey = new NamespacedKey(pl, "pouch_g");
    }

    // ================= предмети =================

    ItemStack make(Coin c, int amount) {
        String path = "coins." + c.key + ".";
        Material m = Material.matchMaterial(pl.getConfig().getString(path + "material", c.defMat));
        if (m == null) m = Material.matchMaterial(c.defMat);
        ItemStack it = new ItemStack(m, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.item(pl.getConfig().getString(path + "name", c.defName)));
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.item("&7Монета королівств."));
        lore.add(Msg.item("&8Вартість: &7" + fmt(c.value) + " &8мідних"));
        meta.lore(lore);
        int cmd = pl.getConfig().getInt(path + "model-data", c.defModel);
        if (cmd > 0) meta.setCustomModelData(cmd);
        meta.getPersistentDataContainer().set(coinKey, PersistentDataType.STRING, c.key);
        it.setItemMeta(meta);
        return it;
    }

    Coin of(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        String k = it.getItemMeta().getPersistentDataContainer().get(coinKey, PersistentDataType.STRING);
        if (k == null) return null;
        for (Coin c : Coin.values()) if (c.key.equals(k)) return c;
        return null;
    }

    long count(Player p, Coin c) {
        long n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && of(it) == c) n += it.getAmount();
        }
        return n;
    }

    /** Забирає n монет. Перед цим треба перевірити count(). */
    void take(Player p, Coin c, long n) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] cont = inv.getStorageContents();
        for (int i = 0; i < cont.length && n > 0; i++) {
            ItemStack it = cont[i];
            if (it == null || of(it) != c) continue;
            long t = Math.min(n, it.getAmount());
            if (t >= it.getAmount()) cont[i] = null;
            else it.setAmount(it.getAmount() - (int) t);
            n -= t;
        }
        inv.setStorageContents(cont);
    }

    /** Скільки монет ще влізе в інвентар. */
    long room(Player p, Coin c) {
        long r = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it == null || it.getType() == Material.AIR) r += 64;
            else if (of(it) == c) r += 64 - it.getAmount();
        }
        return r;
    }

    void give(Player p, Coin c, long n) {
        while (n > 0) {
            int part = (int) Math.min(64, n);
            n -= part;
            var left = p.getInventory().addItem(make(c, part));
            for (ItemStack rest : left.values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), rest);
            }
        }
    }

    long total(Player p) {
        long t = 0;
        for (Coin c : Coin.values()) t += count(p, c) * c.value;
        return t;
    }

    static String fmt(long v) {
        return String.format(Locale.US, "%,d", v).replace(',', ' ');
    }

    /** Сума в мідних кронах -> текст "1 зол., 20 срібл., 5 мідн." з кольорами. */
    static String fmtCoins(long v) {
        long g = v / 10000;
        long s = (v % 10000) / 100;
        long c = v % 100;
        List<String> parts = new ArrayList<>();
        if (g > 0) parts.add("&e" + g + " зол.");
        if (s > 0) parts.add("&f" + s + " срібл.");
        if (c > 0 || parts.isEmpty()) parts.add("&6" + c + " мідн.");
        return String.join("&7, ", parts);
    }

    /** Видає суму фізичними кронами (золоті, срібні, мідні). Зайве падає під ноги. */
    void pay(Player p, long v) {
        give(p, Coin.GOLD, v / 10000);
        give(p, Coin.SILVER, (v % 10000) / 100);
        give(p, Coin.COPPER, v % 100);
    }

    /** Чи влізе в інвентар g золотих, s срібних і c мідних монет. */
    boolean canFit(Player p, long g, long s, long c) {
        long empty = 0;
        long[] part = new long[3];
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it == null || it.getType() == Material.AIR) {
                empty++;
                continue;
            }
            Coin k = of(it);
            if (k != null) part[k.ordinal()] += 64 - it.getAmount();
        }
        long[] need = {c, s, g};
        long stacks = 0;
        for (int i = 0; i < 3; i++) {
            long rest = Math.max(0, need[i] - part[i]);
            stacks += (rest + 63) / 64;
        }
        return stacks <= empty;
    }

    boolean isPouch(ItemStack it) {
        return it != null && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(pouchKey, PersistentDataType.STRING);
    }

    /** Монета або мішечок: такі предмети не беруть участі в крафті. */
    boolean isCurrencyItem(ItemStack it) {
        return of(it) != null || isPouch(it);
    }

    // ================= Vault =================

    private boolean econReady() {
        if (econ != null) return true;
        try {
            if (!Bukkit.getPluginManager().isPluginEnabled("Vault")) return false;
            Class<?> c = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(c);
            if (rsp == null) return false;
            Class<?> resp = Class.forName("net.milkbowl.vault.economy.EconomyResponse");
            mBal = c.getMethod("getBalance", OfflinePlayer.class);
            mWithdraw = c.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
            mDeposit = c.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            mOk = resp.getMethod("transactionSuccess");
            econ = rsp.getProvider();
            return true;
        } catch (Exception ex) {
            pl.getLogger().warning("Vault: " + ex);
            return false;
        }
    }

    boolean hasEconomy() {
        return econReady();
    }

    double balance(Player p) {
        if (!econReady()) return 0;
        try {
            return (Double) mBal.invoke(econ, p);
        } catch (Exception ex) {
            return 0;
        }
    }

    boolean withdraw(Player p, double a) {
        if (!econReady()) return false;
        try {
            Object r = mWithdraw.invoke(econ, p, a);
            return (Boolean) mOk.invoke(r);
        } catch (Exception ex) {
            return false;
        }
    }

    boolean deposit(Player p, double a) {
        if (!econReady()) return false;
        try {
            Object r = mDeposit.invoke(econ, p, a);
            return (Boolean) mOk.invoke(r);
        } catch (Exception ex) {
            return false;
        }
    }

    // ================= королівство =================

    /** Назва королівства гравця без кольорів, або порожній рядок. */
    String kingdom(Player p) {
        String raw = pl.guild.papi(p, pl.getConfig().getString("kingdom-placeholder", "%kingdoms_kingdom_name%"));
        raw = org.bukkit.ChatColor.stripColor(org.bukkit.ChatColor.translateAlternateColorCodes('&', raw)).trim();
        if (raw.isEmpty()) return "";
        for (String n : pl.getConfig().getStringList("kingdom-none-values")) {
            if (raw.equalsIgnoreCase(n)) return "";
        }
        return raw;
    }

    // ================= Обмінник (NPC) =================

    String npcName() {
        return pl.getConfig().getString("exchange-npc-name", "Обмінник");
    }

    boolean isExchanger(Entity e) {
        if (!e.hasMetadata("NPC")) return false;
        String n = org.bukkit.ChatColor.stripColor(e.getName());
        return n != null && n.toLowerCase().contains(npcName().toLowerCase());
    }

    boolean nearExchanger(Player p) {
        double r = pl.getConfig().getDouble("npc-radius", 8);
        for (Entity e : p.getNearbyEntities(r, r, r)) {
            if (isExchanger(e)) return true;
        }
        return false;
    }

    // ================= меню =================

    private static ItemStack icon(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.item(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(Msg.item(s));
        meta.lore(l);
        it.setItemMeta(meta);
        return it;
    }

    private Inventory create(String type, String title) {
        Menus.H h = new Menus.H(type);
        Inventory inv = Bukkit.createInventory(h, 27, Msg.chat(title));
        h.inv = inv;
        ItemStack pane = icon(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) inv.setItem(i, pane);
        return inv;
    }

    private String wallet(Player p) {
        return "&7У тебе: &6" + fmt(count(p, Coin.COPPER)) + " &7мідних, &f" + fmt(count(p, Coin.SILVER))
                + " &7срібних, &e" + fmt(count(p, Coin.GOLD)) + " &7золотих";
    }

    void open(Player p) {
        Inventory inv = create("exch", "&6Обмінник");
        inv.setItem(4, icon(Material.GOLD_NUGGET, "&6&lТвій рахунок", "&7На рахунку: &a₭" + fmt((long) balance(p)),
                wallet(p)));
        inv.setItem(10, icon(Material.EMERALD, "&a&lФізичні крони на рахунок",
                "&7Усі крони з інвентаря стають віртуальними.", "&7Мідна = 1, срібна = 100, золота = 10 000.",
                "&7Зараз у сумці: &a₭" + fmt(total(p))));
        inv.setItem(12, icon(Material.CHEST, "&a&lРахунок у фізичні крони",
                "&7Знімаєш віртуальні крони готівкою.", "&7Золоті, срібні й мідні видаються самі."));
        inv.setItem(14, icon(Material.RAW_COPPER, "&e&lОбмін номіналів",
                "&7100 мідних = 1 срібна,", "&7100 срібних = 1 золота."));
        inv.setItem(22, icon(Material.BARRIER, "&c&lЗакрити"));
        p.openInventory(inv);
    }

    private static final long[] OUT_AMOUNTS = {100, 1000, 10000, 100000};

    private void openOut(Player p) {
        Inventory inv = create("exout", "&6Рахунок у готівку");
        long bal = (long) balance(p);
        inv.setItem(4, icon(Material.GOLD_NUGGET, "&6&lТвій рахунок", "&7На рахунку: &a₭" + fmt(bal),
                "&8Іншу суму: &7/exchange out <сума>"));
        int[] slots = {10, 12, 14, 16};
        for (int i = 0; i < OUT_AMOUNTS.length; i++) {
            long a = OUT_AMOUNTS[i];
            boolean ok = bal >= a;
            inv.setItem(slots[i], icon(ok ? Material.LIME_DYE : Material.GRAY_DYE, "&a₭" + fmt(a),
                    "&7Отримаєш: " + fmtCoins(a), ok ? "&8Клік: зняти готівкою." : "&cНе вистачає крон на рахунку."));
        }
        inv.setItem(22, icon(Material.ARROW, "&7Назад"));
        p.openInventory(inv);
    }

    private void openNom(Player p) {
        Inventory inv = create("exnom", "&6Обмін номіналів");
        long up1 = count(p, Coin.COPPER) / 100;
        long up2 = count(p, Coin.SILVER) / 100;
        inv.setItem(4, icon(Material.PAPER, "&6&lОбмін номіналів", wallet(p)));
        inv.setItem(10, icon(Material.COPPER_INGOT, "&6Мідні → срібні", "&7100 мідних = 1 срібна.",
                "&7Зараз можна отримати: &f" + up1 + " &7срібних.", "&8Клік: обміняти всі."));
        inv.setItem(12, icon(Material.IRON_INGOT, "&fСрібні → золоті", "&7100 срібних = 1 золота.",
                "&7Зараз можна отримати: &e" + up2 + " &7золотих.", "&8Клік: обміняти всі."));
        inv.setItem(14, icon(Material.IRON_NUGGET, "&fЗолота → срібні", "&71 золота = 100 срібних.",
                "&8Клік: розміняти 1 золоту."));
        inv.setItem(16, icon(Material.COPPER_INGOT, "&6Срібна → мідні", "&71 срібна = 100 мідних.",
                "&8Клік: розміняти 1 срібну."));
        inv.setItem(22, icon(Material.ARROW, "&7Назад"));
        p.openInventory(inv);
    }

    void click(InventoryClickEvent e, Menus.H h, Player p) {
        int s = e.getSlot();
        if (e.getClick() == ClickType.DOUBLE_CLICK) return;
        if (pl.debounce(p.getUniqueId())) return;
        if (!(nearExchanger(p) || p.hasPermission("rpguild.admin"))) {
            p.closeInventory();
            Msg.say(p, "&7Підійди ближче до " + npcName() + ".");
            return;
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1f);
        switch (h.type) {
            case "exch":
                if (s == 10) toVirtual(p);
                else if (s == 12) later(() -> openOut(p));
                else if (s == 14) later(() -> openNom(p));
                else if (s == 22) p.closeInventory();
                break;
            case "exout":
                if (s == 10 || s == 12 || s == 14 || s == 16) {
                    if (payOut(p, OUT_AMOUNTS[(s - 10) / 2])) later(() -> openOut(p));
                } else if (s == 22) later(() -> open(p));
                break;
            case "exnom":
                if (s == 10) up(p, Coin.COPPER, Coin.SILVER);
                else if (s == 12) up(p, Coin.SILVER, Coin.GOLD);
                else if (s == 14) down(p, Coin.GOLD, Coin.SILVER);
                else if (s == 16) down(p, Coin.SILVER, Coin.COPPER);
                else if (s == 22) later(() -> open(p));
                break;
            default:
                break;
        }
    }

    private void later(Runnable r) {
        Bukkit.getScheduler().runTask(pl, r);
    }

    // ================= обміни =================

    /** Знімає суму з віртуального рахунку й видає фізичними кронами. */
    boolean payOut(Player p, long amount) {
        if (!hasEconomy()) {
            Msg.say(p, "&cЕкономіка (Vault) недоступна. Звернись до адміністрації.");
            return false;
        }
        if (amount <= 0) {
            Msg.say(p, "&7Вкажи суму більше нуля.");
            return false;
        }
        if (balance(p) < amount) {
            Msg.say(p, "&cНа рахунку не вистачає крон.");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return false;
        }
        long g = amount / 10000;
        long s = (amount % 10000) / 100;
        long c = amount % 100;
        if (!canFit(p, g, s, c)) {
            Msg.say(p, "&cУ сумці замало місця для такої кількості монет.");
            return false;
        }
        if (!withdraw(p, amount)) {
            Msg.say(p, "&cНе вдалося зняти гроші з рахунку.");
            return false;
        }
        pay(p, amount);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        Msg.say(p, "&aЗнято &6₭" + fmt(amount) + "&a: " + fmtCoins(amount) + "&a.");
        return true;
    }

    private void toVirtual(Player p) {
        if (!hasEconomy()) {
            Msg.say(p, "&cЕкономіка (Vault) недоступна. Звернись до адміністрації.");
            return;
        }
        long t = total(p);
        if (t <= 0) {
            Msg.say(p, "&7У тебе немає фізичних крон.");
            return;
        }
        long cu = count(p, Coin.COPPER);
        long si = count(p, Coin.SILVER);
        long go = count(p, Coin.GOLD);
        if (!deposit(p, t)) {
            Msg.say(p, "&cНе вдалося нарахувати гроші. Крони залишились у тебе.");
            return;
        }
        take(p, Coin.COPPER, cu);
        take(p, Coin.SILVER, si);
        take(p, Coin.GOLD, go);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        Msg.say(p, "&aНа рахунок зараховано &6₭" + fmt(t) + "&a.");
        later(() -> open(p));
    }

    private void up(Player p, Coin from, Coin to) {
        long n = count(p, from) / 100;
        if (n <= 0) {
            Msg.say(p, "&7Потрібно щонайменше 100 монет.");
            return;
        }
        take(p, from, n * 100);
        give(p, to, n);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        Msg.say(p, "&aОбміняно: &f" + fmt(n * 100) + " &aна &f" + fmt(n) + "&a.");
        later(() -> openNom(p));
    }

    private void down(Player p, Coin from, Coin to) {
        if (count(p, from) < 1) {
            Msg.say(p, "&7У тебе немає такої монети.");
            return;
        }
        take(p, from, 1);
        if (room(p, to) < 100) {
            give(p, from, 1);
            Msg.say(p, "&cУ сумці замало місця (потрібно на 100 монет).");
            return;
        }
        give(p, to, 100);
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        Msg.say(p, "&aРозміняно 1 монету на 100.");
        later(() -> openNom(p));
    }

    // ================= мішечок =================

    static final class PouchHolder implements InventoryHolder {
        final String id;
        Inventory inv;

        PouchHolder(String id) { this.id = id; }

        @Override
        public Inventory getInventory() { return inv; }
    }

    private int pouchRows() {
        return Math.max(1, Math.min(6, pl.getConfig().getInt("pouch-rows", 2)));
    }

    ItemStack makePouch() {
        Material m = Material.matchMaterial(pl.getConfig().getString("pouch-material", "RABBIT_HIDE"));
        if (m == null || m == Material.BUNDLE) m = Material.RABBIT_HIDE;
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Msg.item(pl.getConfig().getString("pouch-name", "&6Мішечок для крон")));
        int cmd = pl.getConfig().getInt("pouch-model-data", 2010);
        if (cmd > 0) meta.setCustomModelData(cmd);
        meta.getPersistentDataContainer().set(pouchKey, PersistentDataType.STRING, UUID.randomUUID().toString());
        it.setItemMeta(meta);
        writePouch(it, new long[] {0, 0, 0});
        return it;
    }

    private long[] pouchContents(ItemStack it) {
        var pdc = it.getItemMeta().getPersistentDataContainer();
        Long c = pdc.get(pcKey, PersistentDataType.LONG);
        Long s = pdc.get(psKey, PersistentDataType.LONG);
        Long g = pdc.get(pgKey, PersistentDataType.LONG);
        return new long[] {c == null ? 0 : c, s == null ? 0 : s, g == null ? 0 : g};
    }

    private void writePouch(ItemStack it, long[] n) {
        ItemMeta meta = it.getItemMeta();
        var pdc = meta.getPersistentDataContainer();
        pdc.set(pcKey, PersistentDataType.LONG, n[0]);
        pdc.set(psKey, PersistentDataType.LONG, n[1]);
        pdc.set(pgKey, PersistentDataType.LONG, n[2]);
        long value = n[0] + n[1] * 100 + n[2] * 10000;
        List<Component> lore = new ArrayList<>();
        lore.add(Msg.item("&7Тут можна носити крони."));
        lore.add(Msg.item("&7Вміст: " + (value == 0 ? "&8порожньо" : fmtCoins(value))));
        lore.add(Msg.item("&8ПКМ: відкрити."));
        meta.lore(lore);
        it.setItemMeta(meta);
    }

    private String pouchId(ItemStack it) {
        return it.getItemMeta().getPersistentDataContainer().get(pouchKey, PersistentDataType.STRING);
    }

    private ItemStack findPouch(Player p, String id) {
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (isPouch(it) && id.equals(pouchId(it))) return it;
        }
        ItemStack off = p.getInventory().getItemInOffHand();
        if (isPouch(off) && id.equals(pouchId(off))) return off;
        return null;
    }

    private void openPouch(Player p, ItemStack pouch) {
        String id = pouchId(pouch);
        long[] n = pouchContents(pouch);
        PouchHolder h = new PouchHolder(id);
        int size = pouchRows() * 9;
        Inventory inv = Bukkit.createInventory(h, size, Msg.chat("&6Мішечок для крон"));
        h.inv = inv;
        // порядок: золоті, срібні, мідні
        long[] rest = {n[2], n[1], n[0]};
        Coin[] order = {Coin.GOLD, Coin.SILVER, Coin.COPPER};
        int slot = 0;
        for (int i = 0; i < 3; i++) {
            while (rest[i] > 0) {
                int part = (int) Math.min(64, rest[i]);
                rest[i] -= part;
                if (slot < size) inv.setItem(slot++, make(order[i], part));
                else give(p, order[i], part); // якщо розмір зменшили в конфігу
            }
        }
        // поки відкрито, у самому мішечку нічого не лежить (захист від дублювання при збої)
        writePouch(pouch, new long[] {0, 0, 0});
        p.openInventory(inv);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1f, 1f);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPouchUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack it = p.getInventory().getItemInMainHand();
        if (!isPouch(it)) return;
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null
                && e.getClickedBlock().getType().isInteractable() && !p.isSneaking()) return;
        e.setCancelled(true);
        if (pl.debounce(p.getUniqueId())) return;
        openPouch(p, it);
    }

    @EventHandler
    public void onPouchClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof PouchHolder h)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        long[] n = {0, 0, 0};
        Inventory top = e.getInventory();
        for (int i = 0; i < top.getSize(); i++) {
            ItemStack it = top.getItem(i);
            if (it == null) continue;
            Coin c = of(it);
            if (c == null) {
                p.getInventory().addItem(it).values().forEach(r -> p.getWorld().dropItemNaturally(p.getLocation(), r));
            } else {
                n[c.ordinal()] += it.getAmount();
            }
            top.setItem(i, null);
        }
        ItemStack pouch = findPouch(p, h.id);
        if (pouch == null) {
            // мішечка вже нема в інвентарі: повертаємо монети готівкою
            give(p, Coin.GOLD, n[2]);
            give(p, Coin.SILVER, n[1]);
            give(p, Coin.COPPER, n[0]);
            return;
        }
        writePouch(pouch, n);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1f, 1f);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPouchClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof PouchHolder)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack cur = e.getCurrentItem();
        ItemStack cursor = e.getCursor();
        if (isPouch(cur) || isPouch(cursor)) {
            e.setCancelled(true);
            return;
        }
        boolean top = e.getClickedInventory() != null && e.getClickedInventory() == e.getView().getTopInventory();
        ClickType ct = e.getClick();
        if (ct == ClickType.NUMBER_KEY) {
            ItemStack hb = p.getInventory().getItem(e.getHotbarButton());
            if (isPouch(hb) || (top && hb != null && hb.getType() != Material.AIR && of(hb) == null)) {
                e.setCancelled(true);
                return;
            }
        }
        if (ct == ClickType.SWAP_OFFHAND) {
            ItemStack off = p.getInventory().getItemInOffHand();
            if (isPouch(off) || (top && off.getType() != Material.AIR && of(off) == null)) {
                e.setCancelled(true);
                return;
            }
        }
        if (top) {
            if (cursor != null && cursor.getType() != Material.AIR && of(cursor) == null) e.setCancelled(true);
        } else if (e.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            if (cur != null && cur.getType() != Material.AIR && of(cur) == null) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPouchDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof PouchHolder)) return;
        ItemStack old = e.getOldCursor();
        if (isPouch(old)) {
            e.setCancelled(true);
            return;
        }
        if (of(old) != null) return;
        int size = e.getView().getTopInventory().getSize();
        for (int raw : e.getRawSlots()) {
            if (raw < size) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPouchDrop(PlayerDropItemEvent e) {
        if (isPouch(e.getItemDrop().getItemStack())
                && e.getPlayer().getOpenInventory().getTopInventory().getHolder() instanceof PouchHolder) {
            e.setCancelled(true);
        }
    }

    /** Закриває відкриті мішечки (при вимкненні плагіна), щоб монети збереглися. */
    void closeAllPouches() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof PouchHolder) p.closeInventory();
        }
    }
}
