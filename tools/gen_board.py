"""모든 창의 영역별 배경과 제목 배너를 packs/rpg 에 생성한다.

사용법:  py tools/gen_board.py

다이얼로그 '제목' 글자 자리에 폰트 jhrpg:board 의 그림 글자를 넣어 배경처럼 보이게 한다.
본문은 스크롤 영역에 잘리지만 제목은 잘리지 않고 가장 먼저 그려져서 버튼과 글 뒤에 깔린다.

게시판은 위(배너 포함) + 가운데 조각 여러 개 + 아래로 쌓는다. 글리프는 256px 을 넘을 수 없어 좌우로 나눈다.
글리프 코드와 크기는 plugin 의 Board.java 와 반드시 같아야 한다.
"""
import json
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
from PIL import Image, ImageDraw

from emblems import EW, THEMES, emblem, mix, shape, wings
from gen_widgets import CLEAR, OUTLINE

ROOT = Path(__file__).resolve().parent.parent
J = ROOT / "packs/rpg/assets/jhrpg"

TITLE_Y = 11              # 26.3 다이얼로그에서 제목 글자의 y
WIDTH, HALF = 440, 220
TOP_Y, TOP_H = 4, 140     # 문양이 있는 위 조각: y 4..144
SLIM_H = 63               # 문양이 없는 위 조각: y 4..67 (긴 창·확인 창)
MID_H, MAX_MID = 11, 40
BOTTOM_H = 16
GRID_Y = TOP_Y + SLIM_H   # 가운데 조각이 놓이는 첫 y. 144 도 이 격자 위에 있다.
FRAME_Y = 6               # 위 조각 안에서 게시판 틀이 시작하는 화면 y

EMBLEM_Y = 46             # 문양이 시작하는 화면 y (높이 92)

TOP, SLIM, PIECES = 0xE000, 0xE080, 0xE100   # PIECES + 영역 * 160 + (가운데 왼쪽 40, 오른쪽 40, 아래 왼쪽 40, 오른쪽 40)
SPACES = {0xF801: -1, 0xF802: -WIDTH, 0xF803: 25, 0xF804: 435}

