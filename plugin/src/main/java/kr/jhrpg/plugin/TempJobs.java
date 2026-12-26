package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import kr.jhrpg.plugin.CookingConfig.FoodDef;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.data.Ageable;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * [임시] 생활 직업 시안. 확정된 기능이 아니다. 설명과 지우는 방법은 docs/temp-jobs.md.
 *
 * 광부·농부·도부·어부 중 하나로 시작해, 레벨이 차면 광부는 대장장이, 나머지는 요리사로 승급하고 칭호가 붙는다.
 * 요리사는 출신에 따라 농작물·고기·생선 요리에서 더 이점을 얻는다.
 * 기존 직업(Jobs)의 레벨과 저장 값은 건드리지 않는다. 여기의 값은 플레이어 PDC jhrpg:temp_job* 에만 있다.
 */
final class TempJobs implements Listener {
    enum Start {
        MINER("광부", "대장장이", Material.IRON_PICKAXE, "광석을 캔다", "강화·세공·각인"),
        FARMER("농부", "요리사", Material.WHEAT, "다 자란 작물을 거둔다", "농작물 요리"),
        BUTCHER("도부", "요리사", Material.BEEF, "가축을 잡아 고기를 얻는다", "고기 요리"),
        FISHER("어부", "요리사", Material.COD, "물고기를 낚는다", "생선 요리");

        final String display, next, work, strength;
        final Material icon;

        Start(String display, String next, Material icon, String work, String strength) {
            this.display = display;
            this.next = next;
            this.icon = icon;
            this.work = work;
            this.strength = strength;
        }
    }

