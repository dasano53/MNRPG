package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.core.Enhancement;
import kr.jhrpg.plugin.Careers.Career;
import kr.jhrpg.plugin.RpgConfig.NodeDef;
import kr.jhrpg.plugin.RpgConfig.NodeEffect;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 직업 도구(careers.yml 의 tools): /직업 창에서 장만하고 다듬는 곡괭이·낫·손질칼·낚싯대. 자기 일에 들면 덤과 대박이 는다.
 * 부서지지 않고, 다 닳으면 손질할 때까지 덤이 없다. 단계는 물건에 jhrpg:job_tool = "MINER 1" 로 적으므로 Career 의 이름을 바꾸지 않는다.
 * 곡괭이와 낚싯대 강화. 방식은 무기와 같고(EnhanceGui) 바닐라 도구를 그대로 강화한다.
 * 노드는 config.yml 의 pickaxe-node-effects, rod-node-effects.
 */
final class Tools implements Listener {
    private final JhRpgPlugin plugin;
    private final NamespacedKey speedKey, jobKey;

    record Grade(int level, long gold, double extra, double jackpot, long repair) {}

    record Made(String name, Map<Material, Integer> needs) {}

    record JobTools(List<Grade> grades, Map<Career, List<Made>> made) {
        static JobTools load(FileConfiguration c) {
            var grades = new ArrayList<Grade>();
            for (var g : c.getMapList("tools.grades")) grades.add(new Grade((int) num(g, "level"), (long) num(g, "gold"), num(g, "extra"), num(g, "jackpot"), (long) num(g, "repair")));
            var made = new EnumMap<Career, List<Made>>(Career.class);
            for (var s : Career.values()) {
                var list = new ArrayList<Made>();
                for (var m : c.getMapList("tools." + s.name())) {
                    var needs = new LinkedHashMap<Material, Integer>();
                    for (var n : ((Map<?, ?>) m.get("needs")).entrySet()) {
                        var item = Material.matchMaterial(n.getKey().toString());
                        if (item == null) throw new IllegalArgumentException("careers.yml: tools 에 없는 아이템: " + n.getKey());
                        needs.put(item, ((Number) n.getValue()).intValue());
                    }
                    list.add(new Made(m.get("name").toString(), needs));
                }
                if (list.size() != grades.size()) throw new IllegalArgumentException("careers.yml: tools." + s.name() + " 은 grades 와 같은 " + grades.size() + "개여야 함");
                made.put(s, list);
            }
            return new JobTools(grades, made);
        }

        private static double num(Map<?, ?> g, String key) {
            if (g.get(key) instanceof Number n) return n.doubleValue();
            throw new IllegalArgumentException("careers.yml: tools.grades 에 " + key + " 가 없음");
        }
    }

    /** 물건에 적힌 직업과 단계(1부터) */
    record Held(Career job, int grade) {}

    private static final TextColor[] COLORS = {TextColor.color(0xC9D2C0), TextColor.color(0x7CC8F0), TextColor.color(0xFFC85A)};

    Tools(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.speedKey = new NamespacedKey(plugin, "tool_speed");
        this.jobKey = new NamespacedKey(plugin, "job_tool");
    }

    // ── 직업 도구 ──

    private JobTools cfg() { return plugin.careersConfig().tools(); }

    /** 직업 도구가 아니면 null */
    Held of(ItemStack item) {
        var id = item == null || item.isEmpty() ? null : item.getPersistentDataContainer().get(jobKey, PersistentDataType.STRING);
        if (id == null) return null;
        var s = id.split(" ");
        return new Held(Career.valueOf(s[0]), Math.min(Integer.parseInt(s[1]), cfg().grades().size()));
    }

    private static Material base(Career s) {
        return switch (s) {
            case MINER -> Material.IRON_PICKAXE;
            case FARMER -> Material.IRON_HOE;
            case BUTCHER -> Material.IRON_AXE;
            case FISHER -> Material.FISHING_ROD;
        };
    }

    /** 처음 장만할 때 그대로 다듬어 쓸 수 있는 도구. 강화한 곡괭이와 낚싯대를 버리지 않게 한다 */
    private boolean plain(ItemStack item, Career s) {
        if (item.isEmpty() || of(item) != null || plugin.weapons().of(item) != null) return false;
        return s == Career.MINER ? Tag.ITEMS_PICKAXES.isTagged(item.getType()) : item.getType() == base(s);
    }

