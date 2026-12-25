"""정현공책RPG 스킬 이펙트 + 이미지 HUD 리소스를 packs/rpg 에 생성한다. 셰이더는 쓰지 않는다.

사용법 (MNSEVER 폴더에서):  py tools/gen_hud.py
미리보기: build/hud_preview.png

- 이펙트: 아이템 디스플레이 엔티티에 띄우는 평면 텍스처 (베기 궤적, 충격파 고리).
  흰색으로 그리고 아이템의 dyed_color 로 무기마다 색을 입힌다 (layer0 = 색, layer1 = 흰 심).
- HUD: 폰트 jhrpg:hud 의 비트맵 글리프. 액션바/보스바 글자로 그린다.
  글리프 코드는 plugin 의 Glyphs.java 와 반드시 같아야 한다.
- 보스바: WHITE 색 보스바의 막대 그림을 투명하게 바꿔 알림창 전용으로 쓴다.
"""
import json
import math
from pathlib import Path
from PIL import Image, ImageDraw

from emblems import mix, shape

ROOT = Path(__file__).resolve().parent.parent
PACK = ROOT / "packs/rpg/assets"
J = PACK / "jhrpg"


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8", newline="\n")


def save(img, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path)
    return img


# ───────────────────────── 이펙트 ─────────────────────────

def slash_layers(size=64):
    """초승달 베기 궤적. 이미지 위쪽(-y)이 앞쪽. 가운데가 두껍고 양 끝이 가늘다."""
    body = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    core = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    c = size / 2
    r_out = size * 0.47
    for y in range(size):
        for x in range(size):
            dx, dy = x + 0.5 - c, y + 0.5 - c
            r = math.hypot(dx, dy)
            ang = math.degrees(math.atan2(dx, -dy))  # 0 = 위쪽(앞)
            if abs(ang) > 80:
                continue
            t = 1 - abs(ang) / 80                      # 가운데 1, 끝 0
            thick = size * 0.22 * (t ** 0.6)
            inner = r_out - thick
            if inner <= r <= r_out:
                k = (r - inner) / max(thick, 1e-6)    # 안쪽 0 → 바깥 1
                a = int(255 * (0.25 + 0.75 * k) * min(1, t * 2.2))
                body.putpixel((x, y), (255, 255, 255, a))
                if k > 0.72 and t > 0.15:
                    core.putpixel((x, y), (255, 255, 255, min(255, int(a * 1.0))))
    return body, core


def soft_slash_layers():
    """몬스터용 베기: 같은 모양을 조금 옅게, 흰 심은 희미하게 (아이템 색으로는 투명도를 바꿀 수 없어 그림을 따로 둔다)"""
    body, core = slash_layers()
    for img, k in ((body, 0.8), (core, 0.4)):
        img.putalpha(img.getchannel("A").point(lambda a: int(a * k)))
    return body, core


def ring_layers(size=64):
    """충격파 고리 (바닥에 눕혀 커지게 쓴다)."""
    body = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    core = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    c = size / 2
    for y in range(size):
        for x in range(size):
            r = math.hypot(x + 0.5 - c, y + 0.5 - c) / (size / 2)
            if 0.72 <= r <= 0.98:
                k = 1 - abs(r - 0.9) / 0.18
                body.putpixel((x, y), (255, 255, 255, int(255 * max(0.2, k))))
                if 0.86 <= r <= 0.94:
                    core.putpixel((x, y), (255, 255, 255, 230))
            elif r < 0.72:
                body.putpixel((x, y), (255, 255, 255, int(40 * r)))
    return body, core


def write_fx(name, layers):
    body, core = layers
    save(body, J / f"textures/item/fx/{name}.png")
    save(core, J / f"textures/item/fx/{name}_core.png")
    write_json(J / f"models/item/fx/{name}.json", {
        "parent": "minecraft:item/generated",
        "textures": {"layer0": f"jhrpg:item/fx/{name}", "layer1": f"jhrpg:item/fx/{name}_core"}})
    write_json(J / f"items/fx/{name}.json", {"model": {
        "type": "minecraft:model", "model": f"jhrpg:item/fx/{name}",
        "tints": [{"type": "minecraft:dye", "default": -1}, {"type": "minecraft:constant", "value": -1}]}})
    return body


