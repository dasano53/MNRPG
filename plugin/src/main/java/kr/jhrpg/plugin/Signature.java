package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.input.DialogInput;
import kr.jhrpg.core.CookTiming.Quality;
import kr.jhrpg.plugin.CookingConfig.FoodDef;
import kr.jhrpg.plugin.GearConfig.Stats;
import kr.jhrpg.plugin.Jobs.Job;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 손맛 요리: 승급한 요리사가 효과, 모습, 이름을 정해 자기 요리를 하나 갖는다. 숫자는 cooking.yml 의 own.
 * 정한 것은 음식 id 하나에 모두 들어 있다: "own:만든 사람|모습|여섯 자리 숫자|이름". 플레이어 PDC jhrpg:own_food 에 두고,
 * 음식과 버프에도 이 id 가 적히므로 만든 사람이 없거나 요리를 바꾼 뒤에도 그 음식은 그대로 듣는다.
 */
final class Signature {
    enum Taste {
        HEAL("체력 회복"), MANA("마나 회복"), HP("최대 체력"), DEFENSE("받는 피해 감소"), ATTACK("공격력"), CRIT("치명타 확률");

        final String display;

        Taste(String display) { this.display = display; }

        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    /** steps, items 는 Taste 순서 */
    record Rules(int level, int gold, int points, int max, double heal, int minutes, int amount, int exp, double[] steps, List<Material> items) {
        static Rules load(ConfigurationSection c) {
            if (c == null) throw new IllegalArgumentException("cooking.yml: own 이 없음");
            var steps = new double[Taste.values().length];
            var items = new ArrayList<Material>();
            for (var t : Taste.values()) {
                var m = Material.matchMaterial(c.getString("tastes." + t.key() + ".item", ""));
                steps[t.ordinal()] = c.getDouble("tastes." + t.key() + ".step");
                if (m == null || !m.isItem() || items.contains(m) || steps[t.ordinal()] <= 0) throw new IllegalArgumentException("cooking.yml: own.tastes." + t.key() + " 잘못됨");
                items.add(m);
            }
            var r = new Rules(c.getInt("level"), c.getInt("gold"), c.getInt("points"), c.getInt("max"), c.getDouble("heal"), c.getInt("minutes"), c.getInt("amount"), c.getInt("exp"), steps, items);
            // 칸의 그림이 다섯 칸이다
            if (r.level < 1 || r.gold < 0 || r.points < 1 || r.max < 1 || r.max > 5 || r.minutes < 1 || r.amount < 1) throw new IllegalArgumentException("cooking.yml: own 의 숫자가 잘못됨");
            return r;
        }
    }

    /** 창에서 고르는 중인 것. name 이 비어 있으면 아직 짓지 않은 것 */
    record Draft(String look, int[] points, String name) {
        int left(Rules r) { return r.points - IntStream.of(points).sum(); }

        Draft change(Taste t, int by, Rules r) {
            var next = points.clone();
            next[t.ordinal()] += by;
            return next[t.ordinal()] < 0 || next[t.ordinal()] > r.max || by > left(r) ? this : new Draft(look, next, name);
        }

        String id(String maker) { return PREFIX + maker + "|" + look + "|" + IntStream.of(points).mapToObj(String::valueOf).collect(Collectors.joining()) + "|" + name; }
    }

    private static final String PREFIX = "own:", UNNAMED = "이름 없는 요리";
    private static final int[] COLS = {1, 2, 3, 5, 6, 7};

    private final JhRpgPlugin plugin;
    private final NamespacedKey key;

    Signature(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "own_food");
    }

    private Rules rules() { return plugin.cookingConfig().own(); }

    static boolean owned(String id) { return id.startsWith(PREFIX); }

    private static Draft draft(String id) {
        var v = id.substring(PREFIX.length()).split("\\|");
        return new Draft(v[1], v[2].chars().map(c -> c - '0').toArray(), v[3]);
    }

    /** id 에 적힌 배합으로 음식을 만든다 */
    static FoodDef food(String id, CookingConfig cfg) {
        var r = cfg.own();
        var d = draft(id);
        var v = new double[Taste.values().length];
        var needs = new LinkedHashMap<Material, Integer>();
        for (var t : Taste.values()) {
            int i = t.ordinal(), n = Math.min(d.points[i], r.max);
            v[i] = r.steps[i] * n;
            if (n > 0) needs.put(r.items.get(i), n * (n + 1) / 2);
        }
        var buff = new Stats(v[2], v[3], v[4], v[5]);
        var look = cfg.foods().containsKey(d.look) ? d.look : cfg.foods().keySet().iterator().next();
        return new FoodDef(id, d.name, r.level, r.exp, r.amount, 0, Math.min(1, r.heal + v[0]), Math.min(1, v[1]), buff, buff.equals(Stats.NONE) ? 0 : r.minutes, needs, null,
                look, id.substring(PREFIX.length(), id.indexOf('|')));
    }

