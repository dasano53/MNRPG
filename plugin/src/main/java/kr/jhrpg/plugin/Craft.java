package kr.jhrpg.plugin;

import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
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
 * 장비 제작 창 (/제작). 등급마다 한 장이고 윗줄의 책갈피로 넘긴다.
 * 첫 등급은 캐거나 모은 원재료로 처음부터 만들고 (gear.yml 의 raw-costs), 그 위는 바로 아래 등급의 같은 장비를
 * 가방이나 입은 갑옷에서 찾아 바꾸므로 강화 수치가 이어진다.
 * 대장장이가 만들거나 도운 장비에는 세공 옵션이 붙고 그 이름이 새겨진다 (Smith.sign). 옵션의 품질은 등급이 정한다.
 */
public final class Craft {
    /** 무기 7개는 둘째 줄, 방어구 4개와 장신구 3개는 셋째 줄 (tools/gen_gui.py 의 craft) */
    private static final int COLS = 7;
    /** 책갈피 칸 수 (첫 줄의 1번 칸부터) */
    private static final int TABS = 6;

    private final JhRpgPlugin plugin;

    Craft(JhRpgPlugin plugin) { this.plugin = plugin; }

    /**
     * 만드는 법 하나. cell: 고르는 칸 (0~6 무기, 7~13 방어구·장신구), sample: 완성품,
     * base: 재료가 되는 아래 등급 장비의 견본과 거기서 올라가는 길 up, raw: 원재료로 처음부터 만들 때. 둘 중 하나만 있다
     */
    private record Recipe(int cell, String name, ItemStack sample, ItemStack base, Weapons.Upgrade up, GearConfig.Raw raw, GearConfig.Tier tier, int level) {}

    /** 책갈피 한 장 */
    private record Kit(String name, GearConfig.Tier tier, int level, List<Recipe> recipes) {}

    private List<Kit> kits() {
        var cfg = plugin.gearConfig();
        var tiers = cfg.tiers();
        var out = new ArrayList<Kit>();
        // 첫 등급: 방어구의 모습(견습, 순찰대)마다 한 장. 무기와 장신구는 첫 장에 놓는다
        var first = tiers.getFirst();
        cfg.raws().forEach((look, raw) -> {
            if (raw.name() == null) return;
            var list = new ArrayList<Recipe>();
            if (out.isEmpty() && cfg.raws().containsKey("weapon")) for (var type : WeaponType.values())
                list.add(new Recipe(type.ordinal(), first.weaponName(type), plugin.weapons().create(type, first), null, null, cfg.raws().get("weapon"), first, first.level()));
            for (var def : cfg.gear().values()) {
                if (def.tier() == null || !def.tier().id().equals(first.id())) continue;
                var cost = !def.slot().accessory() ? look.equals(def.look()) ? raw : null : out.isEmpty() ? cfg.raws().get("accessory") : null;
                if (cost != null) list.add(new Recipe(COLS + def.slot().ordinal(), def.name(), plugin.gear().create(def), null, null, cost, first, def.level()));
            }
            if (!list.isEmpty()) out.add(new Kit(raw.name(), first, list.stream().mapToInt(Recipe::level).max().orElse(1), list));
        });
        for (int i = 1; i < tiers.size(); i++) {
            var list = new ArrayList<Recipe>();
            for (var type : WeaponType.values()) list.add(from(type.ordinal(), plugin.weapons().create(type, tiers.get(i - 1))));
            for (var def : cfg.gear().values()) {
                int cell = COLS + def.slot().ordinal();
                if (def.tier() == null || !def.tier().id().equals(tiers.get(i - 1).id()) || cfg.next(def) == null || list.stream().anyMatch(r -> r.cell == cell)) continue;
                list.add(from(cell, plugin.gear().create(def)));
            }
            out.add(new Kit(tiers.get(i).name(), tiers.get(i), tiers.get(i).level(), list));
        }
        return out.subList(0, Math.min(TABS, out.size()));
    }

    private Recipe from(int cell, ItemStack base) {
        var up = plugin.weapons().upgrade(base);
        return new Recipe(cell, up.to(), up.apply().apply(base.clone()), base, up, null, up.tier(), up.tier().level());
    }

    /** 재료로 쓸 장비가 있는 칸 (입은 갑옷 포함), 없으면 -1. 주 손에 든 것이 먼저, 그다음은 가장 많이 강화한 것 */
    private int find(Player p, Recipe r) {
        if (r.raw != null) return -1;
        var inv = p.getInventory();
        int best = -1, most = -1;
        for (int slot = 0; slot < inv.getSize(); slot++) {
            var item = inv.getItem(slot);
            var up = item == null || item.isEmpty() ? null : plugin.weapons().upgrade(item);
            if (up == null || !up.to().equals(r.name)) continue;
            if (slot == inv.getHeldItemSlot()) return slot;
            int total = Weapons.total(plugin.weapons().enhancement(item));
            if (total > most) {
                best = slot;
                most = total;
            }
        }
        return best;
    }

