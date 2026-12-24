"""정현공책RPG 스킬 이펙트 모델(.bbmodel) 생성기 — BetterModel 이 읽는다.

사용법 (MNSEVER 폴더에서):  py tools/gen_fx_models.py
출력: models/fx/*.bbmodel  →  server/plugins/BetterModel/models/ 에도 복사
Blockbench 로 열어 모양/타이밍을 손봐도 된다 (다시 생성하면 덮어쓰므로 손본 파일은 이름을 바꿔 둘 것).

규칙
- 단위: 픽셀 (16 = 1블록). 모델 원점 = 재생 위치(시전자 발밑), 앞쪽 = -Z (북쪽).
- 텍스처는 흰색 계열. 플러그인이 무기 색으로 tint 한다.
- 애니메이션 이름은 모두 "play" (한 번 재생).
- 뼈 이름에 BetterModel 예약 접두사(h_, hi_, p_, b_ 등)를 쓰지 않는다.
"""
import base64
import io
import json
import math
import shutil
import uuid
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "models/fx"
SERVER = ROOT / "server/plugins/BetterModel/models"


def uid():
    return str(uuid.uuid4())


def glow_texture():
    """16x16 흰 글로우: 가운데 밝고 가장자리 살짝 어둡고 반투명"""
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5)) / 7.5
            v = int(255 - 70 * d)
            img.putpixel((x, y), (v, v, v, int(255 - 60 * d)))
    return img


def texture_source(img=None):
    img = img or glow_texture()
    buf = io.BytesIO()
    img.save(buf, "PNG")
    return "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()