    private static int max(ItemStack item) { return item.getType().getMaxDurability(); }

    private static int damage(ItemStack item) { return item.getItemMeta() instanceof Damageable d ? d.getDamage() : 0; }

    private static boolean worn(ItemStack item) { return damage(item) >= max(item) - 1; }

    /** 지금 이점을 주는 단계. 자기 직업의 도구를 들지 않았거나 레벨이 모자라거나 다 닳았으면 null */
    private Grade working(Player p) {
        var s = plugin.careers().career(p);
        if (s == null) return null;
        var item = s == Career.FISHER ? rod(p) : p.getInventory().getItemInMainHand();
        var held = of(item);
        if (held == null || held.job != s || worn(item)) return null;
        var g = cfg().grades().get(held.grade - 1);
        return plugin.careers().level(p) >= g.level ? g : null;
    }

    double extra(Player p) {
        var g = working(p);
        return g == null ? 0 : g.extra;
    }

    double jackpot(Player p) {
        var g = working(p);
        return g == null ? 1 : g.jackpot;
    }

    /** 직업 레벨이 올라 새 도구를 만들 수 있게 되면 알린다 */
    void tell(Player p, Career s, int before, int now) {
        for (int i = 0; i < cfg().grades().size(); i++) {
            int need = cfg().grades().get(i).level;
            if (before < need && need <= now) p.sendMessage(line("[직업] ", NamedTextColor.GOLD).append(line(cfg().made().get(s).get(i).name, COLORS[i])).append(line(" 을(를) 만들 수 있습니다. /직업 → 내 도구", NamedTextColor.GRAY)));
        }
    }

    ItemStack make(Career s, int grade) {
        var item = ItemStack.of(base(s));
        set(item, s, grade);
        return item;
    }

    private void set(ItemStack item, Career s, int grade) {
        item.editPersistentDataContainer(pdc -> pdc.set(jobKey, PersistentDataType.STRING, s.name() + " " + grade));
        mend(item);
        redraw(item, plugin.weapons().enhancement(item));
    }

    private static void mend(ItemStack item) { item.editMeta(Damageable.class, d -> d.setDamage(0)); }

    private static String bonus(Grade g) { return "덤 +" + Weapons.num(g.extra * 100) + "%p · 대박 확률 x" + Weapons.num(g.jackpot); }

    void open(Player p) {
        var s = plugin.careers().career(p);
        var profile = plugin.profiles().get(p);
        if (s == null || profile == null) {
            plugin.careers().open(p);
            return;
        }
        var hand = p.getInventory().getItemInMainHand();
        var held = of(hand);
        int now = held != null && held.job == s ? held.grade : 0, level = plugin.careers().level(p);
        var body = new ArrayList<DialogBody>();
        for (int i = 0; i < cfg().grades().size(); i++) {
            var g = cfg().grades().get(i);
            body.add(Ui.item(make(s, i + 1), List.of(line(cfg().made().get(s).get(i).name + (i + 1 == now ? "  (손에 듦)" : ""), COLORS[i]),
                    line(s.display + " Lv." + g.level + "  ", level >= g.level ? NamedTextColor.GREEN : NamedTextColor.RED).append(line(bonus(g), NamedTextColor.WHITE)))));
        }
        var buttons = new ArrayList<ActionButton>();
        if (now < cfg().grades().size()) {
            var next = cfg().made().get(s).get(now);
            var g = cfg().grades().get(now);
            var tip = new ArrayList<Component>();
            next.needs.forEach((m, n) -> tip.add(Component.translatable(m.translationKey(), Cooking.have(p, m) >= n ? NamedTextColor.GREEN : NamedTextColor.RED).append(line("  " + Cooking.have(p, m) + "/" + n, NamedTextColor.WHITE))));
            tip.add(line(g.gold + "G", profile.gold() >= g.gold ? NamedTextColor.GOLD : NamedTextColor.RED));
            tip.add(line(now > 0 ? "손에 든 도구를 다듬습니다. 강화는 그대로입니다." : plain(hand, s) ? "손에 든 도구로 만듭니다. 강화는 그대로입니다." : "새로 하나 만듭니다. 다듬을 도구는 주 손에 들어 주세요.", NamedTextColor.GRAY));
            buttons.add(plugin.ui().button(line((now > 0 ? "다듬기 ▶ " : "장만하기 ▶ ") + next.name, missing(p, s, now) == null ? COLORS[now] : NamedTextColor.GRAY), tip, 180, pl -> craft(pl, s, now)));
        }
        if (now > 0 && damage(hand) > 0) {
            long cost = cfg().grades().get(now - 1).repair;
            buttons.add(plugin.ui().button(line("손질하기  " + cost + "G", profile.gold() >= cost ? NamedTextColor.YELLOW : NamedTextColor.GRAY),
                    List.of(line("닳은 도구를 새것처럼 고칩니다.", NamedTextColor.WHITE), line("남은 내구도 " + (max(hand) - damage(hand)) + "/" + max(hand), NamedTextColor.GRAY)), 180, pl -> repair(pl, s, now)));
        }
        plugin.ui().show(p, s.art, body, buttons, 1, plugin.careers()::open);
    }

