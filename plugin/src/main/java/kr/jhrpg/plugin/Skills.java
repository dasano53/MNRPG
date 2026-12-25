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
    public final Cooldowns cooldowns = new Cooldowns(System::currentTimeMillis);

    public Skills(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.cardKey = new NamespacedKey(plugin, "skill_card");
    }

    public static String cooldownKey(Player p, SkillDef s) {
        return p.getUniqueId() + ":" + s.id();
    }

    public static final String[] KEY_LABELS = {"F", "⇧F", "Q", "⇧Q"};

    // ── 입력 ──

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (plugin.weapons().held(e.getPlayer()) == null) return;
        e.setCancelled(true);
        castSlot(e.getPlayer(), e.getPlayer().isSneaking() ? 1 : 0);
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
        var weapon = plugin.weapons().held(p);
        var profile = plugin.profiles().get(p);
        if (weapon == null || profile == null) return;
        if (shieldLocked(p, weapon)) {
            p.sendActionBar(plugin.config().message("skill-shield-locked"));
            return;
        }
        var id = profile.skills().slot(weapon, slot);
        var skill = id == null ? null : plugin.config().skillById().get(id);
        if (skill == null || skill.weapon() != weapon) {
            p.sendActionBar(plugin.config().message("skill-empty-slot", ph("key", KEY_LABELS[slot])));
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
                    Weapons.line(String.format("재사용 %.0f초 · 마나 %.0f", def.cooldownSec(), def.mana()), NamedTextColor.DARK_AQUA),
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

    private void cast(Player p, WeaponType weapon, SkillDef skill, PlayerProfile profile) {
        var cfg = plugin.config();
        var key = cooldownKey(p, skill);
        if (!cooldowns.ready(key)) {
            p.sendActionBar(cfg.message("cooldown", ph("skill", skill.name()),
                    ph("time", String.format("%.1f", cooldowns.remainingMillis(key) / 1000.0))));
            return;
        }
        if (profile.mana() < skill.mana()) {
            p.sendActionBar(cfg.message("no-mana"));
            return;
        }
        profile.setMana(profile.mana() - skill.mana());
        var bonus = plugin.weapons().bonus(p.getInventory().getItemInMainHand());
        cooldowns.start(key, (long) (skill.cooldownSec() * 1000 * (1 - bonus.cooldown())));
        if (skill.invulnSec() > 0) plugin.combat().grantInvuln(p, (long) (skill.invulnSec() * 1000));

        double skillMul = cfg.formula().skillMultiplier(profile)
                * (1 + bonus.skill());
        double damage = plugin.weapons().damage(p) * skill.power() * skillMul;
        int color = cfg.weapons().get(weapon).color();
        switch (skill.type()) {
            case DASH -> dash(p, skill, damage, color);
            case SLAM -> slam(p, skill, damage, color);
            case FLURRY -> flurry(p, skill, damage, color);
            case VOLLEY -> volley(p, skill, damage, color);
            case HEAL -> heal(p, skill, skillMul);
            case LEAP -> leap(p, skill, damage, color);
            case GUARD -> guard(p, skill);
            case JUDGMENT -> judgment(p, skill, damage, color);
            case FISSURE -> fissure(p, skill, damage);
            case SWORDFALL -> swordfall(p, skill, damage);
            case BOLT -> bolt(p, skill, damage);
            case FIELD -> field(p, skill, damage, color);
        }
        if (skill.type() != RpgConfig.SkillType.LEAP) plugin.fxModels().play(skill.type(), p.getLocation(), skill.grade(), color);
    }

    // ── 스킬 기본 동작 ──

    /** 설정에 sprite 가 있으면 그것을, 없으면 기본 그림을 재생한다. 가운데가 기준인 그림(FACING)은 허리 높이로 올린다. */
    private void sprite(Location at, SkillDef s, String fallback, double width, int ticks, Player viewer) {
        var id = s.sprite() != null ? s.sprite() : fallback;
        var sheet = id == null ? null : plugin.sprites().sheet(id);
        if (sheet == null) return;
        var spot = sheet.mode() == Sprites.Mode.FACING && s.sprite() != null ? at.clone().add(0, 1.2, 0) : at;
        plugin.sprites().play(spot, id, width, Math.max(1, (int) Math.ceil(sheet.frames() / (double) ticks)), viewer);
    }

    private void dash(Player p, SkillDef s, double damage, int color) {
        var fx = plugin.effects();
        var chest = Effects.inFront(p, 0.5, 1.3);
        fx.slash(chest, p.getYaw(), 0.8f, 2.6, color, 150, 6);
        if (Math.abs(s.range()) >= 7) { // 긴 돌진은 도착 지점에도 한 번 더
            var end = chest.clone().add(p.getLocation().getDirection().setY(0).normalize().multiply(s.range()));
            fx.slash(end, p.getYaw(), -0.8f, 2.2, color, 120, 6);
        }
        var flat = p.getLocation().getDirection().setY(0).normalize();
        plugin.sprites().play(chest.clone().setDirection(flat), "dash-strike", Math.max(3.5, Math.abs(s.range())), 1, p);
        var dir = p.getLocation().getDirection().setY(0).normalize();
        var from = p.getLocation().toVector();
        var to = from.clone().add(dir.clone().multiply(s.range()));
        for (var target : enemiesNear(p, Math.abs(s.range()) + 2)) {
            if (distanceToSegment(target.getLocation().toVector(), from, to) < reach(target)) hit(p, target, damage);
        }
        p.setVelocity(dir.multiply(s.range() * 0.35).setY(0.2));
        p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, p.getLocation().add(0, 1, 0), 6, 0.6, 0.3, 0.6);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.2f);
    }

    private void slam(Player p, SkillDef s, double damage, int color) {
        plugin.effects().ring(p.getLocation(), s.range(), color, 6);
        sprite(p.getLocation(), s, "sword-whirlwind-ground", s.range() * 2.2, 40, null);
        plugin.effects().slash(Effects.inFront(p, 0.6, 1.4), p.getYaw(), (float) (Math.PI / 2), Math.max(2, s.range() * 0.6), color, 160, 6);
        for (var target : enemiesNear(p, s.range())) {
            hit(p, target, damage);
            target.setVelocity(target.getLocation().toVector().subtract(p.getLocation().toVector())
                    .setY(0).normalize().multiply(0.6).setY(0.45));
        }
        p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation(), 3, s.range() / 2, 0.2, s.range() / 2);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
    }

    private void flurry(Player p, SkillDef s, double damage, int color) {
        for (int i = 0; i < s.hits(); i++) {
            p.getScheduler().runDelayed(plugin, t -> {
                var target = enemiesNear(p, s.range()).stream()
                        .filter(en -> inFront(p, en))
                        .min((a, b) -> Double.compare(a.getLocation().distanceSquared(p.getLocation()),
                                b.getLocation().distanceSquared(p.getLocation())))
                        .orElse(null);
                var rnd = java.util.concurrent.ThreadLocalRandom.current();
                var at = target != null ? target.getLocation().add(0, target.getHeight() / 2, 0)
                        : p.getEyeLocation().add(p.getLocation().getDirection().multiply(1.5));
                float roll = (float) rnd.nextDouble(0.5, 1.4) * (rnd.nextBoolean() ? 1 : -1);
                plugin.effects().slash(at, p.getYaw(), roll, 1.4, color, 140, 3);
                plugin.sprites().play(at, "double-slash", 1.8, 1, null);
                if (target != null) {
                    hit(p, target, damage);
                    target.setNoDamageTicks(0); // 다단히트가 무적 시간에 막히지 않게
                }
                p.getWorld().spawnParticle(Particle.CRIT, p.getEyeLocation().add(p.getLocation().getDirection()), 8, 0.3, 0.3, 0.3);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.6f, 1.6f);
            }, null, 1L + i * 3L);
        }
    }

    private void volley(Player p, SkillDef s, double damage, int color) {
        plugin.effects().slash(p.getEyeLocation().add(p.getLocation().getDirection()), p.getYaw(), 0f, 1.6, color, 60, 3);
        int n = Math.max(1, s.hits());
        for (int i = 0; i < n; i++) {
            double spread = (i - (n - 1) / 2.0) * 0.08;
            var dir = p.getLocation().getDirection().rotateAroundY(spread);
            var arrow = p.launchProjectile(Arrow.class, dir.multiply(2.2));
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            plugin.combat().tagSkillArrow(arrow, damage);
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.9f);
    }

    private void heal(Player p, SkillDef s, double skillMul) {
        plugin.effects().ring(p.getLocation(), s.range(), 0x7dff9a, 8);
        double amount = s.power() * skillMul;
        for (var e : p.getNearbyEntities(s.range(), s.range(), s.range())) {
            if (e instanceof Player ally) healOne(ally, amount);
        }
        healOne(p, amount);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.5f);
    }

    private void leap(Player p, SkillDef s, double damage, int color) {
        p.setVelocity(p.getLocation().getDirection().setY(0).normalize().multiply(0.6).setY(1.1));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1f, 0.8f);
        // 떠오른 뒤 땅에 닿으면 내려찍는다 (최대 3초)
        int[] ticks = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            ticks[0]++;
            if (ticks[0] > 5 && (p.isOnGround() || ticks[0] > 60)) {
                task.cancel();
                slam(p, s, damage, color);
                plugin.sprites().play(p.getLocation(), "sword-blade-storm", s.range() * 1.6, 1, null);
                plugin.fxModels().play(RpgConfig.SkillType.LEAP, p.getLocation(), s.grade(), color);
            } else if (ticks[0] > 8) {
                p.setVelocity(p.getVelocity().setY(Math.min(p.getVelocity().getY(), -0.8)));
            }
        }, null, 1L, 1L);
    }

    private void guard(Player p, SkillDef s) {
        long ms = (long) (s.durationSec() * 1000);
        for (var e : p.getNearbyEntities(s.range(), s.range(), s.range())) {
            if (e instanceof Player ally) guardOne(ally, s, ms);
        }
        guardOne(p, s, ms);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 0.8f);
    }

    /** 발밑에 심판의 마법진을 펼치고, 하늘의 빛줄기가 내리꽂히는 순간(이펙트 0.85초) 범위 안의 적을 친다 */
    private void judgment(Player p, SkillDef s, double damage, int color) {
        var center = p.getLocation();
        plugin.effects().ring(center, s.range(), color, 17);
        plugin.sprites().play(center, "rune-circle-ground", s.range() * 2.2, 4, null);
        plugin.sprites().play(center, "holy-cross-judgement", s.range() * 1.3, 1, null);
        p.getWorld().playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
        p.getScheduler().runDelayed(plugin, t -> {
            for (var target : enemiesNear(center, s.range())) {
                hit(p, target, damage);
                target.setVelocity(new Vector(0, 0.5, 0));
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 2, false, true, true));
            }
            var w = center.getWorld();
            w.spawnParticle(Particle.END_ROD, center.clone().add(0, 1.5, 0), 40, 0.3, 1.5, 0.3, 0.05);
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

    /** 바라보는 쪽으로 곧게 뻗는 참격·광선. 벽에 막히고, 길 위의 적을 모두 꿰뚫는다 */
    private void bolt(Player p, SkillDef s, double damage) {
        var eye = p.getEyeLocation();
        var dir = eye.getDirection();
        var wall = p.getWorld().rayTraceBlocks(eye, dir, s.range(), org.bukkit.FluidCollisionMode.NEVER, true);
        var from = eye.toVector();
        var to = wall != null ? wall.getHitPosition() : from.clone().add(dir.clone().multiply(s.range()));
        sprite(eye.clone().subtract(0, 0.4, 0).add(dir.clone().multiply(0.6)), s, "sword-energy-wave", s.range(), 30, p);
        for (var target : enemiesNear(p, s.range() + 2)) {
            var body = target.getBoundingBox();
            if (distanceToSegment(body.getCenter(), from, to) > 0.9 + Math.max(body.getWidthX(), body.getHeight()) / 2) continue;
            hit(p, target, damage);
            target.setVelocity(dir.clone().setY(0).multiply(0.4).setY(0.25));
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_THROW, 1f, 1.2f);
    }

    /** 장판이 한 번 치는 간격(틱) */
    private static final int FIELD_PULSE = 8;

    /** 잠시 남아 여러 번 치는 장판. 활·스태프는 앞의 적 발밑에 펼치고, 다른 무기는 몸을 따라다닌다 */
    private void field(Player p, SkillDef s, double damage, int color) {
        var fixed = s.weapon() == WeaponType.BOW || s.weapon() == WeaponType.STAFF ? aim(p) : null;
        int pulses = Math.max(1, s.hits());
        sprite(fixed != null ? fixed : p.getLocation(), s, "zephyr-cyclone-spin-ground", s.range() * 2.2, pulses * FIELD_PULSE, null);
        int[] n = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (n[0]++ >= pulses || p.isDead()) {
                task.cancel();
                return;
            }
            var c = fixed != null ? fixed : p.getLocation();
            if (fixed == null) plugin.effects().slash(c.clone().add(0, 1, 0), p.getYaw() + n[0] * 90, 0f, s.range() * 0.8, color, 170, 6);
            plugin.effects().ring(c, s.range(), color, 6);
            for (var target : enemiesNear(c, s.range())) {
                hit(p, target, damage);
                target.setNoDamageTicks(0);
            }
            c.getWorld().playSound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.7f, 1.5f);
        }, null, 1L, FIELD_PULSE);
    }

    /** 앞쪽 가장 가까운 적(없으면 5칸 앞)에게 거대한 검을 떨어뜨린다. 꽂히는 순간 범위 피해 */
    private void swordfall(Player p, SkillDef s, double damage) {
        var at = aim(p);
        at.setYaw(p.getYaw());
        at.setPitch(0);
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

    private void guardOne(Player target, SkillDef s, long ms) {
        plugin.effects().ring(target.getLocation(), 1.6, 0xffd36a, 6);
        sprite(s.sprite() == null ? target.getLocation().add(0, 1, 0) : target.getLocation(), s, "bubble-shield", 2.4, 60, null);
        plugin.combat().grantGuard(target, s.power(), ms);
        target.getWorld().spawnParticle(Particle.ENCHANT, target.getLocation().add(0, 1, 0), 30, 0.5, 0.8, 0.5);
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, (int) (ms / 50), 0, false, false, true));
    }

    private void healOne(Player target, double amount) {
        var max = target.getAttribute(Attribute.MAX_HEALTH);
        if (max == null) return;
        plugin.sprites().play(target.getLocation(), "healing-bloom", 1.4, 1, null);
        target.setHealth(Math.min(max.getValue(), target.getHealth() + amount));
        target.getWorld().spawnParticle(Particle.HEART, target.getLocation().add(0, 2, 0), 4, 0.4, 0.3, 0.4);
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