class Model:
    def __init__(self, name, length=None, textures=None, out=None):
        """length 만 주면 "play" 애니메이션 하나. 여러 개는 anim(name, length, loop) 으로 만든다.
        textures: [(이름, PIL 이미지[, uv 폭, uv 높이])] — 없으면 흰 글로우 하나."""
        self.name, self.out = name, out or OUT
        self.textures = textures or [("fx", glow_texture())]
        self.anims = []
        self.anim = None
        if length is not None:
            self.new_anim("play", length, "once")
        self.elements, self.groups, self.outliner = [], [], []
        self.bones = {}  # name -> uuid

    def new_anim(self, name, length, loop="once"):
        """이후 key() 는 이 애니메이션에 들어간다"""
        self.anim = {}
        self.anims.append({"name": name, "length": length, "loop": loop, "animators": self.anim})

    def bone(self, name, origin=(0, 0, 0), rotation=(0, 0, 0), parent=None):
        g = {"name": name, "uuid": uid(), "export": True, "locked": False, "scope": 0,
             "visibility": True, "origin": list(origin), "rotation": list(rotation), "color": 0,
             "children": [], "reset": False, "shade": False, "mirror_uv": False, "autouv": 0, "isOpen": True}
        self.groups.append(g)
        node = {"uuid": g["uuid"], "isOpen": True, "children": []}
        (self._node(parent)["children"] if parent else self.outliner).append(node)
        self.bones[name] = g["uuid"]
        return name

    def _node(self, name, nodes=None):
        target = self.bones[name]
        for n in (self.outliner if nodes is None else nodes):
            if isinstance(n, dict):
                if n["uuid"] == target:
                    return n
                found = self._node(name, n["children"])
                if found:
                    return found
        return None

    def cube(self, bone, frm, to, tex=0, sides=("north", "east", "south", "west", "up", "down"), uv=None, emit=0):
        """sides 에 없는 면은 텍스처 없음(안 그림) — 평면 문양은 ("up", "down") 만.
        uv: {면: [u0, v0, u1, v1] 또는 {"uv": .., "rotation": ..}} — 주면 거기 있는 면만 그린다. emit: 0~15 자체 발광"""
        faces = {f: {"uv": [0, 0, 16, 16], "texture": tex if f in sides else None}
                 for f in ("north", "east", "south", "west", "up", "down")}
        if uv is not None:
            faces = {f: {"uv": [0, 0, 0, 0], "texture": None} if f not in uv else
                     {**(uv[f] if isinstance(uv[f], dict) else {"uv": uv[f]}), "texture": tex} for f in faces}
        e = {"name": "cube", "box_uv": False, "render_order": "default", "locked": False, "export": True,
             "scope": 0, "from": list(frm), "to": list(to), "autouv": 0, "color": 0,
             "origin": [(a + b) / 2 for a, b in zip(frm, to)], "faces": faces, "type": "cube", "uuid": uid(),
             "light_emission": emit}
        self.elements.append(e)
        self._node(bone)["children"].append(e["uuid"])

    def bar(self, bone, a, b, w=1.0):
        """a→b 축정렬 막대 (두 점은 한 축만 달라야 한다)"""
        frm = [min(p, q) - (w / 2 if p == q else 0) for p, q in zip(a, b)]
        to = [max(p, q) + (w / 2 if p == q else 0) for p, q in zip(a, b)]
        self.cube(bone, frm, to)

    def key(self, bone, channel, *frames):
        """frames: (time, (x, y, z)) ..."""
        a = self.anim.setdefault(self.bones[bone], {"name": bone, "type": "bone", "rotation_global": False,
                                                   "quaternion_interpolation": False, "keyframes": []})
        for t, (x, y, z) in frames:
            a["keyframes"].append({"channel": channel, "data_points": [{"x": str(x), "y": str(y), "z": str(z)}],
                                   "uuid": uid(), "time": t, "color": -1, "interpolation": "linear"})

    def save(self):
        doc = {
            "meta": {"format_version": "5.0", "model_format": "free", "box_uv": False},
            "name": self.name, "model_identifier": "", "visible_box": [1, 1, 0],
            "variable_placeholders": "", "variable_placeholder_buttons": [], "timeline_setups": [],
            "unhandled_root_fields": {}, "resolution": {"width": 16, "height": 16},
            "elements": self.elements, "groups": self.groups, "outliner": self.outliner,
            "textures": [{"name": f"{tname}.png", "path": "", "folder": "", "namespace": "", "id": str(i),
                          "group": "", "width": img.width, "height": img.height, "uv_width": uvs[0] if uvs else 16, "uv_height": uvs[1] if uvs else 16,
                          "particle": False, "render_mode": "default", "render_sides": "auto", "visible": True,
                          "internal": True, "saved": False, "uuid": uid(), "source": texture_source(img)}
                         for i, (tname, img, *uvs) in enumerate(self.textures)],
            "animations": [{"uuid": uid(), "name": a["name"], "loop": a["loop"], "override": False,
                            "length": a["length"], "snapping": 20, "selected": False,
                            "anim_time_update": "", "blend_weight": "", "start_delay": "", "loop_delay": "",
                            "animators": a["animators"]} for a in self.anims],
        }
        self.out.mkdir(parents=True, exist_ok=True)
        path = self.out / f"{self.name}.bbmodel"
        path.write_text(json.dumps(doc, ensure_ascii=False), encoding="utf-8")
        return path


ZERO, ONE = (0, 0, 0), (1, 1, 1)
GONE = (0.01, 0.01, 0.01)


def shards(m, parent, count, radius, height, start, rise, hold, sink):
    """원형으로 솟구치는 수정 파편"""
    for i in range(count):
        ang = 360 * i / count
        r = math.radians(ang)
        b = m.bone(f"shard{i}", (radius * math.sin(r), 0, -radius * math.cos(r)), (0, -ang, 0), parent)
        m.cube(b, (-2, 0, -2), (2, height * 0.7, 2))
        m.cube(b, (-1, height * 0.7, -1), (1, height, 1))
        tilt = 18 if i % 2 else 28
        m.key(b, "rotation", (0, (-tilt, 0, 0)))
        m.key(b, "position", (0, (0, -height - 2, 0)), (start, (0, -height - 2, 0)), (start + rise, (0, 0, 0)),
              (hold, (0, 0, 0)), (sink, (0, -height - 2, 0)))


def rune_square(m, bone, half, w=1.2):
    """바닥/허공에 그리는 사각 문양 테두리 (bone 의 XZ 평면)"""
    c = [(-half, 0, -half), (half, 0, -half), (half, 0, half), (-half, 0, half)]
    for a, b in zip(c, c[1:] + c[:1]):
        m.bar(bone, a, b, w)


