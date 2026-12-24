"""대륙 월드(jh_land)의 지형 그림을 만든다: 높이, 지역, 액체. 플러그인의 Continent.java 가 이 그림을 읽어 월드를 생성한다.

사용법 (MNSEVER 폴더에서):  python tools/gen_continent.py
입력: plugin/src/main/resources/continent.yml (지명, 길)
출력: plugin/src/main/resources/continent.png (1px = 1블록. R = 땅 높이, G = 지역 번호, B = 용암 높이(0 = 없음))
미리보기: build/continent.png

지역 번호(ZONES)는 Continent.java 의 Zone 순서와 같아야 한다.
"""
import math
from pathlib import Path
import numpy as np
import yaml
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage as nd

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "plugin/src/main/resources"
W, H, SEA = 2048, 1152, 62
ZONES = ["SEA", "BEACH", "PLAINS", "FOREST", "PINE", "SNOW", "CRYSTAL", "ROCK", "ASH", "MAGMA", "CANYON", "CHERRY", "MOSS", "ROAD", "FARM", "CITY", "GRAVEL"]
Z = {n: i for i, n in enumerate(ZONES)}
TINT = dict(SEA=(44, 84, 168), BEACH=(214, 200, 150), PLAINS=(104, 150, 66), FOREST=(66, 112, 44), PINE=(52, 92, 62), SNOW=(232, 240, 246), CRYSTAL=(150, 206, 232),
            ROCK=(128, 128, 126), ASH=(70, 64, 66), MAGMA=(200, 88, 28), CANYON=(176, 98, 52), CHERRY=(226, 160, 190), MOSS=(84, 124, 48), ROAD=(168, 142, 98), FARM=(176, 160, 70), CITY=(150, 144, 138), GRAVEL=(118, 114, 110))
rng = np.random.default_rng(20261225)
X, Y = np.meshgrid(np.arange(W) - W / 2, np.arange(H) - H / 2)
X, Y = X.astype(np.float32), Y.astype(np.float32)


