"""음식 아이콘(16x16)을 packs/rpg 에 생성한다. 음식 목록은 plugin 의 cooking.yml 에서 읽는다.

사용법 (MNSEVER 폴더에서):  python tools/gen_food.py
미리보기: build/food_preview.png (요리 창과 불 맞추기 막대 포함)

음식 하나에 f_<id> 함수 하나. 이름 뒤에 _locked 가 붙은 것은 아직 못 만드는 음식의 어두운 그림이다.
"""
import re
from PIL import Image, ImageDraw

import gen_gui as gui
from gen_gui import INK, ROOT, rgb

PLATE, PLATE_D = rgb("#e6dfd0"), rgb("#a89c88")
WOOD, WOOD_D = rgb("#9a6238"), rgb("#5e3820")


def plate(d, y=11):
    d.ellipse([1, y - 1, 14, y + 4], fill=PLATE_D)
    d.ellipse([1, y - 2, 14, y + 3], fill=PLATE)


def bowl(d, soup, soup_l):
    d.pieslice([1, 1, 14, 14], 0, 180, fill=WOOD)
    d.arc([1, 1, 14, 14], 20, 160, fill=WOOD_D)
    d.ellipse([1, 5, 14, 10], fill=WOOD_D)
    d.ellipse([2, 6, 13, 9], fill=soup)
    d.line([4, 7, 7, 7], fill=soup_l)


def f_campfire_potato(d):
    d.ellipse([1, 5, 14, 13], fill=rgb("#a8703c"))
    d.ellipse([2, 5, 13, 11], fill=rgb("#c68c50"))
    d.ellipse([4, 5, 11, 9], fill=rgb("#ffe9a0"))
    d.line([5, 6, 9, 6], fill=rgb("#fffbe0"))
    d.point([(3, 11), (6, 12), (11, 11)], fill=rgb("#6e4422"))
    d.rectangle([7, 7, 9, 8], fill=rgb("#ffd048"))


def f_fish_skewer(d):
    d.line([1, 14, 14, 1], fill=WOOD, width=1)
    for x, y in ((4, 11), (8, 7), (12, 3)):
        d.rectangle([x - 2, y - 1, x + 1, y + 2], fill=rgb("#d8904c"))
        d.line([x - 2, y - 1, x + 1, y - 1], fill=rgb("#f6cc88"))
        d.line([x - 1, y + 2, x + 1, y], fill=rgb("#8a4c24"))


def f_garden_salad(d):
    d.ellipse([2, 2, 8, 9], fill=rgb("#4c9a3c"))
    d.ellipse([6, 1, 13, 9], fill=rgb("#6cc04c"))
    d.line([9, 2, 10, 7], fill=rgb("#a6e878"))
    d.line([4, 4, 5, 7], fill=rgb("#86cc5c"))
    bowl(d, rgb("#5aae44"), rgb("#a6e878"))
    d.rectangle([4, 5, 5, 7], fill=rgb("#ff9a3c"))
    d.rectangle([9, 6, 11, 7], fill=rgb("#c83c5c"))


def f_mushroom_soup(d):
    bowl(d, rgb("#d8b488"), rgb("#f4dcb4"))
    d.pieslice([3, 3, 8, 9], 180, 360, fill=rgb("#d84838"))
    d.point([(5, 4), (7, 5)], fill=(255, 255, 255, 255))
    d.rectangle([5, 6, 6, 7], fill=PLATE)
    d.pieslice([8, 4, 12, 9], 180, 360, fill=rgb("#9c7050"))
    d.point((10, 7), fill=PLATE)


