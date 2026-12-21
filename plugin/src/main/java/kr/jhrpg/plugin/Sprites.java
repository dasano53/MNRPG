package kr.jhrpg.plugin;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 도트 애니메이션 이펙트 (Leira PixelFX 에서 내보낸 스프라이트 시트).
 * tools/gen_sprites.py 가 시트를 글꼴 jhrpg:fx/<이름> 로 바꿔 두고(프레임 i = U+E000+i),
 * 여기서는 텍스트 디스플레이 하나를 띄워 매 틱 글자를 다음 프레임으로 바꾼다. 셰이더·모델 없이 동작한다.
 * 그림마다 세우는 방식(Mode)은 sprites.yml 에 적혀 있다.
 */
public final class Sprites {
    /** 텍스트 디스플레이에서 글꼴 1px 의 크기(블록) */
    private static final float PX = 0.025f;

    /** 글줄 바닥에서 그림 아래끝까지의 틈(글꼴 px): 글리프 바닥이 줄 기준선(7)에 놓이고 줄 높이는 9 */
    private static final float GAP = 2.5f;

    public enum Mode {
        /** 늘 카메라 정면 (폭발·별·UI). 기준점 = 그림 가운데 */
        FACING,
        /** 땅에 선 그림: 세운 채로 수평으로만 돈다. 기준점 = 그림 아래 가운데 */
        UPRIGHT,
        /** 위에서 본 바닥 그림: 땅에 붙이고, 그림 오른쪽을 기준점의 바라보는 방향(yaw)으로. 기준점 = 그림 가운데 */
        GROUND,
        /** 오른쪽으로 나아가는 옆모습 그림: 그림 오른쪽을 기준점의 방향(yaw·pitch)으로 두고, 그 축을 중심으로 보는 사람 눈 쪽으로 돌린다.
         *  기준점 = 그림 왼쪽 끝 가운데 (시전자 몸에서 앞으로 뻗어 나간다) */
        ALONG
    }

    public record Sheet(int frames, int width, int height, Mode mode) {}

    private final JhRpgPlugin plugin;
    private final Map<String, Sheet> sheets;

    public Sprites(JhRpgPlugin plugin) {
        this.plugin = plugin;
        var map = new HashMap<String, Sheet>();
        var in = plugin.getResource("sprites.yml");
        if (in != null) {
            var yml = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (var id : yml.getKeys(false)) {
                var mode = Mode.valueOf(yml.getString(id + ".mode", "FACING").toUpperCase(Locale.ROOT));
                map.put(id, new Sheet(yml.getInt(id + ".frames"), yml.getInt(id + ".width"), yml.getInt(id + ".height"), mode));
            }
        }
        this.sheets = Collections.unmodifiableMap(map);
    }

    public Set<String> ids() { return sheets.keySet(); }

    public Sheet sheet(String id) { return sheets.get(id); }

