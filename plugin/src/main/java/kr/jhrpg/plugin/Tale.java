package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Particle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 던전의 옛이야기. 길을 걷는 동안 한 줄씩 들리고(Dungeons), 보스가 그 가운데 하나를 물으면 이야기 속 등불 아래로 가야 한다(BossMoves.riddle).
 * 등불의 색은 판마다 새로 정한다. 글은 dungeons.yml 의 tale.
 */
final class Tale {
    /** text 의 {c} 자리에 등불의 색이 들어간다. ask: 보스가 묻는 말 */
    record Line(String text, String ask) {}

    static final int LINES = 3;

    enum Lamp {
        RED("붉은", 0xff5a4a, Material.RED_STAINED_GLASS), BLUE("푸른", 0x5aa8ff, Material.BLUE_STAINED_GLASS),
        YELLOW("노란", 0xffd84a, Material.YELLOW_STAINED_GLASS), GREEN("초록", 0x5ae07a, Material.LIME_STAINED_GLASS);

        final TextColor color;
        final Material glass;
        final Particle.DustOptions dust;
        private final String word;

        Lamp(String word, int rgb, Material glass) {
            this.word = word;
            this.color = TextColor.color(rgb);
            this.glass = glass;
            this.dust = new Particle.DustOptions(Color.fromRGB(rgb), 1.8f);
        }

        Component label() { return Component.text(word + " 등불", color, TextDecoration.BOLD); }
    }

    private final List<Line> lines;
    /** 줄마다 하나씩, 서로 다르다 */
    final List<Lamp> lamps;
    /** 지금까지 들려준 줄 수 */
    int told;

    Tale(List<Line> lines) {
        this.lines = lines;
        var all = new ArrayList<>(List.of(Lamp.values()));
        Collections.shuffle(all);
        lamps = List.copyOf(all.subList(0, LINES));
    }

    Component line(int i) {
        var part = lines.get(i).text().split("\\{c}", 2);
        return Component.text(part[0], NamedTextColor.WHITE).append(Component.text(lamps.get(i).word, lamps.get(i).color, TextDecoration.BOLD)).append(Component.text(part[1], NamedTextColor.WHITE));
    }

    String ask(int i) { return lines.get(i).ask(); }
}