def f_honey_toast(d):
    d.rectangle([2, 4, 13, 13], fill=rgb("#a8683a"))
    d.ellipse([1, 1, 8, 7], fill=rgb("#a8683a"))
    d.ellipse([7, 1, 14, 7], fill=rgb("#a8683a"))
    d.rectangle([3, 4, 12, 12], fill=rgb("#f0c684"))
    d.rectangle([4, 3, 11, 4], fill=rgb("#f0c684"))
    d.polygon([(4, 4), (11, 4), (11, 8), (10, 10), (9, 8), (7, 8), (6, 11), (5, 8), (4, 8)], fill=rgb("#ffb428"))
    d.line([5, 5, 8, 5], fill=rgb("#fff0a8"))


def f_hunter_stew(d):
    bowl(d, rgb("#8e4a26"), rgb("#c07840"))
    d.rectangle([3, 5, 5, 7], fill=rgb("#6a3420"))
    d.line([3, 5, 5, 5], fill=rgb("#b06a48"))
    d.rectangle([7, 4, 8, 7], fill=rgb("#ff9a3c"))
    d.rectangle([10, 5, 12, 7], fill=rgb("#f2d88c"))
    d.line([6, 0, 7, 2], fill=PLATE)
    d.line([10, 0, 9, 2], fill=PLATE)


def f_salmon_steak(d):
    plate(d, 10)
    d.polygon([(2, 9), (5, 4), (12, 3), (13, 6), (10, 10), (4, 11)], fill=rgb("#f08058"))
    d.line([2, 9, 5, 4, 12, 3], fill=rgb("#b84c34"))
    for x in (6, 9):
        d.line([x, 5, x + 1, 9], fill=rgb("#ffc09c"))
    d.line([10, 11, 13, 9], fill=rgb("#5cae48"))


def f_pumpkin_tart(d):
    d.polygon([(1, 11), (8, 2), (15, 11)], fill=rgb("#f08c28"))
    d.line([8, 3, 4, 9], fill=rgb("#ffb95c"))
    d.rectangle([1, 11, 14, 13], fill=rgb("#c88844"))
    d.line([1, 13, 14, 13], fill=rgb("#8a5428"))
    for x in (3, 7, 11):
        d.point((x, 11), fill=rgb("#f0c684"))
    d.ellipse([6, 4, 10, 8], fill=(255, 252, 240, 255))


def f_ember_ribs(d):
    plate(d, 11)
    d.polygon([(2, 9), (3, 4), (12, 3), (14, 8), (12, 11), (4, 12)], fill=rgb("#94381e"))
    d.line([3, 5, 12, 4], fill=rgb("#e87838"))
    for x in (5, 8, 11):
        d.line([x, 1, x, 5], fill=PLATE, width=1)
        d.line([x, 6, x, 10], fill=rgb("#5c1e14"))
    d.point([(4, 7), (7, 8), (10, 7)], fill=rgb("#ffd048"))


def f_harvest_feast(d):
    plate(d, 11)
    d.ellipse([2, 4, 10, 12], fill=rgb("#b8642c"))
    d.ellipse([3, 4, 8, 9], fill=rgb("#e69a50"))
    d.line([10, 7, 13, 4], fill=PLATE, width=2)
    d.rectangle([10, 9, 13, 11], fill=rgb("#f08058"))
    d.polygon([(3, 3), (5, 1), (6, 3)], fill=rgb("#5cae48"))
    d.line([1, 11, 3, 12], fill=rgb("#ffc83c"), width=2)
    d.point([(8, 2), (12, 1), (1, 3)], fill=rgb("#fff0a8"))


def f_market_skewer(d):
    d.line([1, 14, 14, 1], fill=WOOD, width=1)
    for (x, y), c in zip(((4, 11), (8, 7), (12, 3)), ("#a8442c", "#6cb04c", "#a8442c")):
        d.ellipse([x - 3, y - 2, x + 1, y + 2], fill=rgb(c))
        d.line([x - 2, y - 2, x, y - 2], fill=rgb("#e88c5c" if c == "#a8442c" else "#b4e890"))
        d.point([(x - 1, y + 1)], fill=rgb("#5c2014" if c == "#a8442c" else "#3c7830"))


