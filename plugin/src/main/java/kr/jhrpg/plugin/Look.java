package kr.jhrpg.plugin;

import kr.jhrpg.plugin.GearConfig.Slot;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 모험가 창: 웅크린 채 다른 사람을 우클릭하거나 /살펴보기 <이름>. 그 사람의 장비와 직업, 칭호, 기록을 보고 파티 초대, 거래, 선물을 한다.
 * 창에 놓는 것은 모두 연 때의 사본이다. 던전 안에서는 싸우다 잘못 열리지 않게 우클릭으로 열지 않는다.
 */
final class Look implements Listener, CommandExecutor {
    /** 장비 두 줄의 열과 첫 행. 배경 그림(tools/gen_gui.py 의 look)과 같아야 한다 */
    private static final int LEFT = 5, RIGHT = 6, TOP = 1, NOTES = 8, BUTTONS = 5, THIRD = 3;
    private static final Slot[] ARMOR = {Slot.HEAD, Slot.CHEST, Slot.LEGS, Slot.FEET}, JEWELS = {Slot.RING, Slot.NECKLACE, Slot.EARRING};

    private final JhRpgPlugin plugin;

    Look(JhRpgPlugin plugin) { this.plugin = plugin; }

    @EventHandler(ignoreCancelled = true)
    public void onClick(PlayerInteractEntityEvent e) {
        var p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || !p.isSneaking() || p.getGameMode() == GameMode.SPECTATOR) return;
        if (!(e.getRightClicked() instanceof Player target) || p.getWorld().getName().equals(Dungeons.WORLD)) return;
        e.setCancelled(true);
        open(p, target);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (!(sender instanceof Player p)) return true;
        var target = a.length == 0 ? p : Bukkit.getPlayerExact(a[0]);
        if (target == null || !p.canSee(target)) fail(p, "접속 중인 사람이 아닙니다: " + a[0]);
        else open(p, target);
        return true;
    }

    void open(Player p, Player target) {
        var profile = plugin.profiles().get(target);
        if (profile == null || plugin.profiles().get(p) == null) return;
        boolean other = !p.equals(target);
        var refused = other ? plugin.parties().cannotInvite(p, target) : null;
        var far = other ? plugin.trades().cannot(p, target) : null;
        var level = String.valueOf(profile.level());
        var art = new ChestUi.Art(ChestUi.LOOK_TOP, ChestUi.LOOK_BODY).number(53, level, TextColor.color(0xFFE9A8));
        if (other) art.put(7, refused == null ? ChestUi.LOOK_PARTY : ChestUi.LOOK_PARTY + 1, 54).put(7 + THIRD * 18, far == null ? ChestUi.LOOK_TRADE : ChestUi.LOOK_TRADE + 1, 54).put(7 + THIRD * 36, ChestUi.LOOK_GIFT, 54);
        var ui = new ChestUi.Page(6, art).exit(0, p, plugin.menu()).set(2, 2, face(target, profile.level()), null);

        ui.set(LEFT, TOP, weapon(target), null);
        var jewels = plugin.gear().accessories(target);
        for (int i = 0; i < JEWELS.length; i++) ui.set(LEFT, TOP + 1 + i, worn(jewels.get(JEWELS[i]), JEWELS[i].name(), JEWELS[i].displayName), null);
        var armor = target.getInventory().getArmorContents(); // 신발부터
        for (int i = 0; i < ARMOR.length; i++) ui.set(RIGHT, TOP + i, worn(armor[ARMOR.length - 1 - i], ARMOR[i].name(), ARMOR[i].displayName), null);
        notes(ui, target);

        if (other) {
            var id = target.getUniqueId();
            var name = target.getName();
            button(ui, 0, THIRD, List.of(line("파티 초대", refused == null ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                    line(refused == null ? name + " 님을 내 파티로 부릅니다" : refused, NamedTextColor.GRAY)), pl -> {
                var t = Bukkit.getPlayer(id);
                pl.closeInventory();
                if (t == null) fail(pl, name + " 님이 접속을 끊었습니다.");
                else plugin.parties().invite(pl, t);
            });
            button(ui, THIRD, THIRD * 2, List.of(line("거래하기", far == null ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                    line(far == null ? "물건과 골드를 바로 맞바꿉니다" : far, NamedTextColor.GRAY)), pl -> {
                var t = Bukkit.getPlayer(id);
                pl.closeInventory();
                if (t == null) fail(pl, name + " 님이 접속을 끊었습니다.");
                else plugin.trades().ask(pl, t);
            });
            button(ui, THIRD * 2, 9, List.of(line("선물 보내기", NamedTextColor.GOLD), line("손에 든 물건이나 골드를 싸서 보냅니다", NamedTextColor.GRAY)),
                    pl -> plugin.gifts().form(pl, name));
        }
        p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.2f);
        ui.open(p);
    }

    private static void button(ChestUi.Page ui, int from, int to, List<Component> text, Consumer<Player> action) {
        for (int col = from; col < to; col++) ui.set(col, BUTTONS, ChestUi.blank(text), action);
    }

    private ItemStack face(Player target, int level) {
        var item = ChestUi.icon("gui/face", List.of(line("", NamedTextColor.WHITE))).withType(Material.PLAYER_HEAD);
        var worn = plugin.titles().worn(target);
        var text = new ArrayList<Component>();
        text.add((worn == null ? Component.empty() : worn.tag()).append(line(target.getName(), NamedTextColor.WHITE)).decoration(TextDecoration.ITALIC, false));
        text.add(line("Lv." + level, NamedTextColor.YELLOW));
        text.addAll(Gear.statLines(plugin.gear().stats(target)));
        item.editMeta(SkullMeta.class, m -> m.setOwningPlayer(target));
        return ChestUi.label(item, text);
    }

    /** 손에 든 무기, 없으면 가방에서 가장 앞에 있는 무기 */
    private ItemStack weapon(Player target) {
        var inv = target.getInventory();
        var found = plugin.weapons().of(inv.getItemInMainHand()) != null ? inv.getItemInMainHand()
                : Arrays.stream(inv.getStorageContents()).filter(i -> plugin.weapons().of(i) != null).findFirst().orElse(null);
        return worn(found, "weapon", "무기");
    }

    private static ItemStack worn(ItemStack item, String icon, String name) {
        return item != null && !item.isEmpty() ? item.clone() : ChestUi.icon("gui/none_" + icon.toLowerCase(Locale.ROOT), List.of(line(name + " 없음", NamedTextColor.GRAY)));
    }

    /** 직업, 칭호, 기록 */
    private void notes(ChestUi.Page ui, Player target) {
        var careers = plugin.careers();
        var career = careers.career(target);
        ui.set(NOTES, TOP, ChestUi.label(ItemStack.of(career == null ? Material.LEATHER : career.icon), career == null ? List.of(line("직업 없음", NamedTextColor.GRAY))
                : List.of(line(careers.title(target), careers.promoted(target) ? NamedTextColor.GOLD : NamedTextColor.WHITE), line("직업 Lv." + careers.level(target), NamedTextColor.YELLOW))), null);
        var title = plugin.titles().worn(target);
        ui.set(NOTES, TOP + 1, ChestUi.label(ItemStack.of(Material.NAME_TAG), title == null ? List.of(line("칭호 없음", NamedTextColor.GRAY))
                : List.of(line(title.display, NamedTextColor.WHITE).color(title.color), line(title.how == null ? "던전이나 토벌의 증표" : title.how, NamedTextColor.GRAY))), null);
        int depth = plugin.dungeons().depth(target), range = plugin.archery().best(target);
        ui.set(NOTES, TOP + 2, ChestUi.label(ItemStack.of(Material.BOOK), List.of(line("기록", NamedTextColor.GOLD),
                line("심연  " + (depth > 0 ? "모두 " + depth + "단계" : "아직 없음"), NamedTextColor.WHITE),
                line("바람 활터  " + (range > 0 ? range + "점" : "아직 없음"), NamedTextColor.WHITE))), null);
    }

    private static void fail(Player p, String text) {
        p.sendMessage(line(text, NamedTextColor.RED));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
    }
}