# 제목 글자의 16x16 도트 모양 (GNU Unifont)
HEX = {
    "구": "000000001FFC0004000400040004000400007FFF008000800080008000800080", "합": "0000000004047FC400041F07208420841F0400040000100410041FFC10040FFC",
    "니": "0000000000042004200420042004200420042004200420041F84000400040004", "다": "0000000000043F84200420042004200720042004200420041F84000400040004",
    "손": "000000000080008001400630180C008000807FFF000010001000100010000FFC", "맛": "000000003F84208420842087208420841F84000400000080008001400630180C",
    "머": "0000000000043F8420842084208420BC20842084208420841F84000400040004",
    "등": "000000001FFC1000100010000FFC00007FFF000000000FF81004100410040FF8",
    "꾸": "000000001F7C0104010402040408000000007FFF008000800080008000800080",
    "밈": "000000003F84208420842084208420841F84000400001FFC1004100410040FFC",
    "겉": "000000003F8400840084013C010406043804000400001FFC10001FF810000FFC",
    "무": "000000001FFC1004100410040FFC000000007FFF008000800080008000800080",
    "습": "000000000080008001400630180C00007FFF00000000100410041FFC10040FFC",
    "거": "0000000000043F8400840084008400BC0104010402040C043004000400040004",
    "래": "0000000000123F920092009200923F1E20122012201220121F92001200120012",
    "인": "000000000E04110420842084208411040E040004000410041000100010000FFC",
    "취": "0000000004043F840A0411042084000400047FF4040404040404040404040404",
    "소": "000000000000008000800080014002200410180C0080008000807FFF00000000",
    "탈": "000000003F84200420043F07200420041F84000400001FFC00041FF810000FFC",
    "것": "000000003F8400840084013C010406043804000400000080008001400630180C",
    "략": "000000003F84008400873F04200420071F84000400001FFC0004000400040004",
    "록": "000000001FFC00041FF810000FFC008000807FFF00001FFC0004000400040004",
    "야": "0000000000040E04110420842087208420842087208411040E04000400040004",
    "광": "000000003F840084008400870084048404047FF400000FF81004100410040FF8",
    "농": "0000000010001000100010000FFC008000807FFF00000FF81004100410040FF8",
    "리": "0000000000043F840084008400843F0420042004200420041F84000400040004",
    "물": "000000001FFC1004100410040FFC00007FFF008000801FFC00041FF810000FFC",
    "부": "00000000100410041FFC10040FFC000000007FFF008000800080008000800080",
    "사": "00000000000404040404040404040A070A040A04110411042084000400040004",
    "산": "000000000404040404040A070A04110420840004000410041000100010000FFC",
    "수": "000000000080008001400630180C000000007FFF008000800080008000800080",
    "선": "000000000404040404040A3C0A04110420840004000410041000100010000FFC",
    "함": "0000000004047FC400041F07208420841F04000400001FFC1004100410040FFC",
    "모": "0000000000001FFC100410041004100410040FFC0080008000807FFF00000000",
    "집": "000000003F84040404040A040A041104208400040000100410041FFC10040FFC",
    "어": "0000000000040E0411042084208420BC20842084208411040E04000400040004",
    "요": "00000000000007F00808100410041004080807F00220022002207FFF00000000",
    "확": "0000000004047FC4110420871F04040404047FF400001FFC0004000400040004",
    "의": "0000000000040E04110420842084208411040E040004000400047FF400040004",
    "뢰": "0000000000043F84008400843F04200420041F840404040404047FF400040004",
    "게": "0000000000123F9200920092009200F20112011202120C123012001200120012",
    "시": "00000000000404040404040404040A040A040A04110411042084000400040004",
    "판": "000000003F84000411041107110411043F840004000410041000100010000FFC",
    "잠": "000000003F84040404040A070A0411042084000400001FFC1004100410040FFC",
    "긴": "000000003F840084008401040104060438040004000410041000100010000FFC",
    "끝": "000000001F7C010401040204040800007FFF000000001FFC10001FF810000FFC",
    "낸": "00000000201220122012201E201220121F9200120012081208000800080007FE",
    "포": "0000000000001FFC000004100410041004101FFC0080008000807FFF00000000",
    "기": "0000000000043F8400840084008400840104010402040C043004000400040004",
    "장": "000000003F84040404040A070A0411042084000400000FF81004100410040FF8",
    "비": "00000000000420842084208420843F8420842084208420841F84000400040004",
    "강": "000000003F84008400840107010406043804000400000FF81004100410040FF8",
    "화": "0000000000041F0400047FC400041F07208420841F04040404047FF400040004",
    "상": "000000000404040404040A070A0411042084000400000FF81004100410040FF8",
    "점": "000000003F84040404040A3C0A0411042084000400001FFC1004100410040FFC",
    "파": "0000000000043F84000411041104110711041104110411043F84000400040004",
    "티": "0000000000043F842004200420043F0420042004200420041F84000400040004",
    "초": "00000000000003E000001FFC008001400630180C0080008000807FFF00000000",
    "대": "0000000000123F92201220122012201E20122012201220121F92001200120012",
    "나": "0000000000042004200420042004200720042004200420041F84000400040004",
    "가": "0000000000043F8400840084008400870104010402040C043004000400040004",
    "검": "000000003F8400840084013C010406043804000400001FFC1004100410040FFC",
    "과": "0000000000043F840084008400840087008400840484040404047FF400040004",
    "방": "000000002084208420843F87208420841F84000400000FF81004100410040FF8",
    "패": "0000000000123F92001211121112111E11121112111211123F92001200120012",
    "권": "000000003F84008400840084008400847FF40404043C14041000100010000FFC",
    "능": "0000000010001000100010000FFC00007FFF000000000FF81004100410040FF8",
    "단": "000000003F84200420042007200420041F840004000410041000100010000FFC",
    "창": "000000001F0400043F8404070A0411042084000400000FF81004100410040FF8",
    "도": "0000000000001FFC100010001000100010000FFC0080008000807FFF00000000",
    "끼": "0000000000043F84048404840484048404840904090412042404000400040004",
    "활": "0000000004047FC4110420871F04040404047FF400001FFC00041FF810000FFC",
    "스": "000000000000008000800080014002200410180C0000000000007FFF00000000",
    "태": "0000000000123F922012201220123F1E20122012201220121F92001200120012",
    "프": "0000000000001FFC000004100410041004101FFC0000000000007FFF00000000",
    "신": "000000000404040404040A040A04110420840004000410041000100010000FFC",
    "구": "000000001FFC0004000400040004000400007FFF008000800080008000800080",
    "반": "000000002084208420843F87208420841F840004000410041000100010000FFC",
    "지": "0000000000043F840404040404040A040A040A04110411042084000400040004",
    "목": "000000001FFC1004100410040FFC008000807FFF00001FFC0004000400040004",
    "걸": "000000003F8400840084013C010406043804000400001FFC00041FF810000FFC",
    "이": "0000000000040E04110420842084208420842084208411040E04000400040004",
    "귀": "000000003F840084008400840084008400047FF4040404040404040404040404",
    "몬": "000000001FFC1004100410040FFC008000807FFF000010001000100010000FFC",
    "터": "0000000000043F842004200420043F3C20042004200420041F84000400040004",
    "감": "000000003F84008400840107010406043804000400001FFC1004100410040FFC",
    "생": "000000000412041204120A1E0A12111220920012000007FC08020802080207FC",
    "직": "000000003F84040404040A040A0411042084000400001FFC0004000400040004",
    "업": "000000000E041104208420BC208411040E0400040000100410041FFC10040FFC",
    "던": "000000003F8420042004203C200420041F840004000410041000100010000FFC",
    "전": "000000003F84040404040A3C0A04110420840004000410041000100010000FFC",
    "안": "000000000E04110420842087208411040E040004000410041000100010000FFC",
    "성": "000000000404040404040A3C0A0411042084000400000FF81004100410040FF8",
    "공": "000000001FFC0004000400040004008400807FFF00000FF81004100410040FF8",
    "실": "000000000404040404040A040A0411042084000400001FFC00041FF810000FFC",
    "괴": "0000000000043F840084008400840084008400840484040404047FF400040004",
    "력": "000000003F84008400BC3F042004203C1F84000400001FFC0004000400040004",
    "치": "0000000000041F0400043F84040404040A040A04110411042084000400040004",
    "내": "0000000000122012201220122012201E20122012201220121F92001200120012",
    "땅": "000000003B84220422042207220422041984000400000FF81004100410040FF8",
    "순": "000000000080008001400630180C000000007FFF008010801080100010000FFC",
    "위": "000000001F042084208420841F04000400047FF4040404040404040404040404",
    "칭": "000000001F0400043F8404040A0411042084000400000FF81004100410040FF8",
    "호": "00000000000003E000001FFC000007F00808080807F0008000807FFF00000000",
    "빈": "000000002084208420843F84208420841F840004000410041000100010000FFC",
    "월": "000000001F0420842084209C1F0400047FF4040404001FFC00041FF810000FFC",
    "척": "000000001F0400043F84043C0A0411042084000400001FFC0004000400040004",
}
# (Board.Art 이름, 제목, 문양, 영역) : 순서와 이름이 Board.java 의 Art 와 같아야 한다
TOPS = [
    ("QUEST_BOARD", "의뢰 게시판", "scroll", "quest"), ("QUEST_LOCKED", "잠긴 의뢰", "lock", "quest"),
    ("QUEST_DONE", "끝낸 의뢰", "laurel", "quest"), ("QUEST_KILL", "의뢰", "swords", "quest"),
    ("QUEST_LEVEL", "의뢰", "star", "quest"), ("QUEST_DUNGEON", "의뢰", "gate", "quest"),
    ("QUEST_ABANDON", "의뢰 포기", "scroll", "quest"),
    ("FORGE", "장비 강화", "anvil", "forge"), ("FORGE_ITEM", "장비 강화", "none_forge", "forge"),
    ("SHOP", "상점", "coins", "shop"), ("SHOP_ITEM", "상점", "none_shop", "shop"),
    ("PARTY", "파티", "shield", "party"), ("PARTY_INVITE", "파티 초대", "shield", "party"), ("PARTY_LEAVE", "파티 나가기", "shield", "party"),
    ("SKILL_SWORD", "검과 방패 권능", "sword_shield", "skill"), ("SKILL_DAGGER", "단검 권능", "dagger", "skill"),
    ("SKILL_SPEAR", "창 권능", "spear", "skill"), ("SKILL_AXE", "도끼 권능", "axe", "skill"),
    ("SKILL_BOW", "활 권능", "bow", "skill"), ("SKILL_STAFF", "스태프 권능", "staff", "skill"),
    ("ACCESSORY", "장신구", "gem", "jewel"), ("RING", "반지", "ring", "jewel"),
    ("NECKLACE", "목걸이", "necklace", "jewel"), ("EARRING", "귀걸이", "earring", "jewel"),
    ("CODEX", "몬스터 도감", "skull", "codex"), ("JOBS", "생활 직업", "tools", "job"), ("DUNGEONS", "던전 안내", "gate", "dungeon"),
    ("SKILL_GREATSWORD", "대검 권능", "greatsword", "skill"),
    ("FORGE_SUCCESS", "강화 성공", "none_win", "win"),
    ("FORGE_FAIL", "강화 실패", "none_fail", "fail"), ("FORGE_BREAK", "장비 파괴", "broken", "fail"),
    ("ABILITIES", "능력치", "star", "skill"),
    ("LAND", "내 땅", "farm", "land"), ("LAND_BUY", "빈 땅", "farm", "land"), ("LAND_INVITE", "땅 초대", "farm", "land"),
    ("JOB_MINER", "광부", "ore", "job"), ("JOB_FARMER", "농부", "wheat", "land"), ("JOB_BUTCHER", "도부", "meat", "codex"), ("JOB_FISHER", "어부", "fish", "party"),
    ("JOB_SMITH", "대장장이", "anvil", "forge"), ("JOB_CHEF", "요리사", "pot", "win"), ("HARVEST", "수확물 도감", "basket", "shop"),
    ("BAZAAR", "장터", "stall", "party"), ("RANKING", "순위", "podium", "win"),
    ("TITLES", "칭호", "laurel", "win"),
    ("STORY", "이야기", "none_quest", "quest"),
    ("GIFT", "선물함", "parcel", "win"),
    ("PARTY_FIND", "파티 모집", "notice", "party"),
    ("RECORDS", "공략 기록", "hourglass", "dungeon"),
    ("MOUNTS", "탈것", "horseshoe", "land"),
    ("BIG_FISH", "월척", "fish", "party"),
    ("LOOKS", "무기 겉모습", "none_win", "win"),
    ("BACKS", "등 꾸밈", "none_win", "win"),
    ("HEADS", "머리 꾸밈", "none_win", "win"),
    ("OWN_FOOD", "손맛 요리", "pot", "win"),
]
THEME_ORDER = list(THEMES)   # Board.java 의 Theme 순서