def dash():
    """돌진: 앞으로 뻗는 창끝 모양 궤적 + 양옆 바람결"""
    m = Model("jhfx_dash", 0.5)
    root = m.bone("root", (0, 14, 0))
    tip = m.bone("tip", (0, 14, 0), parent=root)
    m.cube(tip, (-5, 13.5, -24), (5, 14.5, 0))
    m.cube(tip, (-3, 13.5, -32), (3, 14.5, -24))
    m.cube(tip, (-1, 13.5, -38), (1, 14.5, -32))
    # 세로 날: 옆/뒤에서 봐도 보이도록 십자 단면
    m.cube(tip, (-0.5, 9, -24), (0.5, 19, 0))
    m.cube(tip, (-0.5, 11, -32), (0.5, 17, -24))
    m.cube(tip, (-0.5, 13, -38), (0.5, 15, -32))
    m.key(tip, "scale", (0, (0.4, 1, 0.05)), (0.12, (1, 1, 1.2)), (0.3, (0.8, 1, 1.4)), (0.5, GONE))
    for side, x in (("windl", -9), ("windr", 9)):
        b = m.bone(side, (x, 18, 0), parent=root)
        m.cube(b, (x - 0.5, 17.5, -28), (x + 0.5, 18.5, 4))
        m.key(b, "position", (0, (0, 0, 8)), (0.35, (0, 0, -20)))
        m.key(b, "scale", (0, (1, 1, 0.1)), (0.15, ONE), (0.45, GONE))
    return m


def slam():
    """내려찍기: 바닥 문양이 퍼지며 수정 파편이 원형으로 솟구친다"""
    m = Model("jhfx_slam", 0.9)
    root = m.bone("root")
    rune = m.bone("rune", (0, 0.3, 0), parent=root)
    rune_square(m, rune, 22)
    rune2 = m.bone("rune2", (0, 0.4, 0), (0, 45, 0), parent=root)
    rune_square(m, rune2, 16, 1.0)
    m.key(rune, "scale", (0, (0.1, 1, 0.1)), (0.15, (1.2, 1, 1.2)), (0.7, (1.4, 1, 1.4)), (0.9, GONE))
    m.key(rune, "rotation", (0, ZERO), (0.9, (0, 60, 0)))
    m.key(rune2, "scale", (0, (0.1, 1, 0.1)), (0.2, (1.3, 1, 1.3)), (0.8, GONE))
    m.key(rune2, "rotation", (0, ZERO), (0.9, (0, -60, 0)))
    shards(m, root, 8, 20, 22, 0.0, 0.1, 0.55, 0.85)
    return m


def flurry():
    """연타: 앞에서 세 갈래 칼날이 회전하며 난도질"""
    m = Model("jhfx_flurry", 0.55)
    spin = m.bone("spin", (0, 22, -18))
    for i in range(3):
        b = m.bone(f"blade{i}", (0, 22, -18), (0, 0, 60 * i), spin)
        m.cube(b, (-1.5, 6, -18.25), (1.5, 38, -17.75))
        m.cube(b, (-0.75, 38, -18.25), (0.75, 42, -17.75))
        m.cube(b, (-0.75, 2, -18.25), (0.75, 6, -17.75))
    m.key(spin, "rotation", (0, ZERO), (0.55, (0, 0, -600)))
    m.key(spin, "scale", (0, (0.3, 0.3, 0.3)), (0.1, (1.1, 1.1, 1.1)), (0.4, ONE), (0.55, GONE))
    return m


def volley():
    """사격: 정면에 팔각 마법진이 펼쳐지며 회전"""
    m = Model("jhfx_volley", 0.6)
    circle = m.bone("circle", (0, 24, -14))
    for i, half in enumerate((14, 14)):
        b = m.bone(f"sq{i}", (0, 24, -14), (0, 0, 45 * i), circle)
        for a, c in [((-half, 24 - half, -14), (half, 24 - half, -14)), ((half, 24 - half, -14), (half, 24 + half, -14)),
                     ((half, 24 + half, -14), (-half, 24 + half, -14)), ((-half, 24 + half, -14), (-half, 24 - half, -14))]:
            m.bar(b, a, c, 1.2)
    core = m.bone("core", (0, 24, -14), (0, 0, 45), circle)
    m.cube(core, (-3, 21, -14.5), (3, 27, -13.5))
    m.key(circle, "rotation", (0, ZERO), (0.6, (0, 0, 180)))
    m.key(circle, "scale", (0, GONE), (0.1, (1.15, 1.15, 1.15)), (0.4, ONE), (0.6, GONE))
    m.key(core, "scale", (0, ONE), (0.3, (1.6, 1.6, 1.6)), (0.6, GONE))
    return m


