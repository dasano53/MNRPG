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
 * 최종 장비 제작 창 (/제작). gear.yml 에서 craft: true 인 등급을 만든다.
 * 바로 아래 등급의 같은 장비를 가방이나 입은 갑옷에서 찾아 바꾸므로 강화 수치가 이어진다.
 * 대장장이가 만들거나 도운 장비에는 좋은 세공 옵션이 붙고 그 이름이 새겨진다 (Smith.sign).
 */
public final class Craft {
    /** 무기 7개는 둘째 줄, 방어구 4개와 장신구 3개는 셋째 줄 (tools/gen_gui.py 의 craft) */
    private static final int COLS = 7;

    private final JhRpgPlugin plugin;

    Craft(JhRpgPlugin plugin) { this.plugin = plugin; }

    /** 제작으로 만드는 등급, 없으면 null */
    GearConfig.Tier tier() {
        return plugin.gearConfig().tiers().stream().filter(GearConfig.Tier::craft).findFirst().orElse(null);
    }

    /** 만들 수 있는 것마다 재료가 되는 바로 아래 등급 장비 */
    private List<ItemStack> bases(GearConfig.Tier tier) {
        var tiers = plugin.gearConfig().tiers();
        var base = tiers.get(tiers.indexOf(tier) - 1);
        var out = new ArrayList<ItemStack>();
        for (var type : WeaponType.values()) out.add(plugin.weapons().create(type, base));
        for (var def : plugin.gearConfig().gear().values()) {
            var next = plugin.gearConfig().next(def);
            if (next != null && next.tier().craft()) out.add(plugin.gear().create(def));
        }
        return out;
    }

    /** 재료로 쓸 장비가 있는 칸 (입은 갑옷 포함), 없으면 -1. 주 손에 든 것이 먼저, 그다음은 가장 많이 강화한 것 */
    private int find(Player p, Weapons.Upgrade wanted) {
        var inv = p.getInventory();
        int best = -1, most = -1;
        for (int slot = 0; slot < inv.getSize(); slot++) {
            var item = inv.getItem(slot);
            var up = item == null || item.isEmpty() ? null : plugin.weapons().upgrade(item);
            if (up == null || !up.to().equals(wanted.to()) || !up.from().equals(wanted.from())) continue;
            if (slot == inv.getHeldItemSlot()) return slot;
            int total = Weapons.total(plugin.weapons().enhancement(item));
            if (total > most) {
                best = slot;
                most = total;
            }
        }
        return best;
    }

    private boolean ready(Player p, Weapons.Upgrade up) { return find(p, up) >= 0 && plugin.weapons().missing(p, up.tier()) == null; }

    // ── 창 ──

    /** 손에 든 장비로 만들 것, 지금 만들 수 있는 것, 재료 장비가 있는 것 차례로 골라 둔다 */
    public void open(Player p) {
        var tier = tier();
        if (tier == null) {
            p.sendMessage(line("지금은 제작할 수 있는 장비가 없습니다.", NamedTextColor.RED));
            return;
        }
        var ups = bases(tier).stream().map(plugin.weapons()::upgrade).toList();
        int held = p.getInventory().getHeldItemSlot(), pick = 0, best = 0;
        for (int i = 0; i < ups.size(); i++) {
            int slot = find(p, ups.get(i));
            int score = slot < 0 ? 0 : slot == held ? 3 : ready(p, ups.get(i)) ? 2 : 1;
            if (score > best) {
                best = score;
                pick = i;
            }
        }
        open(p, pick);
    }

