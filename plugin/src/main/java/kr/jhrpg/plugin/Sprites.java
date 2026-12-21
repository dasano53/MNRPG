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

    /** 글줄 바닥에서 그림 아래끝까지의 틈(글꼴 px): 글리프 바닥이 줄 기준선(7)에 놓이고 줄 높이는 9 */
    private static final float GAP = 2.5f;

    public record Sheet(int frames, int width, int height) {}

    public enum Mode {
        /** 늘 카메라 정면 (폭발·별) */
        FACING,
        /** 선 채로 수평으로만 돌아 카메라를 본다 (땅에 박히는 이펙트) */
        UPRIGHT,
        /** 땅에 눕혀 깐다 (마법진·장판). "-ground" 시트처럼 위에서 본 그림이어야 한다 */
        GROUND
    }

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
     * @param at    FACING·UPRIGHT 는 그림 아래 가운데, GROUND 는 바닥 원의 가운데
     * @param width 그림 가로 크기(블록)
     * @param step  한 틱에 넘길 프레임 수 (1 = 초당 20프레임)
     */
    public void play(Location at, String id, double width, int step, Mode mode) {
        var sheet = sheets.get(id);
        if (sheet == null) {
            plugin.getLogger().warning("없는 스프라이트: " + id);
            return;
        }
        var font = Key.key("jhrpg", "fx/" + id);
        float scale = (float) (width / (sheet.width() * PX));
        var spot = at.clone();
        var tf = new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale), new Quaternionf());
        if (mode == Mode.GROUND) {
            // 위를 보게 눕히고(X축 -90°), 그림 가운데가 at 에 오도록 민다. 눕히면 그림의 위쪽(y)이 북쪽(-z)이 된다.
            float center = (GAP + sheet.height() / 2f) * PX * scale;
            spot.setYaw(0);
            spot.setPitch(0);
            spot.add(0, 0.05, 0); // 바닥 블록과 겹쳐 깜빡이지 않게
            tf = new Transformation(new Vector3f(0, 0, center), new Quaternionf().rotateX((float) (-Math.PI / 2)),
                    new Vector3f(scale), new Quaternionf());
        }
        var transform = tf;
        spot.getWorld().spawn(spot, TextDisplay.class, d -> {
            d.text(frame(font, 0));
            d.setBillboard(switch (mode) {
                case FACING -> Display.Billboard.CENTER;
                case UPRIGHT -> Display.Billboard.VERTICAL;
                case GROUND -> Display.Billboard.FIXED;
            });
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setShadowed(false);
            d.setLineWidth(Integer.MAX_VALUE);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(2f);
            d.setPersistent(false);
            d.setTransformation(transform);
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
        play(center.clone().subtract(0, height / 2, 0), id, width, step, Mode.FACING);
    }

    private static Component frame(Key font, int i) {
        return Component.text(Character.toString(0xE000 + i)).font(font);
    }
}
