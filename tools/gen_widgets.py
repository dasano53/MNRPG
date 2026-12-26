"""마인크래프트 기본 버튼·슬라이더·입력칸 그림을 짙은 갈색 + 가는 금선 디자인으로 바꾼다 (packs/rpg 에 생성).

사용법:  py tools/gen_widgets.py

기본 그림 경로(assets/minecraft/...)를 덮으므로 다이얼로그뿐 아니라 ESC 메뉴, 설정 등 모든 버튼이 바뀐다.
색과 도형은 gen_board.py 도 같이 쓴다.
"""
import json
from pathlib import Path
from PIL import Image

from emblems import GOLD, GOLD_D, GOLD_L, INK, mix, shape

ROOT = Path(__file__).resolve().parent.parent
SPRITES = ROOT / "packs/rpg/assets/minecraft/textures/gui/sprites"

CLEAR = (0, 0, 0, 0)
OUTLINE = INK
W, H = 200, 20

STYLES = {
    # 안쪽 위색, 안쪽 아래색, 테두리, (모서리·글자 강조 밝음, 중간, 어두움)
    "normal": ((58, 47, 39), (36, 29, 25), (104, 82, 54, 255), (GOLD_L, GOLD, GOLD_D)),
    "highlighted": ((122, 100, 54), (74, 58, 30), (222, 186, 112, 255), ((255, 246, 214, 255), (236, 200, 126, 255), (150, 112, 60, 255))),
    "disabled": ((34, 30, 28), (26, 23, 22), (58, 51, 46, 255), ((104, 96, 88, 255), (78, 70, 64, 255), (52, 46, 42, 255))),
}
CORNER = 7


def button(style, w=W):
    """어두운 갈색 판 + 가는 금선 + 밝은 모서리"""
    top, bottom, line, (light, gold, _) = STYLES[style]
    img = Image.new("RGBA", (w, H), OUTLINE)
    for y in range(1, H - 1):
        for x in range(1, w - 1):
            ex, ey = min(x, w - 1 - x), min(y, H - 1 - y)
            if ex == 1 or ey == 1:
                c = gold if ex + ey <= CORNER else line
                if ex == 1 and ey == 1:
                    c = light
            elif ey == 2 or ex == 2:
                c = mix(top, (0, 0, 0), 0.45) + (255,)
            else:
                c = mix(top, bottom, (y - 3) / (H - 7))
                if y == 3:
                    c = mix(c, (255, 236, 200), 0.10)
                c += (255,)
            img.putpixel((x, y), c)
    return img

def frame(w, h, fill, line, corner=None):
    """얇은 테두리 상자. corner 색이 있으면 네 모서리에 밝은 금색을 넣는다."""
    img = Image.new("RGBA", (w, h), fill)
    for x in range(w):
        for y in range(h):
            e = min(x, y, w - 1 - x, h - 1 - y)
            if e == 0:
                img.putpixel((x, y), OUTLINE)
            elif e == 1:
                near = min(x, w - 1 - x) < 6 and min(y, h - 1 - y) < 6
                img.putpixel((x, y), corner if corner and near else line)
    return img


def handle(style):
    _, _, _, (light, gold, dark) = STYLES[style]
    img = Image.new("RGBA", (8, 20), OUTLINE)
    for y in range(1, 19):
        for x in range(1, 7):
            img.putpixel((x, y), light if x == 1 or y == 1 else dark if x == 6 or y == 18 else gold)
    for x, y in ((3, 9), (4, 9), (3, 10), (4, 10)):
        img.putpixel((x, y), OUTLINE)
    return img


def warning(style):
    """다이얼로그 오른쪽 위의 안전 버튼. 무슨 버튼인지 알 수 있게 ! 표시는 그대로 둔다."""
    img = button(style, 20)
    _, _, _, (light, gold, _) = STYLES[style]
    for y in range(5, 15):
        if y in (11, 12):
            continue
        for x in (9, 10):
            img.putpixel((x, y), light if y < 9 else gold)
    return img


TIP, TIP_EDGE = 100, 5     # 설명 상자 그림 크기, 상자가 시작하는 안쪽 거리 (글자는 12 에서 시작한다)


