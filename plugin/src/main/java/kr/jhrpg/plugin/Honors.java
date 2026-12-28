package kr.jhrpg.plugin;

import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 기림길: 수도 광장을 두른 회랑(Landmarks.arcade)에 던전마다 한 칸씩, 보통 난이도를 처음 공략한 사람들이 그때의 차림으로 선 동상.
 * 모습은 Progress 가 첫 공략 기록과 함께 적는다. 회랑의 블록은 건드리지 않고, 사람이 가까이 있는 동안만 세워 둔다.
 */
@SuppressWarnings("UnstableApiUsage")
final class Honors {
    /** 한 칸에 세우는 동상 수. 토벌에 더 많이 왔으면 나머지는 이름만 센다 */
    static final int MAX = 8;
    private static final double R = 45.3, GAP = 1.35, NEAR = 100;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    /** 처음 공략한 순간의 이름, 스킨, 차림(SLOTS 차례) */
    record Look(String name, String skin, String sign, List<String> gear) {
        static Look of(Player p) {
            var skin = p.getPlayerProfile().getProperties().stream().filter(q -> q.getName().equals("textures")).findFirst().orElse(null);
            var gear = new ArrayList<String>();
            for (var slot : SLOTS) {
                var item = p.getInventory().getItem(slot);
                gear.add(item.isEmpty() ? "" : Base64.getEncoder().encodeToString(item.serializeAsBytes()));
            }
            return new Look(p.getName(), skin == null ? "" : skin.getValue(), skin == null || skin.getSignature() == null ? "" : skin.getSignature(), gear);
        }

        static Look read(Map<?, ?> m) {
            return new Look(String.valueOf(m.get("name")), String.valueOf(m.get("skin")), String.valueOf(m.get("sign")), ((List<?>) m.get("gear")).stream().map(String::valueOf).toList());
        }

        Map<String, Object> write() { return Map.of("name", name, "skin", skin, "sign", sign, "gear", gear); }

        private void wear(Mannequin m) {
            var profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)), name);
            if (!skin.isEmpty()) profile.setProperty(new ProfileProperty("textures", skin, sign.isEmpty() ? null : sign));
            m.setProfile(ResolvableProfile.resolvableProfile(profile));
            for (int i = 0; i < SLOTS.length; i++) if (!gear.get(i).isEmpty()) m.getEquipment().setItem(SLOTS[i], ItemStack.deserializeBytes(Base64.getDecoder().decode(gear.get(i))));
        }
    }

    private final JhRpgPlugin plugin;
    private final Map<String, List<Entity>> stands = new HashMap<>();

    Honors(JhRpgPlugin plugin) { this.plugin = plugin; }

    void start() { Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40, 40); }

    /** 그 칸을 치운다. 사람이 가까이 있으면 다음 차례에 새로 세운다 */
    void refresh(String dungeon) {
        var old = stands.remove(dungeon);
        if (old != null) old.forEach(Entity::remove);
    }

    void shutdown() { List.copyOf(stands.keySet()).forEach(this::refresh); }

    private void tick() {
        var w = Bukkit.getWorld(Continent.WORLD);
        if (w == null) return;
        var mid = at(w, 0, 0, 0);
        if (w.getPlayers().stream().noneMatch(p -> p.getLocation().distanceSquared(mid) < NEAR * NEAR)) {
            shutdown();
            return;
        }
        var all = List.copyOf(plugin.dungeonConfig().dungeons().values());
        for (int i = 0; i < all.size(); i++) {
            var id = all.get(i).id();
            var old = stands.get(id);
            if (old != null && old.stream().allMatch(Entity::isValid)) continue;
            double turn = turn(i, all.size());
            if (!loaded(w, turn)) continue;
            refresh(id);
            stands.put(id, stand(w, all.get(i), turn));
        }
    }

    /** 큰길이 지나는 네 곳을 비우고 남쪽부터 차례로 나눈 방향(라디안). 길에서 보이게 기둥 사이의 아치 한가운데로 맞춘다 (Landmarks.arcade 의 기둥 간격) */
    static double turn(int i, int count) {
        int each = Math.ceilDiv(count, 4);
        double turn = Math.toRadians(i / each * 90 + 99 + 72 * (i % each + 0.5) / each), arch = 4.2 / 44.5;
        if (turn > Math.PI) turn -= 2 * Math.PI; // 회랑은 -180~180도로 센다
        return (Math.floor(turn / arch) + 0.66) * arch;
    }

    private boolean loaded(World w, double turn) {
        for (double k = -MAX / 2.0; k <= MAX / 2.0; k += 2) {
            var at = at(w, R, turn + k * GAP / R, 0);
            if (!w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return false;
        }
        return true;
    }

    private List<Entity> stand(World w, DungeonConfig.DungeonDef def, double turn) {
        var out = new ArrayList<Entity>();
        var first = plugin.progress().record(def.id(), 0, true);
        var looks = plugin.progress().looks(def.id());
        int n = Math.max(1, looks.size()); // 아직 아무도 없으면 빈 단 하나
        for (int k = 0; k < n; k++) {
            double t = turn + (k - (n - 1) / 2.0) * GAP / R;
            out.add(w.spawn(at(w, R, t, 0), BlockDisplay.class, d -> {
                d.setPersistent(false);
                d.setBlock(Canvas.data("polished_deepslate_slab[type=bottom]"));
                d.setTransformation(new Transformation(new Vector3f(-0.5f, 0, -0.5f), new Quaternionf(), new Vector3f(1), new Quaternionf()));
            }));
            if (looks.isEmpty()) break;
            var look = looks.get(k);
            var at = at(w, R, t, 0.5);
            out.add(w.spawn(at, Mannequin.class, m -> {
                m.setPersistent(false);
                m.setInvulnerable(true);
                m.setImmovable(true);
                m.setGravity(false);
                m.setSilent(true);
                m.setCollidable(false);
                m.setDescription(null);
                m.setBodyYaw(at.getYaw());
                m.customName(Component.text(look.name(), NamedTextColor.YELLOW));
                m.setCustomNameVisible(true);
                look.wear(m);
            }));
        }
        int more = first == null ? 0 : first.players().size() - looks.size();
        var text = Component.text().append(line(def.name(), NamedTextColor.GOLD)).appendNewline().append(first == null
                ? line("첫 공략의 주인공을\n기다립니다", NamedTextColor.GRAY)
                : line("첫 공략 " + first.date() + "\n" + Records.time(first.sec()) + (more > 0 ? "  외 " + more + "명" : ""), NamedTextColor.WHITE)).build();
        out.add(w.spawn(at(w, R - 1.6, turn, 3.05), TextDisplay.class, d -> {
            d.setPersistent(false);
            d.text(text);
            d.setLineWidth(400);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setBackgroundColor(Color.fromARGB(150, 18, 22, 34));
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1), new Quaternionf()));
        }));
        return out;
    }

    private Location at(World w, double r, double turn, double up) {
        var c = plugin.continent().places.get("capital");
        var at = new Location(w, c.x() + 0.5 + Math.cos(turn) * r, c.y() + 1 + up, c.z() + 0.5 + Math.sin(turn) * r);
        if (r > 0) at.setDirection(new org.bukkit.util.Vector(-Math.cos(turn), 0, -Math.sin(turn))); // 광장 가운데를 본다
        return at;
    }
}
