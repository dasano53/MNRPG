package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import static kr.jhrpg.plugin.Weapons.line;

/**
 * 월척: 물고기를 낚다 가끔 큰 놈이 함께 걸린다. 묵직한 손맛이 먼저 오고, 잠시 뒤 물 위로 튀어 오르며 이름과 길이가 나온다.
 * 물마다 낮과 밤에 다른 놈이 산다. 길수록 비싸게 팔리고(바로 골드로 받는다), 종류마다 서버에서 가장 긴 기록이 남는다(Progress). /월척
 */
final class Angling implements CommandExecutor {
    /** id: <물>_<day|night>. 기록과 그림(tools/gen_fish.py)의 이름이라 바꾸지 않는다. 길이는 mm, price 는 평균 값 */
    record Fish(String id, String name, int min, int max, int price) {
        /** luck 0~1. 큰 놈일수록 드물다 */
        int size(double luck) { return (int) Math.round(min + (max - min) * luck * luck); }

        /** 가장 작으면 평균의 0.6배, 가장 크면 1.8배. size 가 고르게 뽑은 수의 제곱을 따르므로 평균은 price 다 */
        long worth(int size) { return Math.round(price * (0.6 + 1.2 * (size - min) / (max - min))); }
    }

    /** r 이 0 이면 자리가 정해지지 않은 물 (바다, 민물) */
    record Water(String id, String name, int x, int z, int r, Fish day, Fish night) {}

    record Config(double chance, List<Water> waters) {
        static Config load(FileConfiguration c) {
            double chance = c.getDouble("big-fish.chance", 0.03);
            if (chance < 0 || chance > 1) throw new IllegalArgumentException("jobs.yml: big-fish.chance 확률은 0~1");
            var waters = new ArrayList<Water>();
            var sec = c.getConfigurationSection("big-fish.waters");
            if (sec != null) for (var id : sec.getKeys(false)) {
                var w = sec.getConfigurationSection(id);
                waters.add(new Water(id, w.getString("name", id), w.getInt("x"), w.getInt("z"), w.getInt("r"), fish(w, id, "day"), fish(w, id, "night")));
            }
            for (var need : List.of("sea", "fresh")) if (waters.stream().noneMatch(w -> w.id.equals(need))) throw new IllegalArgumentException("jobs.yml: big-fish.waters 에 " + need + " 가 있어야 함");
            return new Config(chance, List.copyOf(waters));
        }

        private static Fish fish(ConfigurationSection w, String water, String time) {
            var f = w.getConfigurationSection(time);
            if (f == null) throw new IllegalArgumentException("jobs.yml: big-fish.waters." + water + " 에 " + time + " 가 없음");
            var out = new Fish(water + "_" + time, f.getString("name", ""), f.getInt("min") * 10, f.getInt("max") * 10, f.getInt("price"));
            if (out.name.isEmpty() || out.min < 1 || out.max <= out.min || out.price < 1) throw new IllegalArgumentException("jobs.yml: " + out.id + " 의 name, min < max, price 를 확인하세요");
            return out;
        }

        private Water water(String id) { return waters.stream().filter(w -> w.id.equals(id)).findFirst().orElseThrow(); }
    }

    private static final TextColor SEA = TextColor.color(0x7FD8FF);
    /** 손맛이 온 뒤 모습을 드러낼 때까지, 물 위에 머무는 시간 (틱) */
    static final int WAIT = 30, SHOW = 50;

    private final JhRpgPlugin plugin;

    Angling(JhRpgPlugin plugin) { this.plugin = plugin; }

    private Config cfg() { return plugin.jobsConfig().big(); }

    /** 찌가 있는 곳의 물. 이름난 물이 아니면 대륙의 바다인지 민물인지로 나눈다 */
    Water water(Location at) {
        if (!Continent.here(at.getWorld())) return cfg().water("fresh");
        for (var w : cfg().waters) if (w.r > 0 && Math.hypot(at.getX() - w.x, at.getZ() - w.z) < w.r) return w;
        return cfg().water(plugin.continent().top(at.getBlockX(), at.getBlockZ()) < Continent.SEA ? "sea" : "fresh");
    }

    /** 물고기를 낚을 때마다. boost: 낚시 솜씨와 낚싯대의 행운 */
    void onCatch(Player p, Location hook, double boost) {
        if (ThreadLocalRandom.current().nextDouble() < cfg().chance * boost) hooked(p, hook, ThreadLocalRandom.current().nextDouble());
    }