    /** 이 사람이 지금 만들 수 있는 손맛 요리. 없거나 요리사가 아니면 null */
    FoodDef of(Player p) {
        var id = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null || !plugin.careers().chef(p) ? null : food(id, plugin.cookingConfig());
    }

    /** 왜 정할 수 없는지. 정할 수 있으면 null */
    private String locked(Player p) {
        return !plugin.careers().chef(p) ? "승급한 요리사만 정할 수 있습니다" : plugin.jobs().level(p, Job.COOKING) < rules().level ? "요리 Lv." + rules().level + " 부터 정할 수 있습니다" : null;
    }

    /** 요리 창의 단추 */
    ItemStack button(Player p) {
        var why = locked(p);
        var mine = of(p);
        return ChestUi.icon("gui/own", List.of(line("손맛 요리", NamedTextColor.GOLD),
                mine == null ? line("효과와 이름을 직접 정한 나만의 요리", NamedTextColor.WHITE) : line("지금 요리: " + mine.name(), NamedTextColor.WHITE),
                why != null ? line(why, NamedTextColor.RED) : line(mine == null ? "누르면 요리를 정합니다" : "누르면 요리를 바꿉니다", NamedTextColor.YELLOW)));
    }

    void open(Player p) {
        var why = locked(p);
        if (why != null) {
            fail(p, why + ".");
            return;
        }
        var mine = of(p);
        open(p, mine == null ? new Draft(looks(p).getFirst(), new int[Taste.values().length], "") : draft(mine.id()));
    }

    /** 고를 수 있는 모습: 만들 줄 아는 음식의 그림 */
    private List<String> looks(Player p) {
        return plugin.cookingConfig().foods().values().stream().filter(f -> plugin.cooking().known(p, f)).map(FoodDef::id).toList();
    }

    private FoodDef preview(Player p, Draft d) { return food(new Draft(d.look, d.points, d.name.isEmpty() ? UNNAMED : d.name).id(p.getName()), plugin.cookingConfig()); }