def f_carrot_soup(d):
    bowl(d, rgb("#f09838"), rgb("#ffd08c"))
    d.line([8, 7, 11, 7], fill=rgb("#fff0d0"))
    d.point([(5, 8), (10, 8)], fill=rgb("#fff0d0"))
    d.line([6, 5, 7, 6], fill=rgb("#6cc04c"))
    d.line([8, 4, 7, 6], fill=rgb("#a6e878"))
    d.line([5, 0, 6, 2], fill=PLATE)
    d.line([10, 0, 9, 2], fill=PLATE)


def f_seaweed_roll(d):
    plate(d, 11)
    for x, y in ((2, 6), (8, 6), (5, 2)):
        d.ellipse([x, y, x + 6, y + 6], fill=rgb("#1f3a2c"))
        d.ellipse([x + 1, y + 1, x + 5, y + 5], fill=rgb("#f6f2e4"))
        d.rectangle([x + 2, y + 2, x + 4, y + 4], fill=rgb("#f08058"))
        d.point((x + 2, y + 2), fill=rgb("#ffc83c"))


def f_honey_chicken(d):
    plate(d, 11)
    d.ellipse([2, 4, 11, 12], fill=rgb("#c8742c"))
    d.ellipse([3, 4, 9, 9], fill=rgb("#f0a848"))
    d.line([4, 5, 7, 5], fill=rgb("#ffe08c"))
    d.line([10, 6, 13, 3], fill=PLATE, width=2)
    d.point([(13, 1), (14, 3)], fill=PLATE)
    d.ellipse([8, 7, 12, 11], fill=rgb("#b45f24"))
    d.line([5, 8, 5, 11], fill=rgb("#ffc83c"))
    d.line([8, 9, 8, 12], fill=rgb("#ffc83c"))


def f_pumpkin_bread(d):
    d.ellipse([1, 5, 14, 13], fill=rgb("#a8602c"))
    d.ellipse([2, 4, 13, 11], fill=rgb("#e8983c"))
    d.line([4, 5, 9, 5], fill=rgb("#ffd484"))
    for x in (5, 8, 11):
        d.line([x, 5, x - 2, 9], fill=rgb("#fff0c0"))
    d.point([(4, 10), (9, 10), (12, 8)], fill=rgb("#8fbf52"))


def f_puffer_soup(d):
    bowl(d, rgb("#cfe6dc"), rgb("#f4fffa"))
    d.ellipse([4, 2, 11, 8], fill=rgb("#f2d060"))
    d.rectangle([5, 6, 10, 7], fill=rgb("#fff6da"))
    d.point([(6, 4), (9, 4)], fill=INK)
    d.point([(4, 2), (7, 1), (11, 2), (3, 5), (12, 5)], fill=rgb("#c89030"))
    d.line([3, 7, 4, 6], fill=rgb("#4c9a5c"))
    d.line([12, 7, 11, 8], fill=rgb("#4c9a5c"))


def f_moon_porridge(d):
    bowl(d, rgb("#f2a83c"), rgb("#ffdc84"))
    d.ellipse([6, 5, 10, 8], fill=rgb("#fffbe0"))
    d.point([(8, 5), (9, 6)], fill=rgb("#ffdc84"))
    d.point([(4, 7), (11, 7)], fill=rgb("#7ab04c"))
    d.line([4, 0, 5, 2], fill=rgb("#dfe8ff"))
    d.line([11, 0, 10, 2], fill=rgb("#dfe8ff"))


def f_reed_roast(d):
    d.line([1, 13, 14, 13], fill=rgb("#d8b460"))
    d.line([2, 14, 13, 12], fill=rgb("#a87c34"))
    d.ellipse([2, 3, 13, 11], fill=rgb("#8c3a1c"))
    d.ellipse([3, 3, 11, 8], fill=rgb("#cc6a30"))
    d.line([4, 4, 8, 4], fill=rgb("#ffb870"))
    for x in (5, 8, 11):
        d.line([x, 5, x - 1, 9], fill=rgb("#5c2010"))
    d.line([13, 6, 15, 3], fill=PLATE)
    d.line([0, 9, 2, 7], fill=PLATE)
    d.point([(3, 1), (9, 1), (12, 2)], fill=rgb("#ffd048"))


