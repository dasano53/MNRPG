package kr.jhrpg.plugin;

import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import kr.jhrpg.plugin.CookingConfig.FoodDef;
import kr.jhrpg.plugin.Jobs.Job;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 직업: 한 사람이 광부·농부·도부·어부 중 하나만 갖는다. 레벨이 차고 승급 의뢰를 마치면 광부는 대장장이, 나머지는 요리사가 된다.
 * - 레벨은 직업에 하나뿐이고, Jobs.Job(채광·낚시·요리·대장일)은 "어떤 일인가"만 뜻한다. 자기 직업의 일만 경험치와 이점이 있다.
 * - 저장: 플레이어 PDC jhrpg:career, career_level = [레벨, 경험치], career_promoted.
 * - 예전에 일마다 따로 올린 레벨(jhrpg:job_*)은 지우지 않고, 직업을 고를 때 그 레벨에서 이어서 시작한다.
 */
final class Careers implements Listener {
    enum Career {
        MINER("광부", "대장장이", Material.IRON_PICKAXE, "광석을 캔다", "로또 광맥!", "강화·세공·각인", Market.Group.ORE, Board.Art.JOB_MINER, Board.Art.JOB_SMITH, Job.MINING, Job.SMITH),
        FARMER("농부", "요리사", Material.WHEAT, "다 자란 작물을 거둔다", "대풍년!", "농작물 요리", Market.Group.CROP, Board.Art.JOB_FARMER, Board.Art.JOB_CHEF, Job.COOKING),
        BUTCHER("도부", "요리사", Material.BEEF, "가축을 잡아 고기를 얻는다", "최상급 손질!", "고기 요리", Market.Group.MEAT, Board.Art.JOB_BUTCHER, Board.Art.JOB_CHEF, Job.COOKING),
        FISHER("어부", "요리사", Material.COD, "물고기를 낚는다", "보물 상자를 낚았다!", "생선 요리", Market.Group.FISH, Board.Art.JOB_FISHER, Board.Art.JOB_CHEF, Job.FISHING, Job.COOKING);

        final String display, next, work, jackpot, strength;
        final Material icon;
        final Market.Group goods;
        final Board.Art art, nextArt;
        final List<Job> jobs;

        Career(String display, String next, Material icon, String work, String jackpot, String strength, Market.Group goods, Board.Art art, Board.Art nextArt, Job... jobs) {
            this.display = display;
            this.next = next;
            this.icon = icon;
            this.jackpot = jackpot;
            this.work = work;
            this.strength = strength;
            this.goods = goods;
            this.art = art;
            this.nextArt = nextArt;
            this.jobs = List.of(jobs);
        }
    }

    /** ingredients: 직업마다 자기 재료로 치는 것 (광부는 없음) */
    /** 드물게 터지는 대박. goods: 캐거나 거둔 물건을 몇 개 더, stones: 일반 세공석, gems: 전설 세공석, scroll: 장비 보호권이 나올 확률 */
    record Jackpot(double chance, int goods, int stones, long gold, int gems, double scroll) {}

    /** 일하다 가끔 만나는 손맛 (Moles, Veins). chance: 하나 거두거나 캘 때 나올 확률, goods: 한 번 맞힐 때 얻는 개수, 다 맞히면 stones 일반 세공석과 exp 직업 경험치 */
    record Knack(double chance, int goods, int stones, int exp) {
        static Knack load(FileConfiguration c, String at) { return new Knack(c.getDouble(at + ".chance"), c.getInt(at + ".goods"), c.getInt(at + ".stones"), c.getInt(at + ".exp")); }
    }

