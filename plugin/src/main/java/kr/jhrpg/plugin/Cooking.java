package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import io.papermc.paper.datacomponent.item.UseCooldown;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import kr.jhrpg.core.CookTiming;
import kr.jhrpg.core.CookTiming.Quality;
import kr.jhrpg.plugin.CookingConfig.FoodDef;
import kr.jhrpg.plugin.GearConfig.Stats;
import kr.jhrpg.plugin.Jobs.Job;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.RpgConfig.ph;
import static kr.jhrpg.plugin.Weapons.line;

/**
 * 요리 직업: 화덕(훈연기)에서 레시피를 고르고 → 불 맞추기로 품질을 정하고 → 먹으면 회복과 버프.
 * - 음식 PDC jhrpg:food = id, jhrpg:food_quality = 품질. 효과는 먹을 때 cooking.yml 에서 읽는다.
 * - 버프는 플레이어 PDC jhrpg:food_buff = "id;품질;끝나는 시각(ms)" 하나뿐이라 새로 먹으면 바뀐다. Gear.stats 가 더해 쓴다.
 */
@SuppressWarnings("UnstableApiUsage")
public final class Cooking implements Listener, CommandExecutor {
    private static final Material STOVE = Material.SMOKER;
    private static final int STOVE_RANGE = 5;
    private static final int PER_ROW = 5, PER_PAGE = PER_ROW * 2;
    private static final int[] BATCHES = {1, 3, 5};
    /** 창을 누른 클릭이 불 맞추기 입력으로 잡히지 않게 기다리는 틱 */
    private static final int LEAD_TICKS = 12;

    /** 재료는 이미 냈다. 어떻게 끝나든 finish 로 음식을 준다. */
    private static final class Session {
        final FoodDef food;
        final int batch;
        final CookTiming timing;
        ScheduledTask task;
        int ticks = -LEAD_TICKS;

        Session(FoodDef food, int batch, CookTiming timing) {
            this.food = food;
            this.batch = batch;
            this.timing = timing;
        }
    }

    private record Buff(FoodDef food, Quality quality, long until) {}

    private final JhRpgPlugin plugin;
    private final NamespacedKey foodKey, qualityKey, buffKey;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public Cooking(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.foodKey = new NamespacedKey(plugin, "food");
        this.qualityKey = new NamespacedKey(plugin, "food_quality");
        this.buffKey = new NamespacedKey(plugin, "food_buff");
    }

    private CookingConfig cfg() { return plugin.cookingConfig(); }

    // ── 음식 아이템 ──

