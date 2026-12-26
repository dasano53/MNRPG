package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import kr.jhrpg.core.Stat;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 생활 직업 (/직업): 채광·낚시로 직업 경험치와 강화석을 얻는다. 요리는 Cooking 이 맡고 레벨만 여기서 다룬다.
 * - 직업 레벨·경험치는 플레이어 PDC jhrpg:job_<직업> = [레벨, 경험치].
 * - 직업 레벨이 오를수록 강화석·보호권이 나올 확률이 오른다.
 * - 강화석은 강화기에서 골드와 함께 쓴다 (EnhanceGui).
 */
public final class Jobs implements Listener, CommandExecutor {
    public enum Job {
        MINING("채광", Stat.MINING, Material.IRON_PICKAXE, "광석을 캐면 경험치와 강화석"),
        FISHING("낚시", Stat.FISHING, Material.FISHING_ROD, "물고기를 낚으면 경험치·강화석·가끔 보호권"),
        COOKING("요리", Stat.COOKING, Material.SMOKER, "꽃을 우클릭해 약초를 캐고, 화덕(훈연기)에서 회복·버프 음식을 만든다"),
        SMITH("대장장이", Stat.SMITHING, Material.ANVIL, "강화·세공·분해로 오르고, 남의 장비를 도우면 두 배 (/대장간)");

        final String display, tip;
        final Stat stat;
        final Material icon;

        Job(String display, Stat stat, Material icon, String tip) {
            this.display = display;
            this.stat = stat;
            this.icon = icon;
            this.tip = tip;
        }
    }

    public record OreDef(int exp, double stone, int amount) {}