CX = WIDTH // 2
INSET = 6


def frame_lines(theme):
    """틀의 선 색: 바깥 → 안"""
    (_, mid, dark), panel, _, _ = THEMES[theme]
    return [OUTLINE, mix(panel, mid, 0.2) + (255,), mix(panel, mid, 0.1) + (255,), OUTLINE, mix(dark, mid, 0.15)[:3] + (255,), OUTLINE]


def mirror(img):
    """왼쪽 절반을 오른쪽에 뒤집어 붙인다"""
    img.paste(img.crop((0, 0, HALF, img.height)).transpose(Image.Transpose.FLIP_LEFT_RIGHT), (HALF, 0))


def panel(img, y0, y1, theme, inset=INSET):
    d = ImageDraw.Draw(img)
    d.rectangle([inset, y0, HALF, y1], fill=THEMES[theme][1] + (245,))
    for i, c in enumerate(frame_lines(theme)):
        d.line([inset + i, y0, inset + i, y1], fill=c)


def deco_corner(img, y, down, theme, inset=INSET):
    """영역마다 모양이 다른 모서리 장식"""
    d = ImageDraw.Draw(img)
    (light, mid, dark), _, _, kind = THEMES[theme]
    s = 1 if down else -1
    x = inset + 4
    reach = 26 if down else 9
    if kind == "step":      # 계단식 금선
        for off, long, c in ((0, 26, light), (4, 17, mid), (8, 9, dark)):
            d.line([x + off, y + s * off, x + off + long, y + s * off], fill=c)
            d.line([x + off, y + s * off, x + off, y + s * (off + (long if down else min(long, 9 - off)))], fill=c)
        shape(img, [(x + 28, y), (x + 30, y - 2), (x + 32, y), (x + 30, y + 2)], light, mid, dark)
    elif kind == "spike":   # 뾰족한 쇠붙이
        d.polygon([(x, y), (x + 34, y), (x + 9, y + s * 3), (x + 3, y + s * min(9, reach)), (x, y + s * reach)], fill=mid)
        d.line([x, y, x + 34, y], fill=light)
        d.line([x, y, x, y + s * reach], fill=light)
        d.line([x + 40, y, x + 52, y], fill=dark)
    elif kind == "round":   # 덩굴처럼 말린 선
        d.line([x, y, x + 30, y], fill=mid)
        d.line([x, y, x, y + s * reach], fill=mid)
        q = 7 if down else 4
        for cx, cy, k, c in ((x + q + 1, y + s * (q + 1), q, light), (x + q * 3, y + s * (q // 2 + 1), q // 2, mid)):
            d.ellipse([cx - k, cy - k, cx + k, cy + k], outline=c)
        shape(img, [(x + 31, y), (x + 33, y - 2), (x + 35, y), (x + 33, y + 2)], light, mid, dark)
    else:                   # 못 박은 철판
        h = 13 if down else 9
        d.rectangle([x, min(y, y + s * h), x + 20, max(y, y + s * h)], fill=mix(dark, (0, 0, 0), 0.25)[:3] + (255,), outline=mid)
        d.line([x, y, x + 20, y], fill=light)
        for a in (4, 16):
            d.rectangle([x + a - 1, y + s * (h // 2) - 1, x + a, y + s * (h // 2)], fill=light)


def cap(img, y, down, theme, inset):
    """틀의 바깥 모서리에 덧댄 쇠장식: ㄱ자 판, 못, 보석"""
    d = ImageDraw.Draw(img)
    light, mid, dark = THEMES[theme][0]
    s = 1 if down else -1
    plate = mix(dark, mid, 0.35)[:3] + (255,)
    for box in ((inset, y, inset + 22, y + s * 5), (inset, y, inset + 5, y + s * (22 if down else 14))):
        x0, a, x1, b = box
        d.rectangle([x0, min(a, b), x1, max(a, b)], fill=plate, outline=OUTLINE)
    d.line([inset + 1, y + s, inset + 21, y + s], fill=light if down else mid)
    d.line([inset + 1, y + s, inset + 1, y + s * (21 if down else 13)], fill=light)
    for a, b in ((14, 3), (19, 3), (3, 12)) + (((3, 18),) if down else ()):
        d.point([(inset + a, y + s * b)], fill=light)
    c = (inset + 6, y + s * 6)
    shape(img, [(c[0] - 5, c[1]), (c[0], c[1] - 5), (c[0] + 5, c[1]), (c[0], c[1] + 5)], light, mid, dark)
    d.rectangle([c[0] - 1, c[1] - 1, c[0], c[1]], fill=(255, 255, 255, 255))


def filigree(img, x, y, flip, theme):
    """제목 양옆의 덩굴 무늬"""
    d = ImageDraw.Draw(img)
    light, mid, dark = THEMES[theme][0]
    for i, (cx, cy, r) in enumerate(((0, -3, 3), (9, 3, 3), (18, -3, 2))):
        a = (90, 360) if i % 2 == 0 else (0, 270)
        px = x + flip * cx
        d.arc([px - r, y + cy - r, px + r, y + cy + r], *a, fill=(light, mid, dark)[i])
    for n in (4, 13, 22):
        d.point([(x + flip * n, y - 1), (x + flip * n, y)], fill=light)


def title_text(img, text, cy, tone):
    adv = [8 if c == " " else 17 for c in text]
    x, y = CX - sum(adv) // 2, cy - 8
    mask = Image.new("1", img.size)
    for c, a in zip(text, adv):
        if c != " ":
            for row in range(16):
                bits = int(HEX[c][row * 4:row * 4 + 4], 16)
                for i in range(16):
                    if bits >> (15 - i) & 1:
                        mask.putpixel((x + i, y + row), 1)
        x += a
    px = mask.load()
    for yy in range(y - 1, y + 18):
        for xx in range(CX - 90, CX + 90):
            if px[xx, yy]:
                img.putpixel((xx, yy), mix((255, 250, 236), tone, (yy - y) / 15) + (255,))
            elif any(px[xx + a, yy + b] for a in (-1, 0, 1) for b in (-1, 0, 1)):
                img.putpixel((xx, yy), OUTLINE)


def head(img, f, title, theme, inset=INSET):
    """윗변 f 부터 이미지 끝까지: 틀, 제목 띠, 모서리 장식. 좁은 창(gen_gui.py)은 inset 을 키워 쓴다."""
    (light, mid_c, dark), _, header, _ = THEMES[theme]
    d = ImageDraw.Draw(img)
    panel(img, f, img.height - 1, theme, inset)
    lines = frame_lines(theme)
    for i, c in enumerate(lines):
        d.line([inset + i, f + i, HALF, f + i], fill=c)
    y0, y1 = f + 6, f + 30
    d.rectangle([inset + 6, y0, HALF, y1], fill=header + (250,))
    d.line([inset + 6, y1 + 1, HALF, y1 + 1], fill=OUTLINE)
    d.line([inset + 5, y1 + 2, HALF, y1 + 2], fill=lines[4])
    d.line([inset + 6, y1 + 3, HALF, y1 + 3], fill=OUTLINE)
    for y in range(y0, y0 + 9):                       # 제목 띠 위쪽의 은은한 빛
        d.line([inset + 6, y, HALF, y], fill=mix(mix(header, mid_c, 0.2), header, (y - y0) / 9)[:3] + (250,))
    for x in range(inset + 12, HALF, 8):              # 띠 아래의 구슬 선
        d.point([(x, y1 - 1)], fill=mix(header, mid_c, 0.55)[:3] + (255,))
    mid = (y0 + y1) // 2
    end = CX - len(title) * 8 - 18
    for x in range(max(end - 70, inset + 8), end):
        img.putpixel((x, mid), mix(header, mid_c, (x - end + 70) / 70) + (255,))
    shape(img, [(end, mid), (end + 3, mid - 3), (end + 6, mid), (end + 3, mid + 3)], light, mid_c, dark)
    if end - inset > 62:
        filigree(img, end - 14, mid, -1, theme)
    deco_corner(img, y1 + 8, True, theme, inset)
    cap(img, f, True, theme, inset)
    mirror(img)
    wings(img, CX, y1 + 2, light, mid_c, dark)
    title_text(img, title, mid, mix(light, mid_c, 0.35)[:3])


def top_piece(title, symbol, theme):
    """symbol 이 None 이면 문양 없는 낮은 조각"""
    img = Image.new("RGBA", (WIDTH, TOP_H if symbol else SLIM_H), CLEAR)
    head(img, FRAME_Y - TOP_Y, title, theme)
    if symbol:
        # 빈 메달은 놓이는 아이템의 가운데(y 98)에 맞춰 6 내린다
        img.alpha_composite(emblem(symbol, theme), (CX - EW // 2, EMBLEM_Y - TOP_Y + (6 if symbol.startswith("none") else 0)))
    return img


def mid_piece(theme):
    img = Image.new("RGBA", (WIDTH, MID_H), CLEAR)
    panel(img, 0, MID_H - 1, theme)
    mirror(img)
    return img


def bottom_piece(theme, inset=INSET):
    light, mid, dark = THEMES[theme][0]
    img = Image.new("RGBA", (WIDTH, BOTTOM_H), CLEAR)
    d = ImageDraw.Draw(img)
    e = BOTTOM_H - 1
    panel(img, 0, e, theme, inset)
    for i, c in enumerate(frame_lines(theme)):
        d.line([inset + i, e - i, HALF, e - i], fill=c)
    deco_corner(img, e - 8, False, theme, inset)
    cap(img, e, False, theme, inset)
    mirror(img)
    wings(img, CX, e - 7, light, mid, dark, 3)
    return img


def main():
    providers = [{"type": "space", "advances": {chr(k): v for k, v in SPACES.items()}}]
    out = J / "textures/font/board"
    out.mkdir(parents=True, exist_ok=True)
    drawn = set()

    def halves(img, name):
        for side, x in (("l", 0), ("r", HALF)):
            part = img.crop((x, 0, x + HALF, img.height))
            # 글리프 폭은 투명하지 않은 마지막 열로 정해지므로 오른쪽 끝 열이 비면 안 된다
            # (눈에 안 보이는 알파 1 점을 찍는다)
            if not any(part.getpixel((HALF - 1, y))[3] for y in range(part.height)):
                part.putpixel((HALF - 1, 0), (0, 0, 0, 1))
            part.save(out / f"{name}_{side}.png")
            drawn.add(f"{name}_{side}.png")

    def glyph(name, height, code, y):
        providers.append({"type": "bitmap", "file": f"jhrpg:font/board/{name}.png",
                          "ascent": TITLE_Y + 7 - y, "height": height, "chars": [chr(code)]})

    def pair(name, height, code, y, gap=1):
        glyph(f"{name}_l", height, code, y)
        glyph(f"{name}_r", height, code + gap, y)

    with ProcessPoolExecutor(8) as ex:
        tops = list(ex.map(top_piece, *zip(*[(t, s, th) for _, t, s, th in TOPS] + [(t, None, th) for _, t, _, th in TOPS])))
    for i in range(len(TOPS)):
        halves(tops[i], f"top_{i}")
        halves(tops[len(TOPS) + i], f"slim_{i}")
        pair(f"top_{i}", TOP_H, TOP + i * 2, TOP_Y)
        pair(f"slim_{i}", SLIM_H, SLIM + i * 2, TOP_Y)
    for n, theme in enumerate(THEME_ORDER):
        halves(mid_piece(theme), f"mid_{theme}")
        halves(bottom_piece(theme), f"bottom_{theme}")
        for k in range(MAX_MID):
            code, y = PIECES + n * 160 + k, GRID_Y + k * MID_H
            pair(f"mid_{theme}", MID_H, code, y, 40)
            pair(f"bottom_{theme}", BOTTOM_H, code + 80, y, 40)
    for old in out.glob("*.png"):  # 다 그린 뒤에 지운다. 먼저 지우면 도중에 멈췄을 때 창이 깨진다
        if old.name not in drawn:
            old.unlink()
    (J / "font").mkdir(parents=True, exist_ok=True)
    (J / "font/board.json").write_text(json.dumps({"providers": providers}, indent=1, ensure_ascii=True), encoding="utf-8")
    print(f"생성 완료: 창 {len(TOPS)}종, 글리프 {len(providers) - 1}개 -> packs/rpg")


if __name__ == "__main__":
    main()
