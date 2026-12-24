package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * /메뉴: 그림 타일을 눌러 다른 창을 여는 상자 창.
 * 창 전체를 덮는 그림은 제목 자리의 폰트 jhrpg:menu 글자이고, 칸에는 보이지 않는 아이템을 놓아 설명과 클릭만 받는다.
 * 타일 배치는 tools/gen_menu.py 의 TILES 와 반드시 같아야 한다.
 */
@SuppressWarnings("UnstableApiUsage")
public final class Menu implements Listener, CommandExecutor {
    /** 첫 칸(열, 줄)과 크기(칸). command 가 없는 타일은 click 에서 따로 처리한다. */
    enum Tile {
        TOWN(0, 0, 3, 2, "마을", "준비 중입니다", null),
        DUNGEON(3, 0, 3, 3, "던전", "던전을 골라 입장한다", null),
        MINE(6, 0, 3, 2, "광산", "준비 중입니다", null),
        SHOP(0, 2, 3, 2, "상점", "골드로 물건을 산다", "shop"),
        PROFILE(3, 3, 3, 1, "내 정보", "누르면 채팅에 자세히", "rpg"),
        ENHANCE(6, 2, 3, 2, "강화", "손에 든 장비를 강화한다", "enhance"),
        QUEST(0, 4, 3, 1, "의뢰", "의뢰를 받고 보상을 받는다", "quest"),
        SKILL(3, 4, 3, 1, "권능", "권능을 칸에 장착한다", "skill"),
        ACCESSORY(6, 4, 3, 1, "장신구", "반지·목걸이·귀걸이를 낀다", "accessory"),
        CODEX(0, 5, 2, 1, "도감", "처치한 몬스터와 보너스", "codex"),
        JOB(2, 5, 2, 1, "직업", "채광·낚시 레벨", "job"),
        PARTY(4, 5, 2, 1, "파티", "파티를 만들고 초대한다", "party"),
        ART(6, 5, 2, 1, "큰 문양", "켜면 긴 창에도 문양이 나온다", null),
        CLOSE(8, 5, 1, 1, "닫기", null, null);

        final int col, row, width, height;
        final String title, tip, command;

        Tile(int col, int row, int width, int height, String title, String tip, String command) {
            this.col = col;
            this.row = row;
            this.width = width;
            this.height = height;
            this.title = title;
            this.tip = tip;
            this.command = command;
        }

        static Tile at(int slot) {
            for (var t : values()) {
                int x = slot % 9 - t.col, y = slot / 9 - t.row;
                if (x >= 0 && x < t.width && y >= 0 && y < t.height) return t;
            }
            return null;
        }
    }

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private static final int SIZE = 54;
    /** 왼쪽 위로 옮긴 뒤 네 조각(좌상, 우상, 좌하, 우하)을 그린다 */
    private static final Component TITLE = Component.text("\uF803\uE000\uF801\uE001\uF801\uF802\uE002\uF801\uE003", NamedTextColor.WHITE)
            .font(Key.key("jhrpg:menu"));

    private final JhRpgPlugin plugin;

    public Menu(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private void open(Player p) {
        if (plugin.profiles().get(p) == null) return;
        var holder = new Holder();
        holder.inventory = Bukkit.createInventory(holder, SIZE, TITLE);
        fill(p, holder.inventory);
        p.openInventory(holder.inventory);
    }

    private void fill(Player p, Inventory inv) {
        for (int slot = 0; slot < SIZE; slot++) {
            var tile = Tile.at(slot);
            if (tile == null) continue;
            boolean face = tile == Tile.PROFILE && slot % 9 == tile.col;
            inv.setItem(slot, icon(p, tile, face));
        }
    }

    private ItemStack icon(Player p, Tile tile, boolean face) {
        var item = ItemStack.of(face ? Material.PLAYER_HEAD : Material.PAPER);
        if (!face) item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:blank"));
        item.editMeta(meta -> {
            if (meta instanceof SkullMeta skull) skull.setOwningPlayer(p);
            meta.displayName(line(tile.title, NamedTextColor.GOLD));
            meta.lore(lore(p, tile));
        });
        return item;
    }

    private List<Component> lore(Player p, Tile tile) {
        var out = new ArrayList<Component>();
        if (tile == Tile.PROFILE) {
            var profile = plugin.profiles().get(p);
            var cfg = plugin.config();
            out.add(line("Lv." + profile.level() + "   " + profile.gold() + "G", NamedTextColor.YELLOW));
            out.add(line("경험치 " + profile.exp() + " / " + cfg.leveling().expToNext(profile.level()), NamedTextColor.WHITE));
            out.add(line("전투 포인트 " + profile.combatPoints(), NamedTextColor.WHITE));
            out.add(Weapons.DIVIDER);
            out.addAll(Gear.statLines(plugin.gear().stats(p)));
        }
        if (tile == Tile.ART) {
            boolean on = plugin.ui().largeArt(p);
            out.add(line(on ? "지금 켜짐" : "지금 꺼짐", on ? NamedTextColor.GREEN : NamedTextColor.WHITE));
        }
        if (tile.tip != null) out.add(line(tile.tip, NamedTextColor.GRAY));
        if (tile == Tile.ART) out.add(line("글이 그림과 겹쳐 보이면 끄세요 (GUI 배율 4)", NamedTextColor.GRAY));
        return out;
    }

    // ── 클릭 ──

    /** 메뉴가 열려 있는 동안은 아래쪽 자기 인벤토리도 움직이지 못한다 (보이지 않는 아이템을 꺼내지 못하게) */
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Holder holder)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != holder.inventory || !(e.getWhoClicked() instanceof Player p)) return;
        if (!e.isLeftClick() && !e.isRightClick()) return;
        var tile = Tile.at(e.getSlot());
        if (tile != null) p.getScheduler().run(plugin, t -> click(p, holder.inventory, tile), null); // 클릭 처리 중에는 창을 닫거나 열 수 없다
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }

    private void click(Player p, Inventory inv, Tile tile) {
        if (!p.getOpenInventory().getTopInventory().equals(inv)) return; // 두 번 누른 경우
        switch (tile) {
            case TOWN, MINE -> {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.8f);
                p.sendMessage(line(tile.title + "은 준비 중입니다.", NamedTextColor.GRAY));
            }
            case ART -> {
                plugin.ui().setLargeArt(p, !plugin.ui().largeArt(p));
                fill(p, inv);
                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
            }
            default -> {
                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
                p.closeInventory();
                if (tile == Tile.DUNGEON) plugin.town().openDungeons(p);
                else if (tile.command != null) p.performCommand("jhrpg:" + tile.command);
            }
        }
    }
}