    public record JobsConfig(int levelCap, int expPerLevel, double chancePerLevel, Map<Material, OreDef> ores,
                             double refineStone,
                             int fishExp, double fishStone, double fishScroll) {
        static JobsConfig load(FileConfiguration c) {
            var ores = new EnumMap<Material, OreDef>(Material.class);
            var sec = c.getConfigurationSection("mining.ores");
            if (sec != null) for (var name : sec.getKeys(false)) {
                var m = Material.matchMaterial(name);
                if (m == null || !m.isBlock()) throw new IllegalArgumentException("jobs.yml: 블록이 아님: " + name);
                var o = sec.getConfigurationSection(name);
                if (o == null) throw new IllegalArgumentException("jobs.yml: " + name + " 형식 잘못됨");
                ores.put(m, new OreDef(o.getInt("exp", 1), chance(o.getDouble("stone", 0), name), Math.max(1, o.getInt("amount", 1))));
            }
            int cap = c.getInt("level-cap", 30), per = c.getInt("exp-per-level", 40);
            if (cap < 1 || per < 1) throw new IllegalArgumentException("jobs.yml: level-cap, exp-per-level 은 1 이상");
            return new JobsConfig(cap, per, Math.max(0, c.getDouble("chance-per-level", 0.04)), Map.copyOf(ores),
                    chance(c.getDouble("mining.refine-stone", 0.03), "mining.refine-stone"),
                    c.getInt("fishing.exp", 6), chance(c.getDouble("fishing.stone", 0.2), "fishing.stone"),
                    chance(c.getDouble("fishing.scroll", 0.01), "fishing.scroll"));
        }

        private static double chance(double v, String where) {
            if (v < 0 || v > 1) throw new IllegalArgumentException("jobs.yml: " + where + " 확률은 0~1");
            return v;
        }

        /** 다음 레벨까지 필요한 경험치 */
        int need(int level) { return expPerLevel * level; }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey stoneKey;
    private final Map<Job, NamespacedKey> jobKeys = new EnumMap<>(Job.class);

    public Jobs(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.stoneKey = new NamespacedKey(plugin, "enhance_stone");
        for (var j : Job.values()) jobKeys.put(j, new NamespacedKey(plugin, "job_" + j.name().toLowerCase(Locale.ROOT)));
    }

    private JobsConfig cfg() { return plugin.jobsConfig(); }

    // ── 강화석 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack stone(int amount) {
        var item = ItemStack.of(Material.AMETHYST_SHARD, amount);
        item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        item.editPersistentDataContainer(pdc -> pdc.set(stoneKey, PersistentDataType.BOOLEAN, true));
        item.editMeta(meta -> {
            meta.displayName(Component.text("강화석", NamedTextColor.LIGHT_PURPLE).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.lore(Weapons.lines(NamedTextColor.GRAY, "강화기에서 골드와 함께 쓰는 재료.", "채광·낚시로 얻는다 (/직업)."));
        });
        return item;
    }

    private boolean isStone(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(stoneKey);
    }

    /** 인벤토리의 강화석 수 */
    public int countStones(Player p) {
        int n = 0;
        for (var item : p.getInventory().getStorageContents()) if (isStone(item)) n += item.getAmount();
        return n;
    }

    /** 강화석 n개를 인벤토리에서 꺼낸다. 모자라면 아무것도 꺼내지 않고 false. */
    public boolean takeStones(Player p, int n) {
        if (countStones(p) < n) return false;
        var inv = p.getInventory();
        var contents = inv.getStorageContents();
        for (int i = 0; i < contents.length && n > 0; i++) {
            var item = contents[i];
            if (!isStone(item)) continue;
            int take = Math.min(n, item.getAmount());
            item.setAmount(item.getAmount() - take);
            n -= take;
        }
        inv.setStorageContents(contents);
        return true;
    }

    // ── 레벨 ──

    private int[] data(Player p, Job job) {
        var d = p.getPersistentDataContainer().get(jobKeys.get(job), PersistentDataType.INTEGER_ARRAY);
        return d == null || d.length < 2 ? new int[]{1, 0} : d;
    }

    public int level(Player p, Job job) { return data(p, job)[0]; }

    /** 생활 포인트까지 더한 솜씨 (레벨 단위). 확률과 품질에만 쓰고, 레벨로 잠긴 것은 level 로 따진다 */
    public int skill(Player p, Job job) { return level(p, job) + pointLevels(p, job.stat) + (job == Job.SMITH ? plugin.tempJobs().smithLevels(p) : 0); }

    int pointLevels(Player p, Stat stat) {
        var profile = plugin.profiles().get(p);
        return profile == null ? 0 : profile.stat(stat) * plugin.config().lifePointLevels();
    }

    /** "12 / 80" 또는 "최대" */
    String progress(Player p, Job job) {
        var d = data(p, job);
        return d[0] >= cfg().levelCap() ? "최대" : d[1] + " / " + cfg().need(d[0]);
    }

    /** 직업 레벨에 따른 확률 배율 */
    double multiplier(int level) { return 1 + cfg().chancePerLevel() * (level - 1); }

    void addExp(Player p, Job job, int exp) {
        var d = data(p, job);
        int level = d[0], cur = d[1] + exp;
        var c = cfg();
        boolean up = false;
        while (level < c.levelCap() && cur >= c.need(level)) {
            cur -= c.need(level);
            level++;
            up = true;
        }
        if (level >= c.levelCap()) cur = 0;
        p.getPersistentDataContainer().set(jobKeys.get(job), PersistentDataType.INTEGER_ARRAY, new int[]{level, cur});
        if (up) {
            plugin.hud().notice(p, plugin.config().message("job-levelup", ph("job", job.display), ph("level", level)), 3);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
        }
    }

    /** extra: 함께 나온 귀한 것 (없으면 null), extraMessage: 그때의 알림 */
    private void reward(Player p, Job job, double stoneChance, int amount, ItemStack extra, String extraMessage) {
        var rnd = ThreadLocalRandom.current();
        double mul = multiplier(skill(p, job));
        if (rnd.nextDouble() < stoneChance * mul) {
            give(p, stone(amount));
            p.sendActionBar(plugin.config().message("job-stone", ph("count", amount)));
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.3f);
        }
        if (extra != null) {
            give(p, extra);
            p.sendMessage(plugin.config().message(extraMessage));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.6f);
        }
    }

    static void give(Player p, ItemStack item) {
        for (var left : p.getInventory().addItem(item).values()) p.getWorld().dropItem(p.getLocation(), left);
    }

    // ── 이벤트 ──

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        var p = e.getPlayer();
        var ore = cfg().ores().get(e.getBlock().getType());
        if (ore == null || p.getGameMode() == GameMode.CREATIVE) return;
        // 섬세한 손길로 캔 광석은 다시 놓고 캘 수 있으니 보상하지 않는다
        if (p.getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH)) return;
        addExp(p, Job.MINING, ore.exp());
        // 세공석은 강화석이 잘 나오는 귀한 광석일수록 잘 나온다
        boolean gem = ThreadLocalRandom.current().nextDouble() < cfg().refineStone() * ore.stone() * multiplier(skill(p, Job.MINING));
        reward(p, Job.MINING, ore.stone(), ore.amount(),
                gem ? plugin.weapons().part(plugin.gearConfig().parts().get(Rolls.Kind.REFINE.stone), 1) : null, "job-gem");
        plugin.quests().progress(p, QuestConfig.Type.MINE, null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        var p = e.getPlayer();
        var c = cfg();
        addExp(p, Job.FISHING, c.fishExp());
        boolean scroll = ThreadLocalRandom.current().nextDouble() < c.fishScroll() * multiplier(skill(p, Job.FISHING));
        reward(p, Job.FISHING, c.fishStone(), 1, scroll ? plugin.enhanceGui().protectScroll(1) : null, "job-scroll");
        plugin.quests().progress(p, QuestConfig.Type.FISH, null, 1);
    }

    // ── /직업 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        var body = new java.util.ArrayList<io.papermc.paper.registry.data.dialog.body.DialogBody>();
        for (var job : Job.values()) {
            int level = level(p, job), skill = skill(p, job);
            var lines = new java.util.ArrayList<Component>();
            lines.add(Component.text(job.display + " Lv." + level, NamedTextColor.YELLOW)
                    .append(Component.text("  " + progress(p, job), NamedTextColor.GRAY)));
            if (job == Job.SMITH) lines.add(Component.text("강화 성공률 +" + Weapons.num(plugin.config().smithing().successPerLevel() * (skill - 1) * 100) + "%p", NamedTextColor.LIGHT_PURPLE));
            else if (job != Job.COOKING) lines.add(Component.text(String.format("강화석 확률 x%.2f", multiplier(skill)), NamedTextColor.LIGHT_PURPLE));
            lines.add(Component.text(job.tip, NamedTextColor.GRAY));
            body.add(Ui.item(ItemStack.of(job.icon), lines));
        }
        body.add(Ui.item(stone(1), java.util.List.of(
                Component.text("보유 강화석 " + countStones(p) + "개", NamedTextColor.LIGHT_PURPLE),
                Component.text("강화기(/강화)에서 강화할 때 씁니다.", NamedTextColor.GRAY))));
        plugin.ui().show(p, Board.Art.JOBS, body,
                java.util.List.of(plugin.ui().button("광부·농부·도부·어부 (임시)", NamedTextColor.GOLD, 150, plugin.tempJobs()::open),
                        plugin.ui().button("요리 창 열기", NamedTextColor.YELLOW, 150, plugin.cooking()::open)), 1, null);
        return true;
    }
}