def noise(cell):
    """cell 블록마다 값이 바뀌는 부드러운 잡음, -1~1"""
    g = rng.uniform(-1, 1, (H // cell + 5, W // cell + 5)).astype(np.float32)
    im = np.asarray(Image.fromarray(g).resize((g.shape[1] * cell, g.shape[0] * cell), Image.BICUBIC))
    oy, ox = rng.integers(0, cell, 2)
    return np.clip(im[oy + cell:oy + cell + H, ox + cell:ox + cell + W] * 1.35, -1, 1)


def fbm(cell, octaves=4, gain=0.5):
    out, amp, tot = 0, 1.0, 0.0
    for i in range(octaves):
        if cell >> i < 2: break
        out = out + amp * noise(cell >> i); tot += amp; amp *= gain
    return out / tot


def ridged(cell, octaves=4):
    out, amp, tot = 0, 1.0, 0.0
    for i in range(octaves):
        out = out + amp * (1 - np.abs(noise(cell >> i))) ** 2; tot += amp; amp *= 0.5
    return out / tot


def step(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def mix(a, b, t): return a + (b - a) * t


WX, WY = fbm(160, 4) * 46, fbm(160, 4) * 46      # 해안선과 산줄기를 구불구불하게


def blob(x, y, rx, ry, turn=0.0, warp=1.0):
    """타원 섬. 가운데 1, 해안 0, 바깥은 음수"""
    a = math.radians(turn)
    dx, dy = X + WX * warp - x, Y + WY * warp - y
    u, v = dx * math.cos(a) + dy * math.sin(a), -dx * math.sin(a) + dy * math.cos(a)
    return (1 - np.sqrt((u / rx) ** 2 + (v / ry) ** 2)) * min(rx, ry)


def along(points, warp=0.0):
    """꺾은선까지의 거리와, 가장 가까운 곳이 선의 어디쯤인지(0~1)"""
    best, where = np.full((H, W), 1e9), np.zeros((H, W))
    seg = [math.dist(a, b) for a, b in zip(points, points[1:])]
    done = 0
    for (a, b), n in zip(zip(points, points[1:]), seg):
        dx, dy = b[0] - a[0], b[1] - a[1]
        px, py = X + WX * warp - a[0], Y + WY * warp - a[1]
        t = np.clip((px * dx + py * dy) / max(1e-6, n * n), 0, 1)
        d = np.hypot(px - dx * t, py - dy * t)
        near = d < best
        best, where = np.where(near, d, best), np.where(near, (done + t * n) / sum(seg), where)
        done += n
    return best, where


def build():
    conf = yaml.safe_load((RES / "continent.yml").read_text(encoding="utf-8"))
    P = conf["places"]

    # ── 뭍의 모양 (블록 단위로 잰 해안까지의 거리와 비슷한 값) ──
    land = np.maximum.reduce([
        blob(-400, 0, 430, 330), blob(-330, -330, 330, 190, 12), blob(-790, -170, 200, 220), blob(-820, 380, 170, 230, 10), blob(-560, 280, 230, 110, 20), blob(-190, 280, 170, 110),
        blob(150, -210, 250, 260, -18), blob(150, 40, 230, 130), blob(420, -210, 230, 110, 8), blob(400, -50, 130, 90),
        blob(770, -320, 300, 235, 10, 1.3), blob(440, 220, 170, 130), blob(410, 440, 100, 150), blob(640, 40, 62, 46, 0, 0.35), blob(560, 130, 60, 34, 30, 0.6), blob(-60, 210, 110, 90),
        blob(230, 330, 90, 60, 0, 0.8), blob(880, 60, 70, 50, 20, 0.8), blob(-60, 470, 60, 36, 0, 0.8)])
    land += fbm(96, 5) * 24 + fbm(30, 3) * 9
    land = np.minimum(land, np.minimum(W / 2 - np.abs(X), H / 2 - np.abs(Y)) - 34 + fbm(60, 4) * 22)      # 지도 끝은 바다
    for pl in P.values():                                              # 지명은 반드시 뭍 위에 있다
        land = np.maximum(land, pl["flat"] + 14 - np.hypot(X - pl["x"], Y - pl["z"]) + fbm(24, 2) * 5)
    # 바닷길과 강: 서쪽과 동쪽 땅을 가르는 물길, 수도 옆 강, 벚꽃섬 안쪽 호수
    for pts, w in (([(10, -640), (0, -420), (-30, -300), (-60, -210)], 34), ([(80, 640), (60, 330), (110, 180)], 30), ([(300, 620), (290, 180), (330, 100), (560, 60)], 40), ([(250, -620), (270, -420)], 22)):
        d, t = along(pts, 0.7)
        land = np.minimum(land, (d - w * (1 - 0.75 * t)) * 1.0)
    shore = land

    # ── 높이 ──
    h = np.where(shore > 0, SEA + 1 + 7 * step(0, 60, shore) + step(20, 160, shore) * (fbm(110, 5) * 9 + 5), SEA - 1 - 30 * step(0, 140, -shore) - 3 * step(0, 14, -shore) + fbm(60, 3) * 4 * step(6, 60, -shore))
    inland = step(4, 60, shore)
    rock = ridged(120, 5)
    ranges = [  # (줄기, 폭, 높이)
        ([(-640, 190), (-625, 60), (-600, -90), (-520, -170), (-380, -190), (-240, -170)], 74, 70), ([(-250, 330), (-150, 290), (-80, 330)], 60, 34), ([(-420, 250), (-300, 330)], 48, 30),
        ([(-620, -420), (-480, -500), (-330, -460), (-210, -420)], 90, 78), ([(-930, -260), (-860, -120), (-880, 30)], 70, 52), ([(80, -420), (210, -350), (250, -230)], 66, 42),
        ([(520, -420), (560, -330), (620, -150), (760, -90)], 70, 44)]
    for pts, w, top in ranges:
        d, t = along(pts, 1.0)
        k = np.exp(-(d / w) ** 2 * 1.5) * (0.55 + 0.45 * np.sin(np.pi * np.clip(t, 0.12, 0.88)))
        h += k * top * (0.35 + 0.95 * rock) * inland
    # 화산: 깎인 원뿔, 분화구의 용암 호수, 산허리를 타고 내리는 용암 줄기
    vx, vz = 800, -330
    dv = np.hypot(X + WX * 0.5 - vx, Y + WY * 0.5 - vz)
    ang = np.arctan2(Y - vz, X - vx)
    ribs = 0.5 + 0.5 * np.cos(ang * 11 + fbm(80, 3) * 3)
    cone = 118 * np.exp(-dv / 105) * (0.86 + 0.24 * ribs * step(20, 80, dv) + 0.16 * rock)
    crater = 44
    cone = np.where(dv < crater, 118 * math.exp(-crater / 105) - 26 * (1 - step(crater - 16, crater, dv)), cone)
    h += cone * inland
    lava = np.zeros((H, W))
    lake = SEA + 9 + 118 * math.exp(-crater / 105) - 14
    h = np.where(dv < crater - 14, np.minimum(h, lake - 4), h)
    lava = np.where(dv < crater - 6, lake, lava)
    # 붉은 협곡: 고원을 층층이 깎는다
    canyon = step(-30, 30, blob(-820, 380, 185, 240, 10))
    d, _ = along([(-960, 250), (-880, 330), (-830, 370), (-790, 440), (-760, 560)], 0.9)
    mesa = SEA + 6 + 40 * step(18, 64, d + fbm(50, 3) * 14) * (0.75 + 0.35 * fbm(70, 3))
    mesa = np.round(mesa / 6) * 6 + (mesa - np.round(mesa / 6) * 6) * 0.35
    h = np.where(shore > 0, mix(h, np.minimum(mesa, SEA + 1 + shore * 0.9), canyon * inland), h)

    # ── 지명 자리를 평평하게 ──
    for id, pl in P.items():
        if pl["kind"] == "capital": d = np.maximum(np.maximum(np.abs(X - pl["x"]) - 176, np.abs(Y - pl["z"]) - 126), -9) + 0.0; reach = 46
        else: d = np.hypot(X - pl["x"], Y - pl["z"]) + fbm(32, 2) * 4 - pl["flat"]; reach = 30 if pl["kind"] != "ember" else 44
        t = 1 - step(0, reach, d)
        roll = noise(32) * 1.6 * (pl["kind"] == "field")
        h = np.where((h > SEA) | (d < 2), mix(h, pl["y"] + roll, t), h)
        if pl["kind"] == "ember": lava = np.where(d < 4, 0, lava)
    # 항구 앞바다: 남쪽을 물로 판다
    port = P["port"]
    bay = (np.abs(X - port["x"]) < 40 + fbm(24, 2) * 5) & (Y - port["z"] > 24) & (Y - port["z"] < 120)
    h = np.where(bay, np.minimum(h, SEA - 7), h)

    # ── 길 ──
    road = np.full((H, W), 1e9)
    for r in conf["roads"]:
        pts = [(P[q]["x"], P[q]["z"]) if isinstance(q, str) else tuple(q) for q in r]
        road = np.minimum(road, along(pts, 0.35)[0])
    smooth = nd.gaussian_filter(np.maximum(h, SEA + 2), 9)
    near = 1 - step(3, 13, road)
    keep = np.zeros((H, W), bool)
    for pl in P.values():
        keep |= (np.maximum(np.abs(X - pl["x"]) - 172, np.abs(Y - pl["z"]) - 122) < 0) if pl["kind"] == "capital" else np.hypot(X - pl["x"], Y - pl["z"]) < pl["flat"] - 2
    h = np.where(keep | (h <= SEA), h, mix(h, smooth, near))
    # 물이 지나는 길은 플러그인이 다리를 놓는다 (ROAD 인데 바다 높이인 칸)

    top = np.clip(np.round(h), 12, 250).astype(int)
    slope = np.maximum(np.abs(nd.sobel(h, 0)), np.abs(nd.sobel(h, 1))) / 8

    # ── 지역 ──
    zone = np.full((H, W), Z["PLAINS"])
    wood = fbm(130, 4)
    zone[wood > 0.02] = Z["FOREST"]
    pine = np.exp(-(np.hypot(X - 130, Y + 270) / 200) ** 2) + np.exp(-(np.hypot(X + 760, Y + 150) / 190) ** 2) + 0.7 * np.exp(-(np.hypot(X + 384, Y - 24) / 240) ** 4) + 0.22 * fbm(60, 3)
    zone[pine > 0.52] = Z["PINE"]
    cold = np.exp(-(np.hypot((X + 460) / 1.35, Y + 420) / 200) ** 2) + 0.14 * fbm(60, 4) + np.clip((h - 105) / 60, 0, 1) * (X < 300)
    zone[cold > 0.42] = Z["SNOW"]
    zone[(cold > 0.42) & (np.hypot(X + 520 + WX * 0.6, Y + 310 + WY * 0.6) < 118)] = Z["CRYSTAL"]
    zone[np.hypot(X - 440 + WX * 0.5, Y - 220 + WY * 0.5) + fbm(40, 3) * 14 < 172] = Z["CHERRY"]
    zone[(np.abs(X - 410) < 170) & (Y > 350 + fbm(50, 3) * 30)] = Z["MOSS"]
    zone[canyon > 0.5] = Z["CANYON"]
    ash = np.exp(-(np.hypot(X - 760, Y + 310) / 270) ** 4) + 0.18 * fbm(50, 4)
    zone[ash > 0.42] = Z["ASH"]
    zone[np.hypot(X + 20, Y - 190) + fbm(24, 3) * 10 < 46] = Z["ASH"]
    steep = slope > 1.25 + 0.25 * fbm(20, 2)
    zone[steep & ~np.isin(zone, [Z["ASH"], Z["CANYON"]])] = Z["ROCK"]
    zone[(h > 118) & np.isin(zone, [Z["PLAINS"], Z["FOREST"], Z["PINE"]])] = Z["ROCK"]
    flow = np.abs(np.sin(ang * 7 + fbm(60, 4) * 2.2)) < 0.10 + 0.05 * noise(40)
    streams = flow & (dv > crater - 4) & (dv < 190 + 60 * noise(60)) & (zone == Z["ASH"]) & (top > SEA + 3) & (road > 9)
    zone[streams] = Z["MAGMA"]
    hot = streams & nd.binary_erosion(streams, iterations=2)
    top[hot] -= 1
    lava = np.where(hot, top + 1, lava)
    shoreline = nd.distance_transform_edt(top > SEA) < 9 + 4 * noise(20)
    beach = shoreline & (top <= SEA + 2) & (top >= SEA - 3) & ~np.isin(zone, [Z["ASH"], Z["SNOW"], Z["CRYSTAL"]])
    zone[beach] = Z["BEACH"]
    zone[top < SEA - 3] = Z["SEA"]
    mine = P["mine"]
    zone[np.hypot(X - mine["x"], Y - mine["z"]) + fbm(24, 2) * 8 < 62] = Z["GRAVEL"]
    cap = P["capital"]
    dx, dz = X - cap["x"], Y - cap["z"]
    # 수도 바깥 남쪽과 동쪽의 밭
    plot = (np.floor((X + 2000) / 22) * 7 + np.floor((Y + 2000) / 16) * 13) % 5 < 3
    edge = ((X + 2000) % 22 > 1) & ((Y + 2000) % 16 > 1)
    farm = (np.maximum(np.abs(dx) - 172, np.abs(dz) - 122) > 8) & (np.maximum(np.abs(dx) - 172, np.abs(dz) - 122) < 40) & (slope < 0.35) & plot & edge & (dz > -60) & (top > SEA + 1) & np.isin(zone, [Z["PLAINS"], Z["FOREST"], Z["PINE"]])
    zone[farm] = Z["FARM"]
    zone[(road < 2.6 + noise(8) * 0.7) & ((top > SEA) | (road < 2.6))] = Z["ROAD"]
    zone[(np.abs(dx) <= 164) & (np.abs(dz) <= 114)] = Z["CITY"]
    zone[(dv < crater - 6)] = Z["MAGMA"]
    top[(np.abs(dx) <= 168) & (np.abs(dz) <= 118)] = cap["y"]
    return conf, top, zone, np.clip(np.round(lava), 0, 255).astype(int)


def preview(conf, top, zone, lava):
    tint = np.array([TINT[n] for n in ZONES], float)[zone]
    g = nd.gaussian_filter(top.astype(float), 0.6)
    light = np.clip(1 + (np.roll(g, 1, 0) - np.roll(g, -1, 0)) * -0.10 + (np.roll(g, 1, 1) - np.roll(g, -1, 1)) * -0.10, 0.5, 1.5)
    light *= 0.86 + 0.0022 * (top - SEA).clip(0, 120)
    img = tint * light[..., None]
    deep = (SEA - top).clip(0, 40)[..., None] / 40
    img = np.where((top < SEA)[..., None], np.array([70, 122, 196]) * (1 - deep * 0.6), img)
    img[lava > 0] = (240, 120, 30)
    im = Image.fromarray(img.clip(0, 255).astype(np.uint8))
    d, f = ImageDraw.Draw(im), ImageFont.truetype("C:/Windows/Fonts/malgunbd.ttf", 22)
    for pl in conf["places"].values():
        d.text((pl["x"] + W / 2, pl["z"] + H / 2), pl["name"] + (f"\nLv.{pl['level']}" if "level" in pl else ""), font=f, fill=(236, 240, 255), stroke_width=3, stroke_fill=(30, 40, 90), anchor="mm", align="center")
    im.save(ROOT / "build/continent.png")


def main():
    conf, top, zone, lava = build()
    Image.fromarray(np.dstack([top, zone, lava]).astype(np.uint8)).save(RES / "continent.png", optimize=True)
    preview(conf, top, zone, lava)
    print("뭍", f"{(top > SEA).mean():.0%}", "높이", top.min(), top.max(), "그림", (RES / "continent.png").stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
