package kr.jhrpg.plugin;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 도트 애니메이션 이펙트 (Leira PixelFX 에서 내보낸 스프라이트 시트).
 * tools/gen_sprites.py 가 시트를 글꼴 jhrpg:fx/<이름> 로 바꿔 두고(프레임 i = U+E000+i),
 * 여기서는 텍스트 디스플레이 하나를 띄워 매 틱 글자를 다음 프레임으로 바꾼다. 셰이더·모델 없이 동작한다.
 */
public final class Sprites {
    /** 텍스트 디스플레이에서 글꼴 1px 의 크기(블록) */
    private static final float PX = 0.025f;

    public record Sheet(int frames, int width, int height) {}

    private final JhRpgPlugin plugin;
    private final Map<String, Sheet> sheets;

    public Sprites(JhRpgPlugin plugin) {
        this.plugin = plugin;
        var map = new HashMap<String, Sheet>();
        var in = plugin.getResource("sprites.yml");
        if (in != null) {
            var yml = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (var id : yml.getKeys(false)) {
                map.put(id, new Sheet(yml.getInt(id + ".frames"), yml.getInt(id + ".width"), yml.getInt(id + ".height")));
            }
        }
        this.sheets = Collections.unmodifiableMap(map);
    }

    public Set<String> ids() { return sheets.keySet(); }

    public Sheet sheet(String id) { return sheets.get(id); }

    /**
     * 한 번 재생하고 사라진다.
     * @param bottom  그림 아래 가운데가 놓일 자리
     * @param width   그림 가로 크기(블록)
     * @param step    한 틱에 넘길 프레임 수 (1 = 초당 20프레임)
     * @param upright true 면 세로로 선 채 수평으로만 돌아 카메라를 본다 (땅에 박히는 이펙트), false 면 늘 정면
     */
    public void play(Location bottom, String id, double width, int step, boolean upright) {
        var sheet = sheets.get(id);
        if (sheet == null) {
            plugin.getLogger().warning("없는 스프라이트: " + id);
            return;
        }
        var font = Key.key("jhrpg", "fx/" + id);
        float scale = (float) (width / (sheet.width() * PX));
        bottom.getWorld().spawn(bottom, TextDisplay.class, d -> {
            d.text(frame(font, 0));
            d.setBillboard(upright ? Display.Billboard.VERTICAL : Display.Billboard.CENTER);
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(false);
            d.setLineWidth(Integer.MAX_VALUE);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(2f);
            d.setPersistent(false);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale), new Quaternionf()));
            int[] f = {0};
            d.getScheduler().runAtFixedRate(plugin, t -> {
                f[0] += Math.max(1, step);
                if (f[0] >= sheet.frames()) {
                    t.cancel();
                    d.remove();
                    return;
                }
                d.text(frame(font, f[0]));
            }, d::remove, 1L, 1L);
        });
    }

    /** 가운데가 center 에 오도록 재생 (폭발·별처럼 공중에 뜬 이펙트) */
    public void burst(Location center, String id, double width, int step) {
        var sheet = sheets.get(id);
        if (sheet == null) return;
        double height = width * sheet.height() / sheet.width();
        play(center.clone().subtract(0, height / 2, 0), id, width, step, false);
    }

    private static Component frame(Key font, int i) {
        return Component.text(Character.toString(0xE000 + i)).font(font);
    }
}