    record CareersConfig(int promoteLevel, double extraPerLevel, int harvestExp, int livestockExp, int smithLevels, int cookLevels, int originLevels,
                         double originExtra, Map<Career, Set<Material>> ingredients, Map<Career, Jackpot> jackpots, Tools.JobTools tools, Knack mole, Knack vein) {
        static CareersConfig load(FileConfiguration c) {
            var ingredients = new EnumMap<Career, Set<Material>>(Career.class);
            var jackpots = new EnumMap<Career, Jackpot>(Career.class);
            for (var s : Career.values()) {
                var set = EnumSet.noneOf(Material.class);
                for (var name : c.getStringList("ingredients." + s.name())) {
                    var m = Material.matchMaterial(name);
                    if (m == null) throw new IllegalArgumentException("careers.yml: 없는 아이템: " + name);
                    set.add(m);
                }
                ingredients.put(s, set);
                var j = "jackpot." + s.name() + ".";
                jackpots.put(s, new Jackpot(c.getDouble(j + "chance"), c.getInt(j + "goods"), c.getInt(j + "stones"), c.getLong(j + "gold"), c.getInt(j + "gems"), c.getDouble(j + "scroll")));
            }
            return new CareersConfig(Math.max(1, c.getInt("promote-level", 10)), c.getDouble("extra-per-level", 0.01),
                    Math.max(0, c.getInt("harvest-exp", 1)), Math.max(0, c.getInt("livestock-exp", 8)),
                    c.getInt("smith-levels", 5), c.getInt("cook-levels", 2), c.getInt("origin-levels", 5), c.getDouble("origin-extra", 0.25), ingredients, jackpots, Tools.JobTools.load(c),
                    Knack.load(c, "mole"), Knack.load(c, "vein"));
        }
    }

    private final JhRpgPlugin plugin;
    private final NamespacedKey careerKey, levelKey, promotedKey;

    Careers(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.careerKey = new NamespacedKey(plugin, "career");
        this.levelKey = new NamespacedKey(plugin, "career_level");
        this.promotedKey = new NamespacedKey(plugin, "career_promoted");
    }

    private CareersConfig cfg() { return plugin.careersConfig(); }

    // ── 저장 값 ──

    Career career(Player p) {
        var id = p.getPersistentDataContainer().get(careerKey, PersistentDataType.STRING);
        return id == null ? null : Career.valueOf(id);
    }

    /** {레벨, 경험치} */
    private int[] data(Player p) { return p.getPersistentDataContainer().getOrDefault(levelKey, PersistentDataType.INTEGER_ARRAY, new int[]{1, 0}); }

    int level(Player p) { return data(p)[0]; }

    boolean promoted(Player p) { return p.getPersistentDataContainer().has(promotedKey); }

    /** 자기 직업의 일인가 */
    boolean owns(Player p, Job job) {
        var s = career(p);
        return s != null && s.jobs.contains(job);
    }

    /** 직업이 하나로 합쳐지기 전에 그 일들로 올린 레벨 가운데 가장 높은 것 */
    private int[] legacy(Player p, Career s) {
        int[] best = {1, 0};
        for (var job : s.jobs) {
            var d = p.getPersistentDataContainer().get(new NamespacedKey(plugin, "job_" + job.name().toLowerCase(Locale.ROOT)), PersistentDataType.INTEGER_ARRAY);
            if (d != null && d.length >= 2 && (d[0] > best[0] || d[0] == best[0] && d[1] > best[1])) best = d;
        }
        return best;
    }

    /** 승급하기 전에는 승급 레벨에서 멈춘다 */
    private int cap(Player p) {
        int cap = plugin.jobsConfig().levelCap();
        return promoted(p) ? cap : Math.min(cap, cfg().promoteLevel);
    }

    /** "12 / 80", "승급 대기", "최대" */
    String progress(Player p) {
        var d = data(p);
        return d[0] < cap(p) ? d[1] + " / " + plugin.jobsConfig().need(d[0]) : promoted(p) ? "최대" : "승급 대기";
    }

    /** "농부", 승급하면 "농부 출신 요리사" */
    String title(Player p) { return title(career(p), promoted(p)); }

    private static String title(Career s, boolean promoted) { return promoted ? s.display + " 출신 " + s.next : s.display; }

