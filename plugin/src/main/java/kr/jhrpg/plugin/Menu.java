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
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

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
        TOWN(0, 0, 3, 1, "마을", "광장으로 이동한다", null),
        LAND(0, 1, 3, 1, "내 땅", "땅을 사고 집과 밭을 가꾼다", "land"),
        DUNGEON(3, 0, 3, 2, "던전", "던전을 골라 입장한다", null),
        MAP(6, 0, 3, 1, "지도", "대륙 지도를 보고 길 안내를 받는다", "map"),
        MINE(6, 1, 3, 1, "광산", "쇠울림 광산으로 이동한다", null),
        QUEST(0, 2, 3, 1, "의뢰", "의뢰를 받고 보상을 받는다", "quest"),
        RANKING(0, 3, 3, 1, "순위", "레벨·골드·직업·도감 순위와 내 칭호를 본다", "ranking"),
        ENHANCE(3, 2, 3, 1, "강화", "손에 든 장비를 강화한다", "enhance"),
        CRAFT(3, 3, 3, 1, "제작", "재료를 모아 모든 등급의 장비를 만든다", "craft"),
        SHOP(6, 2, 3, 1, "상점", "물건을 사고판다", "shop"),
        BAZAAR(6, 3, 3, 1, "장터", "다른 플레이어와 물건을 사고판다", "bazaar"),
        SKILL(0, 4, 3, 1, "권능", "권능을 칸에 장착한다", "skill"),
        ACCESSORY(3, 4, 3, 1, "장신구", "반지·목걸이·귀걸이를 낀다", "accessory"),
        CODEX(6, 4, 3, 1, "도감", "처치한 몬스터와 모은 수확물", "codex"),
        JOB(0, 5, 3, 1, "직업", "광부·농부·도부·어부 중 하나를 고르고 승급한다", "job"),
        PARTY(3, 5, 3, 1, "파티", "파티를 만들고 초대한다", "party"),
        PROFILE(6, 5, 3, 1, "내 정보", "레벨업 포인트를 나누고 숙련도를 본다", "ability");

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
    /** 메뉴의 타일을 눌러 연 창을 보고 있는 사람. 이 사람의 창은 닫기 대신 메뉴로 돌아간다 */
    private final Set<UUID> inside = new HashSet<>();

    public Menu(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    /** 지금 보는 창이 메뉴에서 이어진 창인지 */
    boolean inside(Player p) { return inside.contains(p.getUniqueId()); }

    void enter(Player p) { inside.add(p.getUniqueId()); }

    void open(Player p) {
        inside.remove(p.getUniqueId());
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
            out.add(line("남은 포인트  전투 " + profile.combatPoints() + "   생활 " + profile.lifePoints(), NamedTextColor.WHITE));
            out.add(Weapons.DIVIDER);
            out.addAll(Gear.statLines(plugin.gear().stats(p)));
        }
        out.add(line(tile.tip, NamedTextColor.GRAY));
        if (tile == Tile.PROFILE) { // 글이 그림과 겹치는 화면(GUI 배율 4)에서 끈다
            boolean on = plugin.ui().largeArt(p);
            out.add(line("Shift+클릭: 긴 창의 큰 문양 " + (on ? "끄기" : "켜기"), NamedTextColor.GRAY));
        }
        return out;
    }

    // ── 메뉴에서 나감 ──
    // Esc 로 창을 닫은 것은 서버가 모른다. 창이 떠 있는 동안에는 할 수 없는 일을 하면 나간 것으로 본다.

    @EventHandler
    public void onInput(PlayerInputEvent e) {
        var in = e.getInput();
        if (in.isForward() || in.isBackward() || in.isLeft() || in.isRight() || in.isJump() || in.isSneak()) inside.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) { inside.remove(e.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) { inside.remove(e.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEntityEvent e) { inside.remove(e.getPlayer().getUniqueId()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { inside.remove(e.getPlayer().getUniqueId()); }

    // ── 클릭 ──

    /** 메뉴가 열려 있는 동안은 아래쪽 자기 인벤토리도 움직이지 못한다 (보이지 않는 아이템을 꺼내지 못하게) */
    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Holder holder)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != holder.inventory || !(e.getWhoClicked() instanceof Player p)) return;
        if (!e.isLeftClick() && !e.isRightClick()) return;
        var tile = Tile.at(e.getSlot());
        boolean shift = e.isShiftClick();
        if (tile != null) p.getScheduler().run(plugin, t -> click(p, holder.inventory, tile, shift), null); // 클릭 처리 중에는 창을 닫거나 열 수 없다
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }

    private void click(Player p, Inventory inv, Tile tile, boolean shift) {
        if (!p.getOpenInventory().getTopInventory().equals(inv)) return; // 두 번 누른 경우
        if (tile == Tile.PROFILE && shift) {
            plugin.ui().setLargeArt(p, !plugin.ui().largeArt(p));
            fill(p, inv);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
            return;
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        p.closeInventory();
        if (tile != Tile.TOWN && tile != Tile.MINE) enter(p);
        if (tile == Tile.TOWN) plugin.town().travel(p);
        else if (tile == Tile.MINE) plugin.town().travelMine(p);
        else if (tile == Tile.DUNGEON) plugin.town().openDungeons(p, null);
        else p.performCommand("jhrpg:" + tile.command);
    }
}
