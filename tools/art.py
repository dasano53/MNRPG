"""내려받은 CC0 그림(tools/art)을 읽고 다듬는 도구. 출처와 라이선스는 packs/rpg/credits/cc0-art.txt"""
from functools import cache
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

DIR = Path(__file__).resolve().parent / "art"


@cache
def _load(name):
    img = Image.open(DIR / f"{name}.png").convert("RGBA")
    return img.crop(img.getbbox())


def art(name, size=None, flip=False, hue=None):
    """여백을 자른 그림. size 는 긴 변(px), flip 은 좌우 뒤집기, hue 는 보라색 지붕·깃발을 바꿀 색 (r, g, b)"""
    img = _load(name).copy()
    if hue:
        img = recolor(img, hue)
    if flip:
        img = img.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
    if size:
        k = size / max(img.size)
        img = img.resize((max(1, round(img.width * k)), max(1, round(img.height * k))), Image.Resampling.LANCZOS)
    return img


def recolor(img, rgb):
    """Wyrmsun 그림의 진영 색(보라)만 rgb 색조로. 밝기는 그대로 둔다"""
    a = np.asarray(img).astype(float)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    purple = (b > g * 1.35) & (r > g * 1.15) & (b > 30)
    value = np.maximum(r, b)[..., None] / 190
    out = a.copy()
    out[purple, :3] = (value * np.array(rgb))[purple]
    return Image.fromarray(np.clip(out, 0, 255).astype("uint8"))


def tint(img, rgb, k=0.6):
    """밝기를 살려 rgb 색조로 물들인다"""
    a = np.asarray(img).astype(float)
    grey = a[..., :3].mean(-1, keepdims=True) / 150 * np.array(rgb)
    a[..., :3] = a[..., :3] * (1 - k) + grey * k
    return Image.fromarray(np.clip(a, 0, 255).astype("uint8"))


def bright(img, k):
    r, g, b, a = img.split()
    return Image.merge("RGBA", [c.point(lambda v: min(255, int(v * k))) for c in (r, g, b)] + [a])


def on_black(name):
    """검은 바탕에 그려진 아이콘에서 바탕을 지운다 (가장자리와 이어진 검정만)"""
    img = Image.open(DIR / f"{name}.png").convert("RGBA")
    a = np.asarray(img).copy()
    dark = a[..., :3].max(-1) < 26
    out = np.zeros_like(dark)
    out[0], out[-1], out[:, 0], out[:, -1] = dark[0], dark[-1], dark[:, 0], dark[:, -1]
    while True:
        grow = out.copy()
        for n, axis in ((1, 0), (-1, 0), (1, 1), (-1, 1)):
            grow |= np.roll(out, n, axis)
        grow &= dark
        if (grow == out).all():
            break
        out = grow
    a[out] = 0
    img = Image.fromarray(a)
    return outline(img.crop(img.getbbox()))


def outline(img, color=(13, 10, 9, 255), width=1):
    pad = Image.new("RGBA", (img.width + width * 2, img.height + width * 2), (0, 0, 0, 0))
    pad.alpha_composite(img, (width, width))
    edge = pad.getchannel("A").point(lambda v: 255 if v > 90 else 0).filter(ImageFilter.MaxFilter(width * 2 + 1))
    out = Image.new("RGBA", pad.size, color[:3] + (0,))
    out.putalpha(edge.point(lambda v: v * color[3] // 255))
    out.alpha_composite(pad)
    return out


def stack(size, *layers):
    """size 네모 가운데를 (0, 0) 으로 (그림, x, y) 를 차례로 겹친다"""
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    for img, x, y in layers:
        out.alpha_composite(img, (size // 2 + x - img.width // 2, size // 2 + y - img.height // 2))
    return out
