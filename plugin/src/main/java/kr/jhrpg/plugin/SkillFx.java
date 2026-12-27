package kr.jhrpg.plugin;

import kr.jhrpg.plugin.RpgConfig.SkillDef;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 권능마다의 연출. 판정은 Skills 가 하고, 여기는 그림만 띄운다.
 * 무기마다 색이 하나씩 정해져 있고, 권능마다 쓰는 도형이 다르다: 새 권능을 넣을 때 다른 권능의 조합을 그대로 쓰지 않는다.
 *   cast  쓰는 순간            beat  여러 번 치는 권능의 한 번 (장판, 연타, 소환수의 공격, 포격 한 발)
 *   land  내려앉거나 터지는 순간   shot  날아가는 권능의 그림
 */
final class SkillFx {
    // 어두움, 중간, 밝음
    private static final int[] GOLD = {0x9a6a1c, 0xffcf55, 0xfffbe0}, HOLY = {0x4f86d6, 0xb8e2ff, 0xffffff}, LIGHT = {0xffe08a, 0xfff3c4, 0xffffff}, STEEL = {0x2f3a4a, 0x8fa3b8, 0xf0f6ff},
            EMBER = {0x5a1208, 0xff5a1f, 0xffd070}, BLOOD = {0x2a0408, 0xb8101e, 0xff6a5a}, IRON = {0x4a4452, 0xa79fb4, 0xffb27a},
            SHADE = {0x120820, 0x7a2bd0, 0xdca8ff}, NIGHT = {0x07040e, 0x2a1548, 0xa56bff}, VENOM = {0x1d4a12, 0x6fd63a, 0xe4ff9a},
            TIDE = {0x0c5563, 0x26cfc2, 0xd6fff4}, THUNDER = {0x2f55d8, 0x7fc4ff, 0xffffff}, COMET = {0x14509a, 0x52d8ff, 0xffffff},
            RAGE = {0x2b0a08, 0xc8261a, 0xffa35a}, EARTH = {0x33241a, 0x86643f, 0xdcbc8a}, MAGMA = {0x24140c, 0xd8501a, 0xffd25a},
            WIND = {0x2f7a3a, 0x8fe06a, 0xf4ffd0}, STAR = {0x6a56d0, 0xffdf6e, 0xffffff}, WOOD = {0x3a2a18, 0xa8793c, 0xd8f07a},
            VIOLET = {0x37249a, 0x9068ff, 0xeadfff}, ICE = {0x3f7fc0, 0xa4e0ff, 0xffffff}, FIRE = {0xa81c08, 0xff8a1e, 0xfff0a0}, LIFE = {0x2f8a4e, 0x86f2a0, 0xfffbd0}, VOID = {0x0a0618, 0x8a3cff, 0xf0c8ff};

    private static final Vector UP = new Vector(0, 1, 0), SOUTH = new Vector(0, 0, 1);

    private final JhRpgPlugin plugin;
    private final Shapes shapes;

    SkillFx(JhRpgPlugin plugin) {
        this.plugin = plugin;
        this.shapes = new Shapes(plugin);
    }

    // ── 줄임말 ──

