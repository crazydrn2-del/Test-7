package ua.rpkingdom.guild;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Ранги: номери від 1 (F) до 7 (S). */
final class Ranks {
    static final int[] MIN = {0, 150, 500, 1200, 3000, 6000, 12000};
    static final String[] LETTER = {"F", "E", "D", "C", "B", "A", "S"};
    static final String[] TAG = {"&f&lF", "&a&lE", "&9&lD", "&e&lC", "&6&lB", "&c&lA", "&4&lS"};

    static int idx(int xp) {
        int r = 1;
        for (int i = 0; i < MIN.length; i++) {
            if (xp >= MIN[i]) r = i + 1;
        }
        return r;
    }

    static String letter(int i) { return LETTER[i - 1]; }
    static String tag(int i) { return TAG[i - 1]; }
    static int min(int i) { return MIN[i - 1]; }

    static int ofLetter(String s) {
        for (int i = 0; i < LETTER.length; i++) {
            if (LETTER[i].equalsIgnoreCase(s)) return i + 1;
        }
        return 1;
    }
}

/** Опис квесту з quests.yml. */
final class Quest {
    final String id;
    final String name;
    final String type; // kill, mine, item
    final int rank;
    final int amount;
    final int money;
    final int xp;
    final List<String> targets;

    Quest(String id, String name, String type, int rank, int amount, int money, int xp, List<String> targets) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.rank = rank;
        this.amount = amount;
        this.money = money;
        this.xp = xp;
        this.targets = targets;
    }

    boolean matches(String key) {
        for (String t : targets) {
            if (t.equals(key)) return true;
            if (key.startsWith("deepslate_") && t.equals(key.substring(10))) return true;
        }
        return false;
    }
}

/** Стан взятого квесту гравця. status: 0 очікує NPC, 1 виконується, 2 готово (соло). */
final class ActiveQuest {
    String id;
    int status;
    int count;
    int amount;
    boolean group;
    String names = "";
    final Map<UUID, Integer> contrib = new HashMap<>();
    final List<UUID> members = new ArrayList<>();
    final List<UUID> invited = new ArrayList<>();
}

final class PlayerData {
    int xp;
    int total;
    int lastRank = 1;
    /** none, active, resigned, blacklist */
    String lic = "none";
    String licDate = "";
    String first = "";
    String last = "";
    String licReason = "";
    String licBy = "";
    String licBlDate = "";
    final Map<String, ActiveQuest> active = new LinkedHashMap<>();
    final Map<String, String> done = new HashMap<>();
}

final class Invite {
    UUID leader;
    String leaderName;
    String quest;
    boolean held = true;
    long created = System.currentTimeMillis();
}

/** Крок діалогу з трактирником. */
final class Step {
    String step;
    String quest;
    long at = System.currentTimeMillis();
}

/** Очікування ніків групи в чаті. */
final class Await {
    String quest;
    long at = System.currentTimeMillis();
}