    void hooked(Player p, Location hook, double luck) {
        var profile = plugin.profiles().get(p);
        if (profile == null) return;
        var water = water(hook);
        var fish = Relics.night(hook.getWorld()) ? water.night : water.day;
        int size = fish.size(luck);
        long gold = fish.worth(size);
        profile.addGold(gold); // 모습을 드러내기 전에 나가도 값은 받는다
        p.showTitle(Title.title(line("묵직하다!", SEA).decorate(TextDecoration.BOLD), line("무엇이 걸렸을까?", NamedTextColor.WHITE),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(WAIT * 50), Duration.ZERO)));
        p.playSound(p.getLocation(), Sound.ENTITY_FISHING_BOBBER_SPLASH, 1f, 0.6f);
        hook.getWorld().spawnParticle(Particle.SPLASH, hook, 40, 0.5, 0.1, 0.5);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> reveal(p, hook, water, fish, size, gold), WAIT);
    }

    private void reveal(Player p, Location hook, Water water, Fish fish, int size, long gold) {
        boolean best = plugin.progress().onFish(p, fish, size);
        leap(hook, fish, size);
        if (!p.isOnline()) return;
        // 큰 글자는 찌 위로 튀어 오른 물고기를 가리므로 아랫줄에만 적는다
        p.showTitle(Title.title(Component.empty(), line(fish.name + "  ", NamedTextColor.GOLD).append(line(cm(size), NamedTextColor.WHITE)).append(best ? line("  서버 최고 기록!", NamedTextColor.LIGHT_PURPLE) : Component.empty()),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(2200), Duration.ofMillis(400))));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.3f);
        p.sendMessage(line("[월척] ", SEA).append(line(water.name + "의 " + fish.name + " " + cm(size), NamedTextColor.WHITE)).append(line("  어시장에서 " + String.format(Locale.ROOT, "%,dG", gold) + "에 사 갔습니다.", NamedTextColor.YELLOW)));
    }

    /** 찌가 있던 자리에서 물고기가 튀어 올라 머물다 떨어진다 */
    private void leap(Location hook, Fish fish, int size) {
        var world = hook.getWorld();
        if (!hook.isChunkLoaded()) return;
        float scale = Math.clamp(size / 400f, 1.5f, 3.5f);
        var d = world.spawn(hook.clone().setRotation(0, 0), ItemDisplay.class, e -> {
            e.setItemStack(Town.prop("fish/" + fish.id));
            e.setBillboard(Display.Billboard.VERTICAL);
            e.setPersistent(false);
            e.setBrightness(new Display.Brightness(15, 15));
            pose(e, -0.6f, scale * 0.4f, 60);
        });
        world.spawnParticle(Particle.SPLASH, hook, 80, 0.6, 0.2, 0.6);
        world.playSound(hook, Sound.ENTITY_DOLPHIN_JUMP, 1f, 0.9f);
        var s = plugin.getServer().getScheduler();
        s.runTaskLater(plugin, () -> move(d, 8, 1f + scale * 0.6f, scale, 0), 2);
        s.runTaskLater(plugin, () -> move(d, 8, -0.8f, scale * 0.4f, -60), SHOW);
        s.runTaskLater(plugin, () -> {
            world.spawnParticle(Particle.SPLASH, hook, 40, 0.5, 0.1, 0.5);
            d.remove();
        }, SHOW + 9);
    }

    private static void move(ItemDisplay d, int ticks, float y, float scale, float tilt) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        pose(d, y, scale, tilt);
    }

    private static void pose(ItemDisplay d, float y, float scale, float tilt) {
        d.setTransformation(new Transformation(new Vector3f(0, y, 0), new Quaternionf().rotateZ((float) Math.toRadians(tilt)), new Vector3f(scale), new Quaternionf()));
    }

    static String cm(int size) { return String.format(Locale.ROOT, "%.1fcm", size / 10.0); }

    // ── /월척 ──

    @Override
    public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    void open(Player p) {
        var lines = new ArrayList<Component>();
        lines.add(line("물고기를 낚다 보면 가끔 월척이 함께 걸립니다.", NamedTextColor.WHITE));
        lines.add(line("물마다, 낮과 밤마다 다른 놈이 살고, 길수록 비싸게 팔립니다.", NamedTextColor.GRAY));
        for (var w : cfg().waters) {
            lines.add(Component.empty());
            lines.add(line(w.name, SEA));
            lines.add(row("낮  ", w.day));
            lines.add(row("밤  ", w.night));
        }
        plugin.ui().show(p, Board.Art.BIG_FISH, List.of(Ui.text(lines)), List.of(), 1, null);
    }

    private Component row(String time, Fish f) {
        var best = plugin.progress().fish(f.id);
        return line(time, NamedTextColor.GRAY).append(line(f.name + "  ", NamedTextColor.GOLD))
                .append(best == null ? line("기록 없음", NamedTextColor.GRAY) : line(cm(best.getValue()), NamedTextColor.YELLOW).append(line("  " + best.getKey(), NamedTextColor.WHITE)));
    }
}
