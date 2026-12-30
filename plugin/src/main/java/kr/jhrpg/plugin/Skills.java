package kr.jhrpg.plugin;

import io.papermc.paper.datacomponent.DataComponentTypes;
import kr.jhrpg.core.Cooldowns;
import kr.jhrpg.core.PlayerProfile;
import kr.jhrpg.core.SkillBook;
import kr.jhrpg.core.WeaponType;
import kr.jhrpg.plugin.RpgConfig.Grade;
import kr.jhrpg.plugin.RpgConfig.SkillDef;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;

import static kr.jhrpg.plugin.RpgConfig.ph;

/**
 * 권능(스킬) 시전. 든 무기 계열의 장착 칸 4개를 쓴다.
 * [1] F  [2] Shift+F  [3] Q  [4] Shift+Q
 * 스킬 효과는 config.yml 의 type/power/range 로 정해진다.
 */
public final class Skills implements Listener {
    private final JhRpgPlugin plugin;
    private final NamespacedKey cardKey;
    private final SkillFx fx;
    public final Cooldowns cooldowns = new Cooldowns(System::currentTimeMillis);

    public Skills(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.cardKey = new NamespacedKey(plugin, "skill_card");
        this.fx = new SkillFx(plugin);
    }

    public static String cooldownKey(Player p, SkillDef s) {
        return p.getUniqueId() + ":" + s.id();
    }

    public static final String[] KEY_LABELS = {"F", "⇧F", "Q", "⇧Q"};

    // ── 연계 ──

    private record Used(String id, long at) {}