def tooltip():
    """마우스를 올리면 뜨는 설명 상자: (배경, 테두리)"""
    back = Image.new("RGBA", (TIP, TIP), CLEAR)
    edge = Image.new("RGBA", (TIP, TIP), CLEAR)
    line, last = STYLES["normal"][2], TIP - 1
    for y in range(TIP):
        for x in range(TIP):
            ex, ey = min(x, last - x), min(y, last - y)
            e = min(ex, ey) - TIP_EDGE
            if e < 0:
                continue
            back.putpixel((x, y), mix((40, 32, 27), (22, 18, 16), y / last) + (250,))
            if e in (0, 2):
                edge.putpixel((x, y), OUTLINE)
            elif e == 1:
                edge.putpixel((x, y), GOLD if max(ex, ey) < 17 else line)
    a = TIP_EDGE + 1
    for x in (a, last - a):
        for y in (a, last - a):
            shape(edge, [(x - 2, y), (x, y - 2), (x + 2, y), (x, y + 2)], GOLD_L, GOLD, GOLD_D)
    return back, edge


def checkbox(style, checked):
    """입력 체크박스 (20x20)"""
    _, _, line, (light, gold, _) = STYLES[style]
    img = frame(20, 20, (18, 15, 13, 255), line, gold)
    if checked:
        shape(img, [(4, 10), (6, 8), (9, 11), (14, 4), (16, 6), (9, 15)], light, gold, GOLD_D)
    return img


def save(name, img, border=None, stretch=False):
    path = SPRITES / f"{name}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)
    if border is not None:
        meta = {"gui": {"scaling": {"type": "nine_slice", "width": img.width, "height": img.height, "border": border, "stretch_inner": stretch}}}
        path.with_suffix(".png.mcmeta").write_text(json.dumps(meta, indent=2), encoding="utf-8")


def slot_glow(strength):
    """커서가 놓인 칸의 표시. 네모 대신 가장자리로 갈수록 사라지는 금빛이라 여러 칸짜리 타일 위에서도 칸이 보이지 않는다"""
    n = 96                          # 화면에서는 24 (칸보다 사방 4 크다)
    img = Image.new("RGBA", (n, n), CLEAR)
    for y in range(n):
        for x in range(n):
            q = max(0, 1 - ((x - 47.5) ** 2 + (y - 47.5) ** 2) ** 0.5 / 48)
            img.putpixel((x, y), mix((214, 140, 52), (255, 196, 104), q) + (round(strength * q * q * (3 - 2 * q)),))
    return img


def main():
    cap = {"left": 8, "right": 8, "top": 5, "bottom": 5}
    save("widget/button", button("normal"), cap)
    save("widget/button_highlighted", button("highlighted"), cap)
    save("widget/button_disabled", button("disabled"), cap)

    dark, field = (27, 22, 19, 255), (18, 15, 13, 255)
    line, bright = STYLES["normal"][2], STYLES["highlighted"][2]
    save("widget/slider", frame(W, H, dark, line, GOLD), 7)
    save("widget/slider_highlighted", frame(W, H, dark, bright, GOLD_L), 7)
    edge = {"left": 2, "top": 2, "right": 2, "bottom": 2}
    save("widget/slider_handle", handle("normal"), edge)
    save("widget/slider_handle_highlighted", handle("highlighted"), edge)
    save("widget/text_field", frame(W, H, field, line), 2)
    save("widget/text_field_highlighted", frame(W, H, field, bright), 2)

    save("dialog/warning_button", warning("normal"))
    save("dialog/warning_button_highlighted", warning("highlighted"))
    save("dialog/warning_button_disabled", warning("disabled"))

    for style, end in (("normal", ""), ("highlighted", "_highlighted")):
        save(f"widget/checkbox{end}", checkbox(style, False))
        save(f"widget/checkbox_selected{end}", checkbox(style, True))

    back, edge = tooltip()
    save("tooltip/background", back, 18, True)
    save("tooltip/frame", edge, 18, True)
    for side, strength in (("back", 120), ("front", 22)):      # 아이템 뒤와 앞
        save(f"container/slot_highlight_{side}", slot_glow(strength))
        (SPRITES / f"container/slot_highlight_{side}.png.mcmeta").write_text(json.dumps({"gui": {"scaling": {"type": "stretch"}}}), encoding="utf-8")
    print("생성 완료: 버튼·슬라이더·입력칸·안전 버튼·설명 상자·커서 표시 -> packs/rpg")


if __name__ == "__main__":
    main()
