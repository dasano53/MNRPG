package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 무기 겉모습 (/겉모습, 대장간의 단추): 손에 든 무기의 모습만 바꾼다. 지나온 등급의 모습은 그냥 고르고, 목록(config.yml 의 weapon-looks)의 것은 골드로 한 번 사면 모든 무기에 입힌다.
 * 능력치는 그대로다. 그림은 tools/gen_weapons3d.py 의 LOOKS.
 * 등 꾸밈 (/등꾸밈): 같은 방법으로 입은 갑옷의 등에 걸친다. 목록은 back-looks, 그림은 tools/gen_backs.py.
 * 저장: 플레이어 PDC jhrpg:looks = "id;id" (산 것), 무기 PDC jhrpg:look = 입힌 모습 (Weapons), 갑옷 PDC jhrpg:back = 걸친 꾸밈 (Gear)
 */
final class Looks implements CommandExecutor {
    record Style(String id, String name, String text, TextColor color, int level, long price, boolean back) {
        static Map<String, Style> load(FileConfiguration c, GearConfig gears) {
            var out = new LinkedHashMap<String, Style>();
            for (var list : List.of("weapon-looks", "back-looks")) for (var m : c.getMapList(list)) {
                var id = String.valueOf(m.get("id"));
                var color = TextColor.fromHexString(String.valueOf(m.get("color")));
                if (color == null || !id.matches("[a-z_]+") || gears.tier(id) != null || !(m.get("level") instanceof Number level) || !(m.get("price") instanceof Number price) || price.longValue() < 0)
                    throw new IllegalArgumentException("config.yml: " + list + " 의 " + id + " 을(를) 확인하세요 (id, color, level, price. id 는 무기 등급과 달라야 함)");
                if (out.put(id, new Style(id, String.valueOf(m.get("name")), String.valueOf(m.get("text")), color, level.intValue(), price.longValue(), list.equals("back-looks"))) != null)
                    throw new IllegalArgumentException("config.yml: " + list + " 에 같은 id 가 두 번 있음: " + id);
            }
            return out;
        }
    }

    private static final int WIDTH = 120;

    private final JhRpgPlugin plugin;
    private final NamespacedKey ownKey;

    Looks(JhRpgPlugin plugin) {
        this.plugin = plugin;
        ownKey = new NamespacedKey(plugin, "looks");
    }

    private List<String> owned(Player p) {
        var s = p.getPersistentDataContainer().getOrDefault(ownKey, PersistentDataType.STRING, "");
        return s.isEmpty() ? List.of() : List.of(s.split(";"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p && plugin.profiles().get(p) != null) open(p, c.getName().equals("back"));
        return true;
    }

    /** 바꿀 물건: 손에 든 무기나 입은 갑옷. 없으면 null */
    private ItemStack target(Player p, boolean back) {
        var item = back ? p.getInventory().getChestplate() : p.getInventory().getItemInMainHand();
        return (back ? plugin.gear().hasBack(item) : plugin.weapons().of(item) != null) ? item : null;
    }

    private static String need(boolean back) { return back ? "등을 꾸밀 갑옷을 먼저 입어 주세요." : "모습을 바꿀 무기를 주 손에 들어 주세요."; }

    void open(Player p) { open(p, false); }

    private void open(Player p, boolean back) {
        var weapons = plugin.weapons();
        var item = target(p, back);
        var type = back || item == null ? null : weapons.of(item);
        var level = plugin.profiles().get(p).level();
        long gold = plugin.profiles().get(p).gold();
        var own = owned(p);
        var now = item == null ? null : !back ? weapons.look(item) : plugin.gear().back(item) instanceof Style s ? s.id : null;
        var body = new ArrayList<DialogBody>();
        var buttons = new ArrayList<ActionButton>();
        body.add(Ui.text(item == null ? line(need(back), NamedTextColor.WHITE)
                : line("모습만 바뀌고 힘은 그대로입니다. 한 번 산 것은 모든 " + (back ? "갑옷에 걸칩니다." : "무기에 입힙니다."), NamedTextColor.GRAY)));
        for (var s : plugin.lookList().values()) {
            if (s.back != back) continue;
            boolean mine = own.contains(s.id), high = level >= s.level;
            body.add(Ui.item(icon(type, s), List.of(line(s.name, s.color), line(s.text, NamedTextColor.GRAY),
                    mine ? line(back ? "내 꾸밈" : "내 겉모습", NamedTextColor.GREEN) : line("Lv." + s.level, high ? NamedTextColor.GREEN : NamedTextColor.RED).append(line("  " + String.format("%,dG", s.price), gold >= s.price ? NamedTextColor.GOLD : NamedTextColor.RED)))));
            if (item == null) continue;
            if (mine) buttons.add(pick(s.name, s.id, now, back));
            else {
                buttons.add(plugin.ui().button(s.name + " 사기", high ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY, WIDTH, q -> ask(q, s)));
                buttons.add(plugin.ui().button(s.name + " 돌려 보기", NamedTextColor.AQUA, WIDTH, q -> show(q, s)));
            }
        }
        if (item != null) buttons.add(pick(back ? "꾸미지 않음" : "원래 모습", null, now, back));
        if (type != null) for (var tier : weapons.pastTiers(item)) buttons.add(pick(tier.weaponName(type), tier.id(), now, false));
        buttons.add(plugin.ui().button(back ? "무기 겉모습 ▶" : "등 꾸밈 ▶", NamedTextColor.GOLD, WIDTH, q -> open(q, !back)));
        plugin.ui().show(p, art(back), item != null ? item : back ? ItemStack.of(Material.LEATHER_CHESTPLATE) : weapons.icon(WeaponType.SWORD), body, List.of(), buttons, 3, null);
    }

    private static Board.Art art(boolean back) { return back ? Board.Art.BACKS : Board.Art.LOOKS; }

    /** @param type 무기 겉모습을 보여 줄 무기. null 이면 검 */
    private ItemStack icon(WeaponType type, Style s) {
        if (!s.back) return plugin.weapons().icon(type == null ? WeaponType.SWORD : type, s.id);
        var item = ItemStack.of(Material.FEATHER);
        item.editMeta(m -> m.setItemModel(new NamespacedKey(plugin, "back/" + s.id)));
        return item;
    }

    private ActionButton pick(String name, String id, String now, boolean back) {
        boolean on = java.util.Objects.equals(id, now);
        return plugin.ui().button(on ? "✔ " + name : name, on ? NamedTextColor.GREEN : NamedTextColor.WHITE, WIDTH, q -> wear(q, id, back));
    }

    /** 손에 든 무기에 입히거나 입은 갑옷에 걸친다. 창을 연 뒤에 바꿔 들었을 수 있어 다시 살핀다. id 가 null 이면 원래 모습 */
    private void wear(Player p, String id, boolean back) {
        var weapons = plugin.weapons();
        var item = target(p, back);
        if (item == null) {
            p.sendMessage(line(need(back), NamedTextColor.RED));
            return;
        }
        if (id != null && !(plugin.lookList().get(id) instanceof Style s ? s.back == back && owned(p).contains(id) : !back && weapons.pastTiers(item).stream().anyMatch(t -> t.id().equals(id)))) {
            p.sendMessage(line("여기에는 입힐 수 없는 모습입니다.", NamedTextColor.RED));
            return;
        }
        if (back) {
            plugin.gear().back(item, id);
            p.getInventory().setChestplate(item);
        } else weapons.look(item, id);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.9f, 1.2f);
        open(p, back);
    }

