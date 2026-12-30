package kr.jhrpg.plugin;

import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 제작 창 (/제작). 위에서부터 차례로 고른다: 무엇을(무기·방어구·장신구·도구) → 종류 → 등급. 그 아래에 드는 것과 단추가 있다.
 * 첫 등급은 캐거나 모은 원재료로 처음부터 만들고 (gear.yml 의 raw-costs), 그 위는 바로 아래 등급의 같은 장비를
 * 가방이나 입은 갑옷에서 찾아 바꾸므로 강화 수치가 이어진다. 직업 도구도 같은 방식이고 값은 careers.yml 의 tools 에 있다.
 * 대장장이가 만들거나 도운 장비에는 세공 옵션이 붙고 그 이름이 새겨진다 (Smith.sign). 옵션의 품질은 등급이 정한다. 도구에는 붙지 않는다.
 */
public final class Craft {
    /** 한 줄에 놓는 칸 수. 재료 장비 하나, 재료 다섯, 골드가 꼭 맞는다 */
    private static final int COLS = 7;
    /** 줄 (tools/gen_gui.py 의 craft) */
    private static final int KINDS = 1, GRADES = 2, COST = 4, BUTTONS = 5;

    enum Group {
        WEAPON("무기"), ARMOR("방어구"), ACCESSORY("장신구"), TOOL("도구");

        private final String display;

        Group(String display) { this.display = display; }
    }

    private final JhRpgPlugin plugin;

    Craft(JhRpgPlugin plugin) { this.plugin = plugin; }

    /**
     * 만드는 법 하나. sample: 완성품, base: 재료가 되는 아래 등급의 견본 (처음부터 만들면 null).
     * 드는 것은 raw(마크 아이템)나 tier(재료 id) 가운데 하나에 있다. up: 장비가 올라가는 길, tool: 직업 도구일 때 그 직업과 단계
     */
    private record Recipe(String name, TextColor color, ItemStack sample, ItemStack base, Weapons.Upgrade up, GearConfig.Raw raw, GearConfig.Tier tier, int level, Tools.Held tool) {
        long gold() { return raw != null ? raw.gold() : tier.gold(); }
    }

    /** 대검, 투구 같은 종류 하나와 그 등급들 (낮은 것부터) */
    private record Kind(String name, List<Recipe> grades) {}

    private List<Kind> kinds(Group group) {
        var cfg = plugin.gearConfig();
        var tiers = cfg.tiers();
        var first = tiers.getFirst();
        var out = new ArrayList<Kind>();
        switch (group) {
            case WEAPON -> {
                for (var type : WeaponType.values()) {
                    var list = new ArrayList<Recipe>();
                    if (cfg.raws().containsKey("weapon")) list.add(raw(first.weaponName(type), plugin.weapons().create(type, first), cfg.raws().get("weapon"), first.level()));
                    for (var t : tiers.subList(0, tiers.size() - 1)) list.add(from(plugin.weapons().create(type, t)));
                    out.add(new Kind(type.displayName, list));
                }
            }
            case ARMOR, ACCESSORY -> {
                for (var slot : GearConfig.Slot.values()) {
                    if (slot.accessory() != (group == Group.ACCESSORY)) continue;
                    var defs = cfg.gear().values().stream().filter(d -> d.slot() == slot && d.tier() != null).toList();
                    var list = new ArrayList<Recipe>();
                    // 첫 등급: 방어구는 모습(견습, 순찰대)마다 하나씩
                    cfg.raws().forEach((look, raw) -> defs.stream().filter(d -> d.tier().id().equals(first.id()) && look.equals(slot.accessory() ? "accessory" : d.look()))
                            .findFirst().ifPresent(d -> list.add(raw(d.name(), plugin.gear().create(d), raw, d.level()))));
                    for (var t : tiers) defs.stream().filter(d -> d.tier().id().equals(t.id()) && cfg.next(d) != null)
                            .findFirst().ifPresent(d -> list.add(from(plugin.gear().create(d))));
                    out.add(new Kind(slot.displayName, list));
                }
            }
            case TOOL -> {
                var tools = plugin.careersConfig().tools();
                for (var job : Careers.Career.values()) {
                    var list = new ArrayList<Recipe>();
                    for (int i = 0; i < tools.grades().size(); i++) {
                        var g = tools.grades().get(i);
                        var made = tools.made().get(job).get(i);
                        list.add(new Recipe(made.name(), Tools.COLORS[i], plugin.tools().make(job, i + 1), i == 0 ? null : plugin.tools().make(job, i), null,
                                new GearConfig.Raw(made.needs(), g.gold()), null, g.level(), new Tools.Held(job, i + 1)));
                    }
                    out.add(new Kind(job.display + "의 도구", list));
                }
            }
        }
        out.removeIf(k -> k.grades.isEmpty());
        return out;
    }