    /**
     * 한 번 재생하고 사라진다. 세우는 방식은 그림마다 정해진 대로(Mode 의 기준점 설명 참고).
     * @param at     기준점. GROUND·ALONG 은 이 위치가 바라보는 방향으로 그림 오른쪽을 둔다
     * @param width  그림 가로 크기(블록)
     * @param step   한 틱에 넘길 프레임 수 (1 = 초당 20프레임)
     * @param viewer ALONG 을 누구 눈 쪽으로 기울일지 (보통 시전자). null 이면 눕힌다
     */
    public void play(Location at, String id, double width, int step, Player viewer) {
        var sheet = sheets.get(id);
        if (sheet == null) {
            plugin.getLogger().warning("없는 스프라이트: " + id);
            return;
        }
        var font = Key.key("jhrpg", "fx/" + id);
        float scale = (float) (width / (sheet.width() * PX));
        float halfH = (GAP + sheet.height() / 2f) * PX * scale; // 글줄 바닥에서 그림 가운데까지(블록)
        var spot = at.clone();
        var tf = new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale), new Quaternionf());
        switch (sheet.mode()) {
            case FACING -> spot.subtract(0, halfH, 0);
            case UPRIGHT -> { }
            case GROUND, ALONG -> {
                var d = at.getDirection();
                var dir = sheet.mode() == Mode.GROUND ? new Vector3f((float) d.getX(), 0, (float) d.getZ())
                        : new Vector3f((float) d.getX(), (float) d.getY(), (float) d.getZ());
                if (dir.lengthSquared() < 1e-6) dir.set(0, 0, 1);
                dir.normalize();
                var normal = sheet.mode() == Mode.GROUND ? new Vector3f(0, 1, 0) : facingNormal(at, dir, viewer);
                var rot = plane(dir, normal);
                // 글줄은 가로 가운데 정렬이고 세로는 바닥 기준: GROUND 는 그림 가운데, ALONG 은 왼쪽 끝 가운데가 기준점에 오게 옮긴다
                float shiftX = sheet.mode() == Mode.ALONG ? (float) width / 2 : 0;
                var back = rot.transform(new Vector3f(shiftX, -halfH, 0));
                if (sheet.mode() == Mode.GROUND) spot.add(0, 0.05, 0); // 바닥 블록과 겹쳐 깜빡이지 않게
                tf = new Transformation(back, rot, new Vector3f(scale), new Quaternionf());
            }
        }
        spot.setYaw(0);
        spot.setPitch(0);
        var transform = tf;
        spot.getWorld().spawn(spot, TextDisplay.class, disp -> {
            disp.text(frame(font, 0));
            disp.setBillboard(switch (sheet.mode()) {
                case FACING -> Display.Billboard.CENTER;
                case UPRIGHT -> Display.Billboard.VERTICAL;
                case GROUND, ALONG -> Display.Billboard.FIXED;
            });
            disp.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            disp.setShadowed(false);
            disp.setLineWidth(Integer.MAX_VALUE);
            disp.setBrightness(new Display.Brightness(15, 15));
            disp.setViewRange(2f);
            disp.setPersistent(false);
            disp.setTransformation(transform);
            int[] f = {0};
            disp.getScheduler().runAtFixedRate(plugin, t -> {
                f[0] += Math.max(1, step);
                if (f[0] >= sheet.frames()) {
                    t.cancel();
                    disp.remove();
                    return;
                }
                disp.text(frame(font, f[0]));
            }, disp::remove, 1L, 1L);
        });
    }

    /**
     * ALONG 그림 면의 법선: 진행 축(dir)에 수직이면서 보는 사람 눈 쪽.
     * 눈이 축 위에 가까우면(정면·뒤에서 보면 면이 칼날처럼 얇아진다) 위쪽으로 눕힌다.
     */
    private static Vector3f facingNormal(Location at, Vector3f dir, Player viewer) {
        Vector3f n = null;
        if (viewer != null && viewer.getWorld().equals(at.getWorld())) {
            var e = viewer.getEyeLocation().toVector().subtract(at.toVector());
            var toEye = new Vector3f((float) e.getX(), (float) e.getY(), (float) e.getZ());
            float len = toEye.length();
            if (len > 1e-3) {
                var perp = toEye.sub(new Vector3f(dir).mul(toEye.dot(dir)), new Vector3f());
                if (perp.length() > 0.35f * len) n = perp.normalize(); // 축과 20° 넘게 벌어져 있을 때만
            }
        }
        if (n == null) {
            n = new Vector3f(0, 1, 0).sub(new Vector3f(dir).mul(dir.y), new Vector3f());
            if (n.lengthSquared() < 1e-6) n.set(0, 0, 1);
            n.normalize();
        }
        return n;
    }

    /** 그림 오른쪽(+x)을 dir 로, 앞면(+z)을 normal 로 두는 회전 */
    private static Quaternionf plane(Vector3f dir, Vector3f normal) {
        var up = new Vector3f(normal).cross(dir).normalize(); // 그림 위쪽(+y) = z × x
        return new Quaternionf().setFromNormalized(new Matrix3f(dir, up, normal));
    }

    private static Component frame(Key font, int i) {
        return Component.text(Character.toString(0xE000 + i)).font(font);
    }
}
