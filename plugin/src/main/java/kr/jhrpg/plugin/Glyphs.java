package kr.jhrpg.plugin;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/**
 * 리소스팩 폰트 jhrpg:hud 의 글리프 코드. tools/gen_hud.py 와 반드시 같아야 한다.
 * 글리프 폭(advance) = 이미지 폭 + 1.
 */
final class Glyphs {
    static final Key FONT = Key.key("jhrpg:hud");

    static final int HP_BASE = 0xE000, MP_BASE = 0xE020;   // +0..+20
    static final int SLOT_BASE = 0xE040, SLOT_DIM = 0xE044;
    static final int BANNER = 0xE060, COIN = 0xE061, BOWL = 0xE062, GEM = 0xE063;
    /** 넓은 알림 틀의 왼쪽 반과 오른쪽 반(+1) */
    static final int BANNER_WIDE = 0xE064;
    /** 보통 알림 틀의 장식 사이에 들어가는 글의 폭 */
    static final int BANNER_ROOM = 168;

    static final int BAR_ADV = 93, SLOT_ADV = 23, ICON_ADV = 17, GEM_ADV = 24, COIN_ADV = 10;
    static final int SLOT_W = 22, GEM_W = 23;
    /** 숫자를 가운데에 놓을 폭: 메달을 뺀 막대의 가운데가 이 폭의 가운데와 같다 */
    static final int HP_LABEL_W = 104, MP_LABEL_W = 80;

    private Glyphs() {}

    static Component glyph(int code) {
        return Component.text(Character.toString(code)).font(FONT);
    }

    /** 권능 그림 16x16. 권능마다 글자 하나짜리 폰트 jhrpg:skill/<id> 를 쓴다 (tools/gen_gui.py) */
    static Component skill(String id, TextColor color) {
        return Component.text("\uE000").font(Key.key("jhrpg:skill/" + id)).color(color);
    }

    /** 기본 폰트의 숫자를 화면 아래쪽 줄에 놓는다 (tools/gen_hud.py 의 LOW) */
    static Component low(String row, String text, TextColor color) {
        return Component.text(text, color).font(Key.key("jhrpg:low_" + row));
    }

    static Component glyph(int code, TextColor color) {
        return glyph(code).color(color);
    }

    /** px 만큼 가로로 이동 (음수 = 왼쪽). 2의 거듭제곱 공백 글리프를 조합한다. */
    static Component space(int px) {
        if (px == 0) return Component.empty();
        var sb = new StringBuilder();
        int base = px < 0 ? 0xF800 : 0xF810;
        int n = Math.abs(px);
        for (int i = 9; i >= 0; i--) {
            while (n >= (1 << i)) {
                sb.appendCodePoint(base + i);
                n -= 1 << i;
            }
        }
        return Component.text(sb.toString()).font(FONT);
    }

    /** 기본 폰트의 숫자/영문 대략 폭 (숫자·/ 는 6, 공백 4, 그 외 6) */
    static int textWidth(String s) {
        int w = 0;
        for (char c : s.toCharArray()) w += c == ' ' ? 4 : c == '.' || c == ',' || c == ':' ? 2 : 6;
        return w;
    }
}