    private Recipe raw(String name, ItemStack sample, GearConfig.Raw raw, int level) {
        var first = plugin.gearConfig().tiers().getFirst();
        return new Recipe(name, TextColor.color(first.color()), sample, null, null, raw, first, level, null);
    }

    private Recipe from(ItemStack base) {
        var up = plugin.weapons().upgrade(base);
        return new Recipe(up.to(), TextColor.color(up.tier().color()), up.apply().apply(base.clone()), base, up, null, up.tier(), up.tier().level(), null);
    }

    /** 재료로 쓸 장비가 있는 칸 (입은 갑옷 포함), 없으면 -1. 주 손에 든 것이 먼저, 그다음은 가장 많이 강화한 것 */
    private int find(Player p, Recipe r) {
        var inv = p.getInventory();
        // 첫 도구는 새로 만들지만, 쓰던 곡괭이나 낚싯대를 들고 있으면 그것을 다듬어 강화를 잇는다
        if (r.base == null) return r.tool != null && plugin.careers().career(p) == r.tool.job() && plugin.tools().plain(inv.getItemInMainHand(), r.tool.job()) ? inv.getHeldItemSlot() : -1;
        int best = -1, most = -1;
        for (int slot = 0; slot < inv.getSize(); slot++) {
            var item = inv.getItem(slot);
            if (item == null || item.isEmpty() || !fits(item, r)) continue;
            if (slot == inv.getHeldItemSlot()) return slot;
            int total = Weapons.total(plugin.weapons().enhancement(item));
            if (total > most) {
                best = slot;
                most = total;
            }
        }
        return best;
    }

    private boolean fits(ItemStack item, Recipe r) {
        if (r.tool != null) return new Tools.Held(r.tool.job(), r.tool.grade() - 1).equals(plugin.tools().of(item));
        var up = plugin.weapons().upgrade(item);
        return up != null && up.to().equals(r.name);
    }

    /** 레벨이나 직업 때문에 만들 수 없는 까닭, 아니면 null */
    private String locked(Player p, Recipe r) {
        if (r.tool != null) {
            var job = r.tool.job();
            if (plugin.careers().career(p) != job) return "직업이 " + job.display + "일 때 만들 수 있습니다.";
            return plugin.careers().level(p) < r.level ? job.display + " Lv." + r.level + " 부터 만들 수 있습니다." : null;
        }
        var profile = plugin.profiles().get(p);
        return profile == null || profile.level() < r.level ? "Lv." + r.level + " 부터 만들 수 있습니다." : null;
    }

    /** 지금 만들 수 없는 까닭, 만들 수 있으면 null */
    private String missing(Player p, Recipe r) {
        var why = locked(p, r);
        if (why != null) return why;
        if (r.base != null && find(p, r) < 0) return "아래 등급이 필요합니다: " + baseName(r);
        if (r.raw == null) return plugin.weapons().missing(p, r.tier);
        for (var e : r.raw.needs().entrySet()) if (Cooking.have(p, e.getKey()) < e.getValue()) return "재료가 모자랍니다.";
        return plugin.profiles().get(p).gold() < r.raw.gold() ? "골드가 부족합니다. (필요 " + r.raw.gold() + "G)" : null;
    }

    private String baseName(Recipe r) {
        return r.tool == null ? r.up.from() : plugin.careersConfig().tools().made().get(r.tool.job()).get(r.tool.grade() - 2).name();
    }

    // ── 창 ──

    /** 손에 든 것으로 만들 수 있는 것을 펴고, 없으면 무기를 편다 */
    public void open(Player p) {
        if (plugin.profiles().get(p) == null) return;
        int held = p.getInventory().getHeldItemSlot();
        for (var group : Group.values()) {
            var kinds = kinds(group);
            for (int k = 0; k < kinds.size(); k++) for (int g = 0; g < kinds.get(k).grades.size(); g++)
                if (find(p, kinds.get(k).grades.get(g)) == held) {
                    open(p, group, k, g);
                    return;
                }
        }
        open(p, Group.WEAPON, 0, -1);
    }

    /** 이 직업의 도구를 편다 */
    void openTool(Player p, Careers.Career job) { open(p, Group.TOOL, job.ordinal(), -1); }