    ItemStack create(FoodDef food, Quality quality, int amount) {
        var item = ItemStack.of(Material.COOKED_MUTTON, amount);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:food/" + food.id()));
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 16);
        item.setData(DataComponentTypes.FOOD, FoodProperties.food().nutrition(6).saturation(8).canAlwaysEat(true).build());
        item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().consumeSeconds(1.6f).animation(ItemUseAnimation.EAT).build());
        if (cfg().eatCooldown() > 0) item.setData(DataComponentTypes.USE_COOLDOWN,
                UseCooldown.useCooldown(cfg().eatCooldown()).cooldownGroup(Key.key("jhrpg:food")).build());
        item.editPersistentDataContainer(pdc -> {
            pdc.set(foodKey, PersistentDataType.STRING, food.id());
            pdc.set(qualityKey, PersistentDataType.STRING, quality.name());
        });
        item.editMeta(m -> {
            m.displayName(name(food, quality));
            var lore = new ArrayList<Component>();
            lore.add(line("음식 · " + quality.displayName + " 품질", Weapons.LABEL));
            lore.add(Weapons.DIVIDER);
            lore.addAll(effects(food, quality));
            m.lore(lore);
        });
        return item;
    }

    private static Component name(FoodDef food, Quality quality) {
        return switch (quality) {
            case NORMAL -> line(food.name(), NamedTextColor.WHITE);
            case GOOD -> line("좋은 " + food.name(), NamedTextColor.GREEN);
            case PERFECT -> line("완벽한 " + food.name(), NamedTextColor.GOLD);
        };
    }

    private static List<Component> effects(FoodDef food, Quality quality) {
        var out = new ArrayList<Component>();
        if (food.heal() > 0) out.add(line(String.format("체력 %.0f%% 회복", ratio(food.heal(), quality) * 100), NamedTextColor.RED));
        if (food.mana() > 0) out.add(line(String.format("마나 %.0f%% 회복", ratio(food.mana(), quality) * 100), NamedTextColor.BLUE));
        if (food.hasBuff()) {
            out.addAll(Gear.statLines(scaled(food.buff(), quality)));
            out.add(line("버프 " + food.minutes() + "분 (음식 버프는 하나만)", NamedTextColor.GRAY));
        }
        return out;
    }

    private static double ratio(double base, Quality quality) { return Math.min(1, base * quality.power); }

    private static Stats scaled(Stats s, Quality quality) {
        double k = quality.power;
        return new Stats(s.hp() * k, s.defense() * k, s.attack() * k, s.crit() * k);
    }

    // ── 먹기와 버프 ──

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        var pdc = e.getItem().getPersistentDataContainer();
        var id = pdc.get(foodKey, PersistentDataType.STRING);
        var food = id == null ? null : cfg().foods().get(id);
        if (food == null) return;
        var quality = Quality.valueOf(pdc.getOrDefault(qualityKey, PersistentDataType.STRING, Quality.NORMAL.name()));
        var p = e.getPlayer();
        if (food.hasBuff()) {
            long until = System.currentTimeMillis() + food.minutes() * 60_000L;
            p.getPersistentDataContainer().set(buffKey, PersistentDataType.STRING, food.id() + ";" + quality.name() + ";" + until);
            plugin.profiles().applyAttributes(p); // 최대 체력이 먼저 늘어야 늘어난 만큼 회복된다
            expireLater(p);
        }
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && food.heal() > 0) p.heal(max.getValue() * ratio(food.heal(), quality));
        var profile = plugin.profiles().get(p);
        if (profile != null && food.mana() > 0) {
            double maxMana = plugin.config().formula().maxMana(profile);
            profile.setMana(Math.min(maxMana, profile.mana() + maxMana * ratio(food.mana(), quality)));
        }
        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 4, 0.4, 0.3, 0.4);
    }

    private Buff buff(Player p) {
        var raw = p.getPersistentDataContainer().get(buffKey, PersistentDataType.STRING);
        if (raw == null) return null;
        var v = raw.split(";");
        var food = cfg().foods().get(v[0]);
        long until = Long.parseLong(v[2]);
        return food == null || until <= System.currentTimeMillis() ? null : new Buff(food, Quality.valueOf(v[1]), until);
    }

    /** 지금 걸린 음식 버프의 능력치 */
    Stats bonus(Player p) {
        var b = buff(p);
        return b == null ? Stats.NONE : scaled(b.food.buff(), b.quality);
    }

    /** HUD 에 보일 남은 시간 "4:05", 버프가 없으면 null */
    String remaining(Player p) {
        var b = buff(p);
        if (b == null) return null;
        long sec = (b.until - System.currentTimeMillis() + 999) / 1000;
        return String.format("%d:%02d", sec / 60, sec % 60);
    }

    /** 버프가 끝나는 때에 최대 체력을 되돌린다. 그새 새로 먹었으면 아무것도 안 한다. */
    private void expireLater(Player p) {
        var b = buff(p);
        if (b == null) return;
        long ticks = Math.max(1, (b.until - System.currentTimeMillis()) / 50 + 2);
        p.getScheduler().runDelayed(plugin, t -> {
            if (buff(p) != null) {
                if (p.getPersistentDataContainer().get(buffKey, PersistentDataType.STRING).endsWith(";" + b.until)) expireLater(p); // 서버가 앞서 갔다
                return;
            }
            p.getPersistentDataContainer().remove(buffKey);
            plugin.profiles().applyAttributes(p);
            p.sendMessage(plugin.config().message("food-expired", ph("name", b.food.name())));
        }, null, ticks);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { expireLater(e.getPlayer()); }

    // ── 요리 창 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void onStove(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock().getType() != STOVE || e.getPlayer().isSneaking()) return;
        e.setCancelled(true); // 바닐라 훈연기 창 대신 연다. 웅크리면 바닐라 그대로.
        if (e.getHand() == EquipmentSlot.HAND) open(e.getPlayer());
    }

    private static boolean nearStove(Player p) {
        var at = p.getLocation().getBlock();
        int r = STOVE_RANGE;
        for (int x = -r; x <= r; x++) for (int y = -2; y <= 3; y++) for (int z = -r; z <= r; z++)
            if (at.getRelative(x, y, z).getType() == STOVE) return true;
        return false;
    }

    public void open(Player p) { open(p, 1, 0); }

    private void open(Player p, int batch, int page) {
        if (sessions.containsKey(p.getUniqueId())) return;
        var foods = List.copyOf(cfg().foods().values());
        int last = Math.max(0, (foods.size() - 1) / PER_PAGE);
        int level = plugin.jobs().level(p, Job.COOKING);
        boolean stove = nearStove(p);
        var ui = new ChestUi.Page(5, new ChestUi.Art(ChestUi.COOK_TOP, ChestUi.COOK_BODY))
                .set(0, 0, ChestUi.closeIcon(), Player::closeInventory);
        if (page > 0) ui.set(7, 0, ChestUi.icon("gui/prev", List.of(line("이전 쪽", NamedTextColor.WHITE))), pl -> open(pl, batch, page - 1));
        if (page < last) ui.set(8, 0, ChestUi.icon("gui/next", List.of(line("다음 쪽", NamedTextColor.WHITE))), pl -> open(pl, batch, page + 1));
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < foods.size(); i++) {
            var food = foods.get(page * PER_PAGE + i);
            ui.set(i % PER_ROW * 2, 1 + i / PER_ROW, recipeIcon(p, food, batch, level, stove), pl -> start(pl, food, batch));
        }
        for (int i = 0; i < BATCHES.length; i++) {
            int n = BATCHES[i];
            ui.set(3 + i, 4, ChestUi.icon("gui/x" + n + (n == batch ? "_on" : ""), List.of(
                    line("한 번에 " + n + "번 만들기", n == batch ? NamedTextColor.GOLD : NamedTextColor.WHITE),
                    line("재료는 " + n + "배, 불 맞추기는 한 번", NamedTextColor.GRAY))), pl -> open(pl, n, page));
        }
        ui.set(1, 4, ChestUi.icon("gui/cook", List.of(line("요리 Lv." + level, NamedTextColor.YELLOW),
                line(plugin.jobs().progress(p, Job.COOKING), NamedTextColor.GRAY),
                line("레벨이 오르면 불 맞추기 칸이 넓어집니다", NamedTextColor.GRAY))), null);
        var b = buff(p);
        if (b != null) {
            var text = new ArrayList<Component>();
            text.add(line("먹은 음식: ", NamedTextColor.GRAY).append(name(b.food, b.quality)));
            text.addAll(Gear.statLines(bonus(p)));
            text.add(line("남은 시간 " + remaining(p), NamedTextColor.GRAY));
            ui.set(7, 4, ChestUi.icon("food/" + b.food.id(), text), null);
        }
        ui.open(p);
    }

    private static ItemStack plain(Material m, int n) { return ItemStack.of(m, n); }

    /** 이름이 붙거나 꾸며진 아이템은 재료로 치지 않는다 (RPG 아이템을 써 버리지 않게) */
    private static int have(Player p, Material m) {
        var plain = plain(m, 1);
        int n = 0;
        for (var item : p.getInventory().getStorageContents()) if (item != null && item.isSimilar(plain)) n += item.getAmount();
        return n;
    }

    private static boolean enough(Player p, FoodDef food, int batch) {
        return food.needs().entrySet().stream().allMatch(e -> have(p, e.getKey()) >= e.getValue() * batch);
    }

    private ItemStack recipeIcon(Player p, FoodDef food, int batch, int level, boolean stove) {
        boolean locked = level < food.level();
        var text = new ArrayList<Component>();
        text.add(line(food.name() + " x" + food.amount() * batch, locked ? NamedTextColor.GRAY : NamedTextColor.GOLD));
        text.addAll(effects(food, Quality.NORMAL));
        text.add(Weapons.DIVIDER);
        food.needs().forEach((m, n) -> {
            int have = have(p, m), need = n * batch;
            text.add(Component.translatable(m.translationKey(), have >= need ? NamedTextColor.WHITE : NamedTextColor.RED)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)
                    .append(line("  " + have + "/" + need, have >= need ? NamedTextColor.GREEN : NamedTextColor.RED)));
        });
        text.add(Component.empty());
        text.add(locked ? line("요리 Lv." + food.level() + " 부터", NamedTextColor.RED)
                : !stove ? line("화덕(훈연기) 가까이에서 만들 수 있습니다", NamedTextColor.RED)
                : !enough(p, food, batch) ? line("재료가 부족합니다", NamedTextColor.RED)
                : line("누르면 요리를 시작합니다", NamedTextColor.YELLOW));
        return ChestUi.icon("food/" + food.id() + (locked ? "_locked" : ""), text);
    }

    // ── 불 맞추기 ──

    private void start(Player p, FoodDef food, int batch) {
        int level = plugin.jobs().level(p, Job.COOKING);
        var error = level < food.level() ? "cook-level" : !nearStove(p) ? "cook-no-stove" : !enough(p, food, batch) ? "cook-no-items" : null;
        if (error != null) {
            p.sendMessage(plugin.config().message(error, ph("level", food.level())));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            return;
        }
        if (sessions.containsKey(p.getUniqueId())) return;
        food.needs().forEach((m, n) -> take(p, m, n * batch));
        var s = new Session(food, batch, CookTiming.of(level, food.level(), ThreadLocalRandom.current().nextDouble()));
        sessions.put(p.getUniqueId(), s);
        p.closeInventory();
        plugin.hud().notice(p, plugin.config().message("cook-hint"), 6);
        p.playSound(p.getLocation(), Sound.BLOCK_SMOKER_SMOKE, 1f, 1f);
        s.task = p.getScheduler().runAtFixedRate(plugin, t -> tick(p, s), null, 1, 1);
    }

    private static void take(Player p, Material m, int n) {
        var plain = plain(m, 1);
        var contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && n > 0; i++) {
            var item = contents[i];
            if (item == null || !item.isSimilar(plain)) continue;
            int take = Math.min(n, item.getAmount());
            item.setAmount(item.getAmount() - take);
            n -= take;
        }
        p.getInventory().setStorageContents(contents);
    }

    private void tick(Player p, Session s) {
        s.ticks++;
        if (s.timing.expired(s.ticks)) {
            finish(p, Quality.NORMAL);
            return;
        }
        if (s.ticks > 0 && s.ticks % s.timing.sweepTicks() == 0) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.4f, 1.4f);
        p.showTitle(Title.title(Component.empty(), ChestUi.cookBar(s.timing, s.timing.position(s.ticks)),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(500), Duration.ZERO)));
    }

    /** 화면에서 본 순간으로 맞추려고 핑만큼 거슬러 판정한다. 요리 중이 아니면 false. */
    private boolean stop(Player p) {
        var s = sessions.get(p.getUniqueId());
        if (s == null) return false;
        if (s.ticks > 0) finish(p, s.timing.judge(s.ticks - Math.clamp(p.getPing(), 0, 300) / 50.0));
        return true;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPress(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL || !stop(e.getPlayer())) return;
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setUseItemInHand(Event.Result.DENY);
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (e.isSneaking()) stop(e.getPlayer());
    }

    private void finish(Player p, Quality quality) {
        var s = sessions.remove(p.getUniqueId());
        if (s == null) return;
        s.task.cancel();
        var item = create(s.food, quality, 1);
        for (int left = s.food.amount() * s.batch; left > 0; left -= 16) give(p, item.asQuantity(Math.min(16, left)));
        plugin.hud().hideNotice(p);
        plugin.jobs().addExp(p, Job.COOKING, (int) Math.round(s.food.exp() * s.batch * quality.power));
        plugin.quests().progress(p, QuestConfig.Type.COOK, null, s.batch);
        p.showTitle(Title.title(Component.empty(), switch (quality) {
            case NORMAL -> line("요리 완성", NamedTextColor.WHITE);
            case GOOD -> line("좋은 요리!", NamedTextColor.GREEN);
            case PERFECT -> line("완벽한 요리!", NamedTextColor.GOLD);
        }, Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
        p.playSound(p.getLocation(), quality == Quality.PERFECT ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        p.sendMessage(plugin.config().message("cook-done").append(Component.space()).append(name(s.food, quality))
                .append(line(" x" + s.food.amount() * s.batch, NamedTextColor.GRAY)));
    }

    /** 죽은 사람의 가방에 넣으면 사라지므로 바닥에 둔다 */
    private static void give(Player p, ItemStack item) {
        if (p.isDead()) p.getWorld().dropItem(p.getLocation(), item);
        else Jobs.give(p, item);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { finish(e.getEntity(), Quality.NORMAL); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { finish(e.getPlayer(), Quality.NORMAL); }

    /** 서버를 끌 때 요리 중이던 사람에게 음식을 준다 */
    void shutdown() {
        for (var id : List.copyOf(sessions.keySet())) {
            var p = plugin.getServer().getPlayer(id);
            if (p != null) finish(p, Quality.NORMAL);
        }
    }
}