    /** now 단계에서 다음 단계로 가는 데 모자란 것. 없으면 null */
    private String missing(Player p, Career s, int now) {
        var g = cfg().grades().get(now);
        if (plugin.careers().level(p) < g.level) return s.display + " Lv." + g.level + " 부터 만들 수 있습니다.";
        for (var n : cfg().made().get(s).get(now).needs.entrySet()) if (Cooking.have(p, n.getKey()) < n.getValue()) return "재료가 모자랍니다.";
        return plugin.profiles().get(p).gold() < g.gold ? "골드가 부족합니다. (필요 " + g.gold + "G)" : null;
    }

    /** 창을 연 뒤에 직업이나 손에 든 것이 바뀌었는지 */
    private boolean same(Player p, Career s, int now) {
        var held = of(p.getInventory().getItemInMainHand());
        return plugin.careers().career(p) == s && plugin.profiles().get(p) != null && (held != null && held.job == s ? held.grade : 0) == now;
    }

    private void fail(Player p, String why) {
        p.sendMessage(line(why, NamedTextColor.RED));
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5f, 1f);
        open(p);
    }

    private void craft(Player p, Career s, int now) {
        var why = same(p, s, now) ? missing(p, s, now) : "손에 든 도구가 바뀌어 만들지 않았습니다.";
        if (why != null) {
            fail(p, why);
            return;
        }
        var made = cfg().made().get(s).get(now);
        if (!plugin.profiles().get(p).spendGold(cfg().grades().get(now).gold)) return;
        made.needs.forEach((m, n) -> Cooking.take(p, m, n));
        var hand = p.getInventory().getItemInMainHand();
        if (now > 0 || plain(hand, s)) {
            set(hand, s, now + 1);
            p.getInventory().setItemInMainHand(hand);
        } else Jobs.give(p, make(s, 1));
        p.sendMessage(line("[직업] ", NamedTextColor.GOLD).append(line(made.name, COLORS[now])).append(line(" 을(를) 만들었습니다.", NamedTextColor.WHITE)));
        p.playSound(p.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 1f, 1f);
        open(p);
    }

    private void repair(Player p, Career s, int now) {
        var hand = p.getInventory().getItemInMainHand();
        if (!same(p, s, now) || now == 0 || damage(hand) == 0) {
            fail(p, "손에 든 도구가 바뀌어 손질하지 않았습니다.");
            return;
        }
        if (!plugin.profiles().get(p).spendGold(cfg().grades().get(now - 1).repair)) {
            fail(p, "골드가 부족합니다.");
            return;
        }
        mend(hand);
        p.getInventory().setItemInMainHand(hand);
        p.playSound(p.getLocation(), Sound.BLOCK_GRINDSTONE_USE, 0.8f, 1.2f);
        open(p);
    }

    // ── 강화 ──

    /** 이 도구의 강화 노드, 강화할 수 없는 물건이면 빈 목록 */
    List<NodeDef> nodes(ItemStack item) {
        if (item == null || item.isEmpty()) return List.of();
        return item.getType() == Material.FISHING_ROD ? plugin.config().rodNodeEffects()
                : Tag.ITEMS_PICKAXES.isTagged(item.getType()) ? plugin.config().pickaxeNodeEffects() : List.of();
    }

    /** 이 도구에 강화로 붙은 효과의 합 */
    double sum(ItemStack item, NodeEffect effect) {
        var nodes = nodes(item);
        if (nodes.isEmpty()) return 0;
        var enh = plugin.weapons().enhancement(item);
        double sum = 0;
        for (int i = 0; i < nodes.size(); i++) if (nodes.get(i).effect() == effect) sum += nodes.get(i).perLevel() * enh.node(i);
        return sum;
    }

    /** 쓰고 있는 낚싯대 */
    static ItemStack rod(Player p) {
        var main = p.getInventory().getItemInMainHand();
        return main.getType() == Material.FISHING_ROD ? main : p.getInventory().getItemInOffHand();
    }

    /** 강화한 도구의 설명과 캐는 속도를 다시 적는다. 도구가 아니면 아무것도 안 한다 */
    @SuppressWarnings("UnstableApiUsage")
    void redraw(ItemStack item, Enhancement enh) {
        var held = of(item);
        boolean enhances = !nodes(item).isEmpty();
        if (held == null && !enhances) return;
        int total = Weapons.total(enh);
        item.editMeta(meta -> {
            var lore = new ArrayList<Component>();
            lore.add(line("도구" + (total > 0 ? "  강화 +" + total : ""), total > 0 ? NamedTextColor.YELLOW : Weapons.LABEL));
            if (held != null) {
                var g = cfg().grades().get(held.grade - 1);
                meta.displayName(line(cfg().made().get(held.job).get(held.grade - 1).name, COLORS[held.grade - 1]));
                meta.setItemModel(new NamespacedKey(plugin, "tool/" + held.job.name().toLowerCase(Locale.ROOT) + "_" + held.grade));
                lore.set(0, line(held.job.display + "의 도구" + (total > 0 ? "  강화 +" + total : ""), COLORS[held.grade - 1]));
                lore.add(line(bonus(g), NamedTextColor.WHITE));
                lore.add(line(held.job.display + " Lv." + g.level + " 부터 · 자기 일을 할 때 손에 들면", Weapons.LABEL));
                lore.add(line("다 닳아도 부서지지 않음 · 손질은 /직업", Weapons.LABEL));
            }
            if (enhances) lore.addAll(plugin.weapons().enhanceLines(item, enh));
            meta.lore(lore);
            if (!enhances || item.getType() == Material.FISHING_ROD) return;
            // 능력치를 하나라도 적으면 도구의 원래 능력치가 사라지므로 함께 옮겨 적는다
            if (!meta.hasAttributeModifiers()) item.getType().getDefaultAttributeModifiers().forEach(meta::addAttributeModifier);
            meta.removeAttributeModifier(Attribute.BLOCK_BREAK_SPEED);
            double speed = sum(item, NodeEffect.TOOL_SPEED);
            if (speed > 0) meta.addAttributeModifier(Attribute.BLOCK_BREAK_SPEED, new AttributeModifier(speedKey, speed,
                    AttributeModifier.Operation.ADD_SCALAR, EquipmentSlotGroup.MAINHAND));
        });
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS).build());
    }

    /** 던진 순간 입질을 기다리는 시간을 줄인다 */
    @EventHandler(ignoreCancelled = true)
    public void onCast(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.FISHING) return;
        double keep = 1 - Math.min(0.8, sum(rod(e.getPlayer()), NodeEffect.TOOL_SPEED));
        var hook = e.getHook();
        hook.setWaitTime((int) (hook.getMinWaitTime() * keep), (int) (hook.getMaxWaitTime() * keep));
    }

    @EventHandler(ignoreCancelled = true)
    public void onWear(PlayerItemDamageEvent e) {
        if (ThreadLocalRandom.current().nextDouble() < sum(e.getItem(), NodeEffect.STURDY)) {
            e.setCancelled(true);
            return;
        }
        if (of(e.getItem()) == null || damage(e.getItem()) + e.getDamage() < max(e.getItem()) - 1) return;
        if (!worn(e.getItem())) e.getPlayer().sendMessage(line("[직업] 도구가 다 닳아 덤이 나오지 않습니다. /직업 → 내 도구에서 손질하세요.", NamedTextColor.RED));
        e.setDamage(max(e.getItem()) - 1 - damage(e.getItem()));
    }
}
