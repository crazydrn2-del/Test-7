package ua.rpkingdom.guild;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.Plugin;

/**
 * Зв'язок з KingdomsX (плагін називається "Kingdoms"). Усе через рефлексію, тому збірка не залежить від його jar.
 *  1. Створення королівства коштує фізичні крони.
 *  2. /k terminate alliance &lt;назва&gt; перетворюється на /k revoke &lt;назва&gt;, /k menu на /k nexus open.
 *  3. Союзні королівства отримують один колір на мапі, після розриву кольори повертаються.
 */
final class KingdomsLink implements Listener {
    private static final String[] LABELS = {"k", "kingdom", "kingdoms", "xkingdoms", "kingdomsx"};

    private final GuildPlugin pl;
    private final Plugin kx;
    private final ClassLoader cl;
    private final Map<UUID, Object[]> asked = new HashMap<>(); // uuid -> {назва, час}
    private final Map<UUID, Long> paid = new HashMap<>();      // uuid -> час підтвердження
    private final File colorFile;
    private YamlConfiguration colorData;

    KingdomsLink(GuildPlugin pl, Plugin kx) {
        this.pl = pl;
        this.kx = kx;
        this.cl = kx.getClass().getClassLoader();
        this.colorFile = new File(pl.getDataFolder(), "alliance-colors.yml");
        this.colorData = YamlConfiguration.loadConfiguration(colorFile);
        registerKx("org.kingdoms.events.general.KingdomCreateEvent", this::onCreated);
        registerKx("org.kingdoms.events.general.GroupRelationshipChangeEvent", this::onRelation);
        pl.getLogger().info("Зв'язок з KingdomsX увімкнено (створення за крони, союзи).");
    }

    @SuppressWarnings("unchecked")
    private void registerKx(String cls, java.util.function.Consumer<Event> h) {
        try {
            Class<? extends Event> c = (Class<? extends Event>) Class.forName(cls, true, cl);
            Bukkit.getPluginManager().registerEvent(c, this, EventPriority.MONITOR, (l, e) -> {
                if (c.isInstance(e)) h.accept(e);
            }, pl, true);
        } catch (Throwable t) {
            pl.getLogger().warning("Не вдалося підписатися на " + cls + ": " + t);
        }
    }

    // ---------------------------------------------------------------- команди

    private static boolean isKLabel(String s) {
        if (s.startsWith("kingdoms:")) s = s.substring(9);
        for (String l : LABELS) if (l.equals(s)) return true;
        return false;
    }

    @org.bukkit.event.EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String msg = e.getMessage().trim();
        if (!msg.startsWith("/")) return;
        String[] t = msg.substring(1).split("\\s+");
        if (t.length < 2 || !isKLabel(t[0].toLowerCase())) return;
        String sub = t[1].toLowerCase();
        Player p = e.getPlayer();

        // /k terminate alliance <назва>  ->  /k revoke <назва>
        if (sub.equals("terminate") || sub.equals("unally")) {
            int from = 2;
            if (t.length > 2 && (t[2].equalsIgnoreCase("alliance") || t[2].equalsIgnoreCase("ally"))) from = 3;
            if (t.length <= from) {
                e.setCancelled(true);
                Msg.say(p, "Використання: &e/k terminate alliance <королівство>");
                return;
            }
            e.setMessage("/" + t[0] + " revoke " + String.join(" ", java.util.Arrays.copyOfRange(t, from, t.length)));
            return;
        }

        // /k menu -> /k nexus open: меню королівства без блока нексуса
        if (sub.equals("menu")) {
            e.setMessage("/" + t[0] + " nexus open");
            return;
        }
        // Нексуса немає: ставити, знімати й відкривати чужий не можна (крім адмінів)
        if (sub.equals("nexus") || sub.equals("setnexus") || sub.equals("nexusset")
                || sub.equals("placenexus") || sub.equals("nexusplace")) {
            boolean ownMenu = sub.equals("nexus") && t.length == 3 && t[2].equalsIgnoreCase("open");
            if (!ownMenu && !p.hasPermission("rpguild.admin")) {
                e.setCancelled(true);
                Msg.say(p, "Нексуса немає. Меню королівства відкривається командою &e/k menu&f.");
            }
            return;
        }