def heal():
    """회복: 빛의 고리 세 개가 발밑에서 떠오른다"""
    m = Model("jhfx_heal", 1.1)
    for i in range(3):
        b = m.bone(f"ring{i}", (0, 1, 0), (0, 15 * i, 0))
        rune_square(m, b, 14 - 2 * i, 1.0)
        start = 0.15 * i
        m.key(b, "position", (0, ZERO), (start, ZERO), (start + 0.8, (0, 34, 0)))
        m.key(b, "rotation", (0, ZERO), (1.1, (0, 120 + 40 * i, 0)))
        m.key(b, "scale", (0, GONE), (start, GONE), (start + 0.1, (1.2, 1, 1.2)), (start + 0.8, (0.4, 1, 0.4)),
              (start + 0.9, GONE))
    for i in range(4):
        ang = math.radians(45 + 90 * i)
        x, z = 12 * math.cos(ang), 12 * math.sin(ang)
        b = m.bone(f"mote{i}", (x, 0, z))
        m.cube(b, (x - 0.6, 0, z - 0.6), (x + 0.6, 6, z + 0.6))
        m.key(b, "position", (0, ZERO), (1.0, (0, 40, 0)))
        m.key(b, "scale", (0, ONE), (0.8, ONE), (1.0, GONE))
    return m


def leap():
    """도약 착지: 하늘에서 거대한 빛의 검이 꽂히고 파편이 솟구친다"""
    m = Model("jhfx_leap", 1.0)
    sword = m.bone("sword", (0, 0, -6))
    m.cube(sword, (-0.75, 0, -6.5), (0.75, 4, -5.5))      # 칼끝
    m.cube(sword, (-1.75, 4, -6.5), (1.75, 40, -5.5))     # 칼날
    m.cube(sword, (-8, 40, -7), (8, 43, -5))              # 가드
    m.cube(sword, (-1, 43, -7), (1, 52, -5))              # 손잡이
    m.cube(sword, (-2, 52, -7.5), (2, 55, -4.5))          # 폼멜
    m.key(sword, "position", (0, (0, 140, 0)), (0.2, (0, -6, 0)), (0.7, (0, -6, 0)), (1.0, (0, -30, 0)))
    m.key(sword, "scale", (0, ONE), (0.8, ONE), (1.0, GONE))
    root = m.bone("root")
    rune = m.bone("rune", (0, 0.3, 0), (0, 45, 0), parent=root)
    rune_square(m, rune, 24)
    m.key(rune, "scale", (0, GONE), (0.2, GONE), (0.32, (1.3, 1, 1.3)), (0.85, GONE))
    shards(m, root, 10, 24, 26, 0.18, 0.1, 0.65, 0.95)
    return m


def guard():
    """수호: 사각 빛의 방벽이 솟아올라 천천히 돈다 (축정렬 패널이라 회전 계산이 필요 없다)"""
    m = Model("jhfx_guard", 1.4)
    cage = m.bone("cage")
    r, h = 18, 32
    # (패널 중심, 가로 방향) — 앞/뒤는 X 로, 좌/우는 Z 로 뻗는다
    sides = [((0, -r), (1, 0)), ((0, r), (1, 0)), ((-r, 0), (0, 1)), ((r, 0), (0, 1))]
    for i, ((cx, cz), (dx, dz)) in enumerate(sides):
        b = m.bone(f"panel{i}", (cx, 0, cz), parent=cage)
        def pt(t, y):
            return (cx + dx * t, y, cz + dz * t)
        m.bar(b, pt(-r, 0), pt(r, 0), 1.2)
        m.bar(b, pt(-r, h), pt(r, h), 1.2)
        m.bar(b, pt(-r, 0), pt(-r, h), 1.2)
        m.bar(b, pt(r, 0), pt(r, h), 1.2)
        m.bar(b, pt(-4, h * 0.55), pt(4, h * 0.55), 0.8)   # 가운데 문장(십자)
        m.bar(b, pt(0, h * 0.35), pt(0, h * 0.75), 0.8)
        m.key(b, "position", (0, (0, -h, 0)), (0.06 * i, (0, -h, 0)), (0.2 + 0.06 * i, ZERO), (1.1, ZERO), (1.4, (0, -h, 0)))
    m.key(cage, "rotation", (0, ZERO), (1.4, (0, 45, 0)))
    m.key(cage, "scale", (0, (0.7, 1, 0.7)), (0.25, (1.05, 1, 1.05)), (1.2, ONE), (1.4, GONE))
    return m