    /** 처음 보여 줄 등급: 바로 올릴 수 있는 것, 아래 등급이 있는 것, 처음부터 만들 수 있는 것, 레벨이 되는 것 차례. 같으면 높은 등급 */
    private int suggest(Player p, List<Recipe> grades) {
        int pick = 0, best = 0;
        for (int i = 0; i < grades.size(); i++) {
            var r = grades.get(i);
            boolean base = r.base != null && find(p, r) >= 0;
            int score = base ? missing(p, r) == null ? 4 : 3 : missing(p, r) == null ? 2 : locked(p, r) == null ? 1 : 0;
            if (score < best) continue;
            if (score == 0) continue; // 아무것도 안 되면 첫 등급
            best = score;
            pick = i;
        }
        return pick;
    }

    /** @param grade -1 이면 알맞은 등급을 고른다 */
    private void open(Player p, Group group, int kind, int grade) {
        if (plugin.profiles().get(p) == null) return;
        var kinds = kinds(group);
        var grades = kinds.get(kind).grades;
        int pick = grade < 0 ? suggest(p, grades) : grade;
        var r = grades.get(pick);
        int slot = find(p, r);
        var used = slot < 0 ? null : p.getInventory().getItem(slot).asOne();
        var missing = missing(p, r);

        var art = new ChestUi.Art(ChestUi.CRAFT_TOP, ChestUi.CRAFT_BODY).put(5, ChestUi.CRAFT_LABEL, 18);
        var page = new ArrayList<Placed>();
        for (var g : Group.values()) {
            int n = g.ordinal();
            art.put(25 + n * 36, ChestUi.CRAFT_TAB + n * 2 + (g == group ? 0 : 1), 36);
            var tip = ChestUi.blank(List.of(line(g.display, g == group ? NamedTextColor.YELLOW : NamedTextColor.WHITE)));
            for (int c = 0; c < 2; c++) page.add(new Placed(1 + n * 2 + c, 0, tip, q -> turn(q, g, 0, -1)));
        }
        for (int i = 0; i < kinds.size(); i++) {
            int n = i, col = 1 + i;
            cell(art, col, 0);
            if (i == kind) art.frame(col, ChestUi.CRAFT_PICK);
            var can = kinds.get(i).grades.stream().filter(x -> missing(p, x) == null).map(Recipe::name).toList();
            page.add(new Placed(col, KINDS, ChestUi.label(kinds.get(i).grades.getFirst().sample.clone(), List.of(line(kinds.get(i).name, NamedTextColor.YELLOW),
                    can.isEmpty() ? line("지금 만들 수 있는 등급이 없습니다", NamedTextColor.GRAY) : line("✔ " + String.join(", ", can), NamedTextColor.GREEN))), q -> turn(q, group, n, -1)));
        }
        for (int i = 0; i < Math.min(COLS, grades.size()); i++) {
            int n = i, col = 1 + i;
            cell(art, col, 1);
            if (i == pick) art.frame(col, ChestUi.CRAFT_PICK + 1);
            else if (missing(p, grades.get(i)) == null) art.frame(col, ChestUi.CRAFT_READY);
            page.add(new Placed(col, GRADES, i == pick && used != null ? result(r, used.clone()) : choice(p, grades.get(i)), q -> turn(q, group, kind, n)));
        }

        // 드는 것
        var cost = new ArrayList<Cost>();
        if (used != null) cost.add(new Cost(noted(used.clone(), List.of(line("재료로 쓸 장비", NamedTextColor.YELLOW), line("강화 수치가 그대로 이어집니다.", NamedTextColor.GRAY),
                line("다른 것을 쓰려면 주 손에 들고 여세요.", NamedTextColor.GRAY))), true));
        else if (r.base != null) cost.add(new Cost(ChestUi.label(r.base.clone(), List.of(line(baseName(r), NamedTextColor.RED), line("가방에 없습니다. 먼저 만들어 주세요.", NamedTextColor.WHITE),
                line("누르면 이 등급을 봅니다.", NamedTextColor.GRAY))), false));
        if (r.raw != null) r.raw.needs().forEach((m, n) -> cost.add(part(ItemStack.of(m, Math.clamp(n, 1, 64)),
                Component.translatable(m.translationKey(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false), Cooking.have(p, m), n, r.tool == null ? "얻는 곳: " + plugin.gearConfig().parts().values().stream().filter(x -> x.item() == m).map(GearConfig.Part::from).findFirst().orElse("채광") : null)));
        else r.tier.cost().forEach((id, n) -> {
            var part = plugin.gearConfig().parts().get(id);
            cost.add(part(plugin.weapons().part(part, Math.clamp(n, 1, 64)), line(part.name(), TextColor.color(part.color())), plugin.weapons().countParts(p, id), n, "얻는 곳: " + part.from()));
        });
        long gold = plugin.profiles().get(p).gold();
        cost.add(new Cost(ChestUi.label(ItemStack.of(Material.GOLD_INGOT), List.of(line("제작 비용", NamedTextColor.GOLD),
                line(String.format(Locale.ROOT, "가진 것 %,d / %,dG", gold, r.gold()), gold >= r.gold() ? NamedTextColor.GREEN : NamedTextColor.RED))), gold >= r.gold()));
        for (int i = 0; i < Math.min(COLS, cost.size()); i++) {
            cell(art, 1 + i, 2);
            art.frame(1 + i, cost.get(i).enough ? ChestUi.CRAFT_PART : ChestUi.CRAFT_PART + 1);
            page.add(new Placed(1 + i, COST, cost.get(i).item, i == 0 && r.base != null && used == null ? q -> turn(q, group, kind, pick - 1) : null));
        }

        if (group == Group.WEAPON) {
            art.put(7 + 18, ChestUi.CRAFT_VIEW, 72);
            var tip = ChestUi.blank(List.of(line("미리보기", NamedTextColor.AQUA), line("무기를 눈앞에 띄워 돌려 봅니다.", NamedTextColor.WHITE), line("나에게만 보입니다.", NamedTextColor.GRAY)));
            for (int c = 1; c <= 4; c++) page.add(new Placed(c, BUTTONS, tip, q -> plugin.showcase().open(q, r.sample, back -> open(back, group, kind, pick))));
        }
        art.put(7 + 5 * 18, missing == null ? ChestUi.CRAFT_MAKE : ChestUi.CRAFT_MAKE + 1, 54);
        var tip = new ArrayList<Component>();
        if (missing == null) {
            tip.add(line(r.name + " 제작", r.color));
            tip.add(line("반드시 성공합니다.", NamedTextColor.WHITE));
        } else {
            tip.add(line("아직 만들 수 없습니다", NamedTextColor.GRAY));
            tip.add(line(missing, NamedTextColor.RED));
        }
        if (r.tool == null) tip.add(plugin.smith().craftLine(p));
        else if (r.base == null && used == null) tip.add(line("쓰던 도구를 주 손에 들고 만들면 강화가 이어집니다.", NamedTextColor.GRAY));
        for (int c = 5; c <= 7; c++) page.add(new Placed(c, BUTTONS, ChestUi.blank(tip), q -> craft(q, group, kind, pick, r, used)));

        var ui = new ChestUi.Page(6, art).exit(0, p, plugin.menu());
        for (var it : page) ui.set(it.col, it.row, it.item, it.action);
        ui.open(p);
    }

    private void turn(Player p, Group group, int kind, int grade) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        open(p, group, kind, grade);
    }