    private void show(Player p, Style s) {
        var item = target(p, s.back);
        if (item == null) return;
        if (s.back) {
            var worn = item.clone();
            plugin.gear().back(worn, s.id);
            plugin.showcase().wear(p, worn, line(s.name, s.color), q -> open(q, true));
        } else plugin.showcase().open(p, named(p, s), this::open);
    }

    private ItemStack named(Player p, Style s) {
        var item = icon(s.back ? null : plugin.weapons().of(p.getInventory().getItemInMainHand()), s);
        item.editMeta(m -> m.displayName(line(s.name, s.color)));
        return item;
    }

    private void ask(Player p, Style s) {
        var profile = plugin.profiles().get(p);
        String why = target(p, s.back) == null ? need(s.back) : owned(p).contains(s.id) ? "이미 산 것입니다." : profile.level() < s.level ? "Lv." + s.level + " 부터 살 수 있습니다."
                : profile.gold() < s.price ? "골드가 부족합니다. (" + String.format("%,dG", s.price) + " 필요)" : null;
        if (why != null) {
            p.sendMessage(line(why, NamedTextColor.RED));
            return;
        }
        Consumer<Player> yes = q -> buy(q, s);
        plugin.ui().confirm(p, art(s.back), List.of(Ui.item(named(p, s), List.of(line(s.name, s.color).append(line("  " + String.format("%,dG", s.price), NamedTextColor.GOLD)),
                line(s.back ? "어느 갑옷에나 걸칠 수 있습니다. 살까요?" : "무기 일곱 가지에 모두 입힐 수 있습니다. 살까요?", NamedTextColor.WHITE)))), line("사기", NamedTextColor.GREEN), yes, line("취소", NamedTextColor.GRAY), q -> open(q, s.back));
    }

    private void buy(Player p, Style s) {
        var profile = plugin.profiles().get(p);
        var own = new ArrayList<>(owned(p));
        if (own.contains(s.id) || profile.level() < s.level || !profile.spendGold(s.price)) return;
        own.add(s.id);
        p.getPersistentDataContainer().set(ownKey, PersistentDataType.STRING, String.join(";", own));
        p.saveData(); // 골드와 겉모습이 어긋나지 않게 함께 적는다
        plugin.profiles().saveAsync(profile);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.3f);
        Component name = line(s.name, s.color);
        p.sendMessage(line(s.back ? "[등 꾸밈] " : "[겉모습] ", NamedTextColor.GOLD).append(name).append(line(s.back ? ": 이제 모든 갑옷에 걸칠 수 있습니다. (/등꾸밈)" : ": 이제 모든 무기에 입힐 수 있습니다. (/겉모습)", NamedTextColor.WHITE)));
        if (target(p, s.back) != null) wear(p, s.id, s.back);
    }
}