def f_mist_platter(d):
    plate(d, 11)
    for x, c, hi in ((2, "#f07858", "#ffc0a4"), (6, "#f4ece8", "#ffffff"), (10, "#f09cac", "#ffd8de")):
        d.polygon([(x, 9), (x + 2, 4), (x + 4, 5), (x + 2, 10)], fill=rgb(c))
        d.line([x + 1, 8, x + 3, 5], fill=rgb(hi))
    d.line([2, 11, 6, 11], fill=rgb("#3c7c50"))
    d.point([(12, 10), (13, 10)], fill=rgb("#8cd060"))


def icon(fid):
    """그림 둘레에 어두운 외곽선을 두른다"""
    art = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    globals()[f"f_{fid}"](ImageDraw.Draw(art))
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y in range(16):
        for x in range(16):
            near = any(0 <= x + a < 16 and 0 <= y + b < 16 and art.getpixel((x + a, y + b))[3] for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if near:
                img.putpixel((x, y), (44, 26, 20, 255))
    img.alpha_composite(art)
    r, g, b, a = img.convert("LA").convert("RGBA").split()
    return img, Image.merge("RGBA", [c.point(lambda v: int(v * 0.4)) for c in (r, g, b)] + [a])


def main():
    text = (ROOT / "plugin/src/main/resources/cooking.yml").read_text(encoding="utf-8")
    ids = re.findall(r"^  (\w+):", text.split("\nfoods:")[1], re.M)
    icons = [icon(i) for i in ids]
    for fid, (img, locked) in zip(ids, icons):
        gui.item(f"food/{fid}", img)
        gui.item(f"food/{fid}_locked", locked)

    w = gui.cook()
    page = w.img.crop((gui.X0 - gui.SIDE, 0, gui.X0 - gui.SIDE + gui.W, w.img.height))
    put = lambda im, col, row: page.alpha_composite(im, (gui.SIDE + 8 + col * 18, 18 + row * 18 - gui.HEAD_Y))
    for i, (img, locked) in enumerate(icons[:10]):
        put(img if i < 7 else locked, i % 5 * 2, 1 + i // 5)
    put(gui.cook_icon(), 0, 4)
    put(icons[5][0], 8, 4)
    put(Image.open(ROOT / "packs/rpg/assets/jhrpg/textures/item/core/herb_ember.png").convert("RGBA"), 6, 4)
    put(gui.batch("x2", True), 7, 4)
    for i, n in enumerate("135"):
        put(gui.batch("x" + n, n == "3"), 2 + i, 4)
    sheet = Image.new("RGBA", (gui.W + 200, page.height + 16), (96, 118, 92, 255))
    sheet.alpha_composite(page, (8, 8))
    bar = gui.cook_bar()
    d = ImageDraw.Draw(bar)
    d.rectangle([70, 2, 102, 7], fill=(232, 168, 60, 255))
    d.rectangle([81, 2, 91, 7], fill=(108, 224, 90, 255))
    sheet.alpha_composite(bar, (gui.W + 20, 40))
    sheet.alpha_composite(gui.needle(), (gui.W + 20 + 77, 37))
    for i, (img, _) in enumerate(icons):
        sheet.alpha_composite(img.resize((32, 32), Image.NEAREST), (gui.W + 16 + i % 5 * 36, 80 + i // 5 * 40))
    sheet.resize((sheet.width * 3, sheet.height * 3), Image.NEAREST).save(ROOT / "build/food_preview.png")
    print(f"생성 완료: 음식 {len(ids)}개 -> packs/rpg, 미리보기: build/food_preview.png")


if __name__ == "__main__":
    main()
