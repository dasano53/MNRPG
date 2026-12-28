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
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 생활하는 일: 채광·낚시로 경험치와 일반 세공석을 얻는다. 요리는 Cooking, 대장일은 Smith 가 맡는다.
 * - 누가 어떤 직업이고 몇 레벨인지는 Careers 가 안다. 자기 직업의 일이 아니면 1레벨로 친다.
 * - 직업 레벨이 오를수록 일반 세공석·보호권이 나올 확률이 오른다.
 * - 일반 세공석은 대장간에서 세공할 때 쓴다 (Smith). 예전 이름이 강화석이라 저장 값과 상점 이름은 enhance_stone 이다.
 */
public final class Jobs implements Listener, CommandExecutor {
    public enum Job {
        MINING(Stat.MINING),
        FISHING(Stat.FISHING),
        COOKING(Stat.COOKING),
        SMITH(Stat.SMITHING);

        final Stat stat;

        Job(Stat stat) { this.stat = stat; }
    }

    public record OreDef(int exp, double stone, int amount) {}

    public record JobsConfig(int levelCap, int expPerLevel, double chancePerLevel, Map<Material, OreDef> ores,
                             double refineStone,
                             int fishExp, double fishStone, double fishScroll, Angling.Config big) {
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
                    chance(c.getDouble("fishing.scroll", 0.01), "fishing.scroll"), Angling.Config.load(c));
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

    public Jobs(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.stoneKey = new NamespacedKey(plugin, "enhance_stone");
    }

    private JobsConfig cfg() { return plugin.jobsConfig(); }

    // ── 일반 세공석 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack stone(int amount) {
        var item = ItemStack.of(Material.AMETHYST_SHARD, amount);
        item.setData(DataComponentTypes.ITEM_MODEL, net.kyori.adventure.key.Key.key("jhrpg:core/common_stone"));
        item.editPersistentDataContainer(pdc -> pdc.set(stoneKey, PersistentDataType.BOOLEAN, true));
        item.editMeta(meta -> {
            meta.displayName(Component.text("일반 세공석", NamedTextColor.WHITE).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.lore(Weapons.lines(NamedTextColor.GRAY, "대장간(/대장간)에서 장비를 세공할 때 쓰는 돌.", "얻는 곳: 채광, 낚시"));
        });
        return item;
    }

    boolean isStone(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(stoneKey);
    }

    /** 인벤토리의 일반 세공석 수 */
    public int countStones(Player p) {
        int n = 0;
        for (var item : p.getInventory().getStorageContents()) if (isStone(item)) n += item.getAmount();
        return n;
    }

    /** 일반 세공석 n개를 인벤토리에서 꺼낸다. 모자라면 아무것도 꺼내지 않고 false. */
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

    /** 자기 직업의 일이면 직업 레벨, 아니면 1 */
    public int level(Player p, Job job) { return plugin.careers().owns(p, job) ? plugin.careers().level(p) : 1; }

    /** 생활 포인트까지 더한 솜씨 (레벨 단위). 확률과 품질에만 쓰고, 레벨로 잠긴 것은 level 로 따진다 */
    public int skill(Player p, Job job) { return level(p, job) + pointLevels(p, job.stat) + (job == Job.SMITH ? plugin.careers().smithLevels(p) : 0); }

    int pointLevels(Player p, Stat stat) {
        var profile = plugin.profiles().get(p);
        return profile == null ? 0 : profile.stat(stat) * plugin.config().lifePointLevels();
    }

    /** "12 / 80", "최대" 등. 자기 직업의 일이 아니면 그렇다고 알린다 */
    String progress(Player p, Job job) { return plugin.careers().owns(p, job) ? plugin.careers().progress(p) : "내 직업의 일이 아님"; }

    /** 직업 레벨에 따른 확률 배율 */
    double multiplier(int level) { return 1 + cfg().chancePerLevel() * (level - 1); }

    void addExp(Player p, Job job, int exp) { if (plugin.careers().owns(p, job)) plugin.careers().addExp(p, exp); }

    /** luck: 도구 강화의 행운 배율, extra: 함께 나온 귀한 것 (없으면 null), extraMessage: 그때의 알림 */
    private void reward(Player p, Job job, double luck, double stoneChance, int amount, ItemStack extra, String extraMessage) {
        var rnd = ThreadLocalRandom.current();
        double mul = multiplier(skill(p, job)) * luck;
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
        double luck = 1 + plugin.tools().sum(p.getInventory().getItemInMainHand(), RpgConfig.NodeEffect.LUCK);
        // 전설 세공석은 일반 세공석이 잘 나오는 귀한 광석일수록 잘 나온다
        boolean gem = ThreadLocalRandom.current().nextDouble() < cfg().refineStone() * ore.stone() * multiplier(skill(p, Job.MINING)) * luck;
        reward(p, Job.MINING, luck, ore.stone(), ore.amount(),
                gem ? plugin.weapons().part(plugin.gearConfig().parts().get(Rolls.Kind.REFINE.stone), 1) : null, "job-gem");
        plugin.quests().progress(p, QuestConfig.Type.MINE, null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        var p = e.getPlayer();
        var c = cfg();
        addExp(p, Job.FISHING, c.fishExp());
        double luck = 1 + plugin.tools().sum(Tools.rod(p), RpgConfig.NodeEffect.LUCK);
        boolean scroll = ThreadLocalRandom.current().nextDouble() < c.fishScroll() * multiplier(skill(p, Job.FISHING)) * luck;
        reward(p, Job.FISHING, luck, c.fishStone(), 1, scroll ? plugin.enhanceGui().protectScroll(1) : null, "job-scroll");
        plugin.quests().progress(p, QuestConfig.Type.FISH, null, 1);
        plugin.angling().onCatch(p, e.getHook().getLocation(), multiplier(skill(p, Job.FISHING)) * luck);
    }

    // ── /직업 ──

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player p) plugin.careers().open(p);
        return true;
    }
}