# ───────────────────────── HUD 글리프 ─────────────────────────
# 코드 배정 (Glyphs.java 와 동일)
HP_BASE = 0xE000      # hp_0..hp_20
MP_BASE = 0xE020      # mp_0..mp_20
SLOT_BASE = 0xE040    # 장착 칸 틀 4개 (F, ⇧F, Q, ⇧Q)
SLOT_DIM = 0xE044     # 쿨타임 어둡게 덮개
ICON_BASE = 0xE050    # 스킬 종류 아이콘
ICONS = ["DASH", "SLAM", "FLURRY", "VOLLEY", "HEAL", "LEAP", "GUARD", "JUDGMENT", "FISSURE", "SWORDFALL", "BOLT", "FIELD"]  # RpgConfig.SkillType 순서
BANNER = 0xE060       # 상단 알림 틀
COIN, BOWL, GEM = 0xE061, 0xE062, 0xE063   # 골드, 음식 효과, 레벨 보석
SPACE = {0xF800 + i: -(1 << i) for i in range(10)} | {0xF810 + i: (1 << i) for i in range(10)}

BAR_W, BAR_H = 92, 13       # 한쪽 끝 13칸은 심장/물방울 메달
SLOT = 22
# 색은 창 그림(emblems.py)의 갈색 판·금테와 맞춘다
FRAME_DARK = (29, 23, 20, 240)
INK = (13, 10, 9, 255)
GOLD_L = (246, 222, 160, 255)
GOLD = (196, 158, 92, 255)
GOLD_D = (112, 84, 48, 255)

# 3x5 픽셀 글자 (키 표시용)
TINY = {
    "F": ["111", "100", "110", "100", "100"],
    "Q": ["010", "101", "101", "110", "011"],
    "^": ["010", "101", "000", "000", "000"],
}


def tiny_text(img, x, y, text, color):
    for ch in text:
        for j, row in enumerate(TINY[ch]):
            for i, bit in enumerate(row):
                if bit == "1":
                    img.putpixel((x + i, y + j), color)
        x += 4