    void addExp(Player p, int exp) {
        var s = career(p);
        if (s == null || exp <= 0) return;
        var d = data(p);
        int level = d[0], cur = d[1] + exp, cap = cap(p);
        if (level >= cap) return;
        while (level < cap && cur >= plugin.jobsConfig().need(level)) {
            cur -= plugin.jobsConfig().need(level);
            level++;
        }
        p.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER_ARRAY, new int[]{level, level >= cap ? 0 : cur});
        if (level == d[0]) return;
        boolean up = promoted(p);
        plugin.hud().notice(p, plugin.config().message("job-levelup", ph("job", up ? s.next : s.display), ph("level", level)), 3);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
        plugin.tools().tell(p, s, d[0], level);
        if (!up && level >= cfg().promoteLevel) p.sendMessage(plugin.config().message("job-promotable", ph("job", s.next)));
    }

    private void choose(Player p, Career s) {
        if (career(p) != s) {
            var pdc = p.getPersistentDataContainer();
            pdc.set(careerKey, PersistentDataType.STRING, s.name());
            pdc.set(levelKey, PersistentDataType.INTEGER_ARRAY, legacy(p, s));
            pdc.remove(promotedKey);
            plugin.quests().forgetCareer(p);
            showName(p);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        }
        open(p);
    }

    /** 승급 의뢰를 마쳤을 때 (Quests) */
    void promote(Player p) {
        var s = career(p);
        if (s == null || promoted(p) || level(p) < cfg().promoteLevel) return;
        p.getPersistentDataContainer().set(promotedKey, PersistentDataType.BOOLEAN, true);
        showName(p);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1f);
        p.sendMessage(plugin.config().message("job-promoted", ph("title", title(s, true))));
    }

    /** 채팅의 이름 앞에 직업과 칭호(Titles)를 붙인다. 접속자 목록(TabList)도 이 이름을 쓴다 */
    void showName(Player p) {
        var s = career(p);
        var worn = plugin.titles().worn(p);
        var name = Component.empty();
        if (s != null) name = name.append(Component.text("[" + title(s, promoted(p)) + "] ", promoted(p) ? NamedTextColor.GOLD : NamedTextColor.GRAY));
        if (worn != null) name = name.append(worn.tag());
        name = name.append(Component.text(p.getName(), NamedTextColor.WHITE));
        p.displayName(name);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var p = e.getPlayer();
        fromTrial(p);
        showName(p);
        if (career(p) == null) p.getScheduler().runDelayed(plugin, t -> p.sendMessage(plugin.config().message("job-none")), null, 100L);
    }

    /** 임시 직업 때의 저장 값(jhrpg:temp_job*)을 옮긴다 */
    private void fromTrial(Player p) {
        var pdc = p.getPersistentDataContainer();
        NamespacedKey job = new NamespacedKey(plugin, "temp_job"), level = new NamespacedKey(plugin, "temp_job_level"), up = new NamespacedKey(plugin, "temp_job_promoted");
        var id = pdc.get(job, PersistentDataType.STRING);
        if (id == null) return;
        if (career(p) == null) {
            var old = legacy(p, Career.valueOf(id));
            var d = pdc.getOrDefault(level, PersistentDataType.INTEGER_ARRAY, new int[]{1, 0});
            pdc.set(careerKey, PersistentDataType.STRING, id);
            pdc.set(levelKey, PersistentDataType.INTEGER_ARRAY, d[0] > old[0] ? new int[]{d[0], 0} : old);
            if (pdc.has(up)) pdc.set(promotedKey, PersistentDataType.BOOLEAN, true);
        }
        pdc.remove(job);
        pdc.remove(level);
        pdc.remove(up);
    }

    // ── 이점 (Jobs, Cooking, Market 이 부른다) ──

    /** 승급한 요리사인가 */
    boolean chef(Player p) { return career(p) != null && career(p) != Career.MINER && promoted(p); }

    /** 대장장이 솜씨에 더할 레벨 */
    int smithLevels(Player p) { return career(p) == Career.MINER && promoted(p) ? cfg().smithLevels + plugin.masters().smithLevels(p) : 0; }

    /** 불 맞추기 솜씨에 더할 레벨 */
    int cookLevels(Player p, FoodDef food) {
        var s = career(p);
        if (!chef(p)) return 0;
        return cfg().cookLevels + (own(s, food) ? cfg().originLevels : 0);
    }

    /** batch 번 만들 때 덤으로 나오는 음식 수. 자기 재료가 든 요리만 */
    int extraFood(Player p, FoodDef food, int batch) {
        var s = career(p);
        if (s == null || !promoted(p) || !own(s, food)) return 0;
        int n = 0;
        for (int i = 0; i < batch; i++) if (ThreadLocalRandom.current().nextDouble() < cfg().originExtra) n++;
        return n;
    }

    /** 자기 직업의 물건이면 더 비싸게 판다 */
    boolean sellsBetter(Player p, Market.Group g) {
        var s = career(p);
        return s != null && s.goods == g;
    }

    /** 요리사는 자기 재료로 만든 요리를 더 비싸게 판다 */
    boolean sellsBetter(Player p, FoodDef food) {
        var s = career(p);
        return s != null && promoted(p) && own(s, food);
    }

    private boolean own(Career s, FoodDef food) { return food.needs().keySet().stream().anyMatch(cfg().ingredients.get(s)::contains); }

    // ── 일하기. 광석과 물고기의 경험치는 Jobs 가 주고, 여기서는 작물·가축의 경험치와 덤을 다룬다 ──

    private boolean working(Player p, Career s) { return career(p) == s && p.getGameMode() != GameMode.CREATIVE; }

    private boolean lucky(Player p) { return ThreadLocalRandom.current().nextDouble() < extra(p); }

    /** 하나 더 나올 확률: 직업 레벨과 손에 든 직업 도구 */
    private double extra(Player p) { return cfg().extraPerLevel * level(p) + plugin.tools().extra(p); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        var b = e.getBlock();
        var p = e.getPlayer();
        var tool = p.getInventory().getItemInMainHand();
        if (plugin.jobsConfig().ores().containsKey(b.getType())) {
            // 섬세한 손길로 캔 광석은 다시 놓고 캘 수 있으니 치지 않는다 (Jobs 와 같다)
            if (!working(p, Career.MINER) || tool.containsEnchantment(Enchantment.SILK_TOUCH)) return;
        } else {
            if (!ripe(b) || !working(p, Career.FARMER)) return;
            addExp(p, cfg().harvestExp);
        }
        var goods = b.getDrops(tool).stream().filter(i -> !i.getType().name().endsWith("_SEEDS")).findFirst().orElse(null);
        if (goods == null) return;
        if (lucky(p)) b.getWorld().dropItemNaturally(b.getLocation(), goods.asOne());
        jackpot(p, goods);
        if (ripe(b)) plugin.moles().harvested(p, goods);
        else plugin.veins().mined(p, b, goods);
    }

    static boolean ripe(org.bukkit.block.Block b) {
        return Tag.CROPS.isTagged(b.getType()) && b.getBlockData() instanceof Ageable a && a.getAge() == a.getMaximumAge();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        var p = e.getEntity().getKiller();
        if (p == null || !working(p, Career.BUTCHER)) return;
        var meat = e.getDrops().stream().filter(i -> cfg().ingredients.get(Career.BUTCHER).contains(i.getType())).findFirst().orElse(null);
        if (meat == null) return; // 고기가 나오지 않는 새끼는 치지 않는다
        addExp(p, cfg().livestockExp);
        if (lucky(p)) e.getDrops().add(meat.asOne());
        jackpot(p, meat);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        var p = e.getPlayer();
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item caught) || !working(p, Career.FISHER)) return;
        if (cfg().ingredients.get(Career.FISHER).contains(caught.getItemStack().getType()) && lucky(p)) Jobs.give(p, caught.getItemStack().asOne());
        jackpot(p, caught.getItemStack());
    }

    /** 자기 일을 하다 드물게 터지는 대박. goods: 방금 얻은 물건 */
    private void jackpot(Player p, ItemStack goods) {
        var s = career(p);
        var j = cfg().jackpots.get(s);
        if (ThreadLocalRandom.current().nextDouble() < j.chance * plugin.tools().jackpot(p)) jackpot(p, s, j, goods);
    }

    void jackpot(Player p, Career s, Jackpot j, ItemStack goods) {
        var got = new ArrayList<String>();
        if (j.goods > 0) {
            Jobs.give(p, goods.asQuantity(j.goods));
            got.add("덤 " + j.goods + "개");
        }
        if (j.gold > 0 && plugin.profiles().get(p) != null) {
            plugin.profiles().get(p).addGold(j.gold);
            got.add(j.gold + "G");
        }
        if (j.stones > 0) {
            Jobs.give(p, plugin.jobs().stone(j.stones));
            got.add("일반 세공석 " + j.stones + "개");
        }
        if (j.gems > 0) {
            Jobs.give(p, plugin.weapons().part(plugin.gearConfig().parts().get(Rolls.Kind.REFINE.stone), j.gems));
            got.add("전설 세공석 " + j.gems + "개");
        }
        if (ThreadLocalRandom.current().nextDouble() < j.scroll) {
            Jobs.give(p, plugin.enhanceGui().protectScroll(1));
            got.add("장비 보호권");
        }
        plugin.hud().notice(p, line(s.jackpot, NamedTextColor.GOLD), 3);
        p.sendMessage(line("[" + s.jackpot + "] ", NamedTextColor.GOLD).append(line(String.join(", ", got), NamedTextColor.WHITE)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.5f);
        p.spawnParticle(org.bukkit.Particle.WAX_ON, p.getLocation().add(0, 1.2, 0), 20, 0.5, 0.6, 0.5, 0.1);
    }

    // ── /직업 ──

    void open(Player p) {
        var s = career(p);
        if (s == null) {
            choices(p);
            return;
        }
        boolean up = promoted(p);
        int level = level(p);
        var lines = new ArrayList<Component>();
        lines.add(line(title(s, up) + "  Lv." + level, up ? NamedTextColor.GOLD : NamedTextColor.YELLOW).append(line("  " + progress(p), NamedTextColor.GRAY)));
        lines.add(line(s.work + " · 덤이 나올 확률 " + Weapons.num(extra(p) * 100) + "%", NamedTextColor.WHITE));
        lines.add(line("대박 " + s.jackpot.replace("!", "") + "  " + Weapons.num(cfg().jackpots.get(s).chance * plugin.tools().jackpot(p) * 100) + "%", NamedTextColor.GOLD));
        lines.add(line(s.goods.display + "을 " + Weapons.num(plugin.marketConfig().jobBonus() * 100) + "% 비싸게 판다", NamedTextColor.WHITE));
        for (var job : s.jobs) {
            int skill = plugin.jobs().skill(p, job);
            if (job == Job.SMITH) lines.add(line("강화 성공률 +" + Weapons.num(plugin.config().smithing().successPerLevel() * (skill - 1) * 100) + "%p", NamedTextColor.LIGHT_PURPLE));
            else if (job != Job.COOKING) lines.add(line(String.format("일반 세공석 확률 x%.2f", plugin.jobs().multiplier(skill)), NamedTextColor.LIGHT_PURPLE));
        }
        lines.add(up ? line(s.next + "의 이점: " + s.strength, NamedTextColor.GREEN)
                : line("Lv." + cfg().promoteLevel + " 에 " + s.next + " 승급 · 이점: " + s.strength, NamedTextColor.GRAY));
        if (up && s.jobs.contains(Job.SMITH)) lines.add(line("이름을 새긴 작품 " + plugin.smith().works(p) + "개", NamedTextColor.AQUA));
        var body = new ArrayList<DialogBody>();
        body.add(Ui.item(ItemStack.of(s.icon), lines));
        var note = plugin.masters().note(p);
        if (note != null) body.add(Ui.text(note));
        body.add(Ui.item(plugin.jobs().stone(1), List.of(line("보유 일반 세공석 " + plugin.jobs().countStones(p) + "개", NamedTextColor.LIGHT_PURPLE))));
        var buttons = new ArrayList<ActionButton>();
        if (!up && level >= cfg().promoteLevel) {
            var quest = plugin.quests().promotion(s);
            buttons.add(plugin.ui().button(s.next + " 승급 의뢰", NamedTextColor.GOLD, 150, pl -> {
                if (quest != null) plugin.quests().detail(pl, quest);
                else { // quests.yml 에 승급 의뢰가 없으면 바로 승급한다
                    promote(pl);
                    open(pl);
                }
            }));
        }
        buttons.add(plugin.ui().button("내 도구", NamedTextColor.YELLOW, 150, plugin.tools()::open));
        if (s.jobs.contains(Job.COOKING)) buttons.add(plugin.ui().button("요리 창 열기", NamedTextColor.YELLOW, 150, plugin.cooking()::open));
        if (s == Career.FISHER) buttons.add(plugin.ui().button("월척 기록", NamedTextColor.YELLOW, 150, plugin.angling()::open));
        if (s.jobs.contains(Job.SMITH)) buttons.add(plugin.ui().button("대장간 열기", NamedTextColor.YELLOW, 150, plugin.smith()::open));
        buttons.add(plugin.ui().button("직업 바꾸기", NamedTextColor.RED, 150, this::choices));
        plugin.ui().show(p, up ? s.nextArt : s.art, body, buttons, 1, null);
    }

    private void choices(Player p) {
        var now = career(p);
        var buttons = new ArrayList<ActionButton>();
        for (var s : Career.values()) {
            int from = legacy(p, s)[0];
            var tip = new ArrayList<Component>();
            tip.add(line(s.work, NamedTextColor.WHITE));
            tip.add(line("Lv." + cfg().promoteLevel + " 에 " + s.next + " 승급", NamedTextColor.GOLD));
            tip.add(line("승급하면 " + s.strength + "에 이점", NamedTextColor.GREEN));
            if (from > 1 && s != now) tip.add(line("전에 올린 Lv." + from + " 에서 이어서 시작", NamedTextColor.AQUA));
            buttons.add(plugin.ui().button(line(s.display + (s == now ? " (지금 직업)" : ""), s == now ? NamedTextColor.GREEN : NamedTextColor.YELLOW), tip, 150,
                    pl -> {
                        if (career(pl) == null || career(pl) == s) choose(pl, s);
                        else plugin.ui().confirm(pl, s.art, List.of(Ui.text(line(s.display + "(으)로 바꿀까요?", NamedTextColor.WHITE),
                                        line("지금 직업에서 새로 올린 레벨과 칭호가 사라집니다.", NamedTextColor.RED))),
                                line("바꾸기", NamedTextColor.RED), q -> choose(q, s), line("취소", NamedTextColor.GRAY), this::choices);
                    }));
        }
        buttons.add(plugin.ui().button("승급: 대장장이 알아보기", NamedTextColor.GOLD, 150, pl -> about(pl, Board.Art.JOB_SMITH, Career.MINER)));
        buttons.add(plugin.ui().button("승급: 요리사 알아보기", NamedTextColor.GOLD, 150, pl -> about(pl, Board.Art.JOB_CHEF, Career.FARMER, Career.BUTCHER, Career.FISHER)));
        plugin.ui().show(p, Board.Art.JOBS, List.of(Ui.text(
                line("직업은 하나만 가질 수 있습니다.", NamedTextColor.WHITE),
                line("다른 일도 할 수 있지만 경험치와 이점은 없습니다.", NamedTextColor.GRAY))), buttons, 2, now == null ? null : this::open);
    }

    /** 승급하면 되는 직업 설명. from: 그 직업으로 승급하는 직업들 */
    private void about(Player p, Board.Art art, Career... from) {
        var c = cfg();
        var lines = new ArrayList<Component>();
        lines.add(line("처음부터 고를 수 없고, 승급해야 됩니다.", NamedTextColor.WHITE));
        lines.add(line("Lv." + c.promoteLevel + " 이 되면 /직업 에서 승급 의뢰를 받습니다.", NamedTextColor.GRAY));
        for (var s : from) {
            var quest = plugin.questConfig().quests().get(plugin.quests().promotion(s));
            boolean mine = career(p) == s;
            lines.add(line(s.display + (mine ? promoted(p) ? " (승급함)" : " (지금 Lv." + level(p) + ")" : "") + (quest == null ? "" : " · " + quest.name().replace("[승급] ", "")),
                    mine ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        }
        if (from[0] == Career.MINER) {
            lines.add(line("강화·세공·각인 솜씨 +" + c.smithLevels + "레벨", NamedTextColor.LIGHT_PURPLE));
            lines.add(line("강화 성공률 +" + Weapons.num(plugin.config().smithing().successPerLevel() * c.smithLevels * 100) + "%p", NamedTextColor.LIGHT_PURPLE));
            lines.add(line("제작하거나 도운 최종 장비에 좋은 세공 옵션이 붙음", NamedTextColor.LIGHT_PURPLE));
        } else {
            lines.add(line("모든 요리 솜씨 +" + c.cookLevels + "레벨", NamedTextColor.LIGHT_PURPLE));
            lines.add(line("자기 재료로 만든 요리는 솜씨 +" + c.originLevels + "레벨 더, 하나 더 나올 확률 " + Weapons.num(c.originExtra * 100) + "%", NamedTextColor.LIGHT_PURPLE));
            lines.add(line("자기 재료로 만든 요리를 " + Weapons.num(plugin.marketConfig().jobBonus() * 100) + "% 비싸게 판다", NamedTextColor.LIGHT_PURPLE));
        }
        plugin.ui().show(p, art, List.of(Ui.text(lines)), List.of(), 1, this::choices);
    }
}