    private void open(Player p, int pick) {
        var tier = tier();
        if (tier == null || plugin.profiles().get(p) == null) return;
        var bases = bases(tier);
        var base = bases.get(pick);
        var up = plugin.weapons().upgrade(base);
        int slot = find(p, up);
        var used = slot < 0 ? null : p.getInventory().getItem(slot).asOne();
        var missing = slot < 0 ? "재료 장비가 없습니다: " + up.from() : plugin.weapons().missing(p, up.tier());
        boolean weapon = plugin.weapons().of(base) != null;
        var color = TextColor.color(tier.color());

        var art = new ChestUi.Art(ChestUi.CRAFT_TOP, ChestUi.CRAFT_BODY);
        for (int i = 0; i < bases.size(); i++) if (i != pick && ready(p, plugin.weapons().upgrade(bases.get(i)))) art.frame(1 + i % COLS, ChestUi.CRAFT_READY + i / COLS);
        art.frame(1 + pick % COLS, ChestUi.CRAFT_PICK + pick / COLS);
        art.frame(2, slot < 0 ? ChestUi.CRAFT_BASE + 1 : ChestUi.CRAFT_BASE);
        var page = new ArrayList<Placed>();

        for (int i = 0; i < bases.size(); i++) {
            int n = i;
            page.add(new Placed(1 + i % COLS, 1 + i / COLS, choice(p, bases.get(i), i == pick), q -> {
                q.playSound(q.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
                open(q, n);
            }));
        }
        page.add(new Placed(2, 3, used == null
                ? ChestUi.label(base.clone(), List.of(line(up.from(), NamedTextColor.RED), line("재료 장비가 가방에 없습니다.", NamedTextColor.WHITE),
                        line(weapon ? "강화 창(/강화)에서 승급해 만듭니다." : "던전에서 얻거나 강화 창(/강화)에서 승급합니다.", NamedTextColor.GRAY)))
                : noted(used.clone(), List.of(line("재료로 쓸 장비", NamedTextColor.YELLOW), line("강화 수치와 세공·각인이 그대로 이어집니다.", NamedTextColor.GRAY),
                        line("다른 것을 쓰려면 주 손에 들고 여세요.", NamedTextColor.GRAY))), null));
        var note = new ArrayList<>(up.change());
        note.addFirst(line("완성품", NamedTextColor.YELLOW));
        page.add(new Placed(6, 3, noted(up.apply().apply(used == null ? base.clone() : used.clone()), note), null));

        int col = 1;
        for (var e : up.tier().cost().entrySet()) {
            if (col > 5) break;
            var part = plugin.gearConfig().parts().get(e.getKey());
            int have = plugin.weapons().countParts(p, e.getKey());
            boolean ok = have >= e.getValue();
            art.frame(col, ok ? ChestUi.CRAFT_PART : ChestUi.CRAFT_PART + 1);
            page.add(new Placed(col++, 4, ChestUi.label(plugin.weapons().part(part, Math.clamp(e.getValue(), 1, 64)), List.of(
                    line(part.name(), TextColor.color(part.color())),
                    line("가진 것 " + have + " / " + e.getValue() + (ok ? "" : "   " + (e.getValue() - have) + "개 부족"), ok ? NamedTextColor.GREEN : NamedTextColor.RED),
                    line("얻는 곳: " + part.from(), NamedTextColor.GRAY))), null));
        }
        long gold = plugin.profiles().get(p).gold();
        boolean paid = gold >= up.tier().gold();
        art.frame(7, paid ? ChestUi.CRAFT_PART : ChestUi.CRAFT_PART + 1);
        page.add(new Placed(7, 4, ChestUi.label(ItemStack.of(Material.GOLD_INGOT), List.of(line("제작 비용", NamedTextColor.GOLD),
                line(String.format(Locale.ROOT, "가진 것 %,d / %,dG", gold, up.tier().gold()), paid ? NamedTextColor.GREEN : NamedTextColor.RED))), null));

        if (weapon) {
            art.put(7 + 18, ChestUi.CRAFT_VIEW, 72);
            var shown = up.apply().apply(base.clone());
            var tip = ChestUi.blank(List.of(line("미리보기", NamedTextColor.AQUA), line("무기를 눈앞에 띄워 돌려 봅니다.", NamedTextColor.WHITE), line("나에게만 보입니다.", NamedTextColor.GRAY)));
            for (int c = 1; c <= 4; c++) page.add(new Placed(c, 5, tip, q -> plugin.showcase().open(q, shown, r -> open(r, pick))));
        }
        art.put(7 + 5 * 18, missing == null ? ChestUi.CRAFT_MAKE : ChestUi.CRAFT_MAKE + 1, 54);
        var make = ChestUi.blank(missing == null
                ? List.of(line(up.to() + " 제작", color), line("반드시 성공합니다.", NamedTextColor.WHITE), plugin.smith().craftLine(p))
                : List.of(line("아직 만들 수 없습니다", NamedTextColor.GRAY), line(missing, NamedTextColor.RED)));
        for (int c = 5; c <= 7; c++) page.add(new Placed(c, 5, make, q -> craft(q, pick, used)));
        page.add(new Placed(8, 0, ChestUi.label(ItemStack.of(Material.ANVIL), List.of(line("대장장이의 솜씨", NamedTextColor.AQUA), plugin.smith().craftLine(p),
                line("누르면 곁의 대장장이에게 의뢰합니다.", NamedTextColor.GRAY))), plugin.smith()::openCommission));

        var ui = new ChestUi.Page(6, art).exit(0, p, plugin.menu());
        for (var it : page) ui.set(it.col, it.row, it.item, it.action);
        ui.open(p);
    }

    private record Placed(int col, int row, ItemStack item, java.util.function.Consumer<Player> action) {}

    /** 고르는 칸: 완성품 그림에 지금 만들 수 있는지를 적는다 */
    private ItemStack choice(Player p, ItemStack base, boolean picked) {
        var up = plugin.weapons().upgrade(base);
        var why = find(p, up) < 0 ? "재료 장비가 없습니다: " + up.from() : plugin.weapons().missing(p, up.tier());
        var text = new ArrayList<Component>();
        text.add(line(up.to(), TextColor.color(up.tier().color())));
        text.addAll(up.change());
        text.add(why == null ? line("✔ 지금 만들 수 있습니다", NamedTextColor.GREEN) : line(why, NamedTextColor.RED));
        text.add(line(picked ? "고른 장비" : "누르면 고릅니다", NamedTextColor.GRAY));
        return ChestUi.label(up.apply().apply(base.clone()), text);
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

    /** 누른 순간의 장비와 재료로 다시 확인하고 만든다. shown: 창에 보이던 재료 장비 */
    private void craft(Player p, int pick, ItemStack shown) {
        if (tier() == null) return;
        var up = plugin.weapons().upgrade(bases(tier()).get(pick));
        var tier = up.tier(); // 값은 무기·방어구·장신구마다 다르다
        var inv = p.getInventory();
        int slot = find(p, up);
        var missing = slot < 0 ? "재료 장비가 없습니다: " + up.from() : plugin.weapons().missing(p, tier);
        if (missing == null && !inv.getItem(slot).isSimilar(shown)) missing = "재료 장비가 바뀌었습니다. 다시 확인해 주세요.";
        int extra = slot < 0 ? 0 : inv.getItem(slot).getAmount() - 1, empty = inv.firstEmpty();
        if (missing == null && extra > 0 && empty < 0) missing = "겹친 장비를 나눌 빈 칸이 인벤토리에 필요합니다.";
        if (missing != null) {
            p.sendMessage(line(missing, NamedTextColor.RED));
            p.playSound(p, Sound.BLOCK_NOTE_BLOCK_BASS, 0.7f, 0.5f);
            open(p, pick);
            return;
        }
        if (extra > 0) inv.setItem(empty, inv.getItem(slot).asQuantity(extra));
        plugin.weapons().pay(p, tier);
        var item = up.apply().apply(inv.getItem(slot).asOne());
        var master = plugin.smith().master(p);
        boolean gift = master != null && plugin.rolls().bless(item, plugin.smith().luck(p), plugin.config().smithing().craftQuality(), ThreadLocalRandom.current());
        plugin.smith().sign(p, master, item);
        inv.setItem(slot, item);
        plugin.smith().worked(p, 100);
        plugin.quests().progress(p, QuestConfig.Type.PROMOTE, tier.id(), 1);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 0.7f);
        p.getWorld().playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 0.8f);
        plugin.sprites().play(p.getLocation().add(0, p.getHeight() + 0.8, 0), "item-upgrade", 3, 1, null);
        plugin.getServer().broadcast(plugin.config().message("weapon-crafted", ph("player", p.getName()), ph("weapon", up.to())));
        var text = new ArrayList<Component>(List.of(line(up.to() + " 완성!", TextColor.color(tier.color())), line("강화 수치가 그대로 이어졌습니다.", NamedTextColor.WHITE), plugin.weapons().signature(item)));
        if (gift) {
            text.add(line("대장장이 " + master.getName() + "의 솜씨로 세공 옵션이 붙었습니다.", NamedTextColor.AQUA));
            text.addAll(plugin.rolls().lines(item, Rolls.Kind.REFINE));
        } else if (master != null) text.add(line("원래 붙어 있던 세공이 더 좋아 그대로 두었습니다.", NamedTextColor.AQUA));
        plugin.ui().show(p, Board.Art.FORGE_SUCCESS, item, List.of(Ui.text(text)), List.of(),
                List.of(plugin.ui().button("제작 창으로", NamedTextColor.WHITE, 150, q -> open(q, pick))), 1, null);
    }
}