def trough(BAR_W, BAR_H, fill, base, glow):
    """체력/마나 막대: 금테 + 어두운 바탕 + fill/20 만큼 채움 (아래쪽은 어둡게, 네 칸마다 눈금)"""
    img = Image.new("RGBA", (BAR_W, BAR_H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, BAR_W - 1, BAR_H - 1], fill=FRAME_DARK, outline=GOLD_D)
    d.rectangle([1, 1, BAR_W - 2, BAR_H - 2], outline=INK)
    d.line([3, 0, BAR_W - 4, 0], fill=GOLD)
    for x in (0, BAR_W - 1):                          # 양 끝 가운데의 금 장식
        d.line([x, 3, x, BAR_H - 4], fill=GOLD_L)
    d.point([(0, 0), (BAR_W - 1, 0), (0, BAR_H - 1), (BAR_W - 1, BAR_H - 1)], fill=(0, 0, 0, 0))
    inner = BAR_W - 4
    w = round(inner * fill / 20)
    if w > 0:
        d.rectangle([2, 2, 1 + w, BAR_H - 3], fill=base)
        d.line([2, 2, 1 + w, 2], fill=glow)          # 윗줄 하이라이트
        d.line([2, BAR_H - 3, 1 + w, BAR_H - 3], fill=tuple(round(c * 0.6) for c in base[:3]) + (255,))
        for x in range(2 + inner // 4, 2 + w, inner // 4):
            d.line([x, 3, x, BAR_H - 4], fill=tuple(round(c * 0.75) for c in base[:3]) + (255,))
    return img


HEART = ["0110110", "1211111", "1211111", "1111111", "0111110", "0011100", "0001000"]
DROP = ["0001000", "0001000", "0011100", "0121110", "1211111", "1111111", "0111110"]


def sprite(img, rows, x, y, colors):
    for j, row in enumerate(rows):
        for i, bit in enumerate(row):
            if bit != "0":
                img.putpixel((x + i, y + j), colors[int(bit) - 1])


def framed(fill, base, glow, rows, left):
    """메달이 달린 막대. left 면 메달이 왼쪽(체력), 아니면 오른쪽(마나)"""
    w = BAR_W - 10
    img = Image.new("RGBA", (BAR_W, BAR_H), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    x0 = 10 if left else 0
    img.paste(trough(w, 9, fill, base, glow), (x0, 2))
    tip = BAR_W - 1 if left else 0                    # 메달 반대쪽 끝의 뾰족한 금장식
    s = -1 if left else 1
    shape(img, [(tip, 6), (tip + s * 4, 2), (tip + s * 5, 6), (tip + s * 4, 10)], GOLD_L, GOLD, GOLD_D)
    for k in (0.25, 0.5, 0.75):                       # 위아래의 금 징
        x = x0 + round(w * k)
        d.point([(x, 1), (x, 11)], fill=GOLD_L)
        d.line([x - 1, 2, x + 1, 2], fill=GOLD_L)
    m = 0 if left else BAR_W - 13
    d.ellipse([m, 0, m + 12, 12], fill=INK, outline=GOLD_D)
    d.arc([m, 0, m + 12, 12], 160, 300, fill=GOLD_L)
    d.arc([m, 0, m + 12, 12], 300, 20, fill=GOLD)
    sprite(img, rows, m + 3, 3, [base, glow])
    return img


def gem():
    """레벨 숫자가 놓이는 마름모 보석 틀 23x22"""
    img = Image.new("RGBA", (23, 22), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for r, c in ((10, INK), (9, GOLD_D), (8, GOLD), (7, INK)):
        d.polygon([(11 - r - 1, 11), (11, 11 - r), (11 + r + 1, 11), (11, 11 + r)], fill=c)
    for y in range(6, 17):
        k = 6 - abs(y - 11)
        d.line([11 - k, y, 11 + k, y], fill=mix((92, 60, 150), (34, 22, 62), (y - 6) / 10) + (255,))
    d.line([2, 10, 10, 2], fill=GOLD_L)
    for x, y in ((11, 1), (11, 21), (0, 11), (22, 11)):   # 네 꼭짓점의 구슬
        d.rectangle([max(0, x - 1), max(0, y - 1), min(22, x + 1), min(21, y + 1)], fill=GOLD, outline=None)
        img.putpixel((x, y), GOLD_L)
    return img


def coin():
    img = Image.new("RGBA", (9, 9), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, 8, 8], fill=GOLD, outline=GOLD_D)
    d.arc([1, 1, 7, 7], 150, 300, fill=GOLD_L)
    d.rectangle([4, 3, 4, 5], fill=GOLD_D)
    return img


def bowl():
    img = Image.new("RGBA", (9, 9), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.line([3, 0, 3, 1], fill=(230, 230, 230, 255)); d.line([5, 1, 5, 2], fill=(230, 230, 230, 255))
    d.rectangle([0, 4, 8, 4], fill=(140, 210, 110, 255))
    d.polygon([(0, 5), (8, 5), (6, 8), (2, 8)], fill=(150, 96, 56, 255))
    d.line([1, 5, 3, 7], fill=(200, 140, 90, 255))
    return img


def exp_bars():
    """기본 경험치 막대 자리(182x5)의 금테 막대"""
    back = Image.new("RGBA", (182, 5), (0, 0, 0, 0))
    d = ImageDraw.Draw(back)
    d.rectangle([0, 0, 181, 4], fill=(20, 16, 14, 255), outline=GOLD_D)
    d.line([2, 0, 179, 0], fill=GOLD)
    full = back.copy()
    d2 = ImageDraw.Draw(full)
    for y, c in ((1, (206, 246, 140, 255)), (2, (124, 206, 72, 255)), (3, (70, 146, 48, 255))):
        d2.line([1, y, 180, y], fill=c)
    for img in (back, full):
        q = ImageDraw.Draw(img)
        for x in range(18, 181, 18):
            q.line([x, 1, x, 3], fill=(20, 16, 14, 255))
        for x in (0, 181):
            q.line([x, 1, x, 3], fill=GOLD_L)
    return back, full


def slot_frame(label):
    img = Image.new("RGBA", (SLOT, SLOT), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, SLOT - 1, SLOT - 1], fill=FRAME_DARK, outline=GOLD_D)
    d.rectangle([1, 1, SLOT - 2, SLOT - 2], outline=INK)
    for sx in (0, SLOT - 1):                          # 꺾인 금색 모서리
        for sy in (0, SLOT - 1):
            ix, iy = (1 if sx == 0 else -1), (1 if sy == 0 else -1)
            d.line([sx, sy, sx + ix * 4, sy], fill=GOLD)
            d.line([sx, sy, sx, sy + iy * 4], fill=GOLD)
            img.putpixel((sx, sy), GOLD_L)
    d.polygon([(SLOT // 2 - 3, 0), (SLOT // 2, 0), (SLOT // 2 + 2, 0), (SLOT // 2, 2), (SLOT // 2 - 1, 2)], fill=GOLD_L)   # 윗변 가운데 보석
    d.line([5, SLOT - 1, SLOT - 6, SLOT - 1], fill=GOLD)
    for y in range(2, SLOT - 2):                      # 칸 안쪽 위의 옅은 빛
        d.line([2, y, SLOT - 3, y], fill=mix((58, 46, 40), FRAME_DARK[:3], min(1, y / 12)) + (240,))
    # 왼쪽 아래 키 표시
    d.rectangle([1, SLOT - 8, 3 + 4 * len(label), SLOT - 2], fill=INK)
    tiny_text(img, 2, SLOT - 7, label, GOLD)
    return img


def slot_dim():
    img = Image.new("RGBA", (SLOT, SLOT), (0, 0, 0, 0))
    ImageDraw.Draw(img).rectangle([2, 2, SLOT - 3, SLOT - 9], fill=(0, 0, 0, 150))
    return img


def icon(kind):
    """16x16 흰 아이콘 (글자색으로 등급 색이 입혀진다)"""
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    W = (255, 255, 255, 255)
    if kind == "DASH":
        d.line([2, 8, 12, 8], fill=W, width=2); d.polygon([(10, 4), (14, 8), (10, 12)], fill=W)
        d.line([2, 4, 6, 4], fill=W); d.line([2, 12, 6, 12], fill=W)
    elif kind == "SLAM":
        for a in range(0, 360, 45):
            r = math.radians(a)
            d.line([8 + 3 * math.cos(r), 8 + 3 * math.sin(r), 8 + 7 * math.cos(r), 8 + 7 * math.sin(r)], fill=W, width=2)
        d.ellipse([6, 6, 10, 10], fill=W)
    elif kind == "FLURRY":
        for o in (-4, 0, 4):
            d.line([3 + o, 13, 11 + o, 3], fill=W, width=1)
        d.line([4, 13, 12, 3], fill=W)
    elif kind == "VOLLEY":
        for a in (-25, 0, 25):
            r = math.radians(a - 90)
            d.line([8, 14, 8 + 11 * math.cos(r), 14 + 11 * math.sin(r)], fill=W)
        d.polygon([(6, 4), (8, 1), (10, 4)], fill=W)
    elif kind == "HEAL":
        d.rectangle([6, 2, 9, 13], fill=W); d.rectangle([2, 6, 13, 9], fill=W)
    elif kind == "LEAP":
        d.polygon([(8, 1), (14, 8), (10, 8), (10, 14), (6, 14), (6, 8), (2, 8)], fill=W)
    elif kind == "GUARD":
        d.polygon([(8, 1), (14, 3), (13, 10), (8, 15), (3, 10), (2, 3)], outline=W, fill=None)
        d.polygon([(8, 4), (11, 5), (10, 9), (8, 12), (6, 9), (5, 5)], fill=W)
    elif kind == "JUDGMENT":
        d.ellipse([1, 9, 14, 14], outline=W); d.polygon([(7, 0), (8, 0), (10, 11), (5, 11)], fill=W)
    elif kind == "FISSURE":
        for x, h in ((0, 4), (4, 7), (8, 10), (12, 14)):
            d.polygon([(x, 14), (x + 2, 14 - h), (x + 3, 14)], fill=W)
        d.line([0, 15, 15, 15], fill=W)
    elif kind == "SWORDFALL":
        d.rectangle([7, 0, 8, 3], fill=W); d.rectangle([4, 4, 11, 5], fill=W)
        d.polygon([(6, 6), (9, 6), (9, 11), (8, 14), (7, 14), (6, 11)], fill=W)
        d.line([1, 11, 3, 14], fill=W); d.line([14, 11, 12, 14], fill=W)
    elif kind == "BOLT":
        d.line([1, 14, 11, 4], fill=W, width=3); d.polygon([(8, 2), (15, 0), (13, 7)], fill=W)
        d.line([1, 8, 4, 5], fill=W); d.line([7, 14, 10, 11], fill=W)
    elif kind == "FIELD":
        for a in (0, 120, 240): d.arc([1, 1, 14, 14], a, a + 85, fill=W, width=2)
        d.ellipse([6, 6, 9, 9], fill=W)
    return img


def banner():
    """상단 알림 틀 240x22 (폰트 글리프는 256px 을 넘으면 안 보인다): 어두운 반투명 띠 + 금색 테두리 장식 (우리 디자인)"""
    w, h = 240, 22
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for x in range(w):
        edge = min(x, w - 1 - x)
        a = int(200 * min(1, edge / 40))
        d.line([x, 3, x, h - 4], fill=FRAME_DARK[:3] + (a,))
    for x in range(20, w - 20):
        edge = min(x - 20, w - 21 - x)
        a = int(255 * min(1, edge / 30))
        img.putpixel((x, 2), GOLD_L[:3] + (a,))
        img.putpixel((x, h - 3), GOLD_D[:3] + (a,))
    # 가운데 위아래 마름모 장식
    for cx, cy in [(w // 2, 2), (w // 2, h - 3)]:
        d.polygon([(cx - 4, cy), (cx, cy - 2), (cx + 4, cy), (cx, cy + 2)], fill=GOLD)
        for s in (1, -1):                             # 마름모 양옆의 깃과 구슬
            d.line([cx + s * 6, cy, cx + s * 16, cy], fill=GOLD_L)
            d.line([cx + s * 7, cy + (1 if cy < h // 2 else -1), cx + s * 12, cy + (1 if cy < h // 2 else -1)], fill=GOLD)
            d.point([(cx + s * 19, cy), (cx + s * 22, cy)], fill=GOLD_L)
    for s, x in ((1, 24), (-1, w - 25)):              # 양 끝의 말린 장식
        d.arc([x - 4, 5, x + 4, 13], *((90, 360) if s > 0 else (180, 90)), fill=GOLD)
        d.arc([x - 2 + s * 8, 9, x + 2 + s * 8, 13], 0, 359, fill=GOLD_D)
        d.polygon([(x - s * 8, 11), (x - s * 5, 8), (x - s * 2, 11), (x - s * 5, 14)], fill=GOLD_L)
    return img


RED, BLUE = ((196, 48, 58, 255), (255, 120, 120, 255)), ((52, 110, 220, 255), (130, 180, 255, 255))


def main():
    previews = []
    previews.append(write_fx("slash", slash_layers()))
    previews.append(write_fx("slash_soft", soft_slash_layers()))
    previews.append(write_fx("ring", ring_layers()))

    providers = []
    hud = J / "textures/font/hud"

    def glyph(img, name, code, ascent):
        save(img, hud / f"{name}.png")
        providers.append({"type": "bitmap", "file": f"jhrpg:font/hud/{name}.png",
                          "ascent": ascent, "height": img.height, "chars": [chr(code)]})
        return img

    for i in range(21):
        glyph(framed(i, *RED, HEART, True), f"hp_{i}", HP_BASE + i, 10)
        glyph(framed(i, *BLUE, DROP, False), f"mp_{i}", MP_BASE + i, 10)
    for i, label in enumerate(["F", "^F", "Q", "^Q"]):
        previews.append(glyph(slot_frame(label), f"slot_{i}", SLOT_BASE + i, 15))
    glyph(slot_dim(), "slot_dim", SLOT_DIM, 15)
    for i, kind in enumerate(ICONS):
        previews.append(glyph(icon(kind), f"icon_{kind.lower()}", ICON_BASE + i, 12))
    previews.append(glyph(banner(), "banner", BANNER, -4))
    glyph(coin(), "coin", COIN, 8)
    glyph(bowl(), "bowl", BOWL, 8)
    glyph(gem(), "gem", GEM, 15)
    for img, n in zip(exp_bars(), ("background", "progress")):
        save(img, PACK / f"minecraft/textures/gui/sprites/hud/experience_bar_{n}.png")
    providers.append({"type": "space", "advances": {chr(k): v for k, v in SPACE.items()}})
    write_json(J / "font/hud.json", {"providers": providers})

    # WHITE 보스바 막대를 투명하게 → 알림창 전용
    clear = Image.new("RGBA", (182, 5), (0, 0, 0, 0))
    for n in ("white_background", "white_progress"):
        save(clear, PACK / f"minecraft/textures/gui/sprites/boss_bar/{n}.png")

    # 미리보기: 실제 액션바 배치 그대로 (세 배)
    row = Image.new("RGBA", (400, 60), (90, 110, 80, 255))
    x = 8
    for img, up in [(gem(), 15), (framed(14, *RED, HEART, True), 10)] + [(slot_frame(k), 15) for k in ("F", "^F", "Q", "^Q")] + [(framed(9, *BLUE, DROP, False), 10), (coin(), 8), (bowl(), 8)]:
        row.alpha_composite(img, (x, 20 - up))
        x += img.width + 3
    for y, k in ((36, 0), (36, 1)):
        part = exp_bars()[k]
        row.alpha_composite(part if k == 0 else part.crop((0, 0, 110, 5)), (100, y))
    big = Image.new("RGBA", (1200, 260), (90, 110, 80, 255))
    big.alpha_composite(row.resize((1200, 180), Image.NEAREST))
    big.alpha_composite(banner().resize((720, 66), Image.NEAREST), (240, 180))
    out = ROOT / "build/hud_preview.png"
    out.parent.mkdir(exist_ok=True)
    big.save(out)
    print(f"생성 완료: 이펙트 2종, HUD 글리프 {len(providers) - 1}개 -> packs/rpg\n미리보기: {out.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
