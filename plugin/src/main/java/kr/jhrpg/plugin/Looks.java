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
 * 머리 꾸밈 (/머리꾸밈): 쓴 투구 대신 보인다. 목록은 head-looks, 그림은 tools/gen_heads.py.
 * 저장: 플레이어 PDC jhrpg:looks = "id;id" (산 것), 무기 PDC jhrpg:look = 입힌 모습 (Weapons), 갑옷 PDC jhrpg:back, 투구 PDC jhrpg:head = 꾸밈 (Gear)
 */
final class Looks implements CommandExecutor {
    /** 꾸미는 곳. list: config.yml 의 목록, command: plugin.yml 의 명령어 */
    enum Part {
        WEAPON("weapon-looks", "looks", "무기 겉모습", "내 겉모습", "원래 모습", "모습을 바꿀 무기를 주 손에 들어 주세요.", "무기에 입힙니다.", "무기 일곱 가지에 모두 입힐 수 있습니다.", "모든 무기에 입힐 수 있습니다. (/겉모습)", Board.Art.LOOKS),
        BACK("back-looks", "back", "등 꾸밈", "내 꾸밈", "꾸미지 않음", "등을 꾸밀 갑옷을 먼저 입어 주세요.", "갑옷에 걸칩니다.", "어느 갑옷에나 걸칠 수 있습니다.", "모든 갑옷에 걸칠 수 있습니다. (/등꾸밈)", Board.Art.BACKS),
        HEAD("head-looks", "headwear", "머리 꾸밈", "내 꾸밈", "꾸미지 않음", "머리를 꾸밀 투구를 먼저 써 주세요.", "투구에 씁니다.", "어느 투구에나 쓸 수 있습니다.", "모든 투구에 쓸 수 있습니다. (/머리꾸밈)", Board.Art.HEADS);

        final String list, command, title, mine, none, need, puts, ask, bought;
        final Board.Art art;

        Part(String list, String command, String title, String mine, String none, String need, String puts, String ask, String bought, Board.Art art) {
            this.list = list;
            this.command = command;
            this.title = title;
            this.mine = mine;
            this.none = none;
            this.need = need;
            this.puts = puts;
            this.ask = ask;
            this.bought = bought;
            this.art = art;
        }
    }

