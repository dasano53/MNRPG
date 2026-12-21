package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.plugin.DungeonConfig.MobDef;
import kr.jhrpg.plugin.GearConfig.Stats;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 몬스터 도감 (/도감).
 * - RPG 몬스터를 처치할 때마다 그 몬스터의 처치 수가 오른다 (플레이어 PDC jhrpg:codex = "id=수;…").
 * - 처음 처치하면 등록, 목표 수(보스는 따로)에 닿으면 완성. 완성한 항목마다 영구 능력치 보너스.
 * - 보너스는 Gear.stats 에 더해져 체력·공격력 계산에 그대로 들어간다.
 */
public final class Codex implements Listener, CommandExecutor {
    private final JhRpgPlugin plugin;
    private final NamespacedKey key;

    public Codex(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "codex");
    }

    private DungeonConfig cfg() { return plugin.dungeonConfig(); }

    /** 완성에 필요한 처치 수 */
    private int need(MobDef mob) {
        var rules = cfg().codex();
        return mob.boss() != null ? rules.bossKills() : rules.kills();
    }

    // ── 저장 ──

    Map<String, Integer> counts(Player p) {
        var out = new LinkedHashMap<String, Integer>();
        var raw = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return out;
        for (var part : raw.split(";")) {
            var kv = part.split("=", 2);
            if (kv.length != 2) continue;
            try {
                out.put(kv[0], Integer.parseInt(kv[1]));
            } catch (NumberFormatException ignored) {
                // 깨진 항목은 버린다
            }
        }
        return out;
    }

    private void save(Player p, Map<String, Integer> counts) {
        var sj = new StringJoiner(";");
        counts.forEach((id, n) -> sj.add(id + "=" + n));
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, sj.toString());
    }

    private int completed(Player p) {
        var counts = counts(p);
        int n = 0;
        for (var mob : cfg().mobs().values()) if (counts.getOrDefault(mob.id(), 0) >= need(mob)) n++;
        return n;
    }

    /** 완성한 항목 수만큼의 영구 보너스 */
    public Stats bonus(Player p) {
        var rules = cfg().codex();
        int n = completed(p);
        return n == 0 ? Stats.NONE : new Stats(rules.hp() * n, 0, rules.attack() * n, 0);
    }

    // ── 처치 ──

    @EventHandler
    public void onKill(EntityDeathEvent e) {
        var p = e.getEntity().getKiller();
        var id = Mobs.idOf(e.getEntity());
        if (p == null || id == null) return;
        var mob = cfg().mobs().get(id);
        if (mob == null) return;
        var counts = counts(p);
        int before = counts.getOrDefault(id, 0), need = need(mob);
        if (before >= need) return; // 이미 완성: 더 셀 필요 없다
        counts.put(id, before + 1);
        save(p, counts);
        if (before == 0) {
            plugin.hud().notice(p, plugin.config().message("codex-new", ph("name", mob.name())), 2.5);
            p.playSound(p.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1f, 1.2f);
        }
        if (before + 1 == need) {
            p.sendMessage(plugin.config().message("codex-complete", ph("name", mob.name()), ph("count", completed(p))));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
            plugin.profiles().applyAttributes(p);
        }
    }

    // ── 창 ──

    static final class Screen implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    @SuppressWarnings("UnstableApiUsage")
    public void open(Player p) {
        var s = new Screen();
        s.inventory = plugin.getServer().createInventory(s, 54, Component.text("몬스터 도감"));
        var counts = counts(p);
        int slot = 0;
        for (var mob : cfg().mobs().values()) {
            if (slot >= 45) break;
            int n = counts.getOrDefault(mob.id(), 0), need = need(mob);
            ItemStack icon;
            if (n == 0) {
                icon = ItemStack.of(Material.GRAY_DYE);
                icon.editMeta(m -> {
                    m.displayName(Weapons.line("???", NamedTextColor.DARK_GRAY));
                    m.lore(List.of(Weapons.line("아직 만나지 못한 몬스터", NamedTextColor.GRAY),
                            Weapons.line("출현: " + where(mob), NamedTextColor.GRAY)));
                });
            } else {
                var egg = Material.matchMaterial(mob.type().name() + "_SPAWN_EGG");
                icon = ItemStack.of(egg == null ? Material.BOOK : egg);
                boolean done = n >= need;
                if (done) icon.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
                icon.editMeta(m -> {
                    m.displayName(Weapons.line(mob.name() + (mob.boss() != null ? " (보스)" : ""),
                            done ? NamedTextColor.GOLD : NamedTextColor.WHITE));
                    var lore = new ArrayList<Component>();
                    lore.add(Weapons.line("처치 " + Math.min(n, need) + " / " + need, done ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
                    lore.add(Weapons.line("체력 " + (int) mob.hp() + " · 출현: " + where(mob), NamedTextColor.GRAY));
                    lore.add(Weapons.line(done ? "완성! 보너스 적용 중" : "완성하면 영구 보너스", done ? NamedTextColor.GOLD : NamedTextColor.DARK_GRAY));
                    m.lore(lore);
                });
            }
            s.inventory.setItem(slot++, icon);
        }
        var rules = cfg().codex();
        int done = completed(p);
        var info = ItemStack.of(Material.WRITABLE_BOOK);
        info.editMeta(m -> {
            m.displayName(Weapons.line("도감 완성 " + done + " / " + cfg().mobs().size(), NamedTextColor.GOLD));
            var lore = new ArrayList<Component>();
            lore.add(Weapons.line(String.format("항목 하나 완성마다 최대 체력 +%.0f, 공격력 +%.1f%%", rules.hp(), rules.attack() * 100), NamedTextColor.GRAY));
            lore.add(Weapons.line("일반 몬스터 " + rules.kills() + "마리, 보스 " + rules.bossKills() + "번 처치로 완성", NamedTextColor.GRAY));
            lore.add(Component.empty());
            lore.addAll(Gear.statLines(bonus(p)));
            m.lore(lore);
        });
        s.inventory.setItem(49, info);
        p.openInventory(s.inventory);
    }

    /** 이 몬스터가 나오는 사냥터·던전 이름들 */
    private String where(MobDef mob) {
        var names = new ArrayList<String>();
        for (var f : cfg().fields().values()) {
            if (f.spawns().stream().anyMatch(sp -> sp.mob().equals(mob.id()))) names.add(f.name());
        }
        for (var d : cfg().dungeons().values()) {
            boolean in = d.boss().equals(mob.id()) || d.waves().stream().flatMap(List::stream).anyMatch(w -> w.mob().equals(mob.id()));
            if (!in) {
                var boss = cfg().mobs().get(d.boss());
                in = boss != null && boss.boss() != null && mob.id().equals(boss.boss().summonMob());
            }
            if (in) names.add(d.name());
        }
        return names.isEmpty() ? "알 수 없음" : String.join(", ", names);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Screen) e.setCancelled(true);
    }
}