def sigil_texture(kind, size=128, ss=4):
    """흰색 바닥 문양 텍스처 (크게 그려 줄여서 계단 현상을 없앤다). kind: circle / seal / halo"""
    from PIL import ImageDraw
    n = size * ss
    img = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    c = n / 2
    W = (255, 255, 255, 255)
    S = (255, 255, 255, 150)

    def ring(r, w, col=W):
        d.ellipse((c - r, c - r, c + r, c + r), outline=col, width=int(w))

    def pt(r, deg):
        a = math.radians(deg)
        return (c + r * math.sin(a), c - r * math.cos(a))

    def poly(r, k, step, w, off=0, col=W):
        """k 각 별: 꼭짓점 i 와 i+step 을 잇는다"""
        for i in range(k):
            d.line((pt(r, off + 360 * i / k), pt(r, off + 360 * (i + step) / k)), fill=col, width=int(w))

    u = n / 128  # 128px 기준 1px
    if kind == "circle":
        ring(62 * u, 2.2 * u)
        ring(56 * u, 1.2 * u)
        for i in range(48):                      # 바깥 눈금
            a = 360 * i / 48
            d.line((pt(56 * u, a), pt((59.5 if i % 4 else 62) * u, a)), fill=W, width=int(1.2 * u))
        for i in range(12):                      # 룬 자리: 작은 마름모 + 점
            a = 360 * i / 12 + 15
            x, y = pt(50 * u, a)
            r = 3.2 * u
            d.polygon([(x, y - r), (x + r, y), (x, y + r), (x - r, y)], outline=W, width=int(u))
            d.ellipse((x - u, y - u, x + u, y + u), fill=W)
        ring(44 * u, 1.6 * u)
        poly(44 * u, 6, 2, 1.6 * u)              # 육망성
        poly(44 * u, 12, 5, 0.8 * u, col=S)      # 가는 12각 별
        ring(24 * u, 1.4 * u)
        ring(20 * u, 0.8 * u, S)
    elif kind == "seal":
        ring(60 * u, 2 * u)
        poly(60 * u, 4, 1, 1.6 * u, off=45)      # 사각
        poly(60 * u, 4, 1, 1.6 * u)              # 마름모 → 팔각 별
        ring(42 * u, 1.2 * u, S)
        for i in range(16):                      # 방사 빛살
            a = 360 * i / 16
            d.line((pt(14 * u, a), pt((40 if i % 2 else 34) * u, a)), fill=S if i % 2 else W, width=int(1.2 * u))
        # 가운데 문장: 아래로 꽂힌 검 모양 십자
        d.rectangle((c - 2 * u, c - 26 * u, c + 2 * u, c + 22 * u), fill=W)
        d.rectangle((c - 12 * u, c - 14 * u, c + 12 * u, c - 10 * u), fill=W)
        d.polygon([(c - 5 * u, c + 20 * u), (c + 5 * u, c + 20 * u), (c, c + 30 * u)], fill=W)
        ring(9 * u, 1.4 * u)
    else:  # halo: 퍼지는 충격파 고리
        for r, a in ((62, 255), (59, 200), (56, 120), (53, 50)):
            ring(r * u, 2.4 * u, (255, 255, 255, a))
    return img.resize((size, size), Image.LANCZOS)