        if (sub.equals("create")) createFee(e, p, t);
    }

    // ---------------------------------------------------------------- оплата створення

    private long cost() {
        var c = pl.getConfig();
        return c.getLong("kingdom-create-cost.gold", 0) * 10000L
                + c.getLong("kingdom-create-cost.silver", 0) * 100L
                + c.getLong("kingdom-create-cost.copper", 0);
    }

    private void createFee(PlayerCommandPreprocessEvent e, Player p, String[] t) {
        long cost = cost();
        if (cost <= 0 || p.hasPermission("rpguild.admin") || t.length < 3) return;
        if (!pl.currency.kingdom(p).isEmpty()) return; // плагін сам скаже, що гравець уже в королівстві
        String name = t[2].toLowerCase();
        long now = System.currentTimeMillis();

        if (pl.currency.total(p) < cost) {
            e.setCancelled(true);
            Msg.say(p, "&cЩоб створити королівство, потрібно " + Currency.fmtCoins(cost)
                    + ". У тебе в інвентарі " + Currency.fmtCoins(pl.currency.total(p)) + ".");
            return;
        }
        Object[] a = asked.get(p.getUniqueId());
        int wait = pl.getConfig().getInt("kingdom-create-confirm-seconds", 20);
        if (a == null || !name.equals(a[0]) || now - (Long) a[1] > wait * 1000L) {
            asked.put(p.getUniqueId(), new Object[] {name, now});
            e.setCancelled(true);
            Msg.say(p, "Створення королівства &e" + t[2] + "&f коштує &e" + Currency.fmtCoins(cost)
                    + "&f. Щоб підтвердити, введи цю саму команду ще раз протягом " + wait + " секунд.");
            return;
        }
        asked.remove(p.getUniqueId());
        paid.put(p.getUniqueId(), now); // гроші зніме подія створення, якщо вона справді станеться
    }

    private void onCreated(Event ev) {
        try {
            Object kp = ev.getClass().getMethod("getPlayer").invoke(ev);
            Player p = (Player) kp.getClass().getMethod("getPlayer").invoke(kp);
            if (p == null) return;
            Long t = paid.remove(p.getUniqueId());
            if (t == null || System.currentTimeMillis() - t > 60_000L) return;
            long cost = cost();
            long total = pl.currency.total(p);
            if (total < cost) {
                pl.getLogger().warning(p.getName() + " створив королівство, але монет уже не вистачало: " + total + " < " + cost);
                cost = total;
            }
            // забираємо всі монети і повертаємо решту (так не потрібна здача по номіналах)
            for (Currency.Coin c : Currency.Coin.values()) pl.currency.take(p, c, pl.currency.count(p, c));
            pl.currency.pay(p, total - cost);
            Msg.say(p, "Королівство створено. Сплачено &e" + Currency.fmtCoins(cost) + "&f.");
        } catch (Throwable ex) {
            pl.getLogger().warning("Не вдалося списати крони за створення королівства: " + ex);
        }
    }

    // ---------------------------------------------------------------- колір союзників

    private Object relation(String name) throws Exception {
        Class<?> c = Class.forName("org.kingdoms.constants.group.model.relationships.KingdomRelation", true, cl);
        for (Object o : c.getEnumConstants()) if (o.toString().equals(name)) return o;
        return null;
    }

    private void onRelation(Event ev) {
        if (!pl.getConfig().getBoolean("alliance-colors", true)) return;
        try {
            Object oldR = ev.getClass().getMethod("getOldRelation").invoke(ev);
            Object newR = ev.getClass().getMethod("getNewRelation").invoke(ev);
            Object a = ev.getClass().getMethod("getFirst").invoke(ev);
            Object b = ev.getClass().getMethod("getSecond").invoke(ev);
            boolean nowAlly = newR != null && newR.toString().equals("ALLY");
            boolean wasAlly = oldR != null && oldR.toString().equals("ALLY");
            if (nowAlly == wasAlly) return;
            // подія приходить до зміни даних, тому дивимось на стан через тік
            Bukkit.getScheduler().runTaskLater(pl, () -> {
                try {
                    if (nowAlly) {
                        remember(b);
                        copyColor(a, b);
                    } else {
                        restore(a);
                        restore(b);
                    }
                    saveColors();
                } catch (Throwable t) {
                    pl.getLogger().warning("Колір союзників: " + t);
                }
            }, 2L);
        } catch (Throwable t) {
            pl.getLogger().warning("Колір союзників: " + t);
        }
    }

    private static String id(Object kingdom) throws Exception {
        return String.valueOf(kingdom.getClass().getMethod("getId").invoke(kingdom));
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> colors(Object kingdom) throws Exception {
        return (Map<Object, Object>) kingdom.getClass().getMethod("getColors").invoke(kingdom);
    }

    private Object mainKey(Object kingdom) throws Exception {
        for (Object k : colors(kingdom).keySet()) {
            if (k.toString().toLowerCase().endsWith("main")) return k;
        }
        Class<?> ns = Class.forName("org.kingdoms.constants.namespace.Namespace", true, cl);
        return ns.getMethod("kingdoms", String.class).invoke(null, "main");
    }

    private int rgbOf(Object kingdom) throws Exception {
        Object c = colors(kingdom).get(mainKey(kingdom));
        return c == null ? -1 : (Integer) c.getClass().getMethod("getRGB").invoke(c) & 0xFFFFFF;
    }

    private void remember(Object kingdom) throws Exception {
        String path = "orig." + id(kingdom);
        if (!colorData.contains(path)) colorData.set(path, rgbOf(kingdom));
    }

    private void copyColor(Object from, Object to) throws Exception {
        int rgb = rgbOf(from);
        if (rgb < 0) return;
        setColor(to, rgb);
    }

    private void setColor(Object kingdom, int rgb) throws Exception {
        Object color = Class.forName("java.awt.Color").getConstructor(int.class).newInstance(rgb);
        Class<?> nsC = Class.forName("org.kingdoms.constants.namespace.Namespace", true, cl);
        Class<?> kpC = Class.forName("org.kingdoms.constants.player.KingdomPlayer", true, cl);
        Method m = kingdom.getClass().getMethod("setColor", nsC, color.getClass(), kpC);
        m.invoke(kingdom, mainKey(kingdom), color, null);
    }

    private void restore(Object kingdom) throws Exception {
        String path = "orig." + id(kingdom);
        if (!colorData.contains(path)) return;
        // якщо в королівства лишились інші союзники, воно бере колір одного з них
        Object ally = relation("ALLY");
        Object arr = java.lang.reflect.Array.newInstance(ally.getClass(), 1);
        java.lang.reflect.Array.set(arr, 0, ally);
        Method m = kingdom.getClass().getMethod("getKingdomsWithRelation", arr.getClass());
        List<?> others = new ArrayList<>((List<?>) m.invoke(kingdom, arr));
        if (!others.isEmpty()) {
            copyColor(others.get(0), kingdom);
            return;
        }
        int rgb = colorData.getInt(path, -1);
        if (rgb >= 0) setColor(kingdom, rgb);
        colorData.set(path, null);
    }

    private void saveColors() {
        try {
            colorData.save(colorFile);
        } catch (Exception ex) {
            pl.getLogger().warning("Не вдалося зберегти alliance-colors.yml: " + ex);
        }
    }
}