    /** ingredients: 출신마다 자기 재료로 치는 것 (광부는 없음) */
    private record Config(int levelCap, int expPerLevel, int promoteLevel, double extraPerLevel, int smithLevels, int cookLevels, int originLevels,
                          double originExtra, int[] exp, List<Set<Material>> ingredients) {
        static Config load(FileConfiguration c) {
            int n = Start.values().length;
            var exp = new int[n];
            var ingredients = new ArrayList<Set<Material>>();
            for (var s : Start.values()) {
                exp[s.ordinal()] = Math.max(0, c.getInt("exp." + s.name(), 1));
                var set = EnumSet.noneOf(Material.class);
                for (var name : c.getStringList("ingredients." + s.name())) {
                    var m = Material.matchMaterial(name);
                    if (m == null) throw new IllegalArgumentException("temp-jobs.yml: 없는 아이템: " + name);
                    set.add(m);
                }
                ingredients.add(set);
            }
            int cap = Math.max(1, c.getInt("level-cap", 30));
            return new Config(cap, Math.max(1, c.getInt("exp-per-level", 20)), Math.clamp(c.getInt("promote-level", 10), 1, cap),
                    c.getDouble("extra-per-level", 0.01), c.getInt("smith-levels", 5), c.getInt("cook-levels", 2), c.getInt("origin-levels", 5),
                    c.getDouble("origin-extra", 0.25), exp, ingredients);
        }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey jobKey, levelKey, promotedKey;
    private Config cfg;

    TempJobs(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.jobKey = new NamespacedKey(plugin, "temp_job");
        this.levelKey = new NamespacedKey(plugin, "temp_job_level");
        this.promotedKey = new NamespacedKey(plugin, "temp_job_promoted");
        reload();
    }

    void reload() { cfg = Config.load(plugin.loadYaml("temp-jobs.yml")); }

    // ── 저장 값 ──

    private Start start(Player p) {
        var id = p.getPersistentDataContainer().get(jobKey, PersistentDataType.STRING);
        return id == null ? null : Start.valueOf(id);
    }

    /** {레벨, 경험치} */
    private int[] level(Player p) { return p.getPersistentDataContainer().getOrDefault(levelKey, PersistentDataType.INTEGER_ARRAY, new int[]{1, 0}); }

    private boolean promoted(Player p) { return p.getPersistentDataContainer().has(promotedKey); }

    /** "농부", 승급하면 "농부 출신 요리사" */
    private static String title(Start s, boolean promoted) { return promoted ? s.display + " 출신 " + s.next : s.display; }

    private void choose(Player p, Start s) {
        var pdc = p.getPersistentDataContainer();
        pdc.set(jobKey, PersistentDataType.STRING, s.name());
        pdc.remove(levelKey);
        pdc.remove(promotedKey);
        showTitle(p);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        open(p);
    }

    private void promote(Player p) {
        var s = start(p);
        if (s == null || promoted(p) || level(p)[0] < cfg.promoteLevel) return;
        p.getPersistentDataContainer().set(promotedKey, PersistentDataType.BOOLEAN, true);
        showTitle(p);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
        p.sendMessage(Component.text("[임시 직업] ", NamedTextColor.GOLD).append(Component.text(title(s, true) + " 칭호를 얻었습니다!", NamedTextColor.WHITE)));
        open(p);
    }

    /** 채팅과 Tab 목록의 이름 앞에 칭호를 붙인다 */
    private void showTitle(Player p) {
        var s = start(p);
        if (s == null) return;
        boolean up = promoted(p);
        var name = Component.text("[" + title(s, up) + "] ", up ? NamedTextColor.GOLD : NamedTextColor.GRAY).append(Component.text(p.getName(), NamedTextColor.WHITE));
        p.displayName(name);
        p.playerListName(name);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { showTitle(e.getPlayer()); }

    // ── 이점 (Jobs, Cooking 이 부른다) ──

    /** 대장장이 솜씨에 더할 레벨 */
    int smithLevels(Player p) { return start(p) == Start.MINER && promoted(p) ? cfg.smithLevels : 0; }

    /** 불 맞추기 솜씨에 더할 레벨 */
    int cookLevels(Player p, FoodDef food) {
        var s = start(p);
        if (s == null || s == Start.MINER || !promoted(p)) return 0;
        return cfg.cookLevels + (own(s, food) ? cfg.originLevels : 0);
    }

    /** batch 번 만들 때 덤으로 나오는 음식 수. 출신 재료가 든 요리만 */
    int extraFood(Player p, FoodDef food, int batch) {
        var s = start(p);
        if (s == null || !promoted(p) || !own(s, food)) return 0;
        int n = 0;
        for (int i = 0; i < batch; i++) if (ThreadLocalRandom.current().nextDouble() < cfg.originExtra) n++;
        return n;
    }

    /** 자기 직업의 물건이면 더 비싸게 판다 */
    boolean sellsBetter(Player p, Market.Group g) {
        return start(p) == switch (g) {
            case CROP -> Start.FARMER;
            case MEAT -> Start.BUTCHER;
            case FISH -> Start.FISHER;
            case ORE -> Start.MINER;
        };
    }

    private boolean own(Start s, FoodDef food) { return food.needs().keySet().stream().anyMatch(cfg.ingredients.get(s.ordinal())::contains); }

    // ── 일하기 ──

    /** 그 직업이면 경험치를 준다. 덤이 나올 차례면 true */
    private boolean work(Player p, Start s) {
        if (start(p) != s || p.getGameMode() == GameMode.CREATIVE) return false;
        var d = level(p);
        int level = d[0], exp = d[1] + cfg.exp[s.ordinal()];
        while (level < cfg.levelCap && exp >= cfg.expPerLevel * level) {
            exp -= cfg.expPerLevel * level;
            level++;
        }
        p.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER_ARRAY, new int[]{level, level >= cfg.levelCap ? 0 : exp});
        if (level > d[0]) {
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
            p.sendMessage(Component.text("[임시 직업] ", NamedTextColor.GOLD).append(Component.text(s.display + " Lv." + level, NamedTextColor.YELLOW))
                    .append(Component.text(level >= cfg.promoteLevel && !promoted(p) ? "  /직업 에서 " + s.next + " 승급을 할 수 있습니다" : "", NamedTextColor.GREEN)));
        }
        return ThreadLocalRandom.current().nextDouble() < cfg.extraPerLevel * level;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        var b = e.getBlock();
        var tool = e.getPlayer().getInventory().getItemInMainHand();
        // 섬세한 손길로 캔 광석은 다시 놓고 캘 수 있으니 치지 않는다 (Jobs 와 같다)
        var s = plugin.jobsConfig().ores().containsKey(b.getType()) && !tool.containsEnchantment(Enchantment.SILK_TOUCH) ? Start.MINER
                : org.bukkit.Tag.CROPS.isTagged(b.getType()) && b.getBlockData() instanceof Ageable a && a.getAge() == a.getMaximumAge() ? Start.FARMER : null;
        if (s == null || !work(e.getPlayer(), s)) return;
        b.getDrops(tool).stream().filter(i -> !i.getType().name().endsWith("_SEEDS")).findFirst()
                .ifPresent(i -> b.getWorld().dropItemNaturally(b.getLocation(), i.asOne()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        var p = e.getEntity().getKiller();
        if (p == null) return;
        var meat = e.getDrops().stream().filter(i -> cfg.ingredients.get(Start.BUTCHER.ordinal()).contains(i.getType())).findFirst().orElse(null);
        if (meat != null && work(p, Start.BUTCHER)) e.getDrops().add(meat.asOne()); // 고기가 나오지 않는 새끼는 치지 않는다
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item caught) || !work(e.getPlayer(), Start.FISHER)) return;
        if (cfg.ingredients.get(Start.FISHER.ordinal()).contains(caught.getItemStack().getType())) Jobs.give(e.getPlayer(), caught.getItemStack().asOne());
    }

    // ── 창 (/직업 의 단추) ──

    void open(Player p) {
        var s = start(p);
        var buttons = new ArrayList<ActionButton>();
        if (s == null) {
            choices(p);
            return;
        }
        var d = level(p);
        boolean up = promoted(p);
        var lines = new ArrayList<Component>();
        lines.add(line(title(s, up) + "  Lv." + d[0], up ? NamedTextColor.GOLD : NamedTextColor.YELLOW)
                .append(line(d[0] >= cfg.levelCap ? "  최대" : "  " + d[1] + " / " + cfg.expPerLevel * d[0], NamedTextColor.GRAY)));
        lines.add(line(s.work + " · 덤이 나올 확률 " + Weapons.num(cfg.extraPerLevel * d[0] * 100) + "%", NamedTextColor.WHITE));
        if (up) lines.add(line("이점: " + s.strength, NamedTextColor.GREEN));
        else lines.add(line("Lv." + cfg.promoteLevel + " 에 " + s.next + " 승급 · 이점: " + s.strength, NamedTextColor.GRAY));
        lines.add(line("임시 직업입니다. 내용이 바뀌거나 사라질 수 있습니다.", NamedTextColor.DARK_GRAY));
        if (!up && d[0] >= cfg.promoteLevel) buttons.add(plugin.ui().button(s.next + " 승급하기", NamedTextColor.GOLD, 150, this::promote));
        buttons.add(plugin.ui().button("직업 바꾸기", NamedTextColor.RED, 150, this::choices));
        plugin.ui().show(p, Board.Art.JOBS, List.of(Ui.item(ItemStack.of(s.icon), lines)), buttons, 1, null);
    }

    private void choices(Player p) {
        var buttons = new ArrayList<ActionButton>();
        for (var s : Start.values()) buttons.add(plugin.ui().button(line(s.display + " (승급: " + s.next + ")", NamedTextColor.YELLOW),
                List.of(line(s.work, NamedTextColor.WHITE), line("승급하면 " + s.strength + "에 이점", NamedTextColor.GREEN)), 170, pl -> choose(pl, s)));
        plugin.ui().show(p, Board.Art.JOBS, List.of(Ui.text(
                line("시작할 임시 직업을 고르세요.", NamedTextColor.WHITE),
                start(p) == null ? line("나중에 바꿀 수 있습니다.", NamedTextColor.GRAY) : line("바꾸면 지금 직업의 레벨과 칭호가 사라집니다.", NamedTextColor.RED))), buttons, 2, null);
    }
}