    /** 칸의 바탕. row: 0 종류, 1 등급, 2 드는 것 */
    private static void cell(ChestUi.Art art, int col, int row) { art.put(7 + col * 18, ChestUi.CRAFT_SLOT + row, 18); }

    private record Placed(int col, int row, ItemStack item, java.util.function.Consumer<Player> action) {}

    private record Cost(ItemStack item, boolean enough) {}

    /** @param from 얻는 곳, 적을 것이 없으면 null */
    private static Cost part(ItemStack icon, Component name, int have, int need, String from) {
        boolean ok = have >= need;
        var text = new ArrayList<Component>(List.of(name, line("가진 것 " + have + " / " + need + (ok ? "" : "   " + (need - have) + "개 부족"), ok ? NamedTextColor.GREEN : NamedTextColor.RED)));
        if (from != null) text.add(line(from, NamedTextColor.GRAY));
        return new Cost(ChestUi.label(icon, text), ok);
    }

    /** 등급 칸: 완성품 그림에 능력과 지금 만들 수 있는지를 적는다 */
    private ItemStack choice(Player p, Recipe r) {
        var why = missing(p, r);
        var text = new ArrayList<Component>();
        text.add(line(r.name, r.color));
        text.addAll(change(r));
        text.add(why == null ? line("✔ 지금 만들 수 있습니다", NamedTextColor.GREEN) : line(why, NamedTextColor.RED));
        return ChestUi.label(r.sample.clone(), text);
    }

    private List<Component> change(Recipe r) {
        if (r.up != null) return r.up.change();
        if (r.tool != null) return List.of(line(Tools.bonus(plugin.careersConfig().tools().grades().get(r.tool.grade() - 1)), NamedTextColor.WHITE));
        var def = plugin.gear().of(r.sample);
        return def == null ? List.of() : List.of(Gear.oneLine(Gear.statLines(def.stats())));
    }

