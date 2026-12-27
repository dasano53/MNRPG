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
        if (skill.type() == RpgConfig.SkillType.BLINK && target(p, skill.range()) == null) {
            p.sendActionBar(cfg.message("skill-no-target"));
            return;
        }
        profile.setMana(profile.mana() - skill.mana());
        if (skill.health() > 0) p.setHealth(Math.max(1, p.getHealth() * (1 - skill.health())));
        var bonus = plugin.weapons().bonus(p.getInventory().getItemInMainHand());
        cooldowns.start(key, (long) (skill.cooldownSec() * 1000 * (1 - bonus.cooldown())));
        if (skill.invulnSec() > 0) plugin.combat().grantInvuln(p, (long) (skill.invulnSec() * 1000));

        double skillMul = cfg.formula().skillMultiplier(profile)
                * (1 + bonus.skill());
        double damage = plugin.weapons().damage(p) * plugin.combat().boost(p) * skill.power() * skillMul;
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
            case COUNTER -> counter(p, skill, damage, color);
            case BARRIER -> barrier(p, skill, skillMul);
            case SUMMON -> summon(p, skill, damage, color);
            case BUFF -> buff(p, skill, color);
            case EXECUTE -> execute(p, skill, damage, color);
            case BARRAGE -> barrage(p, skill, damage, color);
            case VENOM -> venom(p, skill, damage);
            case BLINK -> blink(p, skill, damage, color);
            case BOOMERANG -> boomerang(p, skill, damage, color);
            case PULL -> pull(p, skill, damage, color);
            case CHAIN -> chain(p, skill, damage);
            case TRAP -> trap(p, skill, damage, color);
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
        var to = from.clone().add(dir.clone().multiply(s.range() < 0 ? 4 : s.range())); // 뒤로 물러나는 권능은 앞을 베고 물러난다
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
            double x = n == 1 ? 0 : 2.0 * i / (n - 1) - 1; // 왼쪽 끝 -1, 가운데 0, 오른쪽 끝 1
            double spread = x * Math.abs(x) * Math.min(0.5, 0.04 * n); // 가운데일수록 촘촘해서 노린 적은 여러 발을 맞는다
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
        if (s.throwModel() != null) {
            lance(p, s, damage, dir, to.distance(from));
            return;
        }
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

    /** 얼음 창이 한 틱에 나아가는 거리, 창 가운데에서 끝까지의 길이, 처음 나타나는 자리(눈앞을 가리지 않게 앞쪽) */
    private static final double LANCE_SPEED = 1.8, LANCE_HALF = 1.5, LANCE_START = 2.6;

    /** 입체 얼음 창이 곧게 날아가며 지나는 적을 꿰뚫고, 끝에서 부서진다 */
    private void lance(Player p, SkillDef s, double damage, Vector dir, double length) {
        var from = p.getEyeLocation().subtract(0, 0.4, 0);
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
        var done = new java.util.HashSet<java.util.UUID>();
        double[] tip = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (p.isDead() || !from.getWorld().equals(p.getWorld())) {
                task.cancel();
                item.remove();
                return;
            }
            double next = Math.min(length, tip[0] + LANCE_SPEED);
            var a = from.clone().add(dir.clone().multiply(tip[0]));
            var b = from.clone().add(dir.clone().multiply(next));
            for (var target : enemiesNear(b, LANCE_SPEED + 4)) {
                var body = target.getBoundingBox();
                if (distanceToSegment(body.getCenter(), a.toVector(), b.toVector()) > 0.9 + Math.max(body.getWidthX(), body.getHeight()) / 2 || !done.add(target.getUniqueId())) continue;
                hit(p, target, damage);
                target.setVelocity(dir.clone().setY(0).multiply(0.4).setY(0.25));
            }
            if (next > LANCE_START + LANCE_HALF) from.getWorld().spawnParticle(Particle.SNOWFLAKE, b.clone().subtract(dir.clone().multiply(LANCE_HALF)), 6, 0.15, 0.15, 0.15, 0.01);
            tip[0] = next;
            if (next < length) {
                item.teleport(from.clone().add(dir.clone().multiply(Math.max(LANCE_START, next - LANCE_HALF))).setRotation(0, 0));
                return;
            }
            task.cancel();
            item.remove();
            from.getWorld().spawnParticle(Particle.BLOCK, b, 40, 0.35, 0.35, 0.35, 0.1, Material.PACKED_ICE.createBlockData());
            from.getWorld().spawnParticle(Particle.SNOWFLAKE, b, 25, 0.3, 0.3, 0.3, 0.12);
            from.getWorld().playSound(b, Sound.BLOCK_GLASS_BREAK, 1f, 0.9f);
        }, item::remove, 1L, 1L);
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
    private void counter(Player p, SkillDef s, double damage, int color) {
        plugin.effects().ring(p.getLocation(), 1.6, color, 8);
        plugin.sprites().play(p.getLocation().add(0, 1, 0), "bubble-shield", 2.2, 2, null);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1.5f);
        plugin.combat().grantCounter(p, (long) (s.durationSec() * 1000), () -> {
            plugin.combat().grantInvuln(p, 500);
            var c = p.getLocation();
            plugin.effects().slash(c.clone().add(0, 1.1, 0), p.getYaw(), 0f, s.range(), color, 340, 6);
            plugin.sprites().play(Effects.inFront(p, 1.6, 1.2), s.sprite() == null ? "crimson-x-slash" : s.sprite(), 3.4, 2, null);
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
        var allies = new java.util.ArrayList<Player>(List.of(p));
        for (var e : p.getNearbyEntities(s.range(), s.range(), s.range())) if (e instanceof Player ally) allies.add(ally);
        for (var ally : allies) {
            plugin.combat().grantShield(ally, s.power() * skillMul, (long) (s.durationSec() * 1000));
            plugin.effects().ring(ally.getLocation(), 1.6, 0xffe9a0, 8);
            sprite(ally.getLocation(), s, "elemental-orb-guard", 2.6, 60, null);
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
    }

    /** 몸 둘레를 도는 것 셋이 duration 초 동안 가까운 적을 hits 번 친다 */
    private void summon(Player p, SkillDef s, double damage, int color) {
        int total = Math.max(1, s.hits()), every = Math.max(2, (int) (s.durationSec() * 20 / total)), end = every * total;
        var look = s.weapon() == WeaponType.STAFF ? ItemStack.of(Material.NETHER_STAR) : plugin.weapons().icon(s.weapon());
        var blades = new ItemDisplay[3];
        for (int i = 0; i < blades.length; i++) blades[i] = display(p.getLocation().add(0, 1.4, 0), look, 0.7f, color);
        Runnable clear = () -> { for (var b : blades) b.remove(); };
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.7f, 1.7f);
        int[] t = {0};
        int[] away = {-1, 0}; // 적에게 날아가 있는 것, 돌아올 때
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (++t[0] > end || p.isDead() || !blades[0].getWorld().equals(p.getWorld())) {
                task.cancel();
                clear.run();
                return;
            }
            if (t[0] >= away[1]) away[0] = -1;
            if (t[0] % every == 0) {
                var target = enemiesNear(p, s.range()).stream().filter(p::hasLineOfSight)
                        .min(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
                if (target != null) {
                    away[0] = t[0] / every % blades.length;
                    away[1] = t[0] + 4;
                    var at = middle(target);
                    blades[away[0]].teleport(at);
                    plugin.sprites().play(at, s.sprite() == null ? "double-slash" : s.sprite(), 2, 2, null);
                    hit(p, target, damage);
                    at.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.6f, 1.7f);
                }
            }
            if (t[0] % 2 != 0) return;
            for (int i = 0; i < blades.length; i++) {
                if (i == away[0]) continue;
                double a = t[0] * 0.16 + i * Math.PI * 2 / blades.length;
                blades[i].teleport(p.getLocation().add(Math.cos(a) * 1.5, 1.4 + Math.sin(a * 2) * 0.15, Math.sin(a) * 1.5));
            }
        }, clear, 1L, 1L);
    }

    /** 이펙트용 아이템 하나 (저장되지 않는다). 옮기면 2틱에 걸쳐 따라간다 */
    private static ItemDisplay display(Location at, ItemStack look, float size, int color) {
        var spot = at.clone();
        spot.setYaw(0);
        spot.setPitch(0);
        return at.getWorld().spawn(spot, ItemDisplay.class, d -> {
            d.setItemStack(look);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setGlowing(true);
            d.setGlowColorOverride(org.bukkit.Color.fromRGB(color & 0xFFFFFF));
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf(), new org.joml.Vector3f(size), new org.joml.Quaternionf()));
        });
    }

    /** duration 초 동안 평타와 권능 피해가 power 비율만큼 늘어난다. range 가 1 보다 크면 그 안의 아군도 */
    private void buff(Player p, SkillDef s, int color) {
        var allies = new java.util.ArrayList<Player>(List.of(p));
        if (s.range() > 1) for (var e : p.getNearbyEntities(s.range(), s.range(), s.range())) if (e instanceof Player ally) allies.add(ally);
        for (var ally : allies) {
            plugin.combat().grantBoost(ally, s.power(), (long) (s.durationSec() * 1000));
            plugin.effects().ring(ally.getLocation(), 2, color, 8);
            sprite(ally.getLocation(), s, "enchant-item-glow", 2.2, 40, null);
            ally.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, ally.getLocation().add(0, 1.8, 0), 4, 0.4, 0.3, 0.4);
        }
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.7f, 1.3f);
    }

    /** 앞을 크게 내려친다. 적의 남은 체력이 적을수록 아프다 (최대 두 배) */
    private void execute(Player p, SkillDef s, double damage, int color) {
        plugin.effects().slash(Effects.inFront(p, 0.8, 1.6), p.getYaw(), (float) (Math.PI / 2), s.range() * 0.8, color, 200, 6);
        sprite(Effects.inFront(p, 0.4, 1.3), s, "flame-searing-slash", s.range() * 1.3, 30, p);
        for (var e : enemiesNear(p, s.range())) {
            if (!inFront(p, e)) continue;
            var max = e.getAttribute(Attribute.MAX_HEALTH);
            hit(p, e, damage * (2 - e.getHealth() / (max == null ? e.getHealth() : max.getValue())));
        }
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.8f);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
    }

    /** 포격 한 발이 닿는 반지름 */
    private static final double BLAST = 2.4;

    /** 앞의 적 둘레 range 안에 hits 번 떨어뜨린다. 두 번에 한 번은 적을 노린다 */
    private void barrage(Player p, SkillDef s, double damage, int color) {
        var center = aim(p);
        boolean swords = s.weapon() == WeaponType.GREATSWORD;
        int fall = swords ? Boss.SWORD_HIT : 8;
        plugin.effects().ring(center, s.range(), color, 12);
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
            else arrows(at, fall, color);
            p.getScheduler().runDelayed(plugin, t -> {
                plugin.effects().ring(at, BLAST, color, 5);
                for (var e : enemiesNear(at, BLAST)) hit(p, e, damage);
                at.getWorld().spawnParticle(swords ? Particle.FLAME : Particle.END_ROD, at.clone().add(0, 0.4, 0), 14, BLAST / 3, 0.2, BLAST / 3, 0.04);
                at.getWorld().playSound(at, swords ? Sound.ENTITY_GENERIC_EXPLODE : Sound.ENTITY_ARROW_HIT, 0.6f, 1.2f);
            }, null, fall);
        }, null, 1L, 4L);
    }

    /** 하늘에서 떨어지는 빛나는 화살 셋 (그림만) */
    private void arrows(Location at, int fall, int color) {
        for (int i = 0; i < 3; i++) {
            double a = i * Math.PI * 2 / 3;
            var arrow = display(at.clone().add(Math.cos(a) * 0.9, 9 + i, Math.sin(a) * 0.9), ItemStack.of(Material.SPECTRAL_ARROW), 1.6f, color);
            arrow.setBillboard(Display.Billboard.VERTICAL);
            // 아이템 그림의 화살촉은 오른쪽 위를 본다. 아래로 돌린다
            arrow.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.Quaternionf().rotateZ((float) Math.toRadians(-135)),
                    new org.joml.Vector3f(1.6f), new org.joml.Quaternionf()));
            arrow.setTeleportDuration(fall - 1);
            arrow.getScheduler().runDelayed(plugin, t -> arrow.teleport(arrow.getLocation().subtract(0, 8.6, 0)), null, 1L);
            arrow.getScheduler().runDelayed(plugin, t -> arrow.remove(), null, fall + 4L);
        }
    }

    /** 한 번 치고 독을 묻힌다. 독은 반 초마다 같은 피해를 준다 (모두 hits 번). 활은 앞의 적과 그 둘레, 다른 무기는 바로 앞 */
    private void venom(Player p, SkillDef s, double damage) {
        List<LivingEntity> foes;
        if (s.weapon() == WeaponType.BOW) {
            var first = target(p, s.range());
            foes = first == null ? List.of() : enemiesNear(first.getLocation(), 2.5);
            var from = p.getEyeLocation();
            if (first != null) from.setDirection(middle(first).toVector().subtract(from.toVector()));
            sprite(from.clone().add(from.getDirection().multiply(0.6)), s, "arrow-shot", first == null ? s.range() : Math.max(3, from.distance(middle(first))), 20, p);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ARROW_SHOOT, 1f, 0.7f);
        } else {
            foes = enemiesNear(p, s.range()).stream().filter(e -> inFront(p, e)).toList();
            sprite(Effects.inFront(p, 1.5, 0), s, "crimson-x-slash", 3, 25, null);
            plugin.effects().slash(Effects.inFront(p, 0.5, 1.2), p.getYaw(), 0.6f, s.range() * 0.8, 0x7be04a, 160, 5);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
        }
        var dust = new Particle.DustOptions(org.bukkit.Color.fromRGB(0x7be04a), 1.3f);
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
                e.getWorld().spawnParticle(Particle.DUST, middle(e), 10, 0.3, e.getHeight() / 4, 0.3, 0, dust);
            }, null, 1L, 10L);
        }
    }

    /** 앞의 적 등 뒤로 옮겨 가 벤다. 설 자리가 없으면 제자리에서 벤다 */
    private void blink(Player p, SkillDef s, double damage, int color) {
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
            plugin.sprites().play(from.clone().add(0, 1, 0), "void-orb", 1.8, 5, null);
            p.teleport(spot);
            break;
        }
        plugin.effects().slash(middle(foe), p.getYaw(), 0.7f, 2.2, color, 160, 5);
        sprite(middle(foe).subtract(0, 1.2, 0), s, "crimson-x-slash", 3, 20, null);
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
    private void boomerang(Player p, SkillDef s, double damage, int color) {
        var eye = p.getEyeLocation().subtract(0, 0.4, 0);
        var dir = eye.getDirection();
        var wall = p.getWorld().rayTraceBlocks(eye, dir, s.range(), org.bukkit.FluidCollisionMode.NEVER, true);
        double far = wall == null ? s.range() : Math.max(1, wall.getHitPosition().distance(eye.toVector()) - 0.5);
        var item = display(eye, p.getInventory().getItemInMainHand().asOne(), 1.5f, color);
        item.setTeleportDuration(1);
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
            if (t[0] % 3 == 0) next.getWorld().playSound(next, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.5f, 1.3f);
        }, item::remove, 1L, 1L);
    }

    /** 앞의 적 둘레의 몬스터를 1초 동안 한곳으로 끌어모은 뒤 터뜨린다. 보스는 끌려오지 않는다 */
    private void pull(Player p, SkillDef s, double damage, int color) {
        var c = aim(p);
        sprite(c, s, "zephyr-cyclone-spin-ground", s.range() * 1.3, 24, null);
        plugin.effects().ring(c, s.range(), color, 8);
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
            plugin.effects().ring(c, s.range(), color, 6);
            plugin.fxModels().play(RpgConfig.SkillType.SLAM, c, s.grade(), color);
            c.getWorld().spawnParticle(Particle.EXPLOSION, c.clone().add(0, 0.6, 0), 3, 0.8, 0.3, 0.8);
            c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.1f);
        }, null, 1L, 2L);
    }

    /** 앞의 적에게서 시작해 가까운 적으로 hits 번 옮겨 붙는 번개. 옮길 적이 없으면 같은 적을 절반의 피해로 다시 친다 */
    private void chain(Player p, SkillDef s, double damage) {
        var first = target(p, s.range());
        var from = new Location[]{p.getEyeLocation().subtract(0, 0.4, 0)};
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_THUNDER, 0.6f, 1.7f);
        if (first == null) {
            spark(from[0], from[0].clone().add(from[0].getDirection().multiply(s.range() * 0.6)));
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
            spark(from[0], at);
            sprite(at.clone().subtract(0, 1.2, 0), s, "sword-lightning-slash", 2.6, 14, null);
            hit(p, e, done.add(e.getUniqueId()) ? damage : damage * 0.5);
            at.getWorld().playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.8f);
            from[0] = at;
            now[0] = enemiesNear(at, 6).stream().filter(o -> !done.contains(o.getUniqueId()))
                    .min(java.util.Comparator.comparingDouble(o -> o.getLocation().distanceSquared(at))).orElse(e.isDead() ? null : e);
        }, null, 1L, 3L);
    }

    /** 두 점을 잇는 삐뚤삐뚤한 번개 */
    private static void spark(Location a, Location b) {
        var way = b.toVector().subtract(a.toVector());
        int n = Math.max(2, (int) (way.length() * 4));
        var rnd = java.util.concurrent.ThreadLocalRandom.current();
        for (int i = 0; i <= n; i++) {
            var at = a.clone().add(way.clone().multiply((double) i / n)).add(rnd.nextDouble(-0.15, 0.15), rnd.nextDouble(-0.15, 0.15), rnd.nextDouble(-0.15, 0.15));
            at.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 2, 0, 0, 0, 0);
        }
    }

    /** 앞의 적 발밑(없으면 5칸 앞)에 덫을 놓는다. 준비가 끝난 뒤 적이 밟으면 range 안을 치고 묶는다 */
    private void trap(Player p, SkillDef s, double damage, int color) {
        var at = aim(p);
        int life = (int) (s.durationSec() * 20);
        at.getWorld().playSound(at, Sound.BLOCK_TRIPWIRE_ATTACH, 1f, 0.8f);
        int[] t = {0};
        p.getScheduler().runAtFixedRate(plugin, task -> {
            if (t[0] % 40 == 0) sprite(at, s, "rune-trap", 2.6, 40, null);
            t[0] += 2;
            if (t[0] > life || p.isDead() || !at.getWorld().equals(p.getWorld())) {
                task.cancel();
                return;
            }
            if (t[0] < 12 || enemiesNear(at, 1.6).isEmpty()) return;
            task.cancel();
            plugin.sprites().play(at, "spike-trap", s.range() * 1.4, 2, null);
            plugin.effects().ring(at, s.range(), color, 6);
            plugin.fxModels().play(RpgConfig.SkillType.SLAM, at, s.grade(), color);
            for (var e : enemiesNear(at, s.range())) {
                hit(p, e, damage);
                if (!heavy(e)) e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 6, false, true, true));
            }
            at.getWorld().playSound(at, Sound.BLOCK_TRIAL_SPAWNER_SPAWN_ITEM_BEGIN, 1f, 0.7f);
            at.getWorld().playSound(at, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1f, 0.9f);
        }, null, 1L, 2L);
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