    /** 지금 만들 수 없는 까닭, 만들 수 있으면 null */
    private String missing(Player p, Recipe r) {
        if (r.raw == null) return find(p, r) < 0 ? "재료 장비가 없습니다: " + r.up.from() : plugin.weapons().missing(p, r.tier);
        var profile = plugin.profiles().get(p);
        if (profile == null || profile.level() < r.level) return "Lv." + r.level + " 부터 할 수 있습니다.";
        for (var e : r.raw.needs().entrySet()) if (Cooking.have(p, e.getKey()) < e.getValue()) return "재료가 모자랍니다.";
        return profile.gold() < r.raw.gold() ? "골드가 부족합니다. (필요 " + r.raw.gold() + "G)" : null;
    }

    // ── 창 ──

    /** 손에 든 장비로 만들 것, 지금 만들 수 있는 것, 재료 장비가 있는 것 차례로 골라 둔다. 없으면 레벨에 맞는 장을 편다 */
    public void open(Player p) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var kits = kits();
        int kit = 0, cell = -1, best = 0, held = p.getInventory().getHeldItemSlot();
        for (int k = 0; k < kits.size(); k++) {
            if (best == 0 && kits.get(k).level <= profile.level()) kit = k;
            for (var r : kits.get(k).recipes) {
                int slot = find(p, r);
                int score = slot >= 0 && slot == held ? 3 : missing(p, r) == null ? 2 : slot >= 0 ? 1 : 0;
                if (score == 0 || score < best || score == best && kit == k) continue; // 같으면 높은 등급의 첫 칸
                best = score;
                kit = k;
                cell = r.cell;
            }
        }
        open(p, kit, cell);
    }

    /** cell 에 만들 것이 없으면 그 장의 첫 번째를 고른다 */
    private void open(Player p, int tab, int cell) {
        var kits = kits();
        if (tab >= kits.size() || plugin.profiles().get(p) == null) return;
        var kit = kits.get(tab);
        var r = kit.recipes.stream().filter(x -> x.cell == cell).findFirst().orElse(kit.recipes.getFirst());
        int slot = find(p, r);
        var used = slot < 0 ? null : p.getInventory().getItem(slot).asOne();
        var missing = missing(p, r);
        boolean weapon = r.cell < COLS;

        var art = new ChestUi.Art(ChestUi.CRAFT_TOP, ChestUi.CRAFT_BODY);
        art.frame(1 + tab, ChestUi.BOOK_TAB);
        var page = new ArrayList<Placed>();
        for (int i = 0; i < kits.size(); i++) {
            int n = i;
            var k = kits.get(i);
            long can = k.recipes.stream().filter(x -> missing(p, x) == null).count();
            var icon = k.recipes.stream().filter(x -> x.cell == COLS + 1).findFirst().orElse(k.recipes.getFirst()).sample.clone(); // 흉갑
            page.add(new Placed(1 + i, 0, ChestUi.label(icon, List.of(line(k.name + " 장비", TextColor.color(k.tier.color())),
                    line("Lv." + k.level + " 부터", plugin.profiles().get(p).level() >= k.level ? NamedTextColor.WHITE : NamedTextColor.RED),
                    can > 0 ? line("지금 " + can + "가지를 만들 수 있습니다", NamedTextColor.GREEN) : line("지금 만들 수 있는 것이 없습니다", NamedTextColor.GRAY))), q -> {
                q.playSound(q.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.1f);
                open(q, n, r.cell);
            }));
        }
        for (var x : kit.recipes) {
            if (x == r) art.frame(1 + x.cell % COLS, ChestUi.CRAFT_PICK + x.cell / COLS);
            else if (missing(p, x) == null) art.frame(1 + x.cell % COLS, ChestUi.CRAFT_READY + x.cell / COLS);
            page.add(new Placed(1 + x.cell % COLS, 1 + x.cell / COLS, choice(p, x, x == r), q -> {
                q.playSound(q.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
                open(q, tab, x.cell);
            }));
        }

        if (r.raw != null) page.add(new Placed(2, 3, ChestUi.label(ItemStack.of(Material.CRAFTING_TABLE), List.of(line("원재료로 만듭니다", NamedTextColor.YELLOW),
                line("재료가 되는 장비가 필요 없습니다.", NamedTextColor.GRAY))), null));
        else {
            art.frame(2, slot < 0 ? ChestUi.CRAFT_BASE + 1 : ChestUi.CRAFT_BASE);
            page.add(new Placed(2, 3, used == null
                    ? ChestUi.label(r.base.clone(), List.of(line(r.up.from(), NamedTextColor.RED), line("재료 장비가 가방에 없습니다.", NamedTextColor.WHITE),
                            line(tab > 0 ? "앞 장에서 만들거나 던전에서 얻습니다." : "던전에서 얻습니다.", NamedTextColor.GRAY)))
                    : noted(used.clone(), List.of(line("재료로 쓸 장비", NamedTextColor.YELLOW), line("강화 수치와 세공·각인이 그대로 이어집니다.", NamedTextColor.GRAY),
                            line("다른 것을 쓰려면 주 손에 들고 여세요.", NamedTextColor.GRAY))), null));
        }
        var note = new ArrayList<Component>(List.of(line("완성품", NamedTextColor.YELLOW)));
        if (r.up != null) note.addAll(r.up.change());
        page.add(new Placed(6, 3, noted(used == null ? r.sample.clone() : plugin.weapons().upgrade(used).apply().apply(used.clone()), note), null));

        int col = 1;
        if (r.raw != null) for (var e : r.raw.needs().entrySet()) {
            if (col > 5) break;
            part(page, art, col++, ItemStack.of(e.getKey(), Math.clamp(e.getValue(), 1, 64)), Component.translatable(e.getKey().translationKey(), NamedTextColor.WHITE).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false),
                    Cooking.have(p, e.getKey()), e.getValue(), "얻는 곳: 채광");
        }
        else for (var e : r.tier.cost().entrySet()) {
            if (col > 5) break;
            var part = plugin.gearConfig().parts().get(e.getKey());
            part(page, art, col++, plugin.weapons().part(part, Math.clamp(e.getValue(), 1, 64)), line(part.name(), TextColor.color(part.color())),
                    plugin.weapons().countParts(p, e.getKey()), e.getValue(), "얻는 곳: " + part.from());
        }
        long gold = plugin.profiles().get(p).gold(), cost = r.raw != null ? r.raw.gold() : r.tier.gold();
        art.frame(7, gold >= cost ? ChestUi.CRAFT_PART : ChestUi.CRAFT_PART + 1);
        page.add(new Placed(7, 4, ChestUi.label(ItemStack.of(Material.GOLD_INGOT), List.of(line("제작 비용", NamedTextColor.GOLD),
                line(String.format(Locale.ROOT, "가진 것 %,d / %,dG", gold, cost), gold >= cost ? NamedTextColor.GREEN : NamedTextColor.RED))), null));

        if (weapon) {
            art.put(7 + 18, ChestUi.CRAFT_VIEW, 72);
            var tip = ChestUi.blank(List.of(line("미리보기", NamedTextColor.AQUA), line("무기를 눈앞에 띄워 돌려 봅니다.", NamedTextColor.WHITE), line("나에게만 보입니다.", NamedTextColor.GRAY)));
            for (int c = 1; c <= 4; c++) page.add(new Placed(c, 5, tip, q -> plugin.showcase().open(q, r.sample, back -> open(back, tab, r.cell))));
        }
        art.put(7 + 5 * 18, missing == null ? ChestUi.CRAFT_MAKE : ChestUi.CRAFT_MAKE + 1, 54);
        var make = ChestUi.blank(missing == null
                ? List.of(line(r.name + " 제작", TextColor.color(r.tier.color())), line("반드시 성공합니다.", NamedTextColor.WHITE), plugin.smith().craftLine(p))
                : List.of(line("아직 만들 수 없습니다", NamedTextColor.GRAY), line(missing, NamedTextColor.RED)));
        for (int c = 5; c <= 7; c++) page.add(new Placed(c, 5, make, q -> craft(q, tab, r, used)));
        page.add(new Placed(8, 0, ChestUi.label(ItemStack.of(Material.ANVIL), List.of(line("대장장이의 솜씨", NamedTextColor.AQUA), plugin.smith().craftLine(p),
                line("누르면 곁의 대장장이에게 의뢰합니다.", NamedTextColor.GRAY))), plugin.smith()::openCommission));

        var ui = new ChestUi.Page(6, art).exit(0, p, plugin.menu());
        for (var it : page) ui.set(it.col, it.row, it.item, it.action);
        ui.open(p);
    }

    /** 재료 한 칸 */
    private static void part(List<Placed> page, ChestUi.Art art, int col, ItemStack icon, Component name, int have, int need, String from) {
        boolean ok = have >= need;
        art.frame(col, ok ? ChestUi.CRAFT_PART : ChestUi.CRAFT_PART + 1);
        page.add(new Placed(col, 4, ChestUi.label(icon, List.of(name,
                line("가진 것 " + have + " / " + need + (ok ? "" : "   " + (need - have) + "개 부족"), ok ? NamedTextColor.GREEN : NamedTextColor.RED),
                line(from, NamedTextColor.GRAY))), null));
    }

    private record Placed(int col, int row, ItemStack item, java.util.function.Consumer<Player> action) {}

    /** 고르는 칸: 완성품 그림에 지금 만들 수 있는지를 적는다 */
    private ItemStack choice(Player p, Recipe r, boolean picked) {
        var why = missing(p, r);
        var text = new ArrayList<Component>();
        text.add(line(r.name, TextColor.color(r.tier.color())));
        if (r.up != null) text.addAll(r.up.change());
        else if (plugin.gear().of(r.sample) != null) text.add(Gear.oneLine(Gear.statLines(plugin.gear().of(r.sample).stats())));
        text.add(why == null ? line("✔ 지금 만들 수 있습니다", NamedTextColor.GREEN) : line(why, NamedTextColor.RED));
        text.add(line(picked ? "고른 장비" : "누르면 고릅니다", NamedTextColor.GRAY));
        return ChestUi.label(r.sample.clone(), text);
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

    /** 누른 순간의 장비와 재료로 다시 확인하고 만든다. shown: 창에 보이던 재료 장비 (원재료로 만들 때는 null) */
    private void craft(Player p, int tab, Recipe r, ItemStack shown) {
        var inv = p.getInventory();
        var missing = missing(p, r);
        int slot = find(p, r), empty = inv.firstEmpty();
        if (missing == null && r.raw == null && !inv.getItem(slot).isSimilar(shown)) missing = "재료 장비가 바뀌었습니다. 다시 확인해 주세요.";
        int extra = slot < 0 ? 0 : inv.getItem(slot).getAmount() - 1;
        if (missing == null && empty < 0 && (r.raw != null || extra > 0)) missing = r.raw != null ? "인벤토리에 빈 칸이 필요합니다." : "겹친 장비를 나눌 빈 칸이 인벤토리에 필요합니다.";
        if (missing != null) {
            p.sendMessage(line(missing, NamedTextColor.RED));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.5f);
            open(p, tab, r.cell);
            return;
        }
        ItemStack item;
        if (r.raw != null) {
            slot = empty;
            r.raw.needs().forEach((m, n) -> Cooking.take(p, m, n));
            plugin.profiles().get(p).spendGold(r.raw.gold());
            item = r.sample.clone();
        } else {
            if (extra > 0) inv.setItem(empty, inv.getItem(slot).asQuantity(extra));
            plugin.weapons().pay(p, r.tier);
            var from = inv.getItem(slot).asOne();
            item = plugin.weapons().upgrade(from).apply().apply(from);
        }
        var master = plugin.smith().master(p);
        boolean gift = master != null && plugin.rolls().bless(item, plugin.smith().luck(p), plugin.config().smithing().quality(r.tier.id()), ThreadLocalRandom.current());
        plugin.smith().sign(p, master, item);
        inv.setItem(slot, item);
        plugin.smith().worked(p, r.tier.craft() ? 100 : r.raw != null ? 5 : 20);
        if (r.raw == null) plugin.quests().progress(p, QuestConfig.Type.PROMOTE, r.tier.id(), 1);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 0.7f);
        if (r.tier.craft()) { // 최종 등급만 온 서버에 알린다
            p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 0.8f);
            plugin.getServer().broadcast(plugin.config().message("weapon-crafted", ph("player", p.getName()), ph("weapon", r.name)));
        }
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 3, 1, null);
        var text = new ArrayList<Component>(List.of(line(r.name + " 완성!", TextColor.color(r.tier.color()))));
        if (r.raw == null) text.add(line("강화 수치가 그대로 이어졌습니다.", NamedTextColor.WHITE));
        text.add(plugin.weapons().signature(item));
        if (gift) {
            text.add(line("대장장이 " + master.getName() + "의 솜씨로 세공 옵션이 붙었습니다.", NamedTextColor.AQUA));
            text.addAll(plugin.rolls().lines(item, Rolls.Kind.REFINE));
        } else if (master != null) text.add(line("원래 붙어 있던 세공이 더 좋아 그대로 두었습니다.", NamedTextColor.AQUA));
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(text)), List.of(),
                List.of(plugin.ui().button("제작 창으로", NamedTextColor.WHITE, 150, q -> open(q, tab, r.cell))), 1, null);
    }
}