    private Shapes.Shape of(String id, Location at, int[] colors) { return shapes.of(id, at, colors); }
    private static ThreadLocalRandom rnd() { return ThreadLocalRandom.current(); }
    /** 수평으로 바라보는 쪽 */
    static Vector ahead(Location at) {
        double yaw = Math.toRadians(at.getYaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }
    private static Vector around(double deg) { return new Vector(Math.sin(Math.toRadians(deg)), 0, Math.cos(Math.toRadians(deg))); }
    private static Vector right(Vector d) { return new Vector(-d.getZ(), 0, d.getX()); }
    private static Location up(Location at, double y) { return at.clone().add(0, y, 0); }
    private static Location by(Location at, Vector d, double far, double y) { return at.clone().add(d.clone().multiply(far)).add(0, y, 0); }
    private static Vector mul(Vector d, double k) { return d.clone().multiply(k); }

    /** 초승달 검기 하나. roll 0 수평, 90 수직, 180 반대로 */
    private Shapes.Shape slash(Location at, Vector d, double roll, double radius, int[] c, int life) {
        return of("arc", at, c).rot(Shapes.tilt(d, roll)).size(radius * 1.7).grow(radius * 2.1).life(life);
    }

    /** 길쭉한 그림을 dir 쪽으로 십자로 겹쳐 어디서 봐도 보이게 한다 */
    private List<Shapes.Shape> cross(String id, Location at, Vector dir, double w, double h, double pivot, int[] c, int life) {
        var out = new ArrayList<Shapes.Shape>();
        for (int roll : new int[]{0, 90}) out.add(of(id, at, c).rot(Shapes.tilt(dir, roll)).size(w, h).pivot(pivot).life(life));
        return out;
    }

    private void ring(Location ground, double radius, int[] c, int life, int delay) {
        of("ring", up(ground, 0.12), c).rot(Shapes.flat(SOUTH)).size(radius * 2).life(life).delay(delay).show();
    }

    /** 가운데에서 바깥으로 뻗는 가시들. lift: 땅에서 들린 각도 */
    private void spikes(String id, Location c0, int n, double r, double lift, double w, double h, int[] c, int life, int delay) {
        for (int i = 0; i < n; i++) {
            var d = around(360.0 * i / n + rnd().nextDouble(-8, 8));
            var dir = mul(d, Math.cos(Math.toRadians(lift))).add(new Vector(0, Math.sin(Math.toRadians(lift)), 0));
            double k = rnd().nextDouble(0.8, 1.2);
            for (var s : cross(id, by(c0, d, r, 0), dir, w, h * k, -0.5, c, life)) s.delay(delay + i % 2).show();
        }
    }

    private void puff(Location at, double size, int[] c, int life) { of("puff", at, c).billboard().size(size).grow(size * 1.3).life(life).show(); }

    /** 하늘에서 at 으로 내리꽂히는 그림 */
    private void drop(String id, Location at, double w, double h, double from, int ticks, int life, int[] c, Vector face, int delay) {
        of(id, up(at, from), c).rot(Shapes.stand(face)).size(w, h).go(new Vector(0, -from, 0), ticks).life(life).delay(delay).show();
        of(id, up(at, from), c).rot(Shapes.stand(right(face))).size(w, h).go(new Vector(0, -from, 0), ticks).life(life).delay(delay).show();
    }

    private void dust(Location at, int[] c, int n, double spread) {
        at.getWorld().spawnParticle(Particle.DUST, at, n, spread, spread, spread, 0, new Particle.DustOptions(Color.fromRGB(c[1]), 1.3f));
    }

    private void sound(Location at, Sound s, double vol, double pitch) { at.getWorld().playSound(at, s, (float) vol, (float) pitch); }

    // ── 언제 맞는가 ──

    /** 떨어지는 그림이 땅에 닿을 때까지의 틱. 피해도 그때 준다 */
    static int fall(String id) {
        return switch (id) {
            case "shield_bash" -> 3;
            case "titan_fall", "executioner" -> 5;
            case "beheading" -> 3;
            case "meteor" -> 10;
            default -> 0;
        };
    }

    /** 한 틱에 날아가는 칸 */
    static double speed(String id) {
        return switch (id) {
            case "piercing_ray" -> 6;
            case "piercing_shot" -> 3;
            case "sword_wave" -> 1.3;
            case "ember_wave" -> 1;
            case "earth_split" -> 0.9;
            default -> 1.8;
        };
    }

    // ── 쓰는 순간 ──

    /** at: 앞의 적 발밑에 펼치는 권능은 그 자리, 나머지는 시전자 발밑. 일이 벌어지면 먼저 치워야 할 그림(자세, 덫)을 돌려준다 */
    List<Shapes.Shape> cast(Player p, SkillDef s, Location at) {
        var stay = new ArrayList<Shapes.Shape>();
        var c = p.getLocation();
        var d = ahead(c);
        double r = s.range();
        switch (s.id()) {
            // 검과 방패: 금빛과 흰빛, 방패와 큰 검
            case "shield_charge" -> {
                of("shield", c, GOLD).rot(Shapes.stand(SOUTH)).size(1.2).grow(2).over(3).life(11).wear(p, new Vector(0, 0.7, 1.6)).show();
                for (int i = -1; i <= 1; i += 2) for (double y : new double[]{0.5, 1.7})
                    of("streak", by(c, right(d), 0.9 * i, y), HOLY).rot(Shapes.tilt(d, 90)).size(0.5, r * 0.8).pivot(-0.5).go(mul(d, r * 0.4), 6).life(9).show();
                of("burst", by(c, d, r + 0.6, 1.2), GOLD).rot(Shapes.stand(d)).size(3.4).life(8).delay(6).show();
            }
            case "rally" -> {
                of("banner", up(c, -1), GOLD).rot(Shapes.stand(d)).size(3.6).pivot(-0.5).go(new Vector(0, 1, 0), 4).life(34).show();
                for (int i = 0; i < 3; i++) ring(c, r * (0.45 + 0.27 * i), i == 1 ? HOLY : GOLD, 12, 4 + i * 5);
            }
            case "shield_bash" -> {
                of("shield", by(c, d, 0.4, 5), GOLD).rot(Shapes.flat(d)).size(r * 1.7).go(new Vector(0, -4.8, 0), 3).life(16).show();
            }
            case "sword_wave" -> of("claw", by(c, d, 1.2, 1.3), HOLY).rot(Shapes.stand(d)).size(1.6).life(5).show();
            case "bulwark" -> {
                for (int i = 0; i < 6; i++)
                    of("shield", by(c, around(60 * i), 2.3, -1.5), i % 2 == 0 ? GOLD : STEEL).rot(Shapes.stand(around(60 * i))).size(1.6, 1.9).go(new Vector(0, 2.1, 0), 4).life(30).delay(i).show();
                ring(c, 3, GOLD, 10, 3);
            }
            case "sanctuary" -> of("holy", c, GOLD).rot(Shapes.flat(SOUTH)).size(r * 2.1).spin(1.6).follow(p, new Vector(0, 0.12, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
            case "counter_stance" -> {
                int t = (int) (s.durationSec() * 20);
                stay.add(of("shield", c, HOLY).rot(Shapes.stand(SOUTH)).size(1.6).life(t).wear(p, new Vector(0, 0.75, 1.2)).show());
                of("ring", up(c, 0.12), HOLY).rot(Shapes.flat(d)).size(3).life(8).show();
            }
            case "heaven_swords" -> {
                int t = (int) (s.durationSec() * 20);
                for (int i = -2; i <= 2; i++) {
                    var lean = new Vector(Math.sin(Math.toRadians(24 * i)), Math.cos(Math.toRadians(24 * i)), 0);
                    // 칼끝이 부챗살로 바깥 위를 보게 등 뒤에 세운다
                    of("sword", c, i % 2 == 0 ? GOLD : HOLY).rot(Shapes.face(mul(lean, -1).toVector3f(), new org.joml.Vector3f(0, 0, 1))).size(0.4).grow(2.2 - 0.2 * Math.abs(i)).over(8).life(t)
                            .wear(p, new Vector(1.35 * lean.getX(), 1 + 1.35 * lean.getY(), -0.9)).show();
                }
                of("holy", up(c, 0.12), GOLD).rot(Shapes.flat(d)).size(4.4).spin(3).life(18).show();
            }
            // 대검: 잿불
            case "blazing_rush" -> {
                for (int i = 0; i <= 5; i++) for (int k = -1; k <= 1; k += 2)
                    of("flame", by(by(c, d, r * i / 5, 0), right(d), 0.6 * k, 0), FIRE).rot(Shapes.stand(d)).size(1.1, 1.9).grow(0.2, 0.5).pivot(-0.5).life(16).delay(i).show();
                of("comet", c, EMBER).rot(Shapes.tilt(SOUTH, 0)).size(3.4, 4.4).life(9).wear(p, new Vector(0, 1, -0.4)).show();
                of("comet", c, EMBER).rot(Shapes.tilt(SOUTH, 90)).size(3.4, 4.4).life(9).wear(p, new Vector(0, 1, -0.4)).show();
            }
            case "iron_will" -> {
                for (int i = 0; i < 6; i++) {
                    var a = around(60 * i);
                    for (double y : new double[]{0.6, 1.5}) of("hex", by(c, a, 2.6, y), IRON).rot(Shapes.stand(a)).size(1.3).go(mul(a, -1.6), 5).life(16).show();
                    of("link", c, IRON).rot(Shapes.face(new org.joml.Vector3f(1, 0, 0), new org.joml.Vector3f(0, 0, 1))).size(1.1).orbit(p, 1.1, 0.8, 60 * i, 5).life(50).delay(6).show();
                }
            }
            case "ember_wave" -> slash(by(c, d, 0.6, 1.2), d, 200, 2, IRON, 6).show();
            case "ember_dive" -> { puff(up(c, 0.4), 3, IRON, 10); spikes("flame", c, 6, 0.6, 70, 0.9, 1.8, FIRE, 10, 0); }
            case "inferno_wheel" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("wheel", c, FIRE).rot(Shapes.flat(SOUTH)).size(r * 2).spin(-26).follow(p, new Vector(0, 1, 0)).life(t).show();
                for (int i = 0; i < 4; i++) of("flame", c, EMBER).rot(Shapes.stand(SOUTH)).size(1.5, 2.2).orbit(p, r * 0.85, 0.9, 90 * i, 13).life(t).show();
            }
            case "blood_oath" -> {
                of("heart", up(c, 2.9), BLOOD).billboard().rot(Shapes.face(new org.joml.Vector3f(0, 1, 0), new org.joml.Vector3f(0, 0, 1))).size(0.4).grow(1.9).over(5).life(28).show();
                for (int i = 0; i < 8; i++) of("drop", by(c, around(45 * i), 1.1, 0.1), BLOOD).billboard().size(0.45).go(new Vector(0, rnd().nextDouble(1.8, 3), 0), 14).life(16).delay(i).show();
                of("splash", c, BLOOD).billboard().size(2.4).pivot(-0.45).life(10).show();
            }
            case "executioner" -> {
                // 큰 검이 머리 위에서 앞으로 내려온다 (손잡이가 축)
                var hand = by(c, d, 0.3, 1.2);
                var side = right(d).toVector3f();
                of("sword", hand, EMBER).rot(Shapes.face(mul(d, 0.45).add(new Vector(0, -1, 0)).toVector3f(), side)).rotTo(Shapes.face(mul(d, -1).add(new Vector(0, 0.22, 0)).toVector3f(), side))
                        .size(r * 1.35).pivot(0.45).over(4).life(14).show();
                slash(by(c, d, 0.4, 1.4), d, 90, r, EMBER, 9).delay(3).show();
            }
            // 단검: 그림자
            case "shadow_step" -> {
                puff(up(c, 1), 2.2, NIGHT, 9);
                of("knife", by(c, d, r * 0.5, 1.1), SHADE).rot(Shapes.tilt(d, 0)).size(1.4, r).life(7).show();
                puff(by(c, d, r, 1), 1.7, SHADE, 8);
            }
            case "knife_fan" -> of("ring", by(c, d, 0.9, 1.4), SHADE).rot(Shapes.stand(d)).size(2).life(6).show();
            case "shadow_burst" -> {
                of("hole", up(c, 0.12), NIGHT).rot(Shapes.flat(d)).size(0.6).grow(r * 2.1).over(4).life(18).show();
                spikes("streak", c, 9, r * 0.3, 62, 0.8, 3.2, SHADE, 11, 1);
                spikes("streak", c, 12, r * 0.65, 48, 0.6, 2.4, NIGHT, 12, 3);
            }
            case "phantom_rush" -> {
                for (int i = 0; i < 6; i++) {
                    slash(by(c, d, r * i / 5, 1.1), d, i % 2 == 0 ? 50 : 230, 1.7, i % 2 == 0 ? SHADE : NIGHT, 9).delay(i).show();
                    if (i % 2 == 0) puff(by(c, d, r * i / 5, 0.8), 1.4, NIGHT, 12);
                }
                of("eye", by(c, d, r + 0.8, 1.9), SHADE).rot(Shapes.stand(d)).size(2).life(14).delay(6).show();
            }
            case "moonless" -> {
                int t = s.hits() * 3 + 12;
                of("moon", by(c, d, -5.2, 4.6), NIGHT).rot(Shapes.stand(d)).size(0.8).grow(5.4).over(8).life(t).show();
                of("hole", up(c, 0.12), NIGHT).rot(Shapes.flat(d)).size(s.range() * 2.2).spin(2).life(t).show();
            }
            case "venom_blade" -> {
                var mouth = by(c, d, 1.9, 1.3);
                of("fang", up(mouth, 1.4), VENOM).rot(Shapes.stand(d)).size(3).go(new Vector(0, -0.75, 0), 3).life(12).show();
                of("fang", up(mouth, -1.4), VENOM).rot(Shapes.face(new org.joml.Vector3f(0, -1, 0), mul(d, -1).toVector3f())).size(3).go(new Vector(0, 0.75, 0), 3).life(12).show();
                of("splash", by(c, d, 2.1, 0.3), VENOM).rot(Shapes.stand(d)).size(2.6).pivot(-0.4).life(10).delay(3).show();
            }
            case "shadow_clones" -> {
                for (int i = 0; i < 3; i++) of("knife", c, SHADE).rot(Shapes.face(new org.joml.Vector3f(1, 0, 0), new org.joml.Vector3f(0, 0, 1))).size(2).orbit(p, 1.7, 0.9, 120 * i, 11).life((int) (s.durationSec() * 20)).show();
                puff(up(c, 1), 2.6, NIGHT, 12);
            }
            // 창: 물빛, 고리를 꿰뚫는 직선
            case "lunge" -> {
                for (var x : cross("streak", up(c, 1.1), d, 1, r * 1.15, -0.5, TIDE, 8)) x.show();
                for (int i = 1; i <= 3; i++) of("ring", by(c, d, r * i / 3.5, 1.1), TIDE).rot(Shapes.stand(d)).size(1.1 + 0.5 * i).life(7).delay(i).show();
            }
            case "sweep" -> {
                slash(up(c, 0.7), d, 0, r, TIDE, 9).show();
                slash(up(c, 0.7), mul(d, -1), 0, r, TIDE, 9).delay(3).show();
                slash(up(c, 1.3), d, 8, r * 0.7, HOLY, 8).delay(5).show();
            }
            case "spear_wall" -> {
                for (int i = 0; i < 9; i++) {
                    var a = around(40 * i);
                    of("spear", by(c, a, 1.7, -2), TIDE).rot(Shapes.face(mul(a, 0.32).add(UP).toVector3f(), a.toVector3f())).size(3.4).go(new Vector(0, 3.3, 0), 3).life(32).delay(i / 2).show();
                }
            }
            case "skyward" -> {
                for (var x : cross("streak", c, UP, 1.8, 7, -0.5, TIDE, 12)) x.show();
                ring(c, 2, TIDE, 8, 0);
                ring(up(c, 1.6), 1.3, HOLY, 8, 3);
            }
            case "whirl_spear" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                for (int i = 0; i < 4; i++) of("wheel", c, i % 2 == 0 ? TIDE : COMET).rot(Shapes.flat(SOUTH)).size(r * (0.9 + 0.32 * i)).spin(i % 2 == 0 ? -24 : -18).follow(p, new Vector(0, 0.3 + 0.8 * i, 0)).life(t).show();
            }
            case "comet_lance" -> {
                for (int roll = 0; roll < 180; roll += 60) of("comet", c, COMET).rot(Shapes.tilt(SOUTH, roll)).size(3.6, 8).life(13).wear(p, new Vector(0, 1.1, -0.8)).show();
                for (int i = 0; i < 5; i++) of("star", by(c, d, r * i / 5, rnd().nextDouble(0.5, 2)), COMET).billboard().size(1).grow(0.3).life(14).delay(i).show();
                of("burst", by(c, d, r, 1.2), COMET).rot(Shapes.stand(d)).size(6).life(10).delay(7).show();
                of("ring", by(c, d, r, 1.2), TIDE).rot(Shapes.stand(d)).size(5).life(10).delay(9).show();
            }
            case "vortex_spear" -> {
                of("spiral", up(at, 0.12), TIDE).rot(Shapes.flat(d)).size(r * 1.9).grow(1.2).spin(-22).life(20).show();
                for (int i = 0; i < 8; i++) { var a = around(45 * i); of("streak", by(at, a, r * 0.85, 0.6), HOLY).rot(Shapes.tilt(mul(a, -1), 90)).size(0.5, 2).go(mul(a, -r * 0.7), 9).life(11).delay(i % 4 * 2).show(); }
            }
            // 도끼: 갈라진 땅과 핏빛
            case "ground_smash" -> {
                of("crack", up(c, 0.1), MAGMA).rot(Shapes.flat(d)).size(r * 2.2).life(34).show();
                spikes("rock", c, 7, r * 0.55, 72, 1.1, 1.9, EARTH, 18, 1);
            }
            case "cleave" -> {
                var side = right(d).toVector3f();
                of("axe", by(c, d, 0.3, 1.1), RAGE).rot(Shapes.face(mul(d, -0.5).add(UP).toVector3f(), side)).rotTo(Shapes.face(mul(d, 1).add(new Vector(0, -0.5, 0)).toVector3f(), side)).size(3).pivot(-0.45).over(4).life(10).show();
                slash(by(c, d, 0.7, 1.3), d, 90, 2.8, RAGE, 9).delay(2).show();
            }
            case "war_cry" -> {
                for (int i = 0; i < 3; i++) of("cone", by(c, d, 0.4 + 1.1 * i, 0.8), RAGE).rot(Shapes.tilt(d, 0)).size(1.6 + i).grow(2.8 + i * 1.4).life(10).delay(i * 4).show();
                // 짐승의 아가리: 위아래 송곳니가 벌어진다
                for (int k = -1; k <= 1; k += 2)
                    of("fang", by(c, d, 3, 1.5 + 1.8 * k), RAGE).rot(Shapes.stand(d).rotateZ(k < 0 ? (float) Math.PI : 0)).size(2.2).grow(3.6).over(4).go(mul(d, 1.2).add(new Vector(0, k > 0 ? 1.1 : 0, 0)), 5).life(16).show();
                of("ring", up(c, 0.12), RAGE).rot(Shapes.flat(d)).size(4).life(9).show();
            }
            case "earth_split" -> of("axe", by(c, d, 0.9, 1.6), EARTH).rot(Shapes.face(d.toVector3f(), right(d).toVector3f())).size(2.6).life(9).show();
            case "quake" -> { of("rock", by(c, d, 0, 0.2), EARTH).rot(Shapes.stand(d)).size(1.6, 2.4).pivot(-0.5).life(12).show(); puff(up(c, 0.3), 2.6, EARTH, 10); }
            case "blood_cyclone" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("wheel", c, BLOOD).rot(Shapes.tilt(SOUTH, 18)).size(r * 2.1).spin(-30).follow(p, new Vector(0, 1, 0)).life(t).show();
                of("wheel", c, RAGE).rot(Shapes.tilt(SOUTH, -18)).size(r * 1.7).spin(-22).follow(p, new Vector(0, 1.2, 0)).life(t).show();
            }
            case "titan_fall" -> {
                // 하늘에서 거대한 도끼가 날부터 떨어진다
                var spot = by(c, d, r * 0.35, 0);
                of("axe", up(spot, 13), MAGMA).rot(Shapes.face(right(d).toVector3f(), mul(d, -1).toVector3f())).size(8.5).go(new Vector(0, -10.6, 0), 5).life(26).show();
                ring(spot, r, RAGE, 7, 0);
            }
            case "axe_throw" -> slash(by(c, d, 0.6, 1.5), d, 40, 1.7, RAGE, 6).show();
            case "war_drum" -> {
                of("drum", up(c, 0.14), RAGE).rot(Shapes.flat(d)).size(3).life(40).show();
                for (int i = 0; i < 3; i++) {
                    ring(c, r * 0.9, i == 1 ? MAGMA : RAGE, 13, 2 + i * 8);
                    plugin.getServer().getRegionScheduler().runDelayed(plugin, c, t -> sound(c, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1.6, 0.6), 2 + i * 8);
                }
            }
            case "beheading" -> {
                of("skull", by(c, d, 2.2, 3.2), BLOOD).rot(Shapes.stand(d)).size(3.2).life(20).show();
                of("arc", by(c, d, 0.2, 1.5), BLOOD).rot(Shapes.tilt(d, 172)).size(r * 2.4, r * 2).life(10).delay(2).show();
                of("streak", by(c, d, r * 0.55, 1.5).subtract(right(d).multiply(r)), RAGE).rot(Shapes.face(right(d).toVector3f(), mul(d, -1).toVector3f())).size(0.45, r * 2).pivot(-0.5).life(9).delay(3).show();
                for (int i = 0; i < 7; i++) of("drop", by(c, d, 2.2, 1.6), BLOOD).billboard().size(0.5).go(new Vector(rnd().nextDouble(-2, 2), rnd().nextDouble(-1, 1.4), rnd().nextDouble(-2, 2)), 8).life(11).delay(5).show();
            }
            // 활: 바람과 별
            case "volley" -> of("scope", by(c, d, 1.3, 1.5), WIND).rot(Shapes.stand(d)).size(1).grow(3.2).over(4).spin(6).life(14).show();
            case "piercing_shot" -> {
                var eye = p.getEyeLocation().subtract(0, 0.4, 0);
                for (int i = 1; i <= 4; i++) of("ring", eye.clone().add(eye.getDirection().multiply(3.2 * i)), WIND).rot(Shapes.face(p.getPitch() < -80 ? d.toVector3f() : new org.joml.Vector3f(0, 1, 0), eye.getDirection().multiply(-1).toVector3f())).size(2.6 - 0.35 * i).life(8).delay(i).show();
            }
            case "gale_leap" -> {
                for (int i = 0; i < 2; i++) of("wing", c, WIND).rot(wingSide(i)).size(0.8).grow(3).over(5).life(26).wear(p, wingSpot(i, 1.35)).show();
                of("spiral", up(c, 0.12), WIND).rot(Shapes.flat(d)).size(3.2).spin(-20).life(14).show();
            }
            case "storm_field" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("spiral", up(at, 0.14), WIND).rot(Shapes.flat(d)).size(r * 2).spin(-15).life(t).show();
                of("eye", up(at, 3), WIND).billboard().size(2.6, 2.2).life(t).show();
                for (int i = 0; i < 6; i++) spin(at, "arrow", 60 * i, r * (0.55 + 0.2 * (i % 2)), 0.8 + 0.5 * (i % 3), 1.5, WIND, t);
            }
            case "arrow_rain" -> {
                var from = muzzles(p, s, at);
                for (int i = 0; i < from.size(); i++) {
                    var way = up(at, 1).toVector().subtract(from.get(i).toVector());
                    for (var x : cross("arrow", from.get(i), way, 0.3, 0.7, 0.3, STAR, READY + 2 * i)) x.grow(0.8, 1.9).over(6).show();
                }
                of("moon", by(c, d, -4.2, 5), STAR).rot(Shapes.stand(d)).size(0.5).grow(4.2).over(6).life(READY + 2 * s.hits() + 6).show();
            }
            case "starfall_shot" -> {
                of("comet", up(c, 1.6), STAR).rot(Shapes.face(new org.joml.Vector3f(0, 1, 0), mul(d, -1).toVector3f())).size(1.6, 3.4).go(new Vector(0, 14, 0), 8).life(9).show();
                var gate = gate(p, at);
                var way = mul(d, 5).add(new Vector(0, -9, 0));
                of("arcane", gate, STAR).rot(Shapes.face(d.toVector3f(), way.toVector3f())).size(1).grow(8).over(8).spin(2).life(s.hits() * 2 + READY + 4).delay(4).show();
            }
            case "snare_trap" -> {
                var set = up(at, 0.16);
                int t = (int) (s.durationSec() * 20);
                for (int k = -1; k <= 1; k += 2) stay.add(of("jaw", set, WOOD).rot(Shapes.flat(mul(d, k))).size(3.4).life(t).show());
                for (int i = 0; i < 4; i++) stay.add(of("link", by(set, around(45 + 90 * i), 2.1, 0), WOOD).rot(Shapes.flat(around(45 + 90 * i))).size(0.9).life(t).show());
            }
            case "star_bombard" -> of("scope", up(at, 0.14), STAR).rot(Shapes.flat(d)).size(r * 2).spin(2.4).life(s.hits() * 4 + 14).show();
            // 지팡이: 비전, 얼음, 불, 생명
            case "heal" -> of("lotus", up(c, 0.14), LIFE).rot(Shapes.flat(d)).size(1).grow(7).over(8).spin(1.5).life(34).show();
            case "arcane_burst" -> {
                of("arcane", up(c, 0.14), VIOLET).rot(Shapes.flat(d)).size(r * 2).spin(4).life(18).show();
                for (int i = 0; i < 6; i++) of("star", up(c, 1), VIOLET).billboard().size(0.6).grow(2).go(mul(around(60 * i + 30), r * 0.85), 8).life(12).show();
                of("burst", up(c, 1.1), VIOLET).billboard().size(4).life(8).show();
            }
            case "flame_pillar" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                for (int k = 0; k < 180; k += 60) of("flame", at, FIRE).rot(Shapes.stand(around(k))).size(r * 1.1, 1).grow(r * 1.5, 6.4).over(5).pivot(-0.5).life(t).show();
                of("crack", up(at, 0.1), FIRE).rot(Shapes.flat(d)).size(r * 2.1).life(t + 10).show();
            }
            case "ward" -> {
                // 육각 판으로 짠 둥근 천장
                for (int row = 0; row < 3; row++) {
                    int n = new int[]{9, 7, 3}[row];
                    double lift = Math.toRadians(new int[]{8, 52, 76}[row]);
                    for (int i = 0; i < n; i++) {
                        var a = around(360.0 / n * i + row * 20);
                        var out = mul(a, Math.cos(lift)).add(new Vector(0, Math.sin(lift), 0));
                        of("hex", c.clone().add(mul(out, 3.1)), row == 1 ? HOLY : VIOLET).rot(Shapes.face(new org.joml.Vector3f(0, 1, 0), out.toVector3f())).size(0.2).grow(2).over(4).life(24).delay(row * 3).show();
                    }
                }
            }
            case "blizzard" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("frost", up(at, 0.12), ICE).rot(Shapes.flat(d)).size(r * 2).life(t + 14).show();
                of("wheel", up(at, 5.2), ICE).rot(Shapes.flat(d)).size(r * 1.8).spin(-9).life(t).show();
                for (int i = 0; i < 4; i++) spin(at, "snow", 90 * i, r * 0.65, 1.2 + 0.9 * (i % 2), 1.7, ICE, t);
            }
            case "meteor" -> {
                var side = right(d);
                at = by(at, d, 3, 0);
                for (var x : cross("comet", up(at, 14).add(mul(side, 6)), mul(side, -6).add(new Vector(0, -14, 0)), 5, 9, 0.28, VIOLET, 11)) x.go(mul(side, -6).add(new Vector(0, -14, 0)), 10).show();
                of("arcane", up(at, 0.14), VIOLET).rot(Shapes.flat(d)).size(r * 2).spin(-3).life(16).show();
            }
            case "gravity_orb" -> {
                of("hole", up(at, 1.8), VOID).billboard().size(0.6).grow(3.6).over(8).life(21).show();
                of("wheel", up(at, 1.8), VOID).rot(Shapes.tilt(d, 24)).size(r * 1.5).grow(2).spin(30).life(20).show();
                for (int i = 0; i < 10; i++) {
                    var a = around(36 * i).multiply(r * 0.9).add(new Vector(0, rnd().nextDouble(-1.4, 2.4), 0));
                    of("streak", up(at, 1.8).add(a), VOID).rot(Shapes.tilt(mul(a, -1), 45)).size(0.3, 1.5).go(mul(a, -0.85), 8).life(9).delay(i % 5 * 2).show();
                }
            }
            case "spirit_orbs" -> {
                for (int i = 0; i < 3; i++) of("star", c, new int[][]{ICE, STAR, VIOLET}[i]).billboard().size(1.2).orbit(p, 1.6, 2, 120 * i, 7).life((int) (s.durationSec() * 20)).show();
                of("lotus", up(c, 0.14), VIOLET).rot(Shapes.flat(d)).size(3.6).spin(-3).life(16).show();
            }
            default -> { }
        }
        return stay;
    }

    /** RAIN 의 첫 발이 나갈 때까지의 틱 */
    static final int READY = 12;

    private static Location gate(Player p, Location at) { return by(at, ahead(p.getLocation()), -5, 9); }

    /** RAIN 의 발마다 날아드는 자리: 유성은 하늘의 문, 화살비는 어깨 위의 반원 */
    List<Location> muzzles(Player p, SkillDef s, Location at) {
        var c = p.getLocation();
        var side = right(ahead(c));
        var out = new ArrayList<Location>();
        for (int i = 0; i < s.hits(); i++) {
            double x = s.hits() == 1 ? 0 : 2.0 * i / (s.hits() - 1) - 1;
            if (s.id().equals("starfall_shot")) out.add(gate(p, at).add(mul(side, rnd().nextDouble(-3, 3))).add(0, rnd().nextDouble(-1, 1), 0));
            else out.add(by(c, side, 2.6 * x, 1.7 + 1.7 * Math.sqrt(1 - x * x)));
        }
        return out;
    }

    /** 바닥 한 점의 둘레를 도는 그림 (시전자를 따라다니지 않는다) */
    private void spin(Location at, String id, double start, double radius, double height, double size, int[] c, int life) {
        int step = 6;
        for (int t = 0, i = 0; t < life; t += step, i++) {
            Vector a = around(start - 34 * i), b = around(start - 34 * (i + 1));
            var way = mul(b, radius).subtract(mul(a, radius));
            of(id, by(at, a, radius, height), c).rot(id.equals("arrow") ? Shapes.tilt(way, 90) : Shapes.stand(a)).size(size).go(way, step).life(step + 1).delay(t).show();
        }
    }

    private static org.joml.Quaternionf wingSide(int i) { return Shapes.face(new org.joml.Vector3f(0, 1, 0), new org.joml.Vector3f(0, 0, i == 0 ? -1 : 1)); }
    private static Vector wingSpot(int i, double wide) { return new Vector(i == 0 ? -wide : wide, 1.7, -0.45); }

    // ── 아군에게 걸리는 것 ──

    /** 보호막, 방호, 회복, 강화를 받은 사람마다 */
    void bless(Player ally, SkillDef s, boolean self) {
        var c = ally.getLocation();
        switch (s.id()) {
            case "light_barrier" -> {
                for (int i = 0; i < 2; i++) of("wing", c, HOLY).rot(wingSide(i)).size(0.6).grow(3.2).over(6).life(26).wear(ally, wingSpot(i, 1.45)).show();
                for (int i = 0; i < 4; i++) of("hex", c, i % 2 == 0 ? GOLD : HOLY).rot(Shapes.stand(mul(SOUTH, -1))).size(0.8).orbit(ally, 1.2, 0.7, 90 * i, 5).life((int) (s.durationSec() * 20)).show();
                for (int i = 0; i < 6; i++) of("feather", by(c, around(60 * i), 1.3, 3), HOLY).billboard().size(0.6).go(new Vector(0, -2.6, 0), 22).life(24).delay(4 + i * 2).show();
            }
            case "heal" -> {
                for (int i = 0; i < 6; i++) of("leaf", by(c, around(60 * i), 0.8, 0.1), LIFE).billboard().size(0.55).go(new Vector(0, 2.4, 0).add(around(60 * i + 80).multiply(0.7)), 16).life(19).delay(i * 2).show();
                ally.getWorld().spawnParticle(Particle.HEART, up(c, 2), 4, 0.4, 0.3, 0.4);
            }
            case "rally" -> {
                for (int i = 0; i < 4; i++) of("feather", by(c, around(90 * i), 0.8, 0.2), GOLD).billboard().size(0.7).go(new Vector(0, 2.3, 0), 14).life(17).delay(i * 2).show();
                ally.getWorld().spawnParticle(Particle.HEART, up(c, 2), 3, 0.4, 0.3, 0.4);
            }
            case "bulwark", "ward" -> { if (!self) of(s.id().equals("ward") ? "hex" : "shield", c, s.id().equals("ward") ? VIOLET : GOLD).rot(Shapes.stand(SOUTH)).size(1.2).life(20).wear(ally, new Vector(0, 0.6, 1.1)).show(); }
            case "spear_wall" -> { if (!self) for (int i = -1; i <= 1; i++) of("spear", by(c, around(120 * i), 0.8, -1), TIDE).rot(Shapes.stand(around(120 * i))).size(2.6).go(new Vector(0, 2, 0), 3).life(20).show(); }
            case "war_drum" -> of("drum", up(c, 2.7), RAGE).billboard().size(0.9).life(20).delay(self ? 0 : 6).show();
            default -> { }
        }
    }

    // ── 날아가는 것 ──

    /** 눈높이가 아니라 땅을 따라 나아간다 */
    static boolean grounded(String id) { return id.equals("earth_split"); }

    /** from 에서 dir 로 len 칸을 ticks 동안 날아간다. 도중에 맞고 사라지는 것은 돌려받은 그림을 지운다 */
    List<Shapes.Shape> shot(SkillDef s, Location from, Vector dir, double len, int ticks) {
        var way = mul(dir, len);
        var out = new ArrayList<Shapes.Shape>();
        switch (s.id()) {
            case "sword_wave" -> {
                // 세로로 선 큰 검기와 뒤따르는 엇갈린 검기, 바닥에 그어지는 금
                out.add(of("arc", from, HOLY).rot(Shapes.tilt(dir, 90)).size(4.2).grow(5.4).go(way, ticks).life(ticks + 5));
                out.add(of("arc", from, GOLD).rot(Shapes.tilt(dir, 240)).size(2.6).grow(3.6).go(way, ticks).life(ticks + 5).delay(2));
                var g = Boss.ground(from);
                out.add(of("streak", up(g, 0.12), GOLD).rot(Shapes.flat(new Vector(dir.getX(), 0, dir.getZ()))).size(0.8, len).pivot(-0.5).life(ticks + 12));
            }
            case "ember_wave" -> {
                out.add(of("arc", from, EMBER).rot(Shapes.tilt(dir, 12)).size(4.6).grow(6.2).go(way, ticks).life(ticks + 5));
                out.add(of("arc", from, FIRE).rot(Shapes.tilt(dir, 192)).size(3).grow(4.4).go(way, ticks).life(ticks + 5).delay(1));
                for (int i = 1; i <= 4; i++) out.add(of("flame", Boss.ground(from.clone().add(mul(way, i / 4.0))), FIRE).rot(Shapes.stand(dir)).size(1.3, 1.8).grow(0.3, 0.6).pivot(-0.5).life(16).delay(ticks * i / 4));
            }
            case "piercing_ray" -> {
                // 창끝에서 끝까지 한 번에 그어지는 빛줄기. 실처럼 가늘어지며 사라진다
                for (var x : cross("pillar", from.clone().add(mul(dir, 1)), dir, 1.7, len, -0.5, TIDE, 12)) out.add(x.grow(0.1, len).over(11));
                for (int i = 0; i < 3; i++) out.add(of("hex", from.clone().add(mul(dir, 1.4 + 1.1 * i)), COMET).rot(Shapes.face(Math.abs(dir.getY()) > 0.95 ? SOUTH.toVector3f() : new org.joml.Vector3f(0, 1, 0), mul(dir, -1).toVector3f())).size(2.4 - 0.5 * i).spin(12).life(12).delay(i));
                out.add(of("burst", from.clone().add(way), TIDE).billboard().size(2.8).life(8).delay(2));
            }
            case "earth_split" -> {
                var flat = new Vector(dir.getX(), 0, dir.getZ()).normalize();
                int n = (int) Math.max(3, len / 1.2);
                for (int i = 1; i <= n; i++) {
                    var at = Boss.ground(from.clone().add(mul(flat, len * i / n)));
                    double h = 1.3 + 1.5 * i / n;
                    for (int k = -1; k <= 1; k += 2) {
                        var lean = mul(right(flat), 0.55 * k).add(UP);
                        out.add(of("rock", by(at, right(flat), 0.5 * k, -h), i % 2 == 0 ? EARTH : MAGMA).rot(Shapes.face(lean.toVector3f(), mul(flat, -1).toVector3f())).size(1.1, h).pivot(-0.5).go(new Vector(0, h, 0), 2).life(22).delay(ticks * i / n));
                    }
                }
                out.add(of("streak", up(Boss.ground(from), 0.12), MAGMA).rot(Shapes.flat(flat)).size(1.6, len * 1.05).pivot(-0.5).life(ticks + 16));
            }
            case "piercing_shot" -> {
                for (var x : cross("arrow", from, dir, 1.7, 3.6, 0.3, WIND, ticks + 3)) out.add(x.go(way, ticks));
                for (var x : cross("streak", from, dir, 0.4, len, -0.5, STAR, ticks + 8)) out.add(x);
            }
            case "volley" -> {
                for (var x : cross("arrow", from, dir, 0.9, 2.2, 0.3, WIND, ticks + 1)) out.add(x.go(way, ticks));
                of("streak", by(from, dir, 1.2, 0), WIND).rot(Shapes.tilt(dir, 45)).size(0.35, Math.min(len, 11)).pivot(-0.5).life(10).show();
            }
            case "knife_fan" -> {
                for (var x : cross("knife", from, dir, 1.7, 2.4, 0.2, SHADE, ticks + 1)) out.add(x.go(way, ticks));
                out.add(of("streak", by(from, dir, 1, 0), NIGHT).rot(Shapes.tilt(dir, 0)).size(0.6, len).pivot(-0.5).life(9));
            }
            case "arrow_rain" -> { for (var x : cross("arrow", from, dir, 0.8, 1.9, 0.3, STAR, ticks + 1)) out.add(x.go(way, ticks)); }
            case "starfall_shot" -> { for (var x : cross("comet", from, dir, 1.3, 3.2, 0.28, STAR, ticks + 1)) out.add(x.go(way, ticks)); }
            case "poison_arrow" -> {
                for (var x : cross("arrow", from, dir, 1.1, 2.6, 0.3, VENOM, ticks + 2)) out.add(x.go(way, ticks));
                for (var x : cross("streak", by(from, dir, 1.2, 0), dir, 0.6, len, -0.5, VENOM, 14)) out.add(x);
            }
            default -> { }
        }
        out.forEach(Shapes.Shape::show);
        return out;
    }

    /** 날아가던 것이 맞거나 떨어진 자리 */
    void struck(SkillDef s, Location at) {
        switch (s.id()) {
            case "volley", "piercing_shot" -> of("burst", at, WIND).billboard().size(1.6).life(6).show();
            case "knife_fan" -> of("claw", at, SHADE).billboard().size(1.4).life(6).show();
            case "arrow_rain" -> of("ring", up(at, 0.12), STAR).rot(Shapes.flat(SOUTH)).size(2).life(7).show();
            case "starfall_shot" -> {
                of("burst", up(at, 0.6), STAR).billboard().size(3).life(8).show();
                ring(at, 1.8, STAR, 9, 1);
            }
            case "poison_arrow" -> {
                of("splash", at, VENOM).billboard().size(3).pivot(-0.4).life(11).show();
                puff(at, 2, VENOM, 14);
            }
            case "earth_split" -> of("puff", at, EARTH).billboard().size(1.8).life(9).show();
            default -> { }
        }
    }

    // ── 여러 번 치는 것 ──

    /** n: 1부터. 장판은 가운데, 연타와 소환수의 공격은 맞는 자리, 포격은 떨어질 자리 */
    void beat(Player p, SkillDef s, Location at, int n) {
        var d = ahead(p.getLocation());
        double r = s.range();
        switch (s.id()) {
            case "sanctuary" -> { for (int i = 0; i < 3; i++) {
                var spot = by(at, around(n * 47 + 120 * i), r * 0.72, 0);
                for (int k = 0; k < 2; k++) of("pillar", spot, LIGHT).rot(Shapes.stand(k == 0 ? d : right(d))).size(0.8, 3.6).grow(0.05, 4.4).pivot(-0.5).life(9).show();
            } }
            case "heaven_swords" -> {
                drop("sword", up(at, 0.6), 3.4, 3.4, 4, 2, 12, n % 2 == 0 ? HOLY : GOLD, d, 0);
                of("crack", up(Boss.ground(at), 0.1), GOLD).rot(Shapes.flat(d)).size(2.4).life(14).delay(2).show();
                of("ring", at, HOLY).billboard().size(2.4).life(7).delay(2).show();
            }
            case "inferno_wheel" -> { for (int i = 0; i < 2; i++) of("flame", by(at, around(n * 70 + 180 * i), r * 0.6, 0), FIRE).rot(Shapes.stand(d)).size(1.2, 2).grow(0.2, 0.4).pivot(-0.5).life(12).show(); }
            case "flurry" -> {
                // 어느 쪽에서 봐도 보이게 화면을 향한다. 좌우로 엇갈려 긋는다
                of("claw", at, n % 2 == 0 ? SHADE : STEEL).billboard().rot(new org.joml.Quaternionf().rotateZ((float) Math.toRadians(n % 2 == 0 ? 80 : 0) + rnd().nextFloat(-0.4f, 0.4f))).size(3.4).life(7).show();
                slash(at.clone().add(mul(d, 0.3)), d, n % 2 == 0 ? 35 : 215, 1.6, SHADE, 6).show();
            }
            case "blade_storm" -> of("wheel", up(p.getLocation(), 1.1), n % 2 == 0 ? SHADE : STEEL).rot(Shapes.tilt(around(rnd().nextInt(360)), rnd().nextInt(-55, 56))).size(r * 1.5).grow(r * 1.9).spin(-28).life(9).show();
            case "moonless" -> {
                slash(at.clone().subtract(mul(d, 1.2)), d, rnd().nextInt(360), 2.6, n % 3 == 0 ? BLOOD : SHADE, 7).show();
                if (n % 2 == 0) of("streak", at.clone().add(rnd().nextDouble(-1.4, 1.4), rnd().nextDouble(-1, 1), 0), NIGHT).billboard().rot(Shapes.face(new org.joml.Vector3f(rnd().nextFloat(-1, 1), rnd().nextFloat(-1, 1) + 0.01f, 0), new org.joml.Vector3f(0, 0, 1))).size(0.4, 4).life(6).show();
            }
            case "venom_blade", "poison_arrow" -> {
                if (n % 3 == 1) of("skull", up(at, 1.4), VENOM).billboard().size(0.9).go(UP.clone().multiply(0.7), 10).life(13).show();
                of("drop", at.clone().add(rnd().nextDouble(-0.6, 0.6), 0, rnd().nextDouble(-0.6, 0.6)), VENOM).billboard().size(0.5).go(new Vector(0, -0.9, 0), 7).life(9).show();
                dust(at, VENOM, 6, 0.35);
            }
            case "shadow_clones" -> {
                var a = around(rnd().nextInt(360)).add(new Vector(0, rnd().nextDouble(-0.3, 0.7), 0)).normalize();
                for (var x : cross("knife", at.clone().subtract(mul(a, 2.6)), a, 1.1, 1.8, 0, SHADE, 6)) x.go(mul(a, 5), 4).show();
                of("streak", at.clone().subtract(mul(a, 2)), NIGHT).rot(Shapes.tilt(a, 60)).size(0.4, 4).pivot(-0.5).life(7).delay(1).show();
            }
            case "whirl_spear" -> { var a = around(n * 100); for (var x : cross("streak", by(at, a, 0.6, 1.1), a, 0.6, r, -0.5, HOLY, 7)) x.show(); }
            case "returning_spear" -> of("ring", at, TIDE).rot(Shapes.stand(d)).size(1.7).life(7).show();
            case "axe_throw" -> of("wheel", at, RAGE).rot(Shapes.tilt(d, 10)).size(2.6).spin(-34).life(7).show();
            case "blood_cyclone" -> { for (int i = 0; i < 4; i++) { var a = around(rnd().nextInt(360)); of("drop", by(at, a, r * 0.6, 1), BLOOD).billboard().size(0.5).go(mul(a, 1.8).add(new Vector(0, rnd().nextDouble(-0.6, 1), 0)), 7).life(9).show(); } }
            case "storm_field" -> of("ring", up(at, 0.5 + n % 3), WIND).rot(Shapes.flat(SOUTH)).size(r * 2).life(8).show();
            case "star_bombard" -> {
                for (int k = 0; k < 2; k++) of("pillar", at, LIGHT).rot(Shapes.stand(k == 0 ? d : right(d))).size(0.06, 12).grow(1.1, 12).over(7).pivot(-0.5).life(12).show();
                of("star", up(at, 10), STAR).billboard().size(1.8).go(new Vector(0, -9.6, 0), 7).life(9).show();
            }
            case "flame_pillar" -> of("ring", up(at, 0.4 + 1.1 * (n % 4)), FIRE).rot(Shapes.flat(SOUTH)).size(r * 2).life(9).show();
            case "blizzard" -> {
                for (int i = 0; i < 4; i++) {
                    var spot = by(at, around(rnd().nextInt(360)), r * Math.sqrt(rnd().nextDouble()) * 0.9, 0);
                    drop("icicle", up(spot, 1), 0.9, 2.2, 6, 4, 13, ICE, around(rnd().nextInt(180)), i * 2);
                    of("snow", up(spot, 0.4), ICE).billboard().size(0.5).grow(1.6).life(8).delay(4 + i * 2).show();
                }
                at.getWorld().spawnParticle(Particle.SNOWFLAKE, up(at, 2), 40, r / 2, 1.4, r / 2, 0.04);
            }
            case "spirit_orbs" -> {
                int[] c = new int[][]{ICE, STAR, VIOLET}[n % 3];
                var from = by(p.getLocation(), around(n * 120), 1.6, 2);
                var way = at.toVector().subtract(from.toVector());
                if (way.lengthSquared() > 0.01) for (var x : cross("comet", from, way, 0.7, 1.7, 0.28, c, 5)) x.go(way, 4).show();
                of("star", at, c).billboard().size(0.6).grow(2.6).life(9).delay(3).show();
            }
            default -> { }
        }
    }

    // ── 내려앉고, 터지고, 되받아치는 순간 ──

    void land(Player p, SkillDef s, Location at) {
        var d = ahead(p.getLocation());
        double r = s.range();
        switch (s.id()) {
            case "shield_bash" -> {
                of("crack", up(at, 0.1), GOLD).rot(Shapes.flat(d)).size(r * 2.3).life(26).show();
                ring(at, r * 1.2, HOLY, 9, 0);
                spikes("streak", at, 10, r * 0.7, 35, 0.4, 2, GOLD, 8, 0);
            }
            case "counter_stance" -> {
                var c = up(at, 1.1);
                of("burst", by(c, d, 1.2, 0), HOLY).rot(Shapes.stand(d)).size(4).life(8).show();
                // 앞뒤를 엇갈리게 한 바퀴씩, 두 번
                for (int i = 0; i < 2; i++) for (int k = 0; k < 2; k++) slash(c, mul(d, i == 0 ? 1 : -1), k == 0 ? 24 : 156, r, k == 0 ? HOLY : GOLD, 9).delay(1 + i * 2 + k * 4).show();
                spikes("streak", c, 8, 1, 0, 0.5, r, GOLD, 8, 5);
            }
            case "ember_dive" -> {
                of("crack", up(at, 0.1), EMBER).rot(Shapes.flat(d)).size(r * 2.2).life(34).show();
                for (int i = 0; i < 10; i++) { var a = around(36 * i); of("flame", by(at, a, 0.8, 0), i % 2 == 0 ? FIRE : EMBER).rot(Shapes.stand(a)).size(1.5, 2.6).grow(0.6, 0.8).pivot(-0.5).go(mul(a, r * 0.8), 9).life(13).show(); }
                drop("sword", up(at, 1.6), 4.6, 4.6, 3, 2, 18, EMBER, d, 0);
            }
            case "skyward" -> {
                for (int k = 0; k < 2; k++) of("spear", up(at, 6), TIDE).rot(Shapes.face(new org.joml.Vector3f(0, -1, 0), (k == 0 ? d : right(d)).toVector3f())).size(5).go(new Vector(0, -3.9, 0), 2).life(18).show();
                ring(at, r, TIDE, 10, 1);
                ring(at, r * 0.6, HOLY, 9, 4);
                spikes("streak", at, 8, 0.8, 24, 0.5, r, TIDE, 9, 1);
            }
            case "gale_leap" -> {
                ring(at, r, WIND, 10, 0);
                for (int i = 0; i < 12; i++) { var a = around(30 * i); of("feather", by(at, a, 0.7, 0.5), WIND).rot(Shapes.tilt(mul(a, 1).add(new Vector(0, 0.25, 0)), 40)).size(1).go(mul(a, r).add(new Vector(0, 1, 0)), 10).life(14).show(); }
            }
            case "quake" -> {
                of("crack", up(at, 0.1), MAGMA).rot(Shapes.flat(d)).size(r * 2.4).life(44).show();
                for (int i = 0; i < 3; i++) of("crack", by(at, around(120 * i + 30), r * 0.8, 0.11), EARTH).rot(Shapes.flat(around(77 * i))).size(r * 1.3).life(36).delay(3 + i * 2).show();
                spikes("rock", at, 6, r * 0.35, 78, 1.6, 3, EARTH, 24, 0);
                spikes("rock", at, 11, r * 0.8, 60, 1.2, 2, MAGMA, 22, 4);
            }
            case "titan_fall" -> {
                of("crack", up(at, 0.1), MAGMA).rot(Shapes.flat(d)).size(r * 2.4).life(50).show();
                of("burst", by(at, d, r * 0.35, 1), RAGE).billboard().size(8).life(9).show();
                ring(at, r * 1.15, MAGMA, 12, 0);
                ring(at, r * 0.8, RAGE, 10, 4);
                puff(by(at, right(d), 2.4, 0.7), 3, EARTH, 16);
                puff(by(at, right(d), -2.4, 0.7), 3, EARTH, 16);
            }
            case "executioner" -> {
                of("streak", by(at, d, 0.6, 0.12), FIRE).rot(Shapes.flat(d)).size(1.5, r * 1.3).pivot(-0.5).life(18).show();
                for (int i = 1; i <= 3; i++) of("flame", by(at, d, r * i / 3, 0), EMBER).rot(Shapes.stand(d)).size(1.2 + 0.4 * i, 1.6 + 0.6 * i).grow(0.3, 0.6).pivot(-0.5).life(13).delay(i).show();
            }
            case "vortex_spear" -> {
                for (int k = 0; k < 2; k++) of("spear", up(at, -4.5), TIDE).rot(Shapes.stand(k == 0 ? d : right(d))).size(5.4).go(new Vector(0, 6.6, 0), 3).life(18).show();
                of("splash", at, TIDE).billboard().size(4.6, 3.6).pivot(-0.45).life(11).show();
                ring(at, r * 0.8, HOLY, 9, 0);
            }
            case "gravity_orb" -> {
                for (int i = 0; i < 3; i++) of("ring", up(at, 1.8), VOID).rot(Shapes.tilt(d, 60 * i + 20)).size(r * 1.7).life(10).delay(i).show();
                of("burst", up(at, 1.8), VOID).billboard().size(6).life(9).show();
            }
            case "meteor" -> {
                of("crack", up(at, 0.1), VIOLET).rot(Shapes.flat(d)).size(r * 2.1).life(46).show();
                of("burst", by(at, d, 3, 1.6), VIOLET).billboard().size(9).life(10).show();
                ring(at, r, VIOLET, 13, 0);
                ring(at, r * 0.7, STAR, 11, 4);
                for (int i = 0; i < 9; i++) { var a = around(40 * i); of("star", up(at, 0.8), i % 2 == 0 ? STAR : VIOLET).billboard().size(1.6).grow(0.4).go(mul(a, r * 0.9).add(new Vector(0, rnd().nextDouble(0.4, 3), 0)), 11).life(15).show(); }
            }
            case "snare_trap" -> {
                // 양쪽 톱니가 일어서며 맞물린다
                for (int k = -1; k <= 1; k += 2) {
                    var a = mul(d, k);
                    of("jaw", up(at, 0.16), WOOD).rot(Shapes.flat(a)).rotTo(Shapes.face(mul(a, 0.12).add(UP).toVector3f(), a.toVector3f())).size(4.8).over(3).life(30).show();
                }
                for (int i = 0; i < 6; i++) { var a = around(60 * i); for (int k = 0; k < 2; k++) of("link", by(at, a, r - k * 1.1, 0.3), WOOD).rot(Shapes.tilt(a, 30)).size(1.4).go(mul(a, -1.1), 4).life(30).show(); }
                ring(at, r, WOOD, 9, 0);
            }
            case "star_bombard" -> of("ring", up(at, 0.12), STAR).rot(Shapes.flat(SOUTH)).size(4.8).life(9).show();
            default -> { }
        }
        if (QUAKES.contains(s.id())) debris(at, r);
    }

    /** 땅을 때려 블록 조각이 튀는 권능 */
    private static final Set<String> QUAKES = Set.of("shield_bash", "ground_smash", "ember_dive", "skyward", "quake", "titan_fall", "executioner", "meteor");

    /** 배후 습격: 떠난 자리의 연기, 적 위의 눈, 등에서 앞으로 나오는 칼날 */
    void backstab(Location from, Location to, LivingEntity foe) {
        var mid = up(foe.getLocation(), foe.getHeight() / 2);
        var d = ahead(to);
        puff(up(from, 1), 2.2, NIGHT, 11);
        of("eye", up(foe.getLocation(), foe.getHeight() + 0.9), SHADE).billboard().size(2.2, 1.8).life(16).show();
        for (var x : cross("knife", mid.clone().subtract(mul(d, 2)), d, 1.6, 3, 0, SHADE, 10)) x.go(mul(d, 2.6), 3).show();
        of("burst", mid, NIGHT).billboard().size(3.4).life(8).delay(3).show();
    }

    /** 두 점을 잇는 번개 한 줄기 */
    void bolt(SkillDef s, Location a, Location b, boolean hit) {
        boolean sky = s.id().equals("thunder_spear");
        var c = sky ? THUNDER : VIOLET;
        var way = b.toVector().subtract(a.toVector());
        double len = way.length();
        if (len > 0.3) for (var x : cross("bolt", a, way, sky ? 1.3 : 2.4, len, -0.5, c, 8)) x.show();
        if (!hit) return;
        if (sky) { // 창으로 부른 번개는 하늘에서도 떨어진다
            var g = Boss.ground(b);
            for (int k = 0; k < 2; k++) of("bolt", g, THUNDER).rot(Shapes.stand(around(90 * k))).size(2.4, 9).pivot(-0.5).life(7).delay(1).show();
            of("ring", up(g, 0.12), THUNDER).rot(Shapes.flat(SOUTH)).size(3).life(8).delay(1).show();
        } else {
            for (int i = 0; i < 3; i++) of("bolt", b, VIOLET).billboard().rot(Shapes.face(new org.joml.Vector3f((float) Math.sin(i * 2.1), (float) Math.cos(i * 2.1), 0), new org.joml.Vector3f(0, 0, 1))).size(1.4, 2.4).pivot(-0.5).life(8).show();
            of("star", b, VIOLET).billboard().size(2.6).life(8).show();
        }
        b.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, b, 10, 0.3, 0.4, 0.3, 0.1);
    }

    /** 땅을 때린 조각. 갈라진 땅의 블록이 튄다 */
    private void debris(Location at, double r) {
        var ground = at.getBlock().getRelative(0, -1, 0).getType();
        at.getWorld().spawnParticle(Particle.BLOCK, up(at, 0.3), 50, r / 2, 0.2, r / 2, 0.15, (ground.isSolid() ? ground : Material.STONE).createBlockData());
    }
}
