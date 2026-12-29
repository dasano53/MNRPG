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
import kr.jhrpg.plugin.CookingConfig.Herb;
import kr.jhrpg.plugin.GearConfig.Stats;
import kr.jhrpg.plugin.Jobs.Job;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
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
 * - 약초(Herbs)를 골라 두고 요리하면 음식 하나에 1~3개씩 들어가고, 많이 넣을수록 진하다.
 * - 음식 PDC jhrpg:food = id, jhrpg:food_quality = 품질, jhrpg:food_herb = "약초;개수". 효과는 먹을 때 cooking.yml 에서 읽는다.
 * - 버프는 플레이어 PDC jhrpg:food_buff = "id;품질;끝나는 시각(ms)[;약초;개수]" 하나뿐이라 새로 먹으면 바뀐다. Gear.stats 가 더해 쓴다.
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
        final Meal meal;
        final int batch;
        final CookTiming timing;
        ScheduledTask task;
        int ticks = -LEAD_TICKS;

        Session(Meal meal, int batch, CookTiming timing) {
            this.meal = meal;
            this.batch = batch;
            this.timing = timing;
        }
    }

    /** 만들어진 음식 한 종류. herb 가 null 이면 약초를 넣지 않은 것 (strength 0) */
    record Meal(FoodDef food, Quality quality, Herb herb, int strength) {
        Meal with(Quality q) { return new Meal(food, q, herb, strength); }

        Stats stats() {
            var sum = food.buff();
            for (int i = 0; i < strength; i++) sum = sum.plus(herb.buff());
            double k = quality.power;
            return new Stats(sum.hp() * k, sum.defense() * k, sum.attack() * k, sum.crit() * k);
        }

        private double ratio(double base) { return Math.min(1, base * quality.power); }

        Component name() {
            var name = switch (quality) {
                case NORMAL -> line(food.name(), NamedTextColor.WHITE);
                case GOOD -> line("좋은 " + food.name(), NamedTextColor.GREEN);
                case PERFECT -> line("완벽한 " + food.name(), NamedTextColor.GOLD);
            };
            return herb == null ? name : name.append(line(" ✿", TextColor.color(herb.color())));
        }
    }

    private record Buff(Meal meal, long until) {}

    /** 요리 창에서 고른 것. herb 가 null 이면 약초 없이 */
    private record View(int batch, int page, Herb herb, int strength) {}

    private final JhRpgPlugin plugin;
    private final NamespacedKey foodKey, qualityKey, herbKey, buffKey;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public Cooking(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.foodKey = new NamespacedKey(plugin, "food");
        this.qualityKey = new NamespacedKey(plugin, "food_quality");
        this.herbKey = new NamespacedKey(plugin, "food_herb");
        this.buffKey = new NamespacedKey(plugin, "food_buff");
    }

    private CookingConfig cfg() { return plugin.cookingConfig(); }

    // ── 음식 아이템 ──

    ItemStack create(Meal meal, int amount) {
        var food = meal.food;
        var item = ItemStack.of(Material.COOKED_MUTTON, amount);
        item.setData(DataComponentTypes.ITEM_MODEL, Key.key("jhrpg:food/" + food.look()));
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 16);
        item.setData(DataComponentTypes.FOOD, FoodProperties.food().nutrition(6).saturation(8).canAlwaysEat(true).build());
        item.setData(DataComponentTypes.CONSUMABLE, Consumable.consumable().consumeSeconds(1.6f).animation(ItemUseAnimation.EAT).build());
        if (cfg().eatCooldown() > 0) item.setData(DataComponentTypes.USE_COOLDOWN,
                UseCooldown.useCooldown(cfg().eatCooldown()).cooldownGroup(Key.key("jhrpg:food")).build());
        item.editPersistentDataContainer(pdc -> {
            pdc.set(foodKey, PersistentDataType.STRING, food.id());
            pdc.set(qualityKey, PersistentDataType.STRING, meal.quality.name());
            if (meal.herb != null) pdc.set(herbKey, PersistentDataType.STRING, meal.herb.id() + ";" + meal.strength);
        });
        item.editMeta(m -> {
            m.displayName(meal.name());
            var lore = new ArrayList<Component>();
            lore.add(line("음식 · " + meal.quality.displayName + " 품질", Weapons.LABEL));
            lore.add(Weapons.DIVIDER);
            lore.addAll(effects(meal));
            m.lore(lore);
        });
        return item;
    }

    /** 이 아이템이 요리면 그 요리, 아니면 null */
    Meal meal(ItemStack item) {
        if (item == null || item.isEmpty()) return null;
        var pdc = item.getPersistentDataContainer();
        var id = pdc.get(foodKey, PersistentDataType.STRING);
        var food = id == null ? null : cfg().food(id);
        if (food == null) return null;
        var herb = pdc.getOrDefault(herbKey, PersistentDataType.STRING, "").split(";");
        return meal(food, pdc.getOrDefault(qualityKey, PersistentDataType.STRING, Quality.NORMAL.name()), herb.length < 2 ? null : herb[0], herb[herb.length - 1]);
    }

    /** 약초를 넣으면 원래 버프가 없던 음식도 버프가 생긴다. 버프가 없으면 0 */
    private int minutes(Meal meal) { return meal.food.hasBuff() ? meal.food.minutes() : meal.herb != null ? cfg().herbMinutes() : 0; }

    /** 설정에서 사라진 약초면 넣지 않은 음식으로 본다 */
    private Meal meal(FoodDef food, String quality, String herbId, String strength) {
        var herb = herbId == null ? null : cfg().herbs().get(herbId);
        return new Meal(food, Quality.valueOf(quality), herb, herb == null ? 0 : Integer.parseInt(strength));
    }

    private static Component herbText(Herb herb, int strength) {
        return line(herb.name() + " · " + switch (strength) {
            case 1 -> "연하게";
            case 2 -> "알맞게";
            default -> "진하게";
        }, TextColor.color(herb.color()));
    }

    List<Component> effects(Meal meal) {
        var food = meal.food;
        var out = new ArrayList<Component>();
        if (food.maker() != null) out.add(line(food.maker() + " 의 손맛", NamedTextColor.GOLD));
        if (food.heal() > 0) out.add(line(String.format("체력 %.0f%% 회복", meal.ratio(food.heal()) * 100), NamedTextColor.RED));
        if (food.mana() > 0) out.add(line(String.format("마나 %.0f%% 회복", meal.ratio(food.mana()) * 100), NamedTextColor.BLUE));
        if (meal.herb != null) out.add(herbText(meal.herb, meal.strength));
        int minutes = minutes(meal);
        if (minutes > 0) {
            out.addAll(Gear.statLines(meal.stats()));
            out.add(line("버프 " + minutes + "분 (음식 버프는 하나만)", NamedTextColor.GRAY));
        }
        return out;
    }

    // ── 먹기와 버프 ──

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        var meal = meal(e.getItem());
        if (meal == null) return;
        var food = meal.food;
        var p = e.getPlayer();
        if (minutes(meal) > 0) {
            long until = System.currentTimeMillis() + minutes(meal) * 60_000L;
            p.getPersistentDataContainer().set(buffKey, PersistentDataType.STRING, food.id() + ";" + meal.quality.name() + ";" + until
                    + (meal.herb == null ? "" : ";" + meal.herb.id() + ";" + meal.strength));
            plugin.profiles().applyAttributes(p); // 최대 체력이 먼저 늘어야 늘어난 만큼 회복된다
            expireLater(p);
        }
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && food.heal() > 0) p.heal(max.getValue() * meal.ratio(food.heal()));
        var profile = plugin.profiles().get(p);
        if (profile != null && food.mana() > 0) {
            double maxMana = plugin.config().formula().maxMana(profile);
            profile.setMana(Math.min(maxMana, profile.mana() + maxMana * meal.ratio(food.mana())));
        }
        p.getWorld().spawnParticle(Particle.HEART, p.getLocation().add(0, 2, 0), 4, 0.4, 0.3, 0.4);
    }

    private Buff buff(Player p) {
        var raw = p.getPersistentDataContainer().get(buffKey, PersistentDataType.STRING);
        if (raw == null) return null;
        var v = raw.split(";");
        var food = cfg().food(v[0]);
        long until = Long.parseLong(v[2]);
        return food == null || until <= System.currentTimeMillis() ? null : new Buff(meal(food, v[1], v.length < 5 ? null : v[3], v[v.length - 1]), until);
    }

    /** 지금 걸린 음식 버프의 능력치 */
    Stats bonus(Player p) {
        var b = buff(p);
        return b == null ? Stats.NONE : b.meal.stats();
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
            var now = buff(p);
            if (now != null) {
                if (now.until == b.until) expireLater(p); // 서버가 앞서 갔다
                return;
            }
            p.getPersistentDataContainer().remove(buffKey);
            plugin.profiles().applyAttributes(p);
            p.sendMessage(plugin.config().message("food-expired", ph("name", b.meal.food.name())));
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

    static boolean nearStove(Player p) {
        var at = p.getLocation().getBlock();
        int r = STOVE_RANGE;
        for (int x = -r; x <= r; x++) for (int y = -2; y <= 3; y++) for (int z = -r; z <= r; z++)
            if (at.getRelative(x, y, z).getType() == STOVE) return true;
        return false;
    }

    /** 비기 요리는 스승에게 배운 사람만, 손맛 요리는 정한 본인만 */
    boolean known(Player p, FoodDef food) { return food.maker() != null ? food.equals(plugin.signature().of(p)) : food.secret() == null || plugin.masters().knows(p, food.secret()); }

    public void open(Player p) { open(p, new View(1, 0, null, 1)); }

    private void open(Player p, View v) {
        int batch = v.batch, page = v.page;
        if (sessions.containsKey(p.getUniqueId())) return;
        var foods = new ArrayList<>(cfg().foods().values().stream().filter(f -> known(p, f)).toList());
        var mine = plugin.signature().of(p);
        if (mine != null) foods.addFirst(mine);
        int last = Math.max(0, (foods.size() - 1) / PER_PAGE);
        int level = plugin.jobs().level(p, Job.COOKING);
        boolean stove = nearStove(p);
        var ui = new ChestUi.Page(5, new ChestUi.Art(ChestUi.COOK_TOP, ChestUi.COOK_BODY))
                .exit(0, p, plugin.menu())
                .set(1, 0, plugin.signature().button(p), plugin.signature()::open);
        if (page > 0) ui.set(7, 0, ChestUi.icon("gui/prev", List.of(line("이전 쪽", NamedTextColor.WHITE))), pl -> open(pl, new View(batch, page - 1, v.herb, v.strength)));
        if (page < last) ui.set(8, 0, ChestUi.icon("gui/next", List.of(line("다음 쪽", NamedTextColor.WHITE))), pl -> open(pl, new View(batch, page + 1, v.herb, v.strength)));
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < foods.size(); i++) {
            var food = foods.get(page * PER_PAGE + i);
            ui.set(i % PER_ROW * 2, 1 + i / PER_ROW, recipeIcon(p, food, v, level, stove), pl -> start(pl, food, v));
        }
        for (int i = 0; i < BATCHES.length; i++) {
            int n = BATCHES[i];
            ui.set(2 + i, 4, ChestUi.icon("gui/x" + n + (n == batch ? "_on" : ""), List.of(
                    line("한 번에 " + n + "번 만들기", n == batch ? NamedTextColor.GOLD : NamedTextColor.WHITE),
                    line("재료는 " + n + "배, 불 맞추기는 한 번", NamedTextColor.GRAY))), pl -> open(pl, new View(n, page, v.herb, v.strength)));
        }
        herbButtons(p, ui, v);
        ui.set(0, 4, ChestUi.icon("gui/cook", List.of(line("요리 Lv." + level, NamedTextColor.YELLOW),
                line(plugin.jobs().progress(p, Job.COOKING), NamedTextColor.GRAY),
                line("레벨이 오르면 불 맞추기 칸이 넓어집니다", NamedTextColor.GRAY))), null);
        var b = buff(p);
        if (b != null) {
            var text = new ArrayList<Component>();
            text.add(line("먹은 음식: ", NamedTextColor.GRAY).append(b.meal.name()));
            if (b.meal.herb != null) text.add(herbText(b.meal.herb, b.meal.strength));
            text.addAll(Gear.statLines(b.meal.stats()));
            text.add(line("남은 시간 " + remaining(p), NamedTextColor.GRAY));
            ui.set(8, 4, ChestUi.icon("food/" + b.meal.food.look(), text), null);
        }
        ui.open(p);
    }

    /** 약초 고르기(누를 때마다 다음 약초)와 농도(1 → 2 → 3) */
    private void herbButtons(Player p, ChestUi.Page ui, View v) {
        var herbs = List.copyOf(cfg().herbs().values());
        if (herbs.isEmpty()) return;
        int next = v.herb == null ? 0 : herbs.indexOf(v.herb) + 1;
        var text = new ArrayList<Component>();
        if (v.herb == null) {
            text.add(line("약초 넣지 않음", NamedTextColor.WHITE));
        } else {
            text.add(line(v.herb.name(), TextColor.color(v.herb.color())));
            text.add(line("가진 개수 " + plugin.weapons().countParts(p, v.herb.id()), NamedTextColor.GRAY));
        }
        text.add(line("누르면 다른 약초로 바꿉니다", NamedTextColor.YELLOW));
        text.add(Weapons.DIVIDER);
        for (var h : herbs) {
            text.add(line(h.name() + "  " + plugin.weapons().countParts(p, h.id()) + "개", TextColor.color(h.color())));
            text.addAll(Gear.statLines(h.buff()));
        }
        text.add(line("들판의 꽃을 우클릭하면 캘 수 있습니다", NamedTextColor.GRAY));
        ui.set(6, 4, ChestUi.icon(v.herb == null ? "gui/herb" : "core/" + v.herb.id(), text),
                pl -> open(pl, new View(v.batch, v.page, next < herbs.size() ? herbs.get(next) : null, v.strength)));
        if (v.herb == null) return;
        ui.set(7, 4, ChestUi.icon("gui/x" + v.strength + "_on", List.of(herbText(v.herb, v.strength),
                line("음식 하나에 약초 " + v.strength + "개", NamedTextColor.WHITE),
                line("누르면 농도를 바꿉니다", NamedTextColor.YELLOW))),
                pl -> open(pl, new View(v.batch, v.page, v.herb, v.strength % CookingConfig.MAX_STRENGTH + 1)));
    }

    private static ItemStack plain(Material m, int n) { return ItemStack.of(m, n); }

    /** 이름이 붙거나 꾸며진 아이템은 재료로 치지 않는다 (RPG 아이템을 써 버리지 않게) */
    static int have(Player p, Material m) { return have(p, plain(m, 1)); }

    /** 이것과 똑같은 아이템의 개수 */
    static int have(Player p, ItemStack plain) {
        int n = 0;
        for (var item : p.getInventory().getStorageContents()) if (item != null && item.isSimilar(plain)) n += item.getAmount();
        return n;
    }

    /** 이만큼 만들 때 드는 약초 */
    private static int herbs(FoodDef food, View v) { return v.herb == null ? 0 : v.strength * food.amount() * v.batch; }

    private boolean enough(Player p, FoodDef food, View v) {
        return (v.herb == null || plugin.weapons().countParts(p, v.herb.id()) >= herbs(food, v)) && food.needs().entrySet().stream().allMatch(e -> have(p, e.getKey()) >= e.getValue() * v.batch);
    }

    private ItemStack recipeIcon(Player p, FoodDef food, View v, int level, boolean stove) {
        boolean locked = level < food.level();
        int batch = v.batch;
        var text = new ArrayList<Component>();
        text.add(line(food.name() + " x" + food.amount() * batch, locked ? NamedTextColor.GRAY : NamedTextColor.GOLD));
        if (food.secret() != null) text.add(line("스승에게 이은 비기", NamedTextColor.LIGHT_PURPLE));
        text.addAll(effects(new Meal(food, Quality.NORMAL, v.herb, v.herb == null ? 0 : v.strength)));
        text.add(Weapons.DIVIDER);
        food.needs().forEach((m, n) -> {
            int have = have(p, m), need = n * batch;
            text.add(Component.translatable(m.translationKey(), have >= need ? NamedTextColor.WHITE : NamedTextColor.RED)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)
                    .append(line("  " + have + "/" + need, have >= need ? NamedTextColor.GREEN : NamedTextColor.RED)));
        });
        if (v.herb != null) {
            int have = plugin.weapons().countParts(p, v.herb.id()), need = herbs(food, v);
            text.add(line(v.herb.name(), have >= need ? NamedTextColor.WHITE : NamedTextColor.RED)
                    .append(line("  " + have + "/" + need, have >= need ? NamedTextColor.GREEN : NamedTextColor.RED)));
        }
        text.add(Component.empty());
        text.add(locked ? line("요리 Lv." + food.level() + " 부터", NamedTextColor.RED)
                : !stove ? line("화덕(훈연기) 가까이에서 만들 수 있습니다", NamedTextColor.RED)
                : !enough(p, food, v) ? line("재료가 부족합니다", NamedTextColor.RED)
                : line("누르면 요리를 시작합니다", NamedTextColor.YELLOW));
        return ChestUi.icon("food/" + food.look() + (locked ? "_locked" : ""), text);
    }

    // ── 불 맞추기 ──

    private void start(Player p, FoodDef food, View v) {
        int level = plugin.jobs().level(p, Job.COOKING);
        var error = level < food.level() ? "cook-level" : !nearStove(p) ? "cook-no-stove" : !enough(p, food, v) ? "cook-no-items" : null;
        if (error != null) {
            p.sendMessage(plugin.config().message(error, ph("level", food.level())));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1f);
            return;
        }
        if (sessions.containsKey(p.getUniqueId()) || !known(p, food)) return;
        food.needs().forEach((m, n) -> take(p, m, n * v.batch));
        if (v.herb != null) plugin.weapons().takeParts(p, Map.of(v.herb.id(), herbs(food, v)));
        var s = new Session(new Meal(food, Quality.NORMAL, v.herb, v.herb == null ? 0 : v.strength), v.batch, CookTiming.of(plugin.jobs().skill(p, Job.COOKING) + plugin.careers().cookLevels(p, food), food.level(), ThreadLocalRandom.current().nextDouble()));
        sessions.put(p.getUniqueId(), s);
        p.closeInventory();
        plugin.hud().notice(p, plugin.config().message("cook-hint"), 6);
        p.playSound(p.getLocation(), Sound.BLOCK_SMOKER_SMOKE, 1f, 1f);
        s.task = p.getScheduler().runAtFixedRate(plugin, t -> tick(p, s), null, 1, 1);
    }

    static void take(Player p, Material m, int n) { take(p, plain(m, 1), n); }

    /** 이것과 똑같은 아이템을 n 개 꺼낸다 */
    static void take(Player p, ItemStack plain, int n) {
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
        var food = s.meal.food;
        var meal = s.meal.with(quality);
        var item = create(meal, 1);
        int amount = food.amount() * s.batch + plugin.careers().extraFood(p, food, s.batch);
        for (int left = amount; left > 0; left -= 16) give(p, item.asQuantity(Math.min(16, left)));
        plugin.hud().hideNotice(p);
        plugin.jobs().addExp(p, Job.COOKING, (int) Math.round(food.exp() * s.batch * quality.power));
        plugin.quests().progress(p, QuestConfig.Type.COOK, food.id(), s.batch);
        p.showTitle(Title.title(Component.empty(), switch (quality) {
            case NORMAL -> line("요리 완성", NamedTextColor.WHITE);
            case GOOD -> line("좋은 요리!", NamedTextColor.GREEN);
            case PERFECT -> line("완벽한 요리!", NamedTextColor.GOLD);
        }, Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
        p.playSound(p.getLocation(), quality == Quality.PERFECT ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        p.sendMessage(plugin.config().message("cook-done").append(Component.space()).append(meal.name())
                .append(line(" x" + amount, NamedTextColor.GRAY)));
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