    private void open(Player p, Draft d) {
        var r = rules();
        var food = preview(p, d);
        int left = d.left(r);
        var ui = new ChestUi.Page(5, new ChestUi.Art(ChestUi.OWN_TOP, ChestUi.OWN_BODY))
                .set(0, 0, ChestUi.icon("gui/prev", List.of(line("요리 창으로", NamedTextColor.YELLOW))), plugin.cooking()::open)
                .set(2, 1, ChestUi.label(ItemStack.of(Material.NAME_TAG), List.of(line(food.name(), d.name.isEmpty() ? NamedTextColor.GRAY : NamedTextColor.WHITE),
                        line("누르면 이름을 짓습니다", NamedTextColor.YELLOW))), pl -> name(pl, d));
        var text = new ArrayList<Component>();
        text.add(line(food.name() + " x" + food.amount(), NamedTextColor.GOLD));
        text.addAll(plugin.cooking().effects(new Cooking.Meal(food, Quality.NORMAL, null, 0)));
        text.add(line("완벽한 품질이면 효과가 1.5배", NamedTextColor.GRAY));
        text.add(line("누르면 모습을 바꿉니다 (우클릭: 이전)", NamedTextColor.YELLOW));
        ui.set(4, 1, ChestUi.icon("food/" + food.look(), text), null);
        ui.set(6, 1, ChestUi.icon("gui/own", List.of(line("남은 손맛 " + left + " / " + r.points, left > 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                line("효과 하나에 " + r.max + "칸까지 줄 수 있습니다", NamedTextColor.WHITE),
                line("한 효과에 몰아 줄수록 재료가 많이 듭니다", NamedTextColor.GRAY))), null);
        int at = 0;
        for (var t : Taste.values()) {
            int i = t.ordinal(), n = d.points[i];
            double step = r.steps[i];
            ui.set(COLS[i], 2, ChestUi.icon("gui/taste_" + t.key() + "_" + n, List.of(line(t.display + "  " + n + "칸", n > 0 ? NamedTextColor.GOLD : NamedTextColor.WHITE),
                    line("한 칸에 " + (t == Taste.HP ? "+" + Weapons.num(step) : Weapons.num(step * 100) + "%"), NamedTextColor.WHITE),
                    line("재료: ", NamedTextColor.GRAY).append(Component.translatable(r.items.get(i).translationKey())),
                    line("클릭 +1칸, 우클릭 -1칸", NamedTextColor.YELLOW))), null);
            if (n > 0) ui.set(at++, 4, ItemStack.of(r.items.get(i), food.needs().get(r.items.get(i))), null);
        }
        var why = missing(p, d);
        ui.set(8, 4, ChestUi.icon("gui/cook", List.of(line("이 요리로 정하기", why == null ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                line(r.gold + "G", plugin.profiles().get(p).gold() >= r.gold ? NamedTextColor.GOLD : NamedTextColor.RED),
                why == null ? line("전에 정한 요리는 더 만들 수 없게 됩니다", NamedTextColor.GRAY) : line(why, NamedTextColor.RED))), pl -> settle(pl, d));
        ui.tap((pl, bag, slot, right) -> {
            if (bag) return;
            if (slot == 9 + 4) {
                var looks = looks(pl);
                open(pl, new Draft(looks.get(Math.floorMod(looks.indexOf(d.look) + (right ? -1 : 1), looks.size())), d.points, d.name));
                return;
            }
            for (var t : Taste.values()) if (slot == 18 + COLS[t.ordinal()]) {
                var next = d.change(t, right ? -1 : 1, r);
                pl.playSound(pl.getLocation(), next == d ? Sound.ENTITY_VILLAGER_NO : Sound.UI_BUTTON_CLICK, 0.4f, right ? 0.9f : 1.3f);
                if (next != d) open(pl, next);
            }
        });
        ui.open(p);
    }

    private void name(Player p, Draft d) {
        var input = DialogInput.text("name", Component.text("이름 (한글, 영어, 숫자 2~10자)")).initial(d.name).maxLength(10).build();
        var ok = plugin.ui().button(Component.text("이 이름으로", NamedTextColor.GREEN), List.of(), 150, (pl, view) -> named(pl, d, view.getText("name")));
        plugin.ui().show(p, Board.Art.OWN_FOOD, null, List.of(Ui.item(ChestUi.icon("food/" + d.look, List.of(line("손맛 요리", NamedTextColor.GOLD))),
                List.of(line("음식에 이 이름과 만든 사람이 적힙니다.", NamedTextColor.GRAY)))), List.of(input), List.of(ok), 1, pl -> open(pl, d));
    }

    private void named(Player p, Draft d, String text) {
        var name = text == null ? "" : text.strip().replaceAll(" +", " ");
        var bad = badName(name);
        if (bad != null) fail(p, bad);
        open(p, bad == null ? new Draft(d.look, d.points, name) : d);
    }

    /** 이름은 id 와 버프 줄의 구분 글자(| ;)를 담지 못하고, 있는 음식이나 품질의 이름을 흉내 내지 못한다. 괜찮으면 null */
    private String badName(String name) {
        if (!name.matches("[가-힣a-zA-Z0-9 ]{2,10}")) return "이름은 한글, 영어, 숫자로 2~10자여야 합니다.";
        if (name.equals(UNNAMED) || name.startsWith("좋은 ") || name.startsWith("완벽한 ") || plugin.cookingConfig().foods().values().stream().anyMatch(f -> f.name().replace(" ", "").equals(name.replace(" ", ""))))
            return "쓸 수 없는 이름입니다. 다른 이름을 지어 주세요.";
        return null;
    }

    /** 정하기 전에 모자란 것. 없으면 null */
    private String missing(Player p, Draft d) {
        return locked(p) != null ? locked(p) : d.name.isEmpty() ? "먼저 이름을 지어 주세요" : IntStream.of(d.points).sum() == 0 ? "효과를 한 칸 이상 골라 주세요"
                : d.id(p.getName()).equals(p.getPersistentDataContainer().get(key, PersistentDataType.STRING)) ? "지금 요리와 같습니다"
                : plugin.profiles().get(p).gold() < rules().gold ? "골드가 부족합니다" : null;
    }

    private void settle(Player p, Draft d) {
        var why = missing(p, d);
        if (why != null || !plugin.profiles().get(p).spendGold(rules().gold)) {
            fail(p, (why == null ? "골드가 부족합니다" : why) + ".");
            return;
        }
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, d.id(p.getName()));
        p.sendMessage(line("[손맛 요리] ", NamedTextColor.GOLD).append(line("내 요리를 정했습니다: ", NamedTextColor.GRAY)).append(line(d.name, NamedTextColor.WHITE)).append(line(". 요리 창 맨 앞에 있습니다.", NamedTextColor.GRAY)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
        plugin.cooking().open(p);
    }

    private static void fail(Player p, String text) {
        p.sendMessage(line(text, NamedTextColor.RED));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
    }
}