    /** 사람마다 마지막에 쓴 권능 */
    private final java.util.Map<java.util.UUID, Used> last = new java.util.HashMap<>();
    /** 두 번째 권능을 쓰고 마무리가 나타날 때까지, 나타나서 맞을 때까지의 틱 */
    static final int LINK_WAIT = 6, LINK_FALL = 5;

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) { last.remove(e.getPlayer().getUniqueId()); }

    /** 지금 skill 을 쓰면 이어지는 연계. 없으면 null */
    RpgConfig.Link ready(Player p, SkillDef skill) {
        var links = plugin.config().links();
        var link = links.byTo().get(skill.id());
        var used = last.get(p.getUniqueId());
        return link != null && used != null && used.id.equals(link.from().id()) && System.currentTimeMillis() - used.at <= links.window() ? link : null;
    }

    /** 앞의 적에게 마무리. damage 는 power 를 곱하기 전의 피해 */
    private void finish(Player p, RpgConfig.Link link, double damage) {
        after(p, LINK_WAIT, () -> {
            if (p.isDead()) return;
            var at = aim(p);
            fx.link(p, link, at);
            after(p, LINK_FALL, () -> {
                if (!p.isDead() && p.getWorld().equals(at.getWorld())) for (var e : enemiesNear(at, link.range())) hit(p, e, damage * link.power());
            });
        });
    }

    // ── 입력 ──

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (plugin.weapons().of(e.getPlayer().getInventory().getItemInMainHand()) == null) return;
        e.setCancelled(true);
        castSlot(e.getPlayer(), e.getPlayer().isSneaking() ? 1 : 0);
    }

    /** 무기를 골라 들면 장착한다 */
    @EventHandler(ignoreCancelled = true)
    public void onHold(org.bukkit.event.player.PlayerItemHeldEvent e) {
        var p = e.getPlayer();
        if (plugin.weapons().of(p.getInventory().getItem(e.getNewSlot())) != null) p.getScheduler().run(plugin, t -> plugin.weapons().equip(p), null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        // 손에 든 RPG 무기를 Q로 버리려 하면 버리지 않고 3/4번 권능을 쓴다
        var p = e.getPlayer();
        if (plugin.weapons().of(e.getItemDrop().getItemStack()) == null) return;
        e.setCancelled(true);
        // 이 시점엔 무기가 손에서 빠져 있다. 취소로 손에 돌아온 다음 틱에 시전한다.
        int slot = p.isSneaking() ? 3 : 2;
        p.getScheduler().run(plugin, t -> castSlot(p, slot), null);
    }

    /** 장착 칸 번호(0~3)의 권능 시전 */
    public void castSlot(Player p, int slot) {
        if (!plugin.weapons().equip(p)) return;
        var weapon = plugin.weapons().held(p);
        var profile = plugin.profiles().get(p);
        if (weapon == null || profile == null) return;
        if (shieldLocked(p, weapon)) {
            plugin.hud().say(p, plugin.config().message("skill-shield-locked"));
            return;
        }
        var id = profile.skills().slot(weapon, slot);
        var skill = id == null ? null : plugin.config().skillById().get(id);
        if (skill == null || skill.weapon() != weapon) {
            plugin.hud().say(p, plugin.config().message("skill-empty-slot", ph("key", KEY_LABELS[slot])));
            return;
        }
        cast(p, weapon, skill, profile);
    }

    /** 방패(보조 손)는 검과 방패 계열만. 다른 무기를 들고 보조 손에 무언가 있으면 권능 사용 불가 + 구속 */
    public static boolean shieldLocked(Player p, WeaponType weapon) {
        return weapon != null && weapon != WeaponType.SWORD && !p.getInventory().getItemInOffHand().isEmpty();
    }

    /** 처음 접속/새 무기: 일반 권능을 모두 배우고, 빈 무기 칸을 일반 권능으로 채운다. */
    public void grantStarterSkills(PlayerProfile profile) {
        var book = profile.skills();
        for (var def : plugin.config().skillById().values()) if (def.grade() == Grade.COMMON) book.learn(def.id());
        for (var weapon : WeaponType.values()) {
            if (java.util.Arrays.stream(book.loadout(weapon)).anyMatch(java.util.Objects::nonNull)) continue;
            int slot = 0;
            for (var def : plugin.config().skills().get(weapon)) {
                if (def.grade() == Grade.COMMON && slot < SkillBook.SLOTS) book.equip(weapon, slot++, def.id());
            }
        }
    }

    // ── 스킬 카드 ──

    @SuppressWarnings("UnstableApiUsage")
    public ItemStack card(SkillDef def) {
        var item = SkillGui.cardIcon(def);
        item.editPersistentDataContainer(pdc -> pdc.set(cardKey, PersistentDataType.STRING, def.id()));
        item.editMeta(meta -> {
            meta.displayName(Weapons.line("[" + def.grade().displayName + "] " + def.name(), def.grade().color));
            meta.lore(List.of(
                    Weapons.line(def.weapon().displayName + " 권능", NamedTextColor.GRAY),
                    Weapons.line(def.desc(), NamedTextColor.WHITE),
                    Weapons.line(SkillGui.numbers(def), NamedTextColor.DARK_AQUA),
                    Weapons.line("우클릭하여 습득", NamedTextColor.YELLOW)));
        });
        return item;
    }

    @EventHandler
    public void onUseCard(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.getHand() != EquipmentSlot.HAND) return;
        var item = e.getItem();
        if (item == null || item.isEmpty()) return;
        var id = item.getPersistentDataContainer().get(cardKey, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        var p = e.getPlayer();
        var def = plugin.config().skillById().get(id);
        var profile = plugin.profiles().get(p);
        if (def == null || profile == null) return;
        if (!profile.skills().learn(id)) {
            p.sendMessage(plugin.config().message("skill-known"));
            return;
        }
        item.setAmount(item.getAmount() - 1);
        var learned = plugin.config().message("skill-learned", ph("skill", "[" + def.grade().displayName + "] " + def.name()));
        p.sendMessage(learned);
        plugin.hud().notice(p, learned, 4);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.8f);
    }

    // ── 시전 ──

    /** 다른 종류의 무기로 쓴 권능 가운데 가장 오래 남은 대기 */
    record Busy(WeaponType weapon, long ms) {}

    /** 권능은 한 종류의 무기로만 쓴다: 쓴 권능이 모두 돌아와야 다른 무기의 권능을 쓸 수 있다. 막는 것이 없으면 null */
    Busy busy(Player p, WeaponType weapon) {
        Busy most = null;
        for (var s : plugin.config().skillById().values()) {
            if (s.weapon() == weapon) continue;
            long ms = cooldowns.remainingMillis(cooldownKey(p, s));
            if (ms > (most == null ? 0 : most.ms())) most = new Busy(s.weapon(), ms);
        }
        return most;
    }

    private void cast(Player p, WeaponType weapon, SkillDef skill, PlayerProfile profile) {
        var cfg = plugin.config();
        var key = cooldownKey(p, skill);
        var busy = busy(p, weapon);
        if (busy != null) {
            plugin.hud().say(p, cfg.message("weapon-busy", ph("weapon", busy.weapon().displayName),
                    ph("time", String.format("%.1f", busy.ms() / 1000.0))));
            return;
        }
        if (!cooldowns.ready(key)) {
            plugin.hud().say(p, cfg.message("cooldown", ph("skill", skill.name()),
                    ph("time", String.format("%.1f", cooldowns.remainingMillis(key) / 1000.0))));
            return;
        }
        if (profile.mana() < skill.mana()) {
            plugin.hud().say(p, cfg.message("no-mana"));
            return;
        }
        if (skill.type() == RpgConfig.SkillType.BLINK && target(p, skill.range()) == null) {
            plugin.hud().say(p, cfg.message("skill-no-target"));
            return;
        }
        var link = ready(p, skill);
        last.put(p.getUniqueId(), new Used(skill.id(), System.currentTimeMillis()));
        profile.setMana(profile.mana() - skill.mana());
        if (skill.health() > 0) p.setHealth(Math.max(1, p.getHealth() * (1 - skill.health())));
        var bonus = plugin.weapons().bonus(p.getInventory().getItemInMainHand());
        cooldowns.start(key, (long) (skill.cooldownSec() * 1000 * (1 - bonus.cooldown())));
        if (skill.invulnSec() > 0) plugin.combat().grantInvuln(p, (long) (skill.invulnSec() * 1000));

        double skillMul = cfg.formula().skillMultiplier(profile)
                * (1 + bonus.skill());
        double base = plugin.weapons().damage(p) * plugin.combat().boost(p) * skillMul, damage = base * skill.power();
        if (link != null) finish(p, link, base);
        int color = cfg.weapons().get(weapon).color();
        switch (skill.type()) {
            case DASH -> dash(p, skill, damage, color);
            case SLAM -> slam(p, skill, damage);
            case FLURRY -> flurry(p, skill, damage);
            case VOLLEY -> volley(p, skill, damage);
            case RAIN -> rain(p, skill, damage);
            case HEAL -> heal(p, skill, skillMul);
            case LEAP -> leap(p, skill, damage);
            case GUARD -> guard(p, skill);
            case JUDGMENT -> judgment(p, skill, damage, color);
            case FISSURE -> fissure(p, skill, damage);
            case SWORDFALL -> swordfall(p, skill, damage);
            case BOLT -> bolt(p, skill, damage);
            case FIELD -> field(p, skill, damage);
            case COUNTER -> counter(p, skill, damage);
            case BARRIER -> barrier(p, skill, skillMul);
            case SUMMON -> summon(p, skill, damage);
            case BUFF -> buff(p, skill);
            case EXECUTE -> execute(p, skill, damage);
            case BARRAGE -> barrage(p, skill, damage, color);
            case VENOM -> venom(p, skill, damage);
            case BLINK -> blink(p, skill, damage);
            case BOOMERANG -> boomerang(p, skill, damage);
            case PULL -> pull(p, skill, damage);
            case CHAIN -> chain(p, skill, damage);
            case TRAP -> trap(p, skill, damage);
        }
    }

    // ── 스킬 기본 동작 (그림은 SkillFx) ──

    /** 그림이 닿는 순간에 맞춰 친다 */
    private void after(Player p, int ticks, Runnable strike) {
        if (ticks <= 0) strike.run();
        else p.getScheduler().runDelayed(plugin, t -> strike.run(), null, ticks);
    }

    private void dash(Player p, SkillDef s, double damage, int color) {
        if (s.range() < 0) retreat(p, s, color);
        else fx.cast(p, s, p.getLocation());
        var dir = p.getLocation().getDirection().setY(0).normalize();
        var from = p.getLocation().toVector();
        var to = from.clone().add(dir.clone().multiply(s.range() < 0 ? 4 : s.range())); // 뒤로 물러나는 권능은 앞을 베고 물러난다
        for (var target : enemiesNear(p, Math.abs(s.range()) + 2)) {
            if (distanceToSegment(target.getLocation().toVector(), from, to) < reach(target)) hit(p, target, damage);
        }
        p.setVelocity(dir.multiply(s.range() * 0.35).setY(0.2));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.2f);
    }

    /** 후퇴 사격의 그림: 앞을 베고 물러난다 */
    private void retreat(Player p, SkillDef s, int color) {
        var chest = Effects.inFront(p, 0.5, 1.3);
        plugin.effects().slash(chest, p.getYaw(), 0.8f, 2.6, color, 150, 6);
        plugin.sprites().play(chest.clone().setDirection(p.getLocation().getDirection().setY(0).normalize()), "dash-strike", Math.max(3.5, Math.abs(s.range())), 1, p);
        plugin.fxModels().play(s.type(), p.getLocation(), s.grade(), color);
        p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, p.getLocation().add(0, 1, 0), 6, 0.6, 0.3, 0.6);
    }

    private void slam(Player p, SkillDef s, double damage) {
        var at = p.getLocation();
        fx.cast(p, s, at);
        after(p, SkillFx.fall(s.id()), () -> strikeDown(p, s, at, damage));
    }

    /** at 둘레를 쳐서 밀어낸다 */
    private void strikeDown(Player p, SkillDef s, Location at, double damage) {
        fx.land(p, s, at);
        for (var target : enemiesNear(at, s.range())) {
            hit(p, target, damage);
            target.setVelocity(target.getLocation().toVector().subtract(at.toVector())
                    .setY(0).add(new Vector(0, 0, 1e-3)).normalize().multiply(0.6).setY(0.45));
        }
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
    }

    private void flurry(Player p, SkillDef s, double damage) {
        fx.cast(p, s, p.getLocation());
        for (int i = 1; i <= s.hits(); i++) {
            int n = i;
            p.getScheduler().runDelayed(plugin, t -> {
                var target = enemiesNear(p, s.range()).stream()
                        .filter(en -> inFront(p, en))
                        .min((a, b) -> Double.compare(a.getLocation().distanceSquared(p.getLocation()),
                                b.getLocation().distanceSquared(p.getLocation())))
                        .orElse(null);
                fx.beat(p, s, target != null ? middle(target) : p.getEyeLocation().add(p.getLocation().getDirection().multiply(3)).subtract(0, 1, 0), n);
                if (target != null) hit(p, target, damage);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.6f, 1.6f);
            }, null, 1L + (n - 1) * 3L);
        }
    }

    /** 부채꼴로 쏘는 화살·비수가 한 틱에 나아가는 거리 */
    private static final double SHOT_SPEED = 2.2;

    /** 부채꼴로 hits 발. 곧게 날아가 처음 닿은 적 하나를 맞힌다 */
    private void volley(Player p, SkillDef s, double damage) {
        fx.cast(p, s, p.getLocation());
        var from = p.getEyeLocation().subtract(0, 0.3, 0);
        int n = Math.max(1, s.hits());
        for (int i = 0; i < n; i++) {
            double x = n == 1 ? 0 : 2.0 * i / (n - 1) - 1; // 왼쪽 끝 -1, 가운데 0, 오른쪽 끝 1
            double spread = x * Math.abs(x) * Math.min(0.5, 0.04 * n); // 가운데일수록 촘촘해서 노린 적은 여러 발을 맞는다
            var dir = p.getLocation().getDirection().rotateAroundY(spread);
            missile(p, s, damage, from, dir, toWall(from, dir, s.range()));
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.9f);
    }

    /** 노린 적에게 날아드는 발수. 나머지는 그 둘레에 떨어진다 */
    private static int aimed(SkillDef s) { return (int) Math.round(Math.min(s.hits(), 3 + s.hits() * 0.25)); }

    /** 앞의 적에게 hits 발이 두 틱마다 하나씩 날아든다. 어디서 날아오는지는 권능마다 다르다 (어깨 위, 하늘) */
    private void rain(Player p, SkillDef s, double damage) {
        var center = aim(p);
        var foe = target(p, 14);
        fx.cast(p, s, center);
        var from = fx.muzzles(p, s, center);
        int[] n = {0};
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
        p.getScheduler().runAtFixedRate(plugin, task -> {
            int i = n[0]++;
            if (i >= s.hits() || p.isDead() || !center.getWorld().equals(p.getWorld())) {
                task.cancel();
                return;
            }
            var rnd = java.util.concurrent.ThreadLocalRandom.current();
            boolean sure = i * aimed(s) / s.hits() != (i + 1) * aimed(s) / s.hits(); // 노린 발을 고르게 섞는다
            double a = rnd.nextDouble(Math.PI * 2), r = rnd.nextDouble(2.2, Math.max(2.3, s.range()));
            var to = sure ? foe != null && !foe.isDead() && foe.getWorld().equals(center.getWorld()) ? middle(foe) : center.clone().add(0, 0.5, 0)
                    : Boss.ground(center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r));
            var way = to.toVector().subtract(from.get(i).toVector());
            missile(p, s, damage, from.get(i), way.clone().normalize(), way.length());
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 0.6f, 1.5f);
        }, null, SkillFx.READY, 2L);
    }

    /** 곧게 날아가 처음 닿은 적 하나를 맞히고 사라지는 한 발 */
    private void missile(Player p, SkillDef s, double damage, Location from, Vector dir, double length) {
        fly(p, from, dir, length, SHOT_SPEED, fx.shot(s, from, dir, length, (int) Math.ceil(length / SHOT_SPEED)), (foe, at) -> {
            fx.struck(s, at);
            if (foe != null) hit(p, foe, damage);
        });
    }

    /** 활 평타. 세게 당길수록 빠르고 멀리 간다 */
    void shoot(Player p, double damage, double force, boolean crit) {
        var from = p.getEyeLocation();
        var dir = from.getDirection();
        double speed = 1 + 1.2 * force, length = toWall(from, dir, 14 + 34 * force);
        fly(p, from, dir, length, speed, fx.dart(from, dir, length, (int) Math.ceil(length / speed), crit), (foe, at) -> {
            fx.dartHit(at, crit);
            if (foe != null) plugin.combat().skillDamage(p, foe, damage, crit);
        });
    }

    /** 그림 shot 과 함께 나아가다 처음 닿은 적이나 끝에서 멈춘다. 적이 없으면 end 는 null 을 받는다 */
    private void fly(Player p, Location from, Vector dir, double length, double speed, List<Shapes.Shape> shot, java.util.function.BiConsumer<LivingEntity, Location> end) {
        double[] tip = {0};
        Runnable gone = () -> shot.forEach(Shapes.Shape::remove);
        p.getScheduler().runAtFixedRate(plugin, task -> {
            var a = from.clone().add(dir.clone().multiply(tip[0]));
            double step = Math.min(speed, length - tip[0]);
            var foe = enemiesNear(a, speed + 2).stream().filter(e -> {
                var body = e.getBoundingBox().expand(0.3);
                return body.contains(a.toVector()) || step > 0 && body.rayTrace(a.toVector(), dir, step) != null;
            }).min(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(a))).orElse(null);
            tip[0] += speed;
            if (foe == null && tip[0] < length) return;
            task.cancel();
            gone.run();
            end.accept(foe, foe != null ? middle(foe) : from.clone().add(dir.clone().multiply(length)));
        }, gone, 1L, 1L);
    }

    /** 활의 권능을 to 로 쏘아 보내고, 닿으면 arrive 를 한다 */
    private void lob(Player p, SkillDef s, Location to, Runnable arrive) {
        var from = p.getEyeLocation().subtract(0, 0.3, 0);
        var way = to.toVector().subtract(from.toVector());
        double length = Math.max(0.5, way.length());
        int ticks = (int) Math.ceil(length / SHOT_SPEED);
        fx.shot(s, from, way.normalize(), length, ticks);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.7f);
        after(p, ticks, () -> { if (!p.isDead() && p.getWorld().equals(to.getWorld())) arrive.run(); });
    }

    /** 벽에 닿을 때까지의 거리 (길어도 range) */
    private static double toWall(Location from, Vector dir, double range) {
        var wall = from.getWorld().rayTraceBlocks(from, dir, range, org.bukkit.FluidCollisionMode.NEVER, true);
        return wall == null ? range : Math.max(0.5, wall.getHitPosition().distance(from.toVector()));
    }

    /** 자신과 range 안의 아군 */
    private static List<Player> allies(Player p, double range) {
        var allies = new java.util.ArrayList<Player>(List.of(p));
        for (var e : p.getNearbyEntities(range, range, range)) if (e instanceof Player ally) allies.add(ally);
        return allies;
    }

    private void heal(Player p, SkillDef s, double skillMul) {
        fx.cast(p, s, p.getLocation());
        for (var ally : allies(p, s.range())) {
            var max = ally.getAttribute(Attribute.MAX_HEALTH);
            if (max == null) continue;
            ally.setHealth(Math.min(max.getValue(), ally.getHealth() + s.power() * skillMul));
            fx.bless(ally, s, ally == p);
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.5f);
    }

    private void leap(Player p, SkillDef s, double damage) {
        fx.cast(p, s, p.getLocation());
        p.setVelocity(p.getLocation().getDirection().setY(0).normalize().multiply(0.6).setY(1.1));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1f, 0.8f);
        if (s.weapon() == WeaponType.BOW) { // 꼭대기에서 앞의 적에게 바람 덩어리를 쏜다
            after(p, 8, () -> {
                if (p.isDead()) return;
                var at = aim(p);
                lob(p, s, at, () -> strikeDown(p, s, at, damage));
            });
            return;
        }
        // 떠오른 뒤 땅에 닿으면 내려찍는다 (최대 3초)
        int[] ticks = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            ticks[0]++;
            if (ticks[0] > 5 && (p.isOnGround() || ticks[0] > 60)) {
                task.cancel();
                strikeDown(p, s, p.getLocation(), damage);
            } else if (ticks[0] > 8) {
                p.setVelocity(p.getVelocity().setY(Math.min(p.getVelocity().getY(), -0.8)));
            }
        }, null, 1L, 1L);
    }

    private void guard(Player p, SkillDef s) {
        long ms = (long) (s.durationSec() * 1000);
        fx.cast(p, s, p.getLocation());
        for (var ally : allies(p, s.range())) {
            plugin.combat().grantGuard(ally, s.power(), ms);
            ally.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, (int) (ms / 50), 0, false, false, true));
            fx.bless(ally, s, ally == p);
        }
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 0.8f);
    }

    /** 발밑에 심판의 마법진을 펼치고, 하늘의 빛줄기가 내리꽂히는 순간(이펙트 0.85초) 범위 안의 적을 친다 */
    private void judgment(Player p, SkillDef s, double damage, int color) {
        var center = p.getLocation();
        fx.cast(p, s, center);
        plugin.effects().ring(center, s.range(), color, 17);
        plugin.sprites().play(center, "rune-circle-ground", s.range() * 2.2, 4, null);
        plugin.sprites().play(center, "holy-cross-judgement", s.range() * 1.3, 1, null);
        plugin.fxModels().play(s.type(), center, s.grade(), color);
        p.getWorld().playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
        p.getScheduler().runDelayed(plugin, t -> {
            for (var target : enemiesNear(center, s.range())) {
                hit(p, target, damage);
                target.setVelocity(new Vector(0, 0.5, 0));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 2, false, true, true));
            }
            var w = center.getWorld();
            w.spawnParticle(Particle.END_ROD, center.clone().add(0, 6, 0), 40, 0.3, 1.5, 0.3, 0.05);
            w.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.2f);
        }, null, 17L);
    }

    /** 땅을 내리쳐 바라보는 쪽으로 불의 균열을 달리게 한다. 이펙트가 지나가는 순간 맞는다 (바르칸의 모델) */
    private void fissure(Player p, SkillDef s, double damage) {
        var start = Boss.ground(p.getLocation());
        start.setPitch(0);
        var dir = start.getDirection();
        double scale = s.range() / Boss.FISSURE_LENGTH, perTick = Boss.FISSURE_PER_TICK * scale;
        plugin.fxModels().play("jhfx_ember_fissure", start, (float) scale);
        start.getWorld().playSound(start, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.7f);
        start.getWorld().playSound(start, Sound.ITEM_FIRECHARGE_USE, 1f, 0.6f);
        var from = start.toVector();
        var done = new java.util.HashSet<java.util.UUID>();
        double[] front = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            front[0] = Math.min(s.range(), front[0] + perTick);
            var to = from.clone().add(dir.clone().multiply(front[0]));
            for (var target : enemiesNear(start, s.range() + 2)) {
                if (distanceToSegment(target.getLocation().toVector(), from, to) > reach(target) || !done.add(target.getUniqueId())) continue;
                hit(p, target, damage);
                target.setVelocity(new Vector(0, 0.45, 0));
                target.setFireTicks(Math.max(target.getFireTicks(), 60));
            }
            if (front[0] >= s.range()) task.cancel();
        }, null, 1L, 1L);
    }

    /** 앞쪽 가장 가까운 적의 발밑, 없으면 5칸 앞 바닥 */
    private static Location aim(Player p) {
        var target = enemiesNear(p, 14).stream().filter(e -> inFront(p, e))
                .min(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
        return Boss.ground(target != null ? target.getLocation() : Effects.inFront(p, 5, 0));
    }

    /** 조준한 곳이 이보다 가까워도 이만큼은 떨어진다 (큰 그림이 눈앞을 덮지 않게), 멀어도 이만큼까지 */
    private static final double SIGHT_MIN = 5, SIGHT_MAX = 16;

    /** 조준한 적의 발밑, 적이 없으면 조준한 땅 */
    private static Location sight(Player p) {
        var from = p.getEyeLocation();
        var dir = from.getDirection();
        var foes = enemiesNear(p, SIGHT_MAX + 4);
        var seen = p.getWorld().rayTrace(from, dir, SIGHT_MAX, org.bukkit.FluidCollisionMode.NEVER, true, 0.5, foes::contains);
        double far = SIGHT_MAX;
        if (seen != null) {
            var to = seen.getHitEntity() != null ? seen.getHitEntity().getLocation().toVector() : seen.getHitPosition().subtract(dir.clone().multiply(0.3));
            far = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
            if (far >= SIGHT_MIN && to.getY() < from.getY()) return Boss.ground(to.toLocation(p.getWorld()));
        }
        // 너무 가깝거나 하늘·천장을 보면 바라보는 쪽 땅에. 벽은 넘지 않는다
        var way = p.getLocation();
        way.setPitch(0);
        var ahead = way.getDirection();
        return Boss.ground(p.getLocation().add(ahead.clone().multiply(Math.max(0.5, toWall(from, ahead, Math.max(SIGHT_MIN, far) + 0.5) - 0.5))));
    }

    /** 바라보는 쪽으로 곧게 뻗는 참격·광선. 벽에 막히고, 길 위의 적을 모두 꿰뚫는다 */
    private void bolt(Player p, SkillDef s, double damage) {
        var from = p.getEyeLocation().subtract(0, 0.4, 0);
        var dir = from.getDirection();
        if (SkillFx.grounded(s.id())) dir.setY(0).normalize();
        double length = toWall(from, dir, s.range());
        if (s.throwModel() != null) {
            lance(p, s, damage, from, dir, length);
            return;
        }
        double speed = SkillFx.speed(s.id());
        fx.cast(p, s, p.getLocation());
        fx.shot(s, from, dir, length, (int) Math.ceil(length / speed));
        pierce(p, damage, from, dir, length, speed, null, tip -> {}, end -> fx.struck(s, end));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_THROW, 1f, 1.2f);
    }

    /** 곧게 나아가며 지나는 적을 한 번씩 꿰뚫는다. moved 는 틱마다 끝이 나아간 거리, gone 은 도중에 그만둘 때 */
    private void pierce(Player p, double damage, Location from, Vector dir, double length, double speed, Runnable gone,
                        java.util.function.DoubleConsumer moved, java.util.function.Consumer<Location> end) {
        var done = new java.util.HashSet<java.util.UUID>();
        double[] tip = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (p.isDead() || !from.getWorld().equals(p.getWorld())) {
                task.cancel();
                if (gone != null) gone.run();
                return;
            }
            double next = Math.min(length, tip[0] + speed);
            var a = from.clone().add(dir.clone().multiply(tip[0]));
            var b = from.clone().add(dir.clone().multiply(next));
            for (var target : enemiesNear(b, speed + 4)) {
                var body = target.getBoundingBox();
                if (distanceToSegment(body.getCenter(), a.toVector(), b.toVector()) > 0.9 + Math.max(body.getWidthX(), body.getHeight()) / 2 || !done.add(target.getUniqueId())) continue;
                hit(p, target, damage);
                target.setVelocity(dir.clone().setY(0).multiply(0.4).setY(0.25));
            }
            tip[0] = next;
            moved.accept(next);
            if (next < length) return;
            task.cancel();
            end.accept(b);
        }, gone, 1L, 1L);
    }

    /** 얼음 창이 한 틱에 나아가는 거리, 창 가운데에서 끝까지의 길이, 처음 나타나는 자리(눈앞을 가리지 않게 앞쪽) */
    private static final double LANCE_SPEED = 1.8, LANCE_HALF = 1.5, LANCE_START = 2.6;

    /** 입체 얼음 창이 곧게 날아가며 지나는 적을 꿰뚫고, 끝에서 부서진다 */
    private void lance(Player p, SkillDef s, double damage, Location from, Vector dir, double length) {
        var look = ItemStack.of(Material.STICK);
        look.setData(DataComponentTypes.ITEM_MODEL, Key.key(s.throwModel()));
        // 무기 그림의 날은 왼쪽 위를 본다. 날아가는 쪽으로 돌린다. 처음부터 돌려 둬야 눈앞에서 뒤집히지 않는다
        var turned = new org.bukkit.util.Transformation(new org.joml.Vector3f(),
                new org.joml.Quaternionf().rotationTo(new org.joml.Vector3f(-1, 1, 0).normalize(), dir.toVector3f()), new org.joml.Vector3f(1.1f), new org.joml.Quaternionf());
        var item = from.getWorld().spawn(from.clone().add(dir.clone().multiply(LANCE_START)).setRotation(0, 0), ItemDisplay.class, d -> {
            d.setItemStack(look);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTeleportDuration(1);
            d.setTransformation(turned);
        });
        from.getWorld().playSound(from, Sound.ITEM_TRIDENT_THROW, 1f, 1.4f);
        from.getWorld().playSound(from, Sound.BLOCK_GLASS_BREAK, 0.5f, 1.7f);
        pierce(p, damage, from, dir, length, LANCE_SPEED, item::remove, tip -> {
            if (tip > LANCE_START + LANCE_HALF) from.getWorld().spawnParticle(Particle.SNOWFLAKE, from.clone().add(dir.clone().multiply(tip - LANCE_HALF)), 6, 0.15, 0.15, 0.15, 0.01);
            if (tip < length) item.teleport(from.clone().add(dir.clone().multiply(Math.max(LANCE_START, tip - LANCE_HALF))).setRotation(0, 0));
        }, end -> {
            item.remove();
            from.getWorld().spawnParticle(Particle.BLOCK, end, 40, 0.35, 0.35, 0.35, 0.1, Material.PACKED_ICE.createBlockData());
            from.getWorld().spawnParticle(Particle.SNOWFLAKE, end, 25, 0.3, 0.3, 0.3, 0.12);
            from.getWorld().playSound(end, Sound.BLOCK_GLASS_BREAK, 1f, 0.9f);
        });
    }

    /** 장판이 한 번 치는 간격(틱) */
    static final int FIELD_PULSE = 8;

    /** 잠시 남아 여러 번 치는 장판. 활은 조준한 곳에, 스태프는 앞의 적 발밑에 펼치고, 다른 무기는 몸을 따라다닌다 */
    private void field(Player p, SkillDef s, double damage) {
        var fixed = s.weapon() == WeaponType.BOW ? sight(p) : s.weapon() == WeaponType.STAFF ? aim(p) : null;
        if (s.weapon() == WeaponType.BOW) lob(p, s, fixed, () -> field(p, s, damage, fixed));
        else field(p, s, damage, fixed);
    }

    private void field(Player p, SkillDef s, double damage, Location fixed) {
        int pulses = Math.max(1, s.hits());
        fx.cast(p, s, fixed != null ? fixed : p.getLocation());
        int[] n = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (n[0]++ >= pulses || p.isDead()) {
                task.cancel();
                return;
            }
            var c = fixed != null ? fixed : p.getLocation();
            fx.beat(p, s, c, n[0]);
            for (var target : enemiesNear(c, s.range())) {
                hit(p, target, damage);
            }
            c.getWorld().playSound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.7f, 1.5f);
        }, null, 1L, FIELD_PULSE);
    }

    /** 앞쪽 가장 가까운 적(없으면 5칸 앞)에게 거대한 검을 떨어뜨린다. 꽂히는 순간 범위 피해 */
    private void swordfall(Player p, SkillDef s, double damage) {
        var at = aim(p);
        at.setYaw(p.getYaw());
        at.setPitch(0);
        fx.cast(p, s, at);
        plugin.fxModels().play("jhfx_ember_sword", at, (float) (s.range() / 2.4));
        plugin.effects().ring(at, s.range(), 0xff6a2a, Boss.SWORD_HIT);
        at.getWorld().playSound(at, Sound.ITEM_TRIDENT_THUNDER, 0.6f, 1.6f);
        p.getScheduler().runDelayed(plugin, t -> {
            for (var e : enemiesNear(at, s.range())) {
                hit(p, e, damage);
                e.setVelocity(new Vector(0, 0.5, 0));
                e.setFireTicks(Math.max(e.getFireTicks(), 80));
            }
            var w = at.getWorld();
            w.spawnParticle(Particle.FLAME, at.clone().add(0, 0.5, 0), 60, s.range() / 2, 0.4, s.range() / 2, 0.06);
            w.playSound(at, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.5f);
            w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
        }, null, Boss.SWORD_HIT);
    }

    // ── 새 동작: 받아치기, 보호막, 소환, 강화, 처형, 포격, 독, 습격, 던지기, 끌어당기기, 연쇄, 덫 ──

    /** 앞쪽에서 벽에 가리지 않은 가장 가까운 적, 없으면 null */
    private static LivingEntity target(Player p, double range) {
        return enemiesNear(p, range).stream().filter(e -> inFront(p, e) && p.hasLineOfSight(e))
                .min(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
    }

    /** 끌려오거나 묶이지 않는 적: 보스와 던전 기믹의 물건 */
    private boolean heavy(LivingEntity e) {
        var def = plugin.dungeonConfig().mobs().get(String.valueOf(Mobs.idOf(e)));
        return def != null && (def.boss() != null || def.speed() == 0);
    }

    private static Location middle(LivingEntity e) { return e.getLocation().add(0, e.getHeight() / 2, 0); }

    /** duration 초 동안 자세를 잡는다. 그 사이 적에게 맞으면 피해를 막고 둘레를 크게 벤다 */
    private void counter(Player p, SkillDef s, double damage) {
        var stance = fx.cast(p, s, p.getLocation());
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1.5f);
        plugin.combat().grantCounter(p, (long) (s.durationSec() * 1000), () -> {
            plugin.combat().grantInvuln(p, 500);
            var c = p.getLocation();
            stance.forEach(Shapes.Shape::remove);
            fx.land(p, s, c);
            for (var e : enemiesNear(c, s.range())) {
                hit(p, e, damage);
                e.setVelocity(e.getLocation().toVector().subtract(c.toVector()).setY(0).multiply(0.15).setY(0.3));
            }
            c.getWorld().playSound(c, Sound.ITEM_SHIELD_BREAK, 1f, 0.8f);
            c.getWorld().playSound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.7f);
        });
    }

    /** 주변 아군에게 power(회복량처럼 권능 배율을 받는다)만큼 피해를 대신 받는 막을 씌운다 */
    private void barrier(Player p, SkillDef s, double skillMul) {
        fx.cast(p, s, p.getLocation());
        for (var ally : allies(p, s.range())) {
            plugin.combat().grantShield(ally, s.power() * skillMul, (long) (s.durationSec() * 1000));
            fx.bless(ally, s, ally == p);
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
    }

    /** 불러낸 것이 duration 초 동안 가까운 적을 hits 번 친다 */
    private void summon(Player p, SkillDef s, double damage) {
        int total = Math.max(1, s.hits()), every = Math.max(2, (int) (s.durationSec() * 20 / total));
        var world = p.getWorld();
        fx.cast(p, s, p.getLocation());
        world.playSound(p.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.7f, 1.7f);
        int[] n = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (++n[0] > total || p.isDead() || !world.equals(p.getWorld())) {
                task.cancel();
                return;
            }
            var target = enemiesNear(p, s.range()).stream().filter(p::hasLineOfSight)
                    .min(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
            if (target == null) return;
            var at = middle(target);
            fx.beat(p, s, at, n[0]);
            hit(p, target, damage);
            at.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.6f, 1.7f);
        }, null, every, every);
    }

    /** duration 초 동안 평타와 권능 피해가 power 비율만큼 늘어난다. range 가 1 보다 크면 그 안의 아군도 */
    private void buff(Player p, SkillDef s) {
        fx.cast(p, s, p.getLocation());
        for (var ally : s.range() > 1 ? allies(p, s.range()) : List.of(p)) {
            plugin.combat().grantBoost(ally, s.power(), (long) (s.durationSec() * 1000));
            fx.bless(ally, s, ally == p);
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.7f, 1.3f);
    }

    /** 앞을 크게 내려친다. 적의 남은 체력이 적을수록 아프다 (최대 두 배) */
    private void execute(Player p, SkillDef s, double damage) {
        fx.cast(p, s, p.getLocation());
        after(p, SkillFx.fall(s.id()), () -> {
            fx.land(p, s, p.getLocation());
            for (var e : enemiesNear(p, s.range())) {
                if (!inFront(p, e)) continue;
                var max = e.getAttribute(Attribute.MAX_HEALTH);
                hit(p, e, damage * (2 - e.getHealth() / (max == null ? e.getHealth() : max.getValue())));
            }
            p.getWorld().playSound(p.getLocation(), Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.8f);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
        });
    }

    /** 포격 한 발이 닿는 반지름 */
    private static final double BLAST = 2.4;

    /** 앞의 적 둘레 range 안에 hits 번 떨어뜨린다. 두 번에 한 번은 적을 노린다 */
    private void barrage(Player p, SkillDef s, double damage, int color) {
        var center = aim(p);
        boolean swords = s.weapon() == WeaponType.GREATSWORD;
        int fall = swords ? Boss.SWORD_HIT : 8;
        fx.cast(p, s, center);
        if (swords) plugin.effects().ring(center, s.range(), color, 12);
        else { // 하늘로 쏘아 올린 빛이 갈라져 쏟아진다
            fx.shot(s, p.getEyeLocation(), new Vector(0, 1, 0).add(SkillFx.ahead(p.getLocation()).multiply(0.35)).normalize(), 13, 6);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.7f);
        }
        int[] n = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (n[0]++ >= s.hits() || p.isDead()) {
                task.cancel();
                return;
            }
            var rnd = java.util.concurrent.ThreadLocalRandom.current();
            var foes = n[0] % 2 == 1 ? enemiesNear(center, s.range()) : List.<LivingEntity>of();
            double a = rnd.nextDouble(Math.PI * 2), r = s.range() * Math.sqrt(rnd.nextDouble());
            var at = foes.isEmpty() ? Boss.ground(center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r)) : Boss.ground(foes.get(rnd.nextInt(foes.size())).getLocation());
            at.setYaw(rnd.nextFloat(360));
            at.setPitch(0);
            if (swords) plugin.fxModels().play("jhfx_ember_sword", at, (float) (BLAST / 2.4));
            else fx.beat(p, s, at, n[0]);
            p.getScheduler().runDelayed(plugin, t -> {
                if (swords) {
                    plugin.effects().ring(at, BLAST, color, 5);
                    at.getWorld().spawnParticle(Particle.FLAME, at.clone().add(0, 0.4, 0), 14, BLAST / 3, 0.2, BLAST / 3, 0.04);
                } else fx.land(p, s, at);
                for (var e : enemiesNear(at, BLAST)) hit(p, e, damage);
                at.getWorld().playSound(at, swords ? Sound.ENTITY_GENERIC_EXPLODE : Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 0.7f, 1.2f);
            }, null, fall);
        }, null, swords ? 1L : 7L, 4L);
    }

    /** 한 번 치고 독을 묻힌다. 독은 반 초마다 같은 피해를 준다 (모두 hits 번). 활은 앞의 적과 그 둘레, 다른 무기는 바로 앞 */
    private void venom(Player p, SkillDef s, double damage) {
        List<LivingEntity> foes;
        int delay = 1;
        if (s.weapon() == WeaponType.BOW) {
            var first = target(p, s.range());
            foes = first == null ? List.of() : enemiesNear(first.getLocation(), 2.5);
            var from = p.getEyeLocation().subtract(0, 0.3, 0);
            var dir = first == null ? from.getDirection() : middle(first).toVector().subtract(from.toVector());
            double length = first == null ? toWall(from, dir, s.range()) : Math.max(0.5, dir.length());
            delay = (int) Math.ceil(length / SHOT_SPEED);
            fx.shot(s, from, dir.normalize(), length, delay);
            var end = from.clone().add(dir.multiply(length));
            after(p, delay, () -> fx.struck(s, end));
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.7f);
        } else {
            foes = enemiesNear(p, s.range()).stream().filter(e -> inFront(p, e)).toList();
            fx.cast(p, s, p.getLocation());
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
        }
        for (var e : foes) {
            int[] n = {0};
            // 때린 사람이 나가도 멈추고, 맞은 적이 사라져도 멈춘다
            e.getScheduler().runAtFixedRate(plugin, task -> {
                if (n[0]++ >= s.hits() || e.isDead() || !p.isOnline() || !p.getWorld().equals(e.getWorld())) {
                    task.cancel();
                    return;
                }
                var moving = e.getVelocity();
                hit(p, e, damage);
                if (n[0] > 1) e.setVelocity(moving); // 독에는 밀려나지 않는다
                fx.beat(p, s, middle(e), n[0]);
            }, null, delay, 10L);
        }
    }

    /** 앞의 적 등 뒤로 옮겨 가 벤다. 설 자리가 없으면 제자리에서 벤다 */
    private void blink(Player p, SkillDef s, double damage) {
        var foe = target(p, s.range());
        if (foe == null) return;
        var from = p.getLocation();
        var look = foe.getLocation().getDirection().setY(0);
        if (look.lengthSquared() < 1e-6) look = foe.getLocation().toVector().subtract(from.toVector()).setY(0).add(new Vector(0, 0, 1e-3));
        look.normalize();
        double gap = 1.1 + foe.getWidth() / 2;
        for (int turn : new int[]{180, 120, -120, 60, -60, 0}) {
            var spot = foe.getLocation().add(look.clone().rotateAroundY(Math.toRadians(turn)).multiply(gap));
            if (!standable(p, spot)) continue;
            spot.setDirection(middle(foe).toVector().subtract(spot.clone().add(0, p.getEyeHeight(), 0).toVector()));
            p.teleport(spot);
            break;
        }
        fx.backstab(from, p.getLocation(), foe);
        hit(p, foe, damage);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.6f);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.7f);
    }

    /** 벽 너머가 아니고, 몸이 들어가고, 발밑에 땅이 있는 자리 */
    private static boolean standable(Player p, Location at) {
        var b = at.getBlock();
        if (!b.isPassable() || !b.getRelative(0, 1, 0).isPassable() || b.isLiquid()) return false;
        var below = b.getRelative(0, -1, 0);
        if (below.isPassable() && below.getRelative(0, -1, 0).isPassable()) return false;
        var eye = p.getEyeLocation();
        var way = at.clone().add(0, 1, 0).toVector().subtract(eye.toVector());
        return way.lengthSquared() < 0.01 || p.getWorld().rayTraceBlocks(eye, way.clone().normalize(), way.length(), org.bukkit.FluidCollisionMode.NEVER, true) == null;
    }

    /** 든 무기를 던진다. 나갈 때와 돌아올 때 길 위의 적을 한 번씩 친다. 벽에 닿으면 바로 돌아온다 */
    private void boomerang(Player p, SkillDef s, double damage) {
        fx.cast(p, s, p.getLocation());
        var eye = p.getEyeLocation().subtract(0, 0.4, 0);
        var dir = eye.getDirection();
        double far = Math.max(1, toWall(eye, dir, s.range()) - 0.5);
        var item = eye.getWorld().spawn(eye.clone().setRotation(0, 0), ItemDisplay.class, d -> {
            d.setItemStack(p.getInventory().getItemInMainHand().asOne());
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTeleportDuration(1);
        });
        var done = new java.util.HashSet<java.util.UUID>();
        double[] went = {0};
        boolean[] back = {false};
        int[] t = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            var here = item.getLocation();
            if (++t[0] > 80 || p.isDead() || !here.getWorld().equals(p.getWorld())) {
                task.cancel();
                item.remove();
                return;
            }
            var home = p.getEyeLocation().subtract(0, 0.4, 0);
            Vector step;
            if (!back[0]) {
                step = dir.clone().multiply(Math.min(1, far - went[0] + 0.01));
                went[0] += 1;
                if (went[0] >= far) {
                    back[0] = true;
                    done.clear();
                }
            } else {
                step = home.toVector().subtract(here.toVector());
                if (step.length() < 1.3) {
                    task.cancel();
                    item.remove();
                    p.playSound(p.getLocation(), Sound.ITEM_TRIDENT_RETURN, 0.8f, 1.2f);
                    return;
                }
                step.normalize().multiply(1.2);
            }
            var next = here.clone().add(step);
            for (var e : enemiesNear(here, 6)) {
                var body = e.getBoundingBox();
                if (distanceToSegment(body.getCenter(), here.toVector(), next.toVector()) > 0.9 + Math.max(body.getWidthX(), body.getHeight()) / 2 || !done.add(e.getUniqueId())) continue;
                hit(p, e, damage);
            }
            item.setInterpolationDelay(0);
            item.setInterpolationDuration(1);
            item.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf().rotateY(t[0] * 0.9f).rotateX((float) Math.PI / 2),
                    new org.joml.Vector3f(1.5f), new org.joml.Quaternionf()));
            item.teleport(next);
            if (t[0] % 3 != 0) return;
            fx.beat(p, s, next, t[0] / 3);
            next.getWorld().playSound(next, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.5f, 1.3f);
        }, item::remove, 1L, 1L);
    }

    /** 앞의 적 둘레의 몬스터를 1초 동안 한곳으로 끌어모은 뒤 터뜨린다. 보스는 끌려오지 않는다 */
    private void pull(Player p, SkillDef s, double damage) {
        var c = aim(p);
        fx.cast(p, s, c);
        c.getWorld().playSound(c, Sound.BLOCK_PORTAL_TRIGGER, 0.5f, 1.8f);
        int[] t = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (p.isDead()) {
                task.cancel();
                return;
            }
            var foes = enemiesNear(c, s.range());
            if (++t[0] < 10) {
                for (var e : foes) {
                    if (heavy(e)) continue;
                    var way = c.toVector().subtract(e.getLocation().toVector()).setY(0);
                    e.setVelocity(way.multiply(Math.min(0.35, 0.9 / Math.max(1, way.length()))).setY(0.05));
                }
                return;
            }
            task.cancel();
            for (var e : foes) hit(p, e, damage);
            fx.land(p, s, c);
            c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.1f);
        }, null, 1L, 2L);
    }

    /** 앞의 적에게서 시작해 가까운 적으로 hits 번 옮겨 붙는 번개. 옮길 적이 없으면 같은 적을 절반의 피해로 다시 친다 */
    private void chain(Player p, SkillDef s, double damage) {
        var first = target(p, s.range());
        var from = new Location[]{p.getEyeLocation().subtract(0, 0.4, 0)};
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_THUNDER, 0.6f, 1.7f);
        if (first == null) {
            fx.bolt(s, from[0], from[0].clone().add(from[0].getDirection().multiply(s.range() * 0.6)), false);
            return;
        }
        var done = new java.util.HashSet<java.util.UUID>();
        var now = new LivingEntity[]{first};
        int[] n = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            var e = now[0];
            if (e == null || n[0]++ >= s.hits() || !e.getWorld().equals(p.getWorld())) {
                task.cancel();
                return;
            }
            var at = middle(e);
            fx.bolt(s, from[0], at, true);
            hit(p, e, done.add(e.getUniqueId()) ? damage : damage * 0.5);
            at.getWorld().playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.8f);
            from[0] = at;
            now[0] = enemiesNear(at, 6).stream().filter(o -> !done.contains(o.getUniqueId()))
                    .min(java.util.Comparator.comparingDouble(o -> o.getLocation().distanceSquared(at))).orElse(e.isDead() ? null : e);
        }, null, 1L, 3L);
    }

    /** 앞의 적 발밑(없으면 5칸 앞)에 덫을 놓는다. 준비가 끝난 뒤 적이 밟으면 range 안을 치고 묶는다 */
    private void trap(Player p, SkillDef s, double damage) {
        var at = aim(p);
        lob(p, s, at, () -> set(p, s, damage, at));
    }

    private void set(Player p, SkillDef s, double damage, Location at) {
        int life = (int) (s.durationSec() * 20);
        var open = fx.cast(p, s, at);
        Runnable close = () -> open.forEach(Shapes.Shape::remove);
        at.getWorld().playSound(at, Sound.BLOCK_TRIPWIRE_ATTACH, 1f, 0.8f);
        int[] t = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            t[0] += 2;
            boolean over = t[0] > life || p.isDead() || !at.getWorld().equals(p.getWorld());
            if (!over && (t[0] < 12 || enemiesNear(at, 1.6).isEmpty())) return;
            task.cancel();
            close.run();
            if (over) return;
            fx.land(p, s, at);
            for (var e : enemiesNear(at, s.range())) {
                hit(p, e, damage);
                if (!heavy(e)) e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 6, false, true, true));
            }
            at.getWorld().playSound(at, Sound.BLOCK_TRIAL_SPAWNER_SPAWN_ITEM_BEGIN, 1f, 0.7f);
            at.getWorld().playSound(at, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1f, 0.9f);
        }, close, 1L, 2L);
    }

    // ── 공통 ──

    private void hit(Player source, LivingEntity target, double damage) {
        plugin.combat().skillDamage(source, target, damage);
    }

    /** PvE 기준: 플레이어, 갑옷 거치대, 죽은 엔티티는 대상에서 뺀다. */
    static List<LivingEntity> enemiesNear(Player p, double r) {
        return enemiesNear(p.getLocation(), r);
    }

    static List<LivingEntity> enemiesNear(org.bukkit.Location at, double r) {
        return at.getWorld().getNearbyEntities(at, r, r, r).stream()
                .filter(e -> e instanceof LivingEntity && !(e instanceof Player) && !(e instanceof ArmorStand) && !(e instanceof org.bukkit.entity.Mannequin)
                        && !e.isDead())
                .map(e -> (LivingEntity) e)
                .toList();
    }

    private static boolean inFront(Player p, Entity e) {
        var to = e.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
        return to.lengthSquared() < 1e-6 || to.normalize().dot(p.getLocation().getDirection().setY(0).normalize()) > 0.3;
    }

    /** 돌진·균열이 닿는 거리. 거대한 보스는 몸 가운데가 멀어도 몸 가장자리에 닿으면 맞는다 */
    private static double reach(LivingEntity target) {
        return Math.max(1.8, 1.5 + target.getWidth() / 2);
    }

    private static double distanceToSegment(Vector point, Vector a, Vector b) {
        var ab = b.clone().subtract(a);
        double len2 = ab.lengthSquared();
        if (len2 == 0) return point.distance(a);
        double t = Math.max(0, Math.min(1, point.clone().subtract(a).dot(ab) / len2));
        return point.distance(a.clone().add(ab.multiply(t)));
    }
}