    /** 고른 등급 칸: 가진 장비로 만들었을 때의 모습 그대로 */
    private ItemStack result(Recipe r, ItemStack from) {
        var note = new ArrayList<Component>(List.of(line("완성품", NamedTextColor.YELLOW)));
        note.addAll(change(r));
        return noted(raise(r, from), note);
    }

    /** 재료 장비를 완성품으로 바꾼다 */
    private ItemStack raise(Recipe r, ItemStack from) {
        if (r.tool == null) return plugin.weapons().upgrade(from).apply().apply(from);
        plugin.tools().set(from, r.tool.job(), r.tool.grade());
        return from;
    }

    /** 아이템의 원래 설명 위에 몇 줄을 더 적는다 */
    private static ItemStack noted(ItemStack item, List<Component> note) {
        item.editMeta(m -> {
            var lore = new ArrayList<>(note);
            if (m.lore() != null) lore.addAll(m.lore());
            m.lore(lore);
        });
        return item;
    }

    // ── 만들기 ──

    /** 누른 순간의 장비와 재료로 다시 확인하고 만든다. shown: 창에 보이던 재료 장비 (처음부터 만들 때는 null) */
    private void craft(Player p, Group group, int kind, int grade, Recipe r, ItemStack shown) {
        var inv = p.getInventory();
        var missing = missing(p, r);
        int slot = find(p, r), empty = inv.firstEmpty();
        if (missing == null && (slot < 0 ? shown != null : !inv.getItem(slot).isSimilar(shown))) missing = "재료 장비가 바뀌었습니다. 다시 확인해 주세요.";
        int extra = slot < 0 ? 0 : inv.getItem(slot).getAmount() - 1;
        if (missing == null && empty < 0 && (slot < 0 || extra > 0)) missing = slot < 0 ? "인벤토리에 빈 칸이 필요합니다." : "겹친 장비를 나눌 빈 칸이 인벤토리에 필요합니다.";
        if (missing != null) {
            p.sendMessage(line(missing, NamedTextColor.RED));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.5f);
            open(p, group, kind, grade);
            return;
        }
        if (extra > 0) inv.setItem(empty, inv.getItem(slot).asQuantity(extra));
        if (r.raw != null) {
            r.raw.needs().forEach((m, n) -> Cooking.take(p, m, n));
            plugin.profiles().get(p).spendGold(r.raw.gold());
        } else plugin.weapons().pay(p, r.tier);
        boolean raised = slot >= 0;
        var item = raised ? raise(r, inv.getItem(slot).asOne()) : r.sample.clone();
        var text = new ArrayList<Component>(List.of(line(r.name + " 완성!", r.color)));
        if (raised) text.add(line("강화 수치가 그대로 이어졌습니다.", NamedTextColor.WHITE));
        if (r.tool == null) {
            var master = plugin.smith().master(p);
            boolean gift = master != null && plugin.rolls().bless(item, plugin.smith().luck(p), plugin.config().smithing().quality(r.tier.id()), ThreadLocalRandom.current());
            plugin.smith().sign(p, master, item);
            plugin.smith().worked(p, r.tier.craft() ? 100 : r.raw != null ? 5 : 20);
            text.add(plugin.weapons().signature(item));
            if (gift) {
                text.add(line("대장장이 " + master.getName() + "의 솜씨로 세공 옵션이 붙었습니다.", NamedTextColor.AQUA));
                text.addAll(plugin.rolls().lines(item, Rolls.Kind.REFINE));
            } else if (master != null) text.add(line("원래 붙어 있던 세공이 더 좋아 그대로 두었습니다.", NamedTextColor.AQUA));
        } else text.add(line("자기 일을 할 때 손에 들면 " + Tools.bonus(plugin.careersConfig().tools().grades().get(r.tool.grade() - 1)), NamedTextColor.WHITE));
        inv.setItem(raised ? slot : empty, item);
        if (r.up != null) plugin.quests().progress(p, QuestConfig.Type.PROMOTE, r.tier.id(), 1);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 0.7f);
        if (r.tool == null && r.tier.craft()) { // 최종 등급만 온 서버에 알린다
            p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 0.8f);
            plugin.getServer().broadcast(plugin.config().message("weapon-crafted", ph("player", p.getName()), ph("weapon", r.name)));
        }
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 3, 1, null);
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(text)), List.of(),
                List.of(plugin.ui().button("제작 창으로", NamedTextColor.WHITE, 150, q -> open(q, group, kind, grade))), 1, null);
    }
}