    record Style(String id, String name, String text, TextColor color, int level, long price, Part part) {
        static Map<String, Style> load(FileConfiguration c, GearConfig gears) {
            var out = new LinkedHashMap<String, Style>();
            for (var part : Part.values()) for (var m : c.getMapList(part.list)) {
                var id = String.valueOf(m.get("id"));
                var color = TextColor.fromHexString(String.valueOf(m.get("color")));
                if (color == null || !id.matches("[a-z_]+") || gears.tier(id) != null || !(m.get("level") instanceof Number level) || !(m.get("price") instanceof Number price) || price.longValue() < 0)
                    throw new IllegalArgumentException("config.yml: " + part.list + " 의 " + id + " 을(를) 확인하세요 (id, color, level, price. id 는 무기 등급과 달라야 함)");
                if (out.put(id, new Style(id, String.valueOf(m.get("name")), String.valueOf(m.get("text")), color, level.intValue(), price.longValue(), part)) != null)
                    throw new IllegalArgumentException("config.yml: " + part.list + " 에 같은 id 가 두 번 있음: " + id);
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
        if (sender instanceof Player p && plugin.profiles().get(p) != null)
            for (var part : Part.values()) if (part.command.equals(c.getName())) open(p, part);
        return true;
    }

    /** 바꿀 물건: 손에 든 무기, 입은 갑옷, 쓴 투구. 없으면 null */
    private ItemStack target(Player p, Part part) {
        var item = switch (part) {
            case WEAPON -> p.getInventory().getItemInMainHand();
            case BACK -> p.getInventory().getChestplate();
            case HEAD -> p.getInventory().getHelmet();
        };
        return (part == Part.WEAPON ? plugin.weapons().of(item) != null : plugin.gear().decoPart(item) == part) ? item : null;
    }

    void open(Player p) { open(p, Part.WEAPON); }

    private void open(Player p, Part part) {
        var weapons = plugin.weapons();
        var item = target(p, part);
        var type = part != Part.WEAPON || item == null ? null : weapons.of(item);
        var level = plugin.profiles().get(p).level();
        long gold = plugin.profiles().get(p).gold();
        var own = owned(p);
        var now = item == null ? null : part == Part.WEAPON ? weapons.look(item) : plugin.gear().deco(item) instanceof Style s ? s.id : null;
        var body = new ArrayList<DialogBody>();
        var buttons = new ArrayList<ActionButton>();
        body.add(Ui.text(item == null ? line(part.need, NamedTextColor.WHITE)
                : line("모습만 바뀌고 힘은 그대로입니다. 한 번 산 것은 모든 " + part.puts, NamedTextColor.GRAY)));
        for (var s : plugin.lookList().values()) {
            if (s.part != part) continue;
            boolean mine = own.contains(s.id), high = level >= s.level;
            body.add(Ui.item(icon(type, s), List.of(line(s.name, s.color), line(s.text, NamedTextColor.GRAY),
                    mine ? line(part.mine, NamedTextColor.GREEN) : line("Lv." + s.level, high ? NamedTextColor.GREEN : NamedTextColor.RED).append(line("  " + String.format("%,dG", s.price), gold >= s.price ? NamedTextColor.GOLD : NamedTextColor.RED)))));
            if (item == null) continue;
            if (mine) buttons.add(pick(s.name, s.id, now, part));
            else {
                buttons.add(plugin.ui().button(s.name + " 사기", high ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY, WIDTH, q -> ask(q, s)));
                buttons.add(plugin.ui().button(s.name + " 돌려 보기", NamedTextColor.AQUA, WIDTH, q -> show(q, s)));
            }
        }
        if (item != null) buttons.add(pick(part.none, null, now, part));
        if (type != null) for (var tier : weapons.pastTiers(item)) buttons.add(pick(tier.weaponName(type), tier.id(), now, part));
        for (var other : Part.values()) if (other != part) buttons.add(plugin.ui().button(other.title + " ▶", NamedTextColor.GOLD, WIDTH, q -> open(q, other)));
        plugin.ui().show(p, part.art, item != null ? item : switch (part) {
            case WEAPON -> weapons.icon(WeaponType.SWORD);
            case BACK -> ItemStack.of(Material.LEATHER_CHESTPLATE);
            case HEAD -> ItemStack.of(Material.LEATHER_HELMET);
        }, body, List.of(), buttons, 3, null);
    }

    /** @param type 무기 겉모습을 보여 줄 무기. null 이면 검 */
    private ItemStack icon(WeaponType type, Style s) {
        if (s.part == Part.WEAPON) return plugin.weapons().icon(type == null ? WeaponType.SWORD : type, s.id);
        var item = ItemStack.of(Material.FEATHER);
        item.editMeta(m -> m.setItemModel(new NamespacedKey(plugin, (s.part == Part.BACK ? "back/" : "head/") + s.id)));
        return item;
    }

    private ActionButton pick(String name, String id, String now, Part part) {
        boolean on = java.util.Objects.equals(id, now);
        return plugin.ui().button(on ? "✔ " + name : name, on ? NamedTextColor.GREEN : NamedTextColor.WHITE, WIDTH, q -> wear(q, id, part));
    }

    /** 손에 든 무기, 입은 갑옷, 쓴 투구의 모습을 바꾼다. 창을 연 뒤에 바꿔 들었을 수 있어 다시 살핀다. id 가 null 이면 원래 모습 */
    private void wear(Player p, String id, Part part) {
        var weapons = plugin.weapons();
        var item = target(p, part);
        if (item == null) {
            p.sendMessage(line(part.need, NamedTextColor.RED));
            return;
        }
        if (id != null && !(plugin.lookList().get(id) instanceof Style s ? s.part == part && owned(p).contains(id) : part == Part.WEAPON && weapons.pastTiers(item).stream().anyMatch(t -> t.id().equals(id)))) {
            p.sendMessage(line("여기에는 입힐 수 없는 모습입니다.", NamedTextColor.RED));
            return;
        }
        if (part == Part.WEAPON) weapons.look(item, id);
        else plugin.gear().deco(item, id);
        if (part == Part.BACK) p.getInventory().setChestplate(item);
        if (part == Part.HEAD) p.getInventory().setHelmet(item);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.9f, 1.2f);
        open(p, part);
    }

    private void show(Player p, Style s) {
        var item = target(p, s.part);
        if (item == null) return;
        if (s.part != Part.WEAPON) {
            var worn = item.clone();
            plugin.gear().deco(worn, s.id);
            plugin.showcase().wear(p, worn, line(s.name, s.color), s.part == Part.HEAD, q -> open(q, s.part));
        } else plugin.showcase().open(p, named(p, s), this::open);
    }

    private ItemStack named(Player p, Style s) {
        var item = icon(s.part != Part.WEAPON ? null : plugin.weapons().of(p.getInventory().getItemInMainHand()), s);
        item.editMeta(m -> m.displayName(line(s.name, s.color)));
        return item;
    }

    private void ask(Player p, Style s) {
        var profile = plugin.profiles().get(p);
        String why = target(p, s.part) == null ? s.part.need : owned(p).contains(s.id) ? "이미 산 것입니다." : profile.level() < s.level ? "Lv." + s.level + " 부터 살 수 있습니다."
                : profile.gold() < s.price ? "골드가 부족합니다. (" + String.format("%,dG", s.price) + " 필요)" : null;
        if (why != null) {
            p.sendMessage(line(why, NamedTextColor.RED));
            return;
        }
        Consumer<Player> yes = q -> buy(q, s);
        plugin.ui().confirm(p, s.part.art, List.of(Ui.item(named(p, s), List.of(line(s.name, s.color).append(line("  " + String.format("%,dG", s.price), NamedTextColor.GOLD)),
                line(s.part.ask + " 살까요?", NamedTextColor.WHITE)))), line("사기", NamedTextColor.GREEN), yes, line("취소", NamedTextColor.GRAY), q -> open(q, s.part));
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
        p.sendMessage(line("[" + s.part.title + "] ", NamedTextColor.GOLD).append(name).append(line(": 이제 " + s.part.bought, NamedTextColor.WHITE)));
        if (target(p, s.part) != null) wear(p, s.id, s.part);
    }
}