def judgment():
    """심판의 마법진 (Shift 누르기): 바닥에 성스러운 마법진이 펼쳐지고, 둘레에 빛기둥이 솟고,
    하늘의 인장에서 심판의 빛줄기가 내리꽂혀 충격파가 퍼진다.
    텍스처: 0 글로우, 1 마법진, 2 중앙 인장, 3 충격파 고리"""
    m = Model("jhfx_judgment", 1.6, textures=[("fx", glow_texture()), ("circle", sigil_texture("circle")),
                                              ("seal", sigil_texture("seal")), ("halo", sigil_texture("halo"))])
    flat = ("up", "down")
    R, TOP = 24, 56  # 마법진 반지름(px), 하늘 인장 높이

    circle = m.bone("circle", (0, 0.2, 0))
    m.cube(circle, (-R, 0.15, -R), (R, 0.25, R), tex=1, sides=flat)
    m.key(circle, "scale", (0, GONE), (0.2, (1.15, 1, 1.15)), (0.3, ONE), (1.3, ONE), (1.6, GONE))
    m.key(circle, "rotation", (0, ZERO), (1.6, (0, 90, 0)))

    seal = m.bone("seal", (0, 0.4, 0))
    m.cube(seal, (-13, 0.35, -13), (13, 0.45, 13), tex=2, sides=flat)
    m.key(seal, "scale", (0, GONE), (0.1, GONE), (0.3, (1.2, 1, 1.2)), (0.4, ONE), (1.3, ONE), (1.6, GONE))
    m.key(seal, "rotation", (0, ZERO), (1.6, (0, -150, 0)))

    sky = m.bone("sky", (0, TOP, 0))
    m.cube(sky, (-14, TOP - 0.05, -14), (14, TOP + 0.05, 14), tex=1, sides=flat)
    m.key(sky, "scale", (0, GONE), (0.3, GONE), (0.5, (1.1, 1, 1.1)), (0.6, ONE), (1.0, ONE), (1.15, GONE))
    m.key(sky, "rotation", (0, ZERO), (1.15, (0, 240, 0)))

    for i in range(6):                           # 둘레 빛기둥 (발밑 기준으로 위로 자란다)
        a = math.radians(60 * i + 30)
        x, z = (R - 3) * math.sin(a), -(R - 3) * math.cos(a)
        b = m.bone(f"pillar{i}", (x, 0, z))
        m.cube(b, (x - 1, 0, z - 1), (x + 1, 30, z + 1))
        t = 0.25 + 0.05 * i
        m.key(b, "scale", (0, GONE), (t, GONE), (t + 0.01, (1, 0.01, 1)), (t + 0.15, (1, 1.1, 1)), (t + 0.25, ONE),
              (1.25, ONE), (1.45, GONE))

    beam = m.bone("beam", (0, TOP, 0))           # 하늘에서 아래로 뻗는 심판의 빛줄기
    m.cube(beam, (-3, 0, -3), (3, TOP, 3))
    m.cube(beam, (-1.5, 0, -1.5), (1.5, TOP, 1.5))  # 가운데 심지 (겹쳐서 더 밝게)
    m.key(beam, "scale", (0, GONE), (0.84, GONE), (0.85, (1, 0.01, 1)), (0.95, ONE), (1.1, (1.6, 1, 1.6)),
          (1.35, GONE))

    wave = m.bone("wave", (0, 0.6, 0))           # 착탄 충격파
    m.cube(wave, (-R, 0.55, -R), (R, 0.65, R), tex=3, sides=flat)
    m.key(wave, "scale", (0, GONE), (0.92, GONE), (0.95, (0.3, 1, 0.3)), (1.25, (1.7, 1, 1.7)), (1.3, GONE))
    return m


def main():
    made = [f().save() for f in (dash, slam, flurry, volley, heal, leap, guard, judgment)]
    if SERVER.exists():
        for p in made:
            shutil.copy(p, SERVER / p.name)
    print(f"모델 {len(made)}개 -> {OUT.relative_to(ROOT)}" + (" (+ 서버 BetterModel/models 복사)" if SERVER.exists() else ""))
    for p in made:
        print("  " + p.stem)


if __name__ == "__main__":
    main()
