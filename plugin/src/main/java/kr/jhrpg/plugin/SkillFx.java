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
 * 두 가지 규칙을 지킨다.
 *   1. 도형 하나는 권능 하나만 쓴다. 색만 바꿔 돌려쓰면 같은 이펙트로 보인다 (tools/check_fx.py 가 확인한다).
 *   2. 시전자의 눈앞을 비운다. 몸 가까이에 두는 그림은 허리 아래, 머리 위, 등 뒤에만 놓는다.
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
            WIND = {0x2f7a3a, 0x8fe06a, 0xf4ffd0}, GALE = {0x6fd08a, 0xc6f7c0, 0xffffff}, STAR = {0x6a56d0, 0xffdf6e, 0xffffff}, WOOD = {0x3a2a18, 0xa8793c, 0xd8f07a},
            VIOLET = {0x37249a, 0x9068ff, 0xeadfff}, ICE = {0x3f7fc0, 0xa4e0ff, 0xffffff}, FIRE = {0xa81c08, 0xff8a1e, 0xfff0a0}, LIFE = {0x2f8a4e, 0x86f2a0, 0xfffbd0}, VOID = {0x0a0618, 0x8a3cff, 0xf0c8ff};

    private static final org.joml.Vector3f Y = new org.joml.Vector3f(0, 1, 0), Z = new org.joml.Vector3f(0, 0, 1);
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

    /** 길쭉한 그림을 dir 쪽으로 십자로 겹쳐 어디서 봐도 보이게 한다 */
    private List<Shapes.Shape> cross(String id, Location at, Vector dir, double w, double h, double pivot, int[] c, int life) {
        var out = new ArrayList<Shapes.Shape>();
        for (int roll : new int[]{0, 90}) out.add(of(id, at, c).rot(Shapes.tilt(dir, roll)).size(w, h).pivot(pivot).life(life));
        return out;
    }

    /** 하늘에서 at 으로 내리꽂히는 그림 */
    private void drop(String id, Location at, double w, double h, double from, int ticks, int life, int[] c, Vector face, int delay) {
        of(id, up(at, from), c).rot(Shapes.stand(face)).size(w, h).go(new Vector(0, -from, 0), ticks).life(life).delay(delay).show();
        of(id, up(at, from), c).rot(Shapes.stand(right(face))).size(w, h).go(new Vector(0, -from, 0), ticks).life(life).delay(delay).show();
    }

    private void dust(Location at, int[] c, int n, double spread) {
        at.getWorld().spawnParticle(Particle.DUST, at, n, spread, spread, spread, 0, new Particle.DustOptions(Color.fromRGB(c[1]), 1.3f));
    }

    private void spark(Location at, Particle p, int n, double spread, double speed) { at.getWorld().spawnParticle(p, at, n, spread, spread, spread, speed); }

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
            // 검과 방패
            case "shield_charge" -> {
                of("shield", c, GOLD).rot(Shapes.stand(SOUTH)).size(1.2).life(11).wear(p, new Vector(0, 0.35, 1.3)).show();
                for (int i = 0; i < 5; i++) of("chevron", by(c, d, 1.4 + r * i / 5, 0.1), i % 2 == 0 ? GOLD : HOLY).rot(Shapes.flat(d)).size(1.7, 1.2).life(9).delay(i).show();
            }
            case "rally" -> {
                for (int i = 0; i < 3; i++) of("banner", by(c, around(-c.getYaw() + 180 + (i - 1) * 80), 2.2, -1.2), i == 1 ? HOLY : GOLD).rot(Shapes.stand(d)).size(3.2).pivot(-0.5).go(new Vector(0, 1.2, 0), 4).life(30).delay(i * 2).show();
            }
            case "shield_bash" -> of("buckler", up(c, 0.14), GOLD).rot(Shapes.flat(d)).size(1).grow(r * 1.7).over(3).spin(7).life(16).show();
            case "bulwark" -> {
                for (int i = 0; i < 6; i++) { var a = around(60 * i + 30 - c.getYaw()); of("wall", by(c, a, 2.7, -0.9), i % 2 == 0 ? STEEL : GOLD).rot(Shapes.stand(a)).size(2.5, 1.2).go(new Vector(0, 1.4, 0), 4).life(28).delay(i).show(); }
            }
            case "sanctuary" -> of("holy", c, GOLD).rot(Shapes.flat(SOUTH)).size(r * 2).spin(1.6).follow(p, new Vector(0, 0.12, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
            case "counter_stance" -> stay.add(of("crossed", c, STEEL).rot(Shapes.stand(SOUTH)).size(1.1).life((int) (s.durationSec() * 20)).wear(p, new Vector(0, 0.5, 1)).show());
            case "heaven_swords" -> {
                for (int i = -2; i <= 2; i++) {
                    var lean = new Vector(Math.sin(Math.toRadians(24 * i)), Math.cos(Math.toRadians(24 * i)), 0);
                    // 칼끝이 부챗살로 바깥 위를 보게 등 뒤에 세운다
                    of("sword", c, i % 2 == 0 ? GOLD : HOLY).rot(Shapes.face(mul(lean, -1).toVector3f(), Z)).size(0.4).grow(2.2 - 0.2 * Math.abs(i)).over(8).life((int) (s.durationSec() * 20))
                            .wear(p, new Vector(1.35 * lean.getX(), 1 + 1.35 * lean.getY(), -0.9)).show();
                }
            }
            // 대검
            case "blazing_rush" -> {
                for (int i = 0; i <= 6; i++) for (int k = -1; k <= 1; k += 2)
                    of("flame", by(by(c, d, r * i / 6, 0), right(d), (0.7 + 0.12 * i) * k, 0), i % 2 == 0 ? FIRE : EMBER).rot(Shapes.stand(d)).size(0.8, 1.1).grow(0.2, 0.3).pivot(-0.5).life(18).delay(i).show();
            }
            case "iron_will" -> {
                for (int i = 0; i < 6; i++) of("link", c, IRON).rot(Shapes.face(new org.joml.Vector3f(1, 0, 0), Z)).size(0.9).orbit(p, 1.1, 0.5, 60 * i, 6).life(46).show();
                of("helm", c, IRON).billboard().size(0.5).grow(1.7).over(5).life(30).follow(p, new Vector(0, 3, 0)).show();
            }
            case "ember_dive" -> spark(up(c, 0.3), Particle.FLAME, 30, 0.4, 0.08);
            case "inferno_wheel" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("wheel", c, FIRE).rot(Shapes.flat(SOUTH)).size(r * 2).spin(-26).follow(p, new Vector(0, 0.3, 0)).life(t).show();
                of("wheel", c, EMBER).rot(Shapes.flat(SOUTH)).size(r * 1.2).spin(-34).follow(p, new Vector(0, 0.7, 0)).life(t).show();
            }
            case "blood_oath" -> {
                of("heart", c, BLOOD).billboard().size(0.4).grow(1.8).over(5).life(28).follow(p, new Vector(0, 3, 0)).show();
                for (int i = 0; i < 10; i++) of("drop", by(c, around(36 * i), 1.4, 0.1), BLOOD).billboard().size(0.34).go(new Vector(0, rnd().nextDouble(0.8, 1.5), 0), 14).life(16).delay(i).show();
            }
            case "executioner" -> of("brand", by(c, d, 2.7, 4), EMBER).rot(Shapes.flat(d)).size(3.4).go(new Vector(0, -3.8, 0), 4).life(6).show();
            // 단검
            case "shadow_step" -> {
                of("puff", up(c, 0.4), NIGHT).billboard().size(1.2).grow(1.8).life(9).show();
                for (int i = 0; i < 3; i++) of("silhouette", by(c, d, r * i / 3, 0.95), SHADE).rot(Shapes.face(Y, d.clone().crossProduct(UP).toVector3f())).size(2.1).life(8 + 3 * i).delay(i).show();
            }
            case "shadow_burst" -> {
                of("ink", up(c, 0.12), SHADE).rot(Shapes.flat(d)).size(r * 2.2).life(20).show();
                for (int i = 0; i < 14; i++) {
                    var a = around(360.0 / 14 * i);
                    boolean in = i % 2 == 0;
                    of("thorn", by(c, a, r * (in ? 0.5 : 0.85), 0), in ? NIGHT : SHADE).rot(Shapes.stand(a)).size(1.2, in ? 0.8 : 1.3).pivot(-0.5).life(16).delay(in ? 1 : 3).show();
                }
            }
            case "phantom_rush" -> {
                for (int i = 0; i < 12; i++) {
                    double side = (i % 2 == 0 ? 1 : -1) * rnd().nextDouble(1.4, 2.4);
                    of("bat", by(by(c, right(d), side, 0), d, rnd().nextDouble(-1, 1.5), rnd().nextDouble(0.3, 2.4)), i % 3 == 0 ? BLOOD : SHADE).billboard().size(1.3, 1).go(mul(d, r).add(new Vector(0, rnd().nextDouble(-0.4, 1), 0)), 9).life(12).delay(i / 2).show();
                }
            }
            case "moonless" -> of("moon", by(c, d, -5.2, 4.6), SHADE).rot(Shapes.stand(d)).size(0.8).grow(5.4).over(8).life(s.hits() * 3 + 12).show();
            case "venom_blade" -> {
                // 위아래 독니가 다물린다. 적 머리 위와 발치에만 두어 적을 가리지 않는다
                var mouth = by(c, d, 2.4, 1.35);
                for (int k = -1; k <= 1; k += 2)
                    of("fang", up(mouth, 1.35 * k), VENOM).rot(Shapes.stand(d).rotateZ(k < 0 ? (float) Math.PI : 0)).size(1.2, 1).go(new Vector(0, -0.4 * k, 0), 3).life(9).show();
            }
            case "shadow_clones" -> {
                for (int i = 0; i < 3; i++) of("sabre", c, SHADE).rot(Shapes.face(new org.joml.Vector3f(1, 0, 0), Z)).size(2).orbit(p, 1.8, 0.5, 120 * i, 11).life((int) (s.durationSec() * 20)).show();
            }
            // 창
            case "lunge" -> { for (var x : cross("drill", by(c, d, 1.8, 0.8), d, 1.4, 2.8, 0, TIDE, 9)) x.go(mul(d, r * 0.85), 6).show(); }
            case "sweep" -> {
                for (int i = 0; i < 10; i++) { var a = around(36 * i); of("wave", by(c, a, r * 0.35, 0), i % 2 == 0 ? TIDE : COMET).rot(Shapes.stand(a)).size(1.2, 0.8).grow(2, 1.1).pivot(-0.5).go(mul(a, r * 0.6), 8).life(11).delay(i / 3).show(); }
            }
            case "spear_wall" -> {
                for (int i = 0; i < 9; i++) {
                    var a = around(40 * i + 20 - c.getYaw());
                    of("spear", by(c, a, 2.1, -1.6), TIDE).rot(Shapes.face(mul(a, 0.6).add(UP).toVector3f(), a.toVector3f())).size(2.4).go(new Vector(0, 1.8, 0), 3).life(30).delay(i / 2).show();
                }
            }
            case "skyward" -> of("splash", c, TIDE).billboard().size(2.2, 1.4).pivot(-0.45).life(9).show();
            case "whirl_spear" -> {
                for (int i = 0; i < 3; i++) of("gust", c, i % 2 == 0 ? TIDE : COMET).rot(Shapes.flat(SOUTH)).size(r * (1.1 + 0.45 * i)).spin(-24 + 4 * i).follow(p, new Vector(0, i == 2 ? 2.7 : 0.2 + 0.45 * i, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
            }
            case "comet_lance" -> {
                // 머리가 등 바로 뒤에 온다
                for (int roll = 0; roll < 180; roll += 90) of("comet", c, COMET).rot(Shapes.tilt(SOUTH, roll)).size(2.2, 6).life(13).wear(p, new Vector(0, 0.9, -2.9)).show();
                for (int i = 1; i <= 6; i++) spark(by(c, d, r * i / 6, 0.6), Particle.END_ROD, 5, 0.25, 0.02);
            }
            case "vortex_spear" -> of("spiral", up(at, 0.12), TIDE).rot(Shapes.flat(d)).size(r * 1.5).grow(1.2).spin(-22).life(20).show();
            // 도끼
            case "ground_smash" -> of("crack", up(c, 0.1), MAGMA).rot(Shapes.flat(d)).size(r * 2.2).life(34).show();
            case "cleave" -> {
                var side = right(d).toVector3f();
                of("axe", by(by(c, d, 0.6, 1), right(d), 0.9, 0), RAGE).rot(Shapes.face(mul(d, -0.5).add(UP).toVector3f(), side)).rotTo(Shapes.face(mul(d, 1).add(new Vector(0, -0.5, 0)).toVector3f(), side)).size(2.6).pivot(-0.45).over(4).life(10).show();
            }
            case "war_cry" -> {
                for (int i = 0; i < 3; i++) of("cone", by(c, d, 0.8 + 1.1 * i, 0.3), RAGE).rot(Shapes.tilt(d, 0)).size(1.4 + i).grow(2.4 + i * 1.3).life(10).delay(i * 4).show();
                of("beast", c, RAGE).rot(Shapes.stand(SOUTH)).size(1).grow(2.8).over(5).life(20).wear(p, new Vector(0, 3.6, -1)).show();
            }
            case "blood_cyclone" -> {
                for (int i = 0; i < 3; i++) of("twinaxe", c, i == 0 ? RAGE : BLOOD).rot(Shapes.face(Z, Y)).size(2.2).orbit(p, r * 0.62, 0.5, 120 * i, 24).life(s.hits() * Skills.FIELD_PULSE).show();
            }
            case "titan_fall" -> {
                // 하늘에서 바위 주먹이 내리쳐 반쯤 땅에 박힌다
                for (int k = 0; k < 2; k++) of("fist", by(c, d, 3.6, 12), k == 0 ? EARTH : MAGMA).rot(Shapes.stand(k == 0 ? d : right(d))).size(3.6).go(new Vector(0, -11.7, 0), 5).life(12).show();
            }
            case "war_drum" -> {
                of("drum", up(c, 0.14), RAGE).rot(Shapes.flat(d)).size(2.4).life(40).show();
                for (int i = 0; i < 3; i++) {
                    of("ring", up(c, 0.12), i == 1 ? MAGMA : RAGE).rot(Shapes.flat(SOUTH)).size(r * 1.6).life(13).delay(2 + i * 8).show();
                    plugin.getServer().getRegionScheduler().runDelayed(plugin, c, t -> sound(c, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1.6, 0.6), 2 + i * 8);
                }
            }
            case "beheading" -> of("guillotine", by(c, d, 2.7, 6), BLOOD).rot(Shapes.stand(d)).size(2.4).go(new Vector(0, -5.9, 0), 3).life(10).show();
            // 활
            case "gale_leap" -> { for (int i = 0; i < 8; i++) of("leaf", by(c, around(45 * i), 1, 0.2), WIND).billboard().size(0.8).go(new Vector(0, 2.6, 0).add(around(45 * i + 90)), 9).life(12).delay(i / 2).show(); }
            case "storm_field" -> of("tornado", at, WIND).billboard().size(4.4, 4.2).pivot(-0.45).life(s.hits() * Skills.FIELD_PULSE).show();
            case "arrow_rain" -> {
                var from = muzzles(p, s, at);
                for (int i = 0; i < from.size(); i++) {
                    var way = up(at, 1).toVector().subtract(from.get(i).toVector());
                    for (var x : cross("glint", from.get(i), way, 0.5, 0.5, 0.3, STAR, READY + 2 * i)) x.grow(1.8).over(6).show();
                }
            }
            case "starfall_shot" -> of("arcane", gate(p, at), STAR).rot(Shapes.face(d.toVector3f(), mul(d, 5).add(new Vector(0, -9, 0)).toVector3f())).size(1).grow(8).over(8).spin(2).life(s.hits() * 2 + READY + 4).delay(4).show();
            case "snare_trap" -> { for (int k = -1; k <= 1; k += 2) stay.add(of("jaw", up(at, 0.16), WOOD).rot(Shapes.flat(mul(d, k))).size(3).life((int) (s.durationSec() * 20)).show()); }
            case "star_bombard" -> of("scope", up(at, 0.14), STAR).rot(Shapes.flat(d)).size(r * 1.8).spin(2.4).life(s.hits() * 4 + 14).show();
            // 지팡이
            case "heal" -> of("lotus", up(c, 0.14), LIFE).rot(Shapes.flat(d)).size(1).grow(5.5).over(8).spin(1.5).life(30).show();
            case "arcane_burst" -> {
                for (int i = 0; i < 12; i++) {
                    var a = around(30 * i);
                    boolean in = i % 2 == 0;
                    of("rune", by(c, a, 0.6, 0.35), in ? VIOLET : COMET).rot(Shapes.stand(a)).size(0.5).grow(in ? 1.1 : 1.5).go(mul(a, r * (in ? 0.5 : 0.85)), 7).life(13).delay(in ? 3 : 0).show();
                }
            }
            case "flame_pillar" -> { for (int k = 0; k < 2; k++) of("firecol", at, FIRE).rot(Shapes.stand(k == 0 ? d : right(d))).size(r * 0.5, 0.8).grow(r * 0.75, 4.6).over(5).pivot(-0.5).life(s.hits() * Skills.FIELD_PULSE).show(); }
            case "ward" -> {
                // 육각 판의 낮은 울타리와 머리 위 지붕. 눈높이는 비운다
                for (int i = 0; i < 16; i++) {
                    boolean low = i < 9;
                    var a = around(low ? 40 * i : 360.0 / 7 * i);
                    double lift = Math.toRadians(low ? 0 : 64);
                    var out = mul(a, Math.cos(lift)).add(new Vector(0, Math.sin(lift), 0));
                    of("hex", up(c, 0.4).add(mul(out, 2.9)), low ? VIOLET : HOLY).rot(Shapes.face(Y, out.toVector3f())).size(0.2).grow(low ? 1 : 1.7).over(4).life(26).delay(low ? 0 : 4).show();
                }
            }
            case "blizzard" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("frost", up(at, 0.12), ICE).rot(Shapes.flat(d)).size(r * 1.7).life(t + 14).show();
                for (int i = 0; i < 4; i++) of("cloud", by(at, around(90 * i + 45), r * 0.5, 5 + 0.3 * (i % 2)), ICE).billboard().size(3, 2.2).go(mul(around(90 * i + 135), r * 0.6), Math.min(59, t)).life(t).show();
            }
            case "meteor" -> {
                var way = mul(right(d), -6).add(new Vector(0, -14, 0));
                var sky = by(at, d, 4, 14.8).add(mul(right(d), 6));
                of("meteorite", sky, VIOLET).billboard().size(3.4).spin(9).go(way, 10).life(11).show();
                for (int i = 0; i < 5; i++) of("meteorite", sky.clone().add(mul(around(72 * i), 3)), i % 2 == 0 ? COMET : STAR).billboard().size(1.1).spin(16).go(way, 10).life(11).delay(1 + i).show();
            }
            case "gravity_orb" -> {
                of("hole", up(at, 1.4), VOID).billboard().size(0.4).grow(1.7).over(8).life(21).show();
                of("accretion", up(at, 1.4), VOID).rot(Shapes.tilt(d, 24)).size(r * 0.85).grow(1.6).spin(26).life(20).show();
            }
            case "spirit_orbs" -> { for (int i = 0; i < 3; i++) of("sprite", c, new int[][]{ICE, STAR, VIOLET}[i]).billboard().size(0.9).orbit(p, 1.5, 2.6, 120 * i, 7).life((int) (s.durationSec() * 20)).show(); }
            default -> { }
        }
        grand(p, s, at);
        return stay;
    }

    /** 영웅과 전설 권능에 더하는 층. 영웅은 자기 도형을 겹쳐 더 크고 길게, 전설은 저마다 새 도형 하나를 더 쓴다. 눈높이는 여기서도 비운다 */
    private void grand(Player p, SkillDef s, Location at) {
        var c = p.getLocation();
        var d = ahead(c);
        double r = s.range();
        switch (s.id()) {
            // ── 전설 ──
            case "verdict" -> { // 하늘의 후광 둘이 열리고, 빛이 꽂히는 17틱에 땅으로 내려앉는다
                of("halo", up(c, 9), GOLD).rot(Shapes.flat(d)).size(1).grow(r * 2.4).over(12).spin(3).life(36).show();
                of("halo", up(c, 11), HOLY).rot(Shapes.flat(d)).size(1).grow(r * 1.5).over(12).spin(-5).life(36).show();
                of("halo", up(c, 9), LIGHT).rot(Shapes.flat(d)).size(r * 2.6).go(new Vector(0, -8.85, 0), 6).life(24).delay(12).show();
                for (int i = 0; i < 8; i++) spark(by(c, around(45 * i), r * 0.9, 1), Particle.END_ROD, 8, 0.1, 0.05);
                sound(c, Sound.BLOCK_BELL_RESONATE, 1, 1.4);
            }
            case "heaven_swords" -> {
                int t = (int) (s.durationSec() * 20);
                of("rosette", c, GOLD).rot(Shapes.flat(SOUTH)).size(4.6).spin(2.2).follow(p, new Vector(0, 0.12, 0)).life(t).show();
                of("rosette", up(c, 0.16), HOLY).rot(Shapes.flat(d)).size(1.5).grow(Math.max(9, r * 1.7)).over(10).spin(-6).life(20).show();
                of("rosette", c, HOLY).rot(Shapes.flat(SOUTH)).size(1).grow(3.4).over(10).spin(-4).follow(p, new Vector(0, 4.6, 0)).life(t).show();
                sound(c, Sound.ITEM_TRIDENT_RETURN, 1, 0.7);
            }
            case "lords_blade" -> { // 검 위에 왕관이 먼저 뜨고, 꽂히면 왕관의 불이 둘레에서 솟는다
                int hit = Boss.SWORD_HIT;
                of("crown", up(at, 8.5), EMBER).billboard().size(1).grow(5).over(6).life(hit + 20).show();
                for (int i = 0; i < 10; i++) { var a = around(36 * i); of("crown", by(at, a, r * 0.9, -1.4), i % 2 == 0 ? FIRE : EMBER).rot(Shapes.stand(a)).size(1.9, 1.7).go(new Vector(0, 1.9, 0), 4).life(24).delay(hit + i % 2 * 2).show(); }
                sound(at, Sound.ENTITY_BLAZE_SHOOT, 1, 0.5);
            }
            case "sword_rain" -> { // 땅에 피어 있는 불꽃 위로 꽃잎이 쏟아진다
                int t = s.hits() * 4 + 18;
                for (int i = 0; i < 8; i++) of("petal", by(at, around(45 * i), r * 0.48, 0.13), i % 2 == 0 ? FIRE : BLOOD).rot(Shapes.flat(around(45 * i))).size(0.5).grow(r * 0.95).over(8).life(t).delay(i).show();
                for (int i = 0; i < 26; i++) {
                    var spot = by(at, around(rnd().nextInt(360)), r * Math.sqrt(rnd().nextDouble()), rnd().nextDouble(5, 8));
                    of("petal", spot, i % 3 == 0 ? BLOOD : FIRE).billboard().size(0.55).spin(i % 2 == 0 ? 9 : -9).go(new Vector(rnd().nextDouble(-2, 2), -5, rnd().nextDouble(-2, 2)), 26).life(27).delay(i * 2).show();
                }
                sound(at, Sound.BLOCK_CHERRY_LEAVES_BREAK, 1.6, 0.6);
            }
            case "moonless" -> { // 몰아치는 동안 발밑이 먹히고, 끝나는 순간 한 번 크게 터진다
                int t = s.hits() * 3;
                of("eclipse", c, SHADE).rot(Shapes.flat(SOUTH)).size(2).grow(r * 1.8).over(t).spin(3).follow(p, new Vector(0, 0.12, 0)).life(t + 4).show();
                of("eclipse", by(c, d, 1.5, 0.2), BLOOD).rot(Shapes.flat(d)).size(1).grow(r * 3.2).over(6).spin(-5).life(18).delay(t).show();
                sound(c, Sound.ENTITY_WARDEN_HEARTBEAT, 1.6, 0.6);
            }
            case "shadow_clones" -> {
                int t = (int) (s.durationSec() * 20);
                for (int i = 0; i < 3; i++) of("mask", c, i == 0 ? BLOOD : SHADE).billboard().size(0.3).grow(1).over(8).orbit(p, 1.5, 3.1, 120 * i, -5).life(t).show();
                for (int i = 0; i < 8; i++) { var a = around(45 * i); of("mask", by(c, a, 0.8, 0.45), i % 2 == 0 ? NIGHT : SHADE).rot(Shapes.stand(mul(a, -1))).size(0.6).grow(1.3).go(mul(a, r * 0.6), 9).life(13).show(); }
                sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1, 0.6);
            }
            case "comet_lance" -> { // 충격 고리를 차례로 꿰고 지나가, 닿은 곳에서 크게 퍼진다
                for (int i = 1; i <= 6; i++) of("shock", by(c, d, r * i / 6, 1), i % 2 == 0 ? COMET : THUNDER).rot(Shapes.face(Y, d.toVector3f())).size(2).grow(5.2).life(12).delay(i).show();
                for (int i = 0; i < 2; i++) of("shock", by(c, d, r, 0.15 + 0.1 * i), i == 0 ? COMET : STAR).rot(Shapes.flat(d)).size(1).grow(8 - 2.5 * i).life(16).delay(7 + 3 * i).show();
                sound(c, Sound.ITEM_TRIDENT_RIPTIDE_3, 1, 0.8);
            }
            case "titan_fall" -> { // 주먹이 닿은 뒤 봉우리가 두 겹으로 밀려 나간다
                for (int i = 0; i < 20; i++) {
                    boolean in = i < 8;
                    var a = around(in ? 45 * i : 30 * i + 15);
                    of("peak", by(c, a, r * (in ? 0.62 : 1), -0.1), i % 2 == 0 ? MAGMA : EARTH).rot(Shapes.stand(a)).size(in ? 1.7 : 2.1, in ? 1.2 : 1.9).pivot(-0.5).life(30).delay(in ? 5 : 9 + i % 2).show();
                }
                spark(by(c, d, 3.6, 0.5), Particle.LAVA, 30, 1.6, 0);
                sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7, 0.5);
            }
            case "beheading" -> { // 적의 등 뒤에 처형자가 선다
                of("reaper", by(c, d, 6, 1.6), BLOOD).rot(Shapes.stand(d)).size(6).go(new Vector(0, 1.4, 0), 5).life(28).show();
                for (int k = -1; k <= 1; k += 2) of("reaper", by(by(c, d, 5, 1), right(d), 3.6 * k, 0), NIGHT).rot(Shapes.stand(d)).size(3.4).go(new Vector(0, 0.9, 0), 5).life(22).delay(3).show();
                dust(by(c, d, 2.7, 0.6), BLOOD, 60, 1);
                sound(c, Sound.ENTITY_WITHER_AMBIENT, 0.8, 0.6);
            }
            case "starfall_shot" -> {
                int t = s.hits() * 2 + READY + 8;
                of("zodiac", gate(p, at), VIOLET).rot(Shapes.face(d.toVector3f(), mul(d, 5).add(new Vector(0, -9, 0)).toVector3f())).size(2).grow(14).over(10).spin(-1.4).life(t).show();
                of("zodiac", up(at, 0.13), STAR).rot(Shapes.flat(d)).size(1).grow(r * 2.1).over(10).spin(1.4).life(t).show();
                sound(p.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, 1.4, 0.6);
            }
            case "star_bombard" -> {
                int t = s.hits() * 4 + 18;
                of("galaxy", up(at, 11.5), VIOLET).rot(Shapes.flat(d)).size(2).grow(r * 2.6).over(12).spin(4).life(t).show();
                of("galaxy", up(at, 10.6), STAR).rot(Shapes.flat(d)).size(1).grow(r * 1.4).over(12).spin(7).life(t).show();
                of("galaxy", up(at, 0.12), COMET).rot(Shapes.flat(d)).size(1).grow(r * 1.9).over(10).spin(-5).life(t).show();
                sound(at, Sound.BLOCK_BEACON_POWER_SELECT, 1.4, 0.6);
            }
            case "meteor" -> { // 떨어진 자리에 행성의 길 셋이 엇갈려 돈다
                var spot = by(at, d, 4, 0);
                int hit = fall("meteor");
                for (int i = -1; i <= 1; i++) of("orrery", up(spot, 4.4), i == 0 ? STAR : VIOLET).rot(Shapes.tilt(d, 38 * i)).size(1).grow(r * (i == 0 ? 0.75 : 0.6)).over(6).spin(i == 0 ? 7 : -9 * i).life(16).delay(hit).show();
                of("orrery", up(spot, 0.2), COMET).rot(Shapes.flat(d)).size(2).grow(r * 2.4).over(8).spin(3).life(24).delay(hit).show();
                sound(spot, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7, 0.6);
            }
            case "spirit_orbs" -> {
                int t = (int) (s.durationSec() * 20);
                of("astrolabe", c, VIOLET).rot(Shapes.flat(SOUTH)).size(4.8).spin(1.6).follow(p, new Vector(0, 0.12, 0)).life(t).show();
                of("astrolabe", c, STAR).rot(Shapes.flat(SOUTH)).size(2.4).spin(-2.6).follow(p, new Vector(0, 3.9, 0)).life(t).show();
                of("astrolabe", up(c, 0.2), ICE).rot(Shapes.flat(d)).size(1).grow(11).over(8).spin(5).life(16).show();
                sound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.6, 0.8);
            }
            // ── 영웅 ──
            case "bulwark" -> { for (int i = 0; i < 12; i++) { var a = around(30 * i + 15 - c.getYaw()); of("wall", by(c, a, 4.6, -0.9), i % 2 == 0 ? GOLD : STEEL).rot(Shapes.stand(a)).size(2.2, 0.9).go(new Vector(0, 1.2, 0), 4).life(26).delay(6 + i / 2).show(); } }
            case "sanctuary" -> of("holy", c, LIGHT).rot(Shapes.flat(SOUTH)).size(r * 1.1).spin(-2.4).follow(p, new Vector(0, 4.8, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
            case "light_barrier" -> { for (int i = 0; i < 16; i++) { var a = around(22.5 * i); of("feather", by(c, a, 1.4, 0.2), i % 2 == 0 ? HOLY : GOLD).rot(Shapes.stand(a)).size(0.7).spin(7).go(mul(a, 2.2).add(new Vector(0, i % 2 == 0 ? 0.4 : 3.4, 0)), 16).life(20).delay(i % 4).show(); } }
            case "inferno_wheel" -> {
                of("wheel", c, FIRE).rot(Shapes.flat(SOUTH)).size(r * 1.5).spin(30).follow(p, new Vector(0, 3.2, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
                of("wheel", c, BLOOD).rot(Shapes.flat(SOUTH)).size(r * 2.7).spin(-14).follow(p, new Vector(0, 0.12, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
            }
            case "executioner" -> { for (int i = 0; i < 8; i++) { var a = around(45 * i); of("brand", by(by(c, d, 2.7, 0.15), a, 1.6, 0), i % 2 == 0 ? EMBER : BLOOD).rot(Shapes.flat(a)).size(0.8).grow(1.7).go(mul(a, 1.9), 7).life(22).delay(fall("executioner")).show(); } }
            case "blade_storm" -> {
                int t = s.hits() * 3 + 8;
                of("shuriken", c, STEEL).rot(Shapes.flat(SOUTH)).size(r * 1.7).spin(-24).follow(p, new Vector(0, 0.14, 0)).life(t).show();
                of("shuriken", c, SHADE).rot(Shapes.flat(SOUTH)).size(r * 0.9).spin(32).follow(p, new Vector(0, 3.2, 0)).life(t).show();
            }
            case "phantom_rush" -> { // 멈춘 자리에서 박쥐 떼가 소용돌이쳐 오른다
                var end = by(c, d, r, 0);
                for (int i = 0; i < 14; i++) { var a = around(51 * i); of("bat", by(end, a, 1.8, 0.2), i % 3 == 0 ? BLOOD : NIGHT).billboard().size(1.4, 1.1).go(mul(around(51 * i + 100), 2.4).add(new Vector(0, 3.4, 0)), 14).life(16).delay(7 + i / 2).show(); }
            }
            case "whirl_spear" -> of("gust", c, COMET).rot(Shapes.flat(SOUTH)).size(r * 2.4).spin(-15).follow(p, new Vector(0, 3.7, 0)).life(s.hits() * Skills.FIELD_PULSE).show();
            case "vortex_spear" -> {
                of("spiral", up(at, 4.2), COMET).rot(Shapes.flat(d)).size(r * 1.1).grow(0.8).spin(-28).go(new Vector(0, -3.4, 0), 20).life(20).show();
                of("spiral", up(at, 0.2), COMET).rot(Shapes.flat(d)).size(1).grow(r * 1.9).over(8).spin(20).life(14).delay(20).show();
            }
            case "blood_cyclone" -> { for (int i = 0; i < 4; i++) of("twinaxe", c, i % 2 == 0 ? BLOOD : MAGMA).rot(Shapes.face(Z, Y)).size(1.5).orbit(p, r * 0.95, 0.35, 90 * i, -17).life(s.hits() * Skills.FIELD_PULSE).show(); }
            case "war_drum" -> {
                for (int i = 0; i < 6; i++) of("drum", by(c, around(60 * i), 3.2, 0.13), i % 2 == 0 ? MAGMA : RAGE).rot(Shapes.flat(around(60 * i))).size(0.4).grow(1.5).over(4).life(34).delay(2 + i * 3).show();
                of("ring", up(c, 0.2), EMBER).rot(Shapes.flat(SOUTH)).size(r * 2.4).life(18).delay(26).show();
            }
            case "arrow_rain" -> { for (int i = 0; i < 12; i++) { var a = around(30 * i); of("glint", by(at, a, r * 0.9, 0.3), i % 3 == 0 ? COMET : STAR).billboard().size(0.7).spin(6).go(mul(around(30 * i + 100), 1.8).add(new Vector(0, 0.8, 0)), 30).life(READY + 2 * s.hits()).delay(i / 2).show(); } }
            case "storm_field" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("tornado", at, STEEL).billboard().size(2.4, 6.4).pivot(-0.45).life(t).show();
                for (int i = 0; i < 4; i++) of("tornado", by(at, around(90 * i), r * 0.9, 0), GALE).billboard().size(1.1, 2.2).pivot(-0.45).go(mul(around(90 * i + 120), r * 0.8), Math.min(59, t)).life(t).delay(3).show();
            }
            case "ward" -> { for (int i = 0; i < 6; i++) of("hex", c, i % 2 == 0 ? HOLY : COMET).billboard().size(0.2).grow(0.9).over(6).orbit(p, 1.7, 3.5, 60 * i, 5).life(46).show(); }
            case "blizzard" -> {
                int t = s.hits() * Skills.FIELD_PULSE;
                of("frost", up(at, 0.16), COMET).rot(Shapes.flat(around(20))).size(r * 1.1).life(t).delay(4).show();
                for (int i = 0; i < 5; i++) of("cloud", by(at, around(72 * i), r * 0.85, 6.2), STEEL).billboard().size(3.4, 2.4).go(mul(around(72 * i - 130), r * 0.7), Math.min(59, t)).life(t).show();
            }
            case "gravity_orb" -> {
                of("accretion", up(at, 1.4), VIOLET).rot(Shapes.tilt(d, -52)).size(r * 1.1).grow(1.2).spin(-18).life(20).show();
                of("hole", up(at, 0.14), VOID).rot(Shapes.flat(d)).size(1).grow(r * 1.3).over(10).life(24).show();
            }
            default -> { }
        }
    }

    /** 권능 연계의 마무리. Skills.LINK_FALL 틱 뒤에 맞는다 */
    void link(Player p, RpgConfig.Link l, Location at) {
        var d = ahead(p.getLocation());
        int hit = Skills.LINK_FALL;
        double r = l.range();
        switch (l.id()) {
            case "dawn_bell" -> {
                of("bell", up(at, 5), GOLD).rot(Shapes.stand(d)).size(2.6).go(new Vector(0, -1.6, 0), hit).life(22).show();
                sound(at, Sound.BLOCK_BELL_USE, 1.6, 0.6);
            }
            case "hot_anvil" -> {
                drop("anvil", up(at, 0.85), 2.6, 2.6, 5, hit, 18, MAGMA, d, 0);
                sound(at, Sound.BLOCK_ANVIL_LAND, 0.7, 0.7);
            }
            case "spider_net" -> {
                of("web", up(at, 0.15), SHADE).rot(Shapes.flat(d)).size(1).grow(r * 2).over(hit).life(24).show();
                sound(at, Sound.BLOCK_COBWEB_PLACE, 1.4, 0.7);
            }
            case "anchor_fall" -> {
                drop("anchor", up(at, 1.2), 2.4, 3.2, 6, hit, 18, TIDE, d, 0);
                sound(at, Sound.ITEM_TRIDENT_HIT_GROUND, 1.4, 0.6);
            }
            case "tree_rings" -> {
                of("annual", up(at, 0.13), WOOD).rot(Shapes.flat(d)).size(0.8).grow(r * 2).over(hit).life(22).show();
                sound(at, Sound.BLOCK_WOOD_BREAK, 1.6, 0.6);
            }
            case "kite_dive" -> {
                of("kite", by(at, d, -4, 6.4), WIND).rot(Shapes.tilt(d.clone().multiply(4).setY(-5.4), 180)).size(2.2).go(d.clone().multiply(4).setY(-5.4), hit).life(16).show();
                sound(at, Sound.ENTITY_PHANTOM_SWOOP, 1.2, 1.4);
            }
            case "still_glass" -> {
                of("hourglass", up(at, 3.7), VIOLET).rot(Shapes.stand(d)).size(1.9).spin(180.0 / 20).life(20).show();
                sound(at, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 1.6, 0.6);
            }
            default -> throw new IllegalArgumentException("그림이 없는 연계: " + l.id());
        }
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

    private static org.joml.Quaternionf wingSide(int i) { return Shapes.face(new org.joml.Vector3f(0, 1, 0), new org.joml.Vector3f(0, 0, i == 0 ? -1 : 1)); }
    private static Vector wingSpot(int i, double wide) { return new Vector(i == 0 ? -wide : wide, 1.7, -0.45); }

    // ── 아군에게 걸리는 것 ──

    /** 보호막, 방호, 회복, 강화를 받은 사람마다 */
    void bless(Player ally, SkillDef s, boolean self) {
        var c = ally.getLocation();
        switch (s.id()) {
            case "light_barrier" -> {
                for (int i = 0; i < 2; i++) of("wing", c, HOLY).rot(wingSide(i)).size(0.6).grow(3.2).over(6).life(26).wear(ally, wingSpot(i, 1.45)).show();
                for (int i = 0; i < 4; i++) of("feather", c, i % 2 == 0 ? GOLD : HOLY).size(0.55).orbit(ally, 1, 0.45, 90 * i, 5).life((int) (s.durationSec() * 20)).show();
            }
            case "heal" -> { for (int i = 0; i < 5; i++) of("plus", by(c, around(72 * i), 0.9, 0.1), LIFE).billboard().size(0.36).go(new Vector(0, 2.4, 0), 16).life(19).delay(i * 3).show(); }
            case "rally" -> {
                of("laurel", c, GOLD).rot(Shapes.flat(SOUTH)).size(1.3).spin(4).follow(ally, new Vector(0, 2.3, 0)).life(34).show();
                ally.getWorld().spawnParticle(Particle.HEART, up(c, 2.2), 3, 0.4, 0.3, 0.4);
            }
            case "bulwark" -> { if (!self) of("wall", c, GOLD).rot(Shapes.stand(SOUTH)).size(1.2, 0.8).life(20).wear(ally, new Vector(0, 0.4, 1)).show(); }
            case "ward" -> { if (!self) of("hex", c, VIOLET).rot(Shapes.flat(SOUTH)).size(1.2).spin(4).life(24).follow(ally, new Vector(0, 2.4, 0)).show(); }
            case "spear_wall" -> { if (!self) for (int i = -1; i <= 1; i++) of("spear", by(c, around(120 * i), 0.9, -1.4), TIDE).rot(Shapes.stand(around(120 * i))).size(2).go(new Vector(0, 1.6, 0), 3).life(20).show(); }
            case "war_drum" -> of("drum", c, RAGE).billboard().size(0.8).life(20).follow(ally, new Vector(0, 2.8, 0)).show();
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
            case "sword_wave" -> { // 세로로 선 큰 검기와 뒤따르는 엇갈린 검기
                out.add(of("arc", from, HOLY).rot(Shapes.tilt(dir, 90)).size(3.4).grow(5).go(way, ticks).life(ticks + 5));
                out.add(of("arc", from, GOLD).rot(Shapes.tilt(dir, 240)).size(1.6).grow(3).go(way, ticks).life(ticks + 5).delay(2));
            }
            case "ember_wave" -> {
                out.add(of("phoenix", by(from, dir, 0.6, -0.5), FIRE).rot(Shapes.tilt(dir, 0)).size(1.6).grow(3.6).go(way, ticks).life(ticks + 4));
                for (int i = 1; i <= 6; i++) spark(from.clone().add(mul(way, i / 6.0)).subtract(0, 0.6, 0), Particle.FLAME, 5, 0.25, 0.02);
            }
            case "piercing_ray" -> { // 창끝에서 끝까지 한 번에 그어지는 빛줄기. 실처럼 가늘어지며 사라진다
                for (var x : cross("beam", by(from, dir, 1.6, -0.35), dir, 1.5, len, -0.5, COMET, 11)) out.add(x.grow(0.08, len).over(10));
            }
            case "earth_split" -> {
                var flat = new Vector(dir.getX(), 0, dir.getZ()).normalize();
                int n = (int) Math.max(3, len / 1.1);
                for (int i = 1; i <= n; i++) {
                    var at = Boss.ground(from.clone().add(mul(flat, len * i / n)));
                    double h = 0.6 + 1.1 * i / n;
                    for (int k = -1; k <= 1; k += 2) {
                        var lean = mul(right(flat), 0.7 * k).add(UP);
                        out.add(of("rock", by(at, right(flat), 0.5 * k, -h), i % 2 == 0 ? EARTH : MAGMA).rot(Shapes.face(lean.toVector3f(), mul(flat, -1).toVector3f())).size(0.9, h).pivot(-0.5).go(new Vector(0, h, 0), 2).life(20).delay(ticks * i / n));
                    }
                }
            }
            case "piercing_shot" -> launch(out, "drillwind", from, dir, len, ticks, 3.4, 2.2, GALE);
            case "volley" -> {
                launch(out, "moonblade", from, dir, len, ticks, 2.4, 1.6, GALE);
                out.remove(1); // 칼날은 눕힌 한 장만 쓴다
            }
            case "knife_fan" -> { for (var x : cross("knife", from, dir, 1.2, 2.1, 0.2, SHADE, ticks + 1)) out.add(x.go(way, ticks)); }
            case "arrow_rain" -> { for (var x : cross("glint", from, dir, 1.8, 1.8, 0.3, STAR, ticks + 1)) out.add(x.go(way, ticks)); }
            case "starfall_shot" -> { for (var x : cross("shootingstar", from, dir, 3, 3, 0.25, rnd().nextBoolean() ? STAR : COMET, ticks + 1)) out.add(x.go(way, ticks)); }
            case "poison_arrow" -> launch(out, "toxin", from, dir, len, ticks, 2.4, 1.4, VENOM);
            case "gale_leap" -> launch(out, "galeball", from, dir, len, ticks, 2.8, 2, GALE);
            case "storm_field" -> launch(out, "stormball", from, dir, len, ticks, 2.6, 1.8, STEEL);
            case "snare_trap" -> launch(out, "vineseed", from, dir, len, ticks, 2.2, 1.6, WOOD);
            case "star_bombard" -> launch(out, "starbeam", from, dir, len, ticks, 3.2, 0, STAR);
            default -> { }
        }
        out.forEach(Shapes.Shape::show);
        return out;
    }

    /** 활에서 나가는 한 발. 눈앞을 가리지 않게 활을 든 손의 앞에서 나와 노린 자리로 모인다. eye: 쏜 사람에게 보이는 뒷모습의 크기, 없으면 0 */
    private void launch(List<Shapes.Shape> out, String id, Location from, Vector dir, double len, int ticks, double size, double eye, int[] c) {
        var end = from.clone().add(mul(dir, len));
        var start = by(by(from, dir, Math.min(2.4, len / 2), -0.25), right(ahead(from)), 0.4, 0);
        var way = end.toVector().subtract(start.toVector());
        for (var x : cross(id, start, way, size, size, 0.25, c, ticks + 1)) out.add(x.go(way, ticks));
        if (eye > 0) out.add(of(id + "eye", start, c).rot(Shapes.face(Y, mul(way, -1).toVector3f())).size(eye).go(way, ticks).life(ticks + 1));
    }

    private void pop(String id, Location at, double size, int[] c) { of(id + "pop", at, c).billboard().size(size).life(9).show(); }

    /** 활 평타의 바람 촉. 치명타는 금빛이다 */
    List<Shapes.Shape> dart(Location from, Vector dir, double len, int ticks, boolean crit) {
        var out = new ArrayList<Shapes.Shape>();
        launch(out, "dart", from, dir, len, ticks, crit ? 2.6 : 2.1, crit ? 1.2 : 0.9, crit ? GOLD : GALE);
        out.forEach(Shapes.Shape::show);
        return out;
    }

    void dartHit(Location at, boolean crit) { pop("dart", at, crit ? 2.4 : 1.6, crit ? GOLD : GALE); }

    /** 날아가던 것이 맞거나 떨어진 자리 */
    void struck(SkillDef s, Location at) {
        switch (s.id()) {
            case "knife_fan" -> spark(at, Particle.CRIT, 8, 0.2, 0.2);
            case "volley" -> pop("moonblade", at, 1.9, GALE);
            case "piercing_shot" -> pop("drillwind", at, 3, GALE);
            case "arrow_rain" -> pop("glint", up(at, 0.2), 1.3, STAR);
            case "starfall_shot" -> pop("shootingstar", up(at, 0.3), 2.4, STAR);
            case "poison_arrow" -> {
                of("skull", up(at, 0.8), VENOM).billboard().size(0.6).grow(2).over(4).go(new Vector(0, 1, 0), 12).life(20).show();
                for (int i = 0; i < 10; i++) { var a = around(36 * i); of("spore", by(at, a, 0.4, -0.4), i % 3 == 0 ? SHADE : VENOM).billboard().size(0.5).grow(1.3).go(mul(a, 1.9).add(new Vector(0, 0.5, 0)), 12).life(22).delay(i % 3).show(); }
            }
            case "earth_split" -> dust(at, EARTH, 14, 0.5);
            default -> { }
        }
    }

    // ── 여러 번 치는 것 ──

    /** n: 1부터. 장판은 가운데, 연타와 소환수의 공격은 맞는 자리, 포격은 떨어질 자리 */
    void beat(Player p, SkillDef s, Location at, int n) {
        var d = ahead(p.getLocation());
        double r = s.range();
        switch (s.id()) {
            case "sanctuary" -> { for (int i = 0; i < 3; i++) of("pillar", by(at, around(n * 47 + 120 * i), r * 0.85, 0), LIGHT).rot(Shapes.stand(around(n * 47 + 120 * i))).size(0.6, 2).grow(0.05, 3.2).pivot(-0.5).life(8).show(); }
            case "heaven_swords" -> drop("sword", up(at, 0.6), 2.6, 2.6, 4, 2, 9, n % 2 == 0 ? HOLY : GOLD, d, 0);
            // 어느 쪽에서 봐도 보이게 화면을 향한다. 좌우로 엇갈려 긋는다
            case "flurry" -> of("claw", at, n % 2 == 0 ? SHADE : STEEL).billboard().rot(new org.joml.Quaternionf().rotateZ((float) Math.toRadians(n % 2 == 0 ? 80 : 0) + rnd().nextFloat(-0.4f, 0.4f))).size(2.2).life(6).show();
            case "blade_storm" -> { for (int i = 0; i < 4; i++) { var a = around(n * 35 + 90 * i); of("shuriken", by(p.getLocation(), a, 0.8, 0.6), i % 2 == 0 ? SHADE : STEEL).rot(Shapes.flat(SOUTH)).size(1.1).spin(38).go(mul(around(n * 35 + 90 * i + 25), r * 0.75), 7).life(9).show(); } }
            case "moonless" -> {
                of("streak", at, n % 3 == 0 ? BLOOD : SHADE).billboard().rot(Shapes.face(new org.joml.Vector3f(rnd().nextFloat(-1, 1), rnd().nextFloat(-1, 1) + 0.01f, 0), Z)).size(0.35, 3.6).life(5).show();
                if (n % 2 == 0) of("eye", up(at, 1.6).add(mul(right(d), rnd().nextDouble(1, 2.6) * (n % 4 == 0 ? 1 : -1))).add(mul(d, 1.2)), n % 4 == 0 ? BLOOD : SHADE).billboard().size(1).life(14).show();
            }
            case "venom_blade" -> { for (int i = 0; i < 2; i++) of("bubble", at.clone().add(rnd().nextDouble(-0.6, 0.6), rnd().nextDouble(-0.6, 0.3), rnd().nextDouble(-0.6, 0.6)), VENOM).billboard().size(rnd().nextDouble(0.25, 0.5)).go(new Vector(0, 1.2, 0), 12).life(14).delay(i * 3).show(); }
            case "poison_arrow" -> of("spore", at.clone().add(rnd().nextDouble(-0.9, 0.9), rnd().nextDouble(-0.6, 0.6), rnd().nextDouble(-0.9, 0.9)), VENOM).billboard().size(0.5).grow(1).life(12).show();
            case "shadow_clones" -> {
                var a = around(rnd().nextInt(360)).add(new Vector(0, rnd().nextDouble(-0.3, 0.7), 0)).normalize();
                of("sabre", at.clone().subtract(mul(a, 1.8)), SHADE).rot(Shapes.tilt(a, 60)).size(2.3).go(mul(a, 3.6), 4).life(6).show();
            }
            case "returning_spear" -> of("ripple", at, TIDE).rot(Shapes.stand(d)).size(1.9).life(8).show();
            case "axe_throw" -> of("gouge", at, RAGE).billboard().size(1.8).life(8).show();
            case "blood_cyclone" -> dust(by(at, around(rnd().nextInt(360)), r * 0.6, 0.8), BLOOD, 10, 0.4);
            case "storm_field" -> { var a = around(n * 80); of("tornado", by(at, a, r * 0.7, 0), n % 2 == 0 ? WIND : STEEL).billboard().size(1.2, 1.5).pivot(-0.45).go(mul(around(n * 80 + 110), r * 0.9), 12).life(14).show(); }
            case "star_bombard" -> { // 그림의 위쪽이 앞이라 거꾸로 세워 떨어뜨린다
                var down = new Vector(0, -9, 0);
                for (var x : cross("starbeam", up(at, 9.6), down, 3.6, 3.6, 0.3, n % 2 == 0 ? STAR : VIOLET, 10)) x.go(down, 8).show();
            }
            case "blizzard" -> {
                for (int i = 0; i < 4; i++) {
                    var spot = by(at, around(rnd().nextInt(360)), r * Math.sqrt(rnd().nextDouble()) * 0.8, 0);
                    drop("icicle", up(spot, 0.8), 0.6, 1.7, 4, 4, 12, ICE, around(rnd().nextInt(180)), i * 2);
                    of("snow", up(spot, 3.6), ICE).billboard().size(0.45).spin(6).go(new Vector(rnd().nextDouble(-1.5, 1.5), -3.2, rnd().nextDouble(-1.5, 1.5)), 14).life(15).delay(i).show();
                }
                at.getWorld().spawnParticle(Particle.SNOWFLAKE, up(at, 2), 24, r / 2, 1.4, r / 2, 0.04);
            }
            case "spirit_orbs" -> {
                var from = by(p.getLocation(), around(n * 120), 1.5, 2.6);
                of("sprite", from, new int[][]{ICE, STAR, VIOLET}[n % 3]).billboard().size(0.8).go(at.toVector().subtract(from.toVector()), 4).life(7).show();
            }
            default -> { }
        }
    }

    // ── 내려앉고, 터지고, 되받아치는 순간 ──

    void land(Player p, SkillDef s, Location at) {
        var d = ahead(p.getLocation());
        double r = s.range();
        switch (s.id()) {
            case "shield_bash" -> of("buckler", up(at, 0.3), HOLY).rot(Shapes.flat(d)).size(r).grow(r * 2.2).spin(-9).life(9).show();
            case "counter_stance" -> { // 한 바퀴, 거꾸로 또 한 바퀴
                of("reprisal", up(at, 0.75), HOLY).rot(Shapes.flat(d)).size(r * 1.9).life(9).show();
                of("reprisal", up(at, 0.35), GOLD).rot(Shapes.face(d.toVector3f(), new org.joml.Vector3f(0, -1, 0))).size(r * 2.2).life(10).delay(3).show();
            }
            case "ember_dive" -> {
                of("sunflare", up(at, 0.12), FIRE).rot(Shapes.flat(d)).size(r * 2).spin(2).life(16).show();
                of("sunflare", up(at, 0.24), EMBER).rot(Shapes.flat(d)).size(r * 1.2).spin(-4).life(14).delay(4).show();
                of("sunflare", up(at, 0.18), BLOOD).rot(Shapes.flat(around(11))).size(r * 1.4).grow(r * 3).spin(-1).life(18).delay(5).show();
                for (int i = 0; i < 8; i++) spark(by(at, around(45 * i), r * 0.75, 0.3), Particle.LAVA, 2, 0.2, 0); // 연기가 눈앞에 오르지 않게 둘레에서만
            }
            case "skyward" -> {
                for (int k = 0; k < 2; k++) of("trident", by(at, d, 1.8, 6.5), COMET).rot(Shapes.face(new org.joml.Vector3f(0, -1, 0), (k == 0 ? d : right(d)).toVector3f())).size(3).go(new Vector(0, -5.2, 0), 2).life(16).show();
                for (int i = 0; i < 6; i++) { var a = around(60 * i); of("trident", by(at, a, r * 0.85, 6), TIDE).rot(Shapes.face(new org.joml.Vector3f(0, -1, 0), a.toVector3f())).size(1.9).go(new Vector(0, -5.1, 0), 3).life(16).delay(3 + i % 3).show(); }
                for (int i = 0; i < 8; i++) { var a = around(45 * i); of("splash", by(at, a, r * 0.75, 0), TIDE).rot(Shapes.stand(a)).size(1.6, 1).pivot(-0.45).life(11).delay(2 + i % 2).show(); }
            }
            case "gale_leap" -> {
                for (int i = 0; i < 16; i++) { var a = around(22.5 * i); of("leaf", by(at, a, 0.7, 0.3), i % 3 == 0 ? WOOD : WIND).rot(Shapes.tilt(around(22.5 * i + 50), 30)).size(1.1).spin(12).go(mul(around(22.5 * i + 35), r).add(new Vector(0, 0.5, 0)), 10).life(14).delay(i % 3).show(); }
            }
            case "quake" -> { // 땅이 판째로 들려 바깥으로 기운다
                for (int i = 0; i < 15; i++) {
                    boolean in = i >= 9;
                    var a = around(in ? 60 * i : 40 * i);
                    of("slab", by(at, a, r * (in ? 0.4 : 0.85), -0.5), i % 2 == 0 ? EARTH : MAGMA).rot(Shapes.face(a.toVector3f(), mul(a, in ? -0.25 : -0.7).add(UP).toVector3f())).size(in ? 1.5 : 2.2).go(new Vector(0, in ? 0.65 : 1, 0), 3).life(30).delay(in ? 0 : 3).show();
                }
                for (int i = 0; i < 14; i++) { var a = around(360.0 / 14 * i); of("slab", by(at, a, r * 1.25, -0.5), i % 2 == 0 ? MAGMA : EARTH).rot(Shapes.face(a.toVector3f(), mul(a, -1.1).add(UP).toVector3f())).size(1.5).go(new Vector(0, 0.8, 0), 3).life(24).delay(7 + i % 2).show(); }
                for (int i = 0; i < 8; i++) spark(by(at, around(45 * i), r * 0.8, 0.3), Particle.LAVA, 3, 0.2, 0);
            }
            case "star_bombard" -> pop("starbeam", up(at, 0.6), 2.8, STAR);
            case "titan_fall" -> dust(by(at, d, 3.6, 0.3), EARTH, 40, 1.1);
            case "executioner" -> of("brand", by(at, d, 2.7, 0.13), FIRE).rot(Shapes.flat(d)).size(3.4).grow(4.4).over(3).life(28).show();
            case "vortex_spear" -> {
                for (int i = 0; i < 5; i++) { var a = around(72 * i); of("tentacle", by(at, a, 1.1, 0), i % 2 == 0 ? TIDE : VIOLET).rot(Shapes.stand(a)).size(1, 0.3).grow(1.2, 2.5).over(4).pivot(-0.5).life(18).delay(i % 3).show(); }
            }
            case "gravity_orb" -> { of("accretion", up(at, 1.4), VOID).rot(Shapes.tilt(d, 24)).size(1).grow(5).spin(-20).life(9).show(); of("accretion", up(at, 0.2), VIOLET).rot(Shapes.flat(d)).size(1.5).grow(r * 1.9).spin(14).life(13).show(); }
            case "meteor" -> { // 땅에 눕힌 큰 섬광 둘
                of("burst", by(at, d, 4, 0.14), VIOLET).rot(Shapes.flat(d)).size(r * 1.8).life(14).show();
                of("burst", by(at, d, 4, 0.3), STAR).rot(Shapes.flat(around(20))).size(r * 1.1).life(11).delay(3).show();
            }
            case "snare_trap" -> { // 양쪽 톱니가 일어서며 맞물린다
                for (int k = -1; k <= 1; k += 2) {
                    var a = mul(d, k);
                    of("jaw", up(at, 0.16), WOOD).rot(Shapes.flat(a)).rotTo(Shapes.face(mul(a, 0.12).add(UP).toVector3f(), a.toVector3f())).size(3.4).over(3).life(26).show();
                }
            }
            default -> { }
        }
        if (QUAKES.contains(s.id())) debris(at, r);
    }

    /** 땅을 때려 블록 조각이 튀는 권능 */
    private static final Set<String> QUAKES = Set.of("shield_bash", "ground_smash", "ember_dive", "skyward", "quake", "titan_fall", "executioner", "meteor");

    /** 배후 습격 */
    void backstab(Location from, Location to, LivingEntity foe) {
        var mid = up(foe.getLocation(), foe.getHeight() / 2);
        var d = ahead(to);
        spark(up(from, 1), Particle.SMOKE, 24, 0.35, 0.03);
        // 적의 뒤에서 낫이 한 번 돈다
        of("scythe", mid.clone().add(mul(d, 0.5)), SHADE).rot(Shapes.stand(d).rotateZ(1.3f)).rotTo(Shapes.stand(d).rotateZ(-1.1f)).size(3).over(5).life(11).show();
        of("scythe", mid.clone().add(mul(d, 0.7)), BLOOD).rot(Shapes.stand(d).rotateZ(-1.5f)).rotTo(Shapes.stand(d).rotateZ(1.2f)).size(3.6).over(5).life(11).delay(4).show();
        dust(mid, BLOOD, 24, 0.5);
    }

    /** 두 점을 잇는 번개 한 줄기 */
    void bolt(SkillDef s, Location a, Location b, boolean hit) {
        boolean sky = s.id().equals("thunder_spear");
        var c = sky ? THUNDER : VIOLET;
        var way = b.toVector().subtract(a.toVector());
        double len = way.length();
        if (len > 0.3) for (var x : sky ? cross("bolt", a, way, 1.2, len, -0.5, c, 7) : cross("circuit", a, way, 0.8, len, -0.5, c, 8)) x.show();
        if (!hit) return;
        if (sky) { // 창으로 부른 번개는 하늘에서도 떨어진다
            var g = Boss.ground(b);
            for (int k = 0; k < 2; k++) of("bolt", g, THUNDER).rot(Shapes.stand(around(90 * k))).size(1.5, 9).pivot(-0.5).life(6).delay(1).show();
            of("thunderhead", up(g, 9), THUNDER).billboard().size(5.4, 3.2).life(16).show();
            for (int i = 0; i < 3; i++) { var side = around(rnd().nextInt(360)); of("bolt", by(g, side, rnd().nextDouble(1.4, 2.6), 0), COMET).rot(Shapes.stand(side)).size(0.7, 8.4).pivot(-0.5).life(4).delay(3 + 2 * i).show(); }
        }
        b.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, b, 10, 0.3, 0.4, 0.3, 0.1);
    }

    /** 땅을 때린 조각. 갈라진 땅의 블록이 튄다 */
    private void debris(Location at, double r) {
        var ground = at.getBlock().getRelative(0, -1, 0).getType();
        at.getWorld().spawnParticle(Particle.BLOCK, up(at, 0.3), 50, r / 2, 0.2, r / 2, 0.15, (ground.isSolid() ? ground : Material.STONE).createBlockData());
    }
}
