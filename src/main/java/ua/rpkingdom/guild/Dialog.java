package ua.rpkingdom.guild;

import java.util.ArrayList;
import java.util.UUID;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Розмова з трактирником у чаті. */
final class Dialog {
    private final GuildPlugin pl;
    private final Guild g;

    Dialog(GuildPlugin pl) {
        this.pl = pl;
        this.g = pl.guild;
    }

    void say(Player p, String m) {
        p.sendMessage(Msg.chat("&e[" + g.npcName() + "] &f" + m));
    }

    private void buttons(Player p, String kind, String quest) {
        Step st = new Step();
        st.step = kind;
        st.quest = quest;
        g.steps.put(p.getUniqueId(), st);
        switch (kind) {
            case "menu0":
                Msg.buttons(p,
                        Msg.button("Взяти завдання", NamedTextColor.GREEN, "/guildnpc take", "Взяти завдання"),
                        Msg.button("Скасувати виконання", NamedTextColor.RED, "/guildnpc cancel", "Скасувати завдання"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "menu1":
                Msg.buttons(p,
                        Msg.button("Скасувати виконання", NamedTextColor.RED, "/guildnpc cancel", "Скасувати завдання"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "nopeople":
                Msg.buttons(p,
                        Msg.button("Взяти як соло", NamedTextColor.GREEN, "/guildnpc solo", "Іти самому"),
                        Msg.button("Скасувати виконання", NamedTextColor.RED, "/guildnpc cancel", "Скасувати завдання"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "ctake":
                Msg.buttons(p,
                        Msg.button("Так", NamedTextColor.GREEN, "/guildnpc take_yes", "Беру"),
                        Msg.button("Ні", NamedTextColor.RED, "/guildnpc take_no", "Назад"));
                break;
            case "lnew":
                Msg.buttons(p,
                        Msg.button("Заповнити форму", NamedTextColor.GREEN, "/guildnpc l_form", "Відкрити форму"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "lrestore":
                Msg.buttons(p,
                        Msg.button("Відновити ліцензію", NamedTextColor.GREEN, "/guildnpc l_restore", "Відновити ліцензію"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "lactive":
                Msg.buttons(p,
                        Msg.button("Скласти ліцензію", NamedTextColor.RED, "/guildnpc l_resign", "Скласти ліцензію"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "lresign":
                Msg.buttons(p,
                        Msg.button("Так", NamedTextColor.GREEN, "/guildnpc l_resign_yes", "Скласти"),
                        Msg.button("Ні", NamedTextColor.RED, "/guildnpc l_resign_no", "Назад"));
                break;
            case "turnin":
                Msg.buttons(p,
                        Msg.button("Здати завдання", NamedTextColor.GREEN, "/guildnpc turnin", "Здати завдання й забрати нагороду"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "menu1item":
                Msg.buttons(p,
                        Msg.button("Здати предмети", NamedTextColor.GREEN, "/guildnpc turnin", "Здати предмети з інвентаря"),
                        Msg.button("Скасувати виконання", NamedTextColor.RED, "/guildnpc cancel", "Скасувати завдання"),
                        Msg.button("Піти", NamedTextColor.GRAY, "/guildnpc leave", "Піти"));
                break;
            case "ccancel":
                Msg.buttons(p,
                        Msg.button("Так", NamedTextColor.GREEN, "/guildnpc cancel_yes", "Скасувати"),
                        Msg.button("Ні", NamedTextColor.RED, "/guildnpc cancel_no", "Назад"));
                break;
            default:
                break;
        }
    }

    /** Гравець клікнув по трактирнику. */
    void start(Player p) {
        UUID u = p.getUniqueId();
        String ls = g.pd(u).lic;
        if (ls.equals("blacklist")) {
            say(p, "Для тебе завдань нема. Йди до майстра гри.");
            return;
        }
        if (ls.equals("resigned")) {
            say(p, "Ти склав ліцензію. Хочеш повернути?");
            buttons(p, "lrestore", null);
            return;
        }
        if (ls.equals("none")) {
            say(p, "Без ліцензії завдань не дам. Хочеш стати авантюристом? Заповни форму.");
            buttons(p, "lnew", null);
            return;
        }
        if (!g.hasLicense(p)) {
            g.giveLicense(p);
            say(p, "Загубив ліцензію? Тримай.");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        String qid = g.paperQuest(hand);
        if (qid == null) {
            int given = 0;
            for (ActiveQuest a : new ArrayList<>(g.pd(u).active.values())) {
                if (a.status < 2 && !g.hasPaper(p, a.id)) {
                    g.givePaper(p, a);
                    given++;
                }
            }
            if (given > 0) say(p, "Загубив папірець? Тримай.");
            else {
                say(p, "Ну? Завдання на дошці висять. Є папірець, тримай у руці й клікай по мені. Або хочеш скласти ліцензію?");
                buttons(p, "lactive", null);
            }
            return;
        }
        ActiveQuest a = g.pd(u).active.get(qid);
        if (a == null || !g.isQuestPaper(hand, qid, u)) {
            say(p, "Цей папірець не твій, або вже недійсний.");
            return;
        }
        Quest q = g.quests.get(qid);
        String name = q == null ? qid : q.name;
        if (a.status == 0) {
            say(p, "«" + name + "», значить. Береш?");
            buttons(p, "menu0", qid);
        } else if (a.status == 1) {
            if (q != null && q.type.equals("item")) {
                say(p, "Приніс, що просили? Показуй.");
                buttons(p, "menu1item", qid);
            } else {
                say(p, "Ти вже на цьому завданні. Що робимо?");
                buttons(p, "menu1", qid);
            }
        } else {
            say(p, "Усе зроблено? Молодці. Здаєш завдання?");
            buttons(p, "turnin", qid);
        }
    }

    private void licenseAction(Player p, String act, String s) {
        UUID u = p.getUniqueId();
        String ls = g.pd(u).lic;
        switch (act) {
            case "l_form":
                if (!s.equals("lnew") || !ls.equals("none")) return;
                g.steps.remove(u);
                pl.menus.openForm(p);
                break;
            case "l_restore":
                if (!s.equals("lrestore") || !ls.equals("resigned")) return;
                g.steps.remove(u);
                g.restoreLicense(p);
                say(p, "З поверненням, " + g.pd(u).first + ". Ранг і досвід на місці. Тримай ліцензію.");
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
                break;
            case "l_resign":
                if (!s.equals("lactive") || !ls.equals("active")) return;
                say(p, "Точно складаєш? Ранг і досвід збережуться, але активні завдання пропадуть, а нові ти зможеш брати лише після відновлення.");
                buttons(p, "lresign", null);
                break;
            case "l_resign_yes":
                if (!s.equals("lresign") || !ls.equals("active")) return;
                g.steps.remove(u);
                g.resign(p);
                say(p, "Як скажеш. Захочеш повернутись, приходь.");
                break;
            case "l_resign_no":
                if (!s.equals("lresign")) return;
                g.steps.remove(u);
                say(p, "От і добре.");
                break;
            default:
                break;
        }
    }

    /** Кнопка в чаті. */
    void action(Player p, String act) {
        UUID u = p.getUniqueId();
        Step st = g.steps.get(u);
        if (st == null) {
            Msg.say(p, "&7Розмова скінчилась. Клікни по " + g.npcName() + " з папірцем ще раз.");
            return;
        }
        if (System.currentTimeMillis() - st.at > 30000) {
            g.steps.remove(u);
            Msg.say(p, "&7Час вийшов. Клікни по " + g.npcName() + " з папірцем ще раз.");
            return;
        }
        String s = st.step;
        if (act.startsWith("l_")) {
            licenseAction(p, act, s);
            return;
        }
        String qid = st.quest;
        ActiveQuest a = g.pd(u).active.get(qid);
        if (a == null) {
            g.steps.remove(u);
            say(p, "Це завдання вже не діє.");
            return;
        }
        switch (act) {
            case "leave":
                g.steps.remove(u);
                say(p, "Ну, бувай.");
                break;
            case "take":
                if (!s.equals("menu0")) return;
                if (a.group && 1 + a.members.size() < 2) {
                    say(p, "Один ти цього не потягнеш. Завдання групове, треба хоч двох. Дочекайся, поки приймуть запрошення.");
                    buttons(p, "nopeople", qid);
                    return;
                }
                say(p, "Точно береш?");
                buttons(p, "ctake", qid);
                break;
            case "solo":
                if (!s.equals("nopeople")) return;
                g.toSolo(p, qid);
                say(p, "Сам, то сам. Точно береш?");
                buttons(p, "ctake", qid);
                break;
            case "take_yes":
                if (!s.equals("ctake")) return;
                g.activate(p, qid);
                g.steps.remove(u);
                say(p, "Удачі у виконанні.");
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
                break;
            case "take_no":
                if (!s.equals("ctake")) return;
                say(p, "То що робимо?");
                buttons(p, "menu0", qid);
                break;
            case "turnin":
                if (!s.equals("turnin") && !s.equals("menu1item")) return;
                if (g.turnIn(p, qid)) {
                    g.steps.remove(u);
                    say(p, "Дякую. Ось ваша нагорода.");
                }
                break;
            case "cancel":
                if (s.equals("menu0") || s.equals("menu1") || s.equals("menu1item") || s.equals("nopeople")) {
                    say(p, "Точно скасовуєш?");
                    buttons(p, "ccancel", qid);
                }
                break;
            case "cancel_yes":
                if (!s.equals("ccancel")) return;
                g.cancelQuest(p, qid);
                g.steps.remove(u);
                say(p, "Шкода, але будемо раді бачити вас знову.");
                break;
            case "cancel_no":
                if (!s.equals("ccancel")) return;
                say(p, "То що робимо?");
                Quest cq = g.quests.get(qid);
                if (a.status == 0) buttons(p, "menu0", qid);
                else if (cq != null && cq.type.equals("item")) buttons(p, "menu1item", qid);
                else buttons(p, "menu1", qid);
                break;
            default:
                break;
        }
    }
}
