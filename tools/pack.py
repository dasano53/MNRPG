"""리소스팩 합치기 / 검사 / GitHub 업로드 도구.

사용법 (MNSEVER 폴더에서):
  py tools/pack.py build     # 합치기 + 검사 -> build/pack.zip
  py tools/pack.py deploy    # build + GitHub 업로드 + server.properties 갱신

합치는 순서: packs/external/*.zip -> server/plugins/BetterModel/build.zip -> packs/rpg/ (우리 팩)
같은 경로에 내용이 다른 파일이 있으면 실패한다 (조용히 덮어쓰지 않음).
"""
import base64, hashlib, io, json, re, sys, urllib.request, urllib.error, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PACK_FORMAT = 97  # Minecraft 26.3
SOURCES_ZIP = sorted((ROOT / "packs/external").glob("*.zip")) + [ROOT / "server/plugins/BetterModel/build.zip"]
SOURCE_DIR = ROOT / "packs/rpg"
OUT = ROOT / "build/pack.zip"
SPECIAL = {"pack.mcmeta", "pack.png"}
FIXED_TIME = (2020, 1, 1, 0, 0, 0)  # 같은 내용이면 같은 sha1이 나오도록
# 기본으로 빼는 외부 팩 (파일 이름 일부).
# DisplayHud 2.2-Beta: 26.3 + OpenGL(NVIDIA) 클라이언트에서 BetterModel 모델이 검게/조각나게 그려짐
# (2026-12-21 인게임 A/B 테스트: 빼면 정상). 다시 넣으려면 이 목록에서 지운다.
EXCLUDE = ["displayhud"]
# 외부 팩에서 뺄 경로 (정규식). 문제 있는 파일을 임시로 뺄 때 쓴다.
STRIP = []


def read_sources():
    """(source_name, {path: bytes}) 목록."""
    out = []
    excluded = EXCLUDE + [a.split("=", 1)[1].lower() for a in sys.argv if a.startswith("--without=")]
    for z in SOURCES_ZIP:
        if any(x in z.name.lower() for x in excluded):
            print(f"  [제외] {z.name}")
            continue
        if not z.exists():
            print(f"  [건너뜀] 없음: {z.relative_to(ROOT)}")
            continue
        with zipfile.ZipFile(z) as zf:
            out.append((z.name, {n: zf.read(n) for n in zf.namelist()
                                 if not n.endswith("/") and not any(re.search(s, n) for s in STRIP)}))
    if SOURCE_DIR.exists():
        out.append(("packs/rpg", {p.relative_to(SOURCE_DIR).as_posix(): p.read_bytes()
                                  for p in SOURCE_DIR.rglob("*") if p.is_file()}))
    return out


def merge(sources):
    files, owner, errors, overlays, png = {}, {}, [], [], None
    for name, entries in sources:
        for path, data in entries.items():
            if path == "pack.mcmeta":
                meta = json.loads(data.decode("utf-8-sig"))
                overlays += meta.get("overlays", {}).get("entries", [])
                continue
            if path == "pack.png":
                png = png or data
                continue
            if path in files and files[path] != data:
                errors.append(f"충돌: {path} ({owner[path]} vs {name})")
                continue
            files[path], owner[path] = data, name
    # 포맷 65 이상은 min_format/max_format 만 허용한다. pack_format, supported_formats,
    # overlay 의 formats 가 있으면 26.3 클라이언트가 파싱 실패 후 예전 방식으로 읽어
    # 다른 버전용 overlay(셰이더)를 적용해 버린다 (2026-12-21 클라이언트 로그로 확인).
    meta = {"pack": {"description": "MNSEVER RPG",
                     "min_format": PACK_FORMAT, "max_format": PACK_FORMAT}}
    if overlays:
        # 26.3 에 해당하는 overlay 만 남긴다 (다른 버전용 폴더는 파일에서도 뺀다)
        keep = [e for e in overlays if e.get("min_format", 0) <= PACK_FORMAT <= e.get("max_format", 0)]
        drop = {e["directory"] for e in overlays} - {e["directory"] for e in keep}
        for path in [p for p in files if p.split("/", 1)[0] in drop]:
            del files[path]
        meta["overlays"] = {"entries": [{"directory": e["directory"], "min_format": PACK_FORMAT,
                                         "max_format": PACK_FORMAT} for e in keep]}
    files["pack.mcmeta"] = json.dumps(meta, indent=2, ensure_ascii=False).encode()
    if png:
        files["pack.png"] = png
    return files, errors


def ref_path(ref, kind, ext):
    ns, _, p = ref.partition(":") if ":" in ref else ("minecraft", "", ref)
    return ns, f"assets/{ns}/{kind}/{p}{ext}"


def validate(files):
    errors, warnings = [], []
    meta = json.loads(files["pack.mcmeta"])
    for e in meta.get("overlays", {}).get("entries", []):
        lo, hi = e.get("min_format", 0), e.get("max_format", 0)
        if lo <= PACK_FORMAT <= hi and not any(f.startswith(e["directory"] + "/") for f in files):
            errors.append(f"overlay 폴더 없음: {e['directory']}")
    active = [e["directory"] for e in meta.get("overlays", {}).get("entries", [])
              if e.get("min_format", 0) <= PACK_FORMAT <= e.get("max_format", 0)]
    print(f"  26.3에서 켜지는 overlay: {active or '없음'}")

    def exists(path):
        return path in files or any(f"{d}/{path}" in files for d in active)

    for path, data in files.items():
        if not path.endswith((".json", ".mcmeta")):
            continue
        try:
            doc = json.loads(data.decode("utf-8-sig"))
        except Exception as ex:
            errors.append(f"JSON 오류: {path}: {ex}")
            continue
        m = re.match(r"assets/[^/]+/(items|models|font)/", path)
        if not m:
            continue
        if m.group(1) == "font":  # 그림이 빠지면 창이 네모 글자로 깨진다
            for ref in {p["file"] for p in doc.get("providers", []) if p.get("type", "").endswith("bitmap")}:
                ns, p = ref_path(ref, "textures", "")
                if ns != "minecraft" and not exists(p):
                    errors.append(f"글꼴 그림 없음: {path} -> {ref}")
            continue
        if m.group(1) == "items":
            for ref in find_key(doc, "model"):
                ns, p = ref_path(ref, "models", ".json")
                if ns != "minecraft" and not exists(p):
                    errors.append(f"모델 없음: {path} -> {ref}")
        else:
            parent = doc.get("parent")
            if isinstance(parent, str) and not parent.startswith("builtin/"):
                ns, p = ref_path(parent, "models", ".json")
                if ns != "minecraft" and not exists(p):
                    errors.append(f"부모 모델 없음: {path} -> {parent}")
            for ref in (doc.get("textures") or {}).values():
                if isinstance(ref, str) and not ref.startswith("#"):
                    ns, p = ref_path(ref, "textures", ".png")
                    if ns != "minecraft" and not exists(p):
                        errors.append(f"텍스처 없음: {path} -> {ref}")
    return errors, warnings


def find_key(doc, key):
    if isinstance(doc, dict):
        for k, v in doc.items():
            if k == key and isinstance(v, str):
                yield v
            else:
                yield from find_key(v, key)
    elif isinstance(doc, list):
        for v in doc:
            yield from find_key(v, key)


def build():
    print("[1/3] 소스 읽기")
    sources = read_sources()
    for name, entries in sources:
        print(f"  {name}: {len(entries)}개 파일")
    print("[2/3] 합치기")
    files, errors = merge(sources)
    print("[3/3] 검사")
    v_errors, _ = validate(files)
    errors += v_errors
    if errors:
        print(f"\n실패: 문제 {len(errors)}개")
        for e in errors[:50]:
            print("  -", e)
        sys.exit(1)
    OUT.parent.mkdir(exist_ok=True)
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for path in sorted(files):
            zf.writestr(zipfile.ZipInfo(path, FIXED_TIME), tidy(path, files[path]), zipfile.ZIP_DEFLATED)
    OUT.write_bytes(buf.getvalue())
    sha1 = hashlib.sha1(buf.getvalue()).hexdigest()
    print(f"\n성공: {OUT.relative_to(ROOT)} ({len(files)}개 파일, {len(buf.getvalue()) // 1024}KB)\n  sha1={sha1}")
    return buf.getvalue(), sha1


def tidy(path, data):
    """JSON 의 공백을 없앤다. 깃허브 API 는 40MB 가 넘는 파일을 받지 않는다"""
    if not path.endswith((".json", ".mcmeta")): return data
    return json.dumps(json.loads(data.decode("utf-8-sig")), ensure_ascii=False, separators=(",", ":")).encode()


def load_env():
    env = {}
    p = ROOT / ".env"
    if p.exists():
        for line in p.read_text(encoding="utf-8-sig").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                k, v = line.split("=", 1)
                env[k.strip()] = v.strip().strip('"')
    missing = [k for k in ("GITHUB_TOKEN", "GITHUB_OWNER", "GITHUB_REPO") if not env.get(k)]
    if missing:
        sys.exit(f".env에 다음 항목이 없습니다: {', '.join(missing)}  (형식: 이름=값, 한 줄에 하나)")
    return env


def github(env, method, path, body=None):
    req = urllib.request.Request(
        f"https://api.github.com/repos/{env['GITHUB_OWNER']}/{env['GITHUB_REPO']}/{path}",
        method=method, data=json.dumps(body).encode() if body else None,
        headers={"Authorization": f"Bearer {env['GITHUB_TOKEN']}",
                 "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"})
    try:
        with urllib.request.urlopen(req) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        if e.code == 404 and method == "GET":
            return None
        sys.exit(f"GitHub API 실패 ({method} {path}): HTTP {e.code} {e.read().decode()[:300]}")


def set_props(p, values):
    lines = p.read_text(encoding="utf-8").splitlines()
    for k, v in values.items():
        for i, line in enumerate(lines):
            if line.startswith(k + "="):
                lines[i] = f"{k}={v}"
                break
        else:
            lines.append(f"{k}={v}")
    p.write_text("\n".join(lines) + "\n", encoding="utf-8")


def deploy():
    data, sha1 = build()
    env = load_env()
    props = (ROOT / "server/server.properties").read_text(encoding="utf-8")
    if f"resource-pack-sha1={sha1}" in props:
        print("변경 없음: 이미 이 팩이 배포되어 있습니다.")
        return
    existing = github(env, "GET", "contents/pack.zip")
    body = {"message": f"pack {sha1[:8]}", "content": base64.b64encode(data).decode()}
    if existing:
        body["sha"] = existing["sha"]
    res = github(env, "PUT", "contents/pack.zip", body)
    commit = res["commit"]["sha"]
    url = f"https://raw.githubusercontent.com/{env['GITHUB_OWNER']}/{env['GITHUB_REPO']}/{commit}/pack.zip"
    for name in ("server.properties", "server.properties.example"):  # example 은 협업자용, 커밋한다
        set_props(ROOT / "server" / name, {"resource-pack": url.replace(":", "\\:"), "resource-pack-sha1": sha1,
                                           "require-resource-pack": "true"})
    print(f"업로드 완료 (커밋 {commit[:8]}). server.properties 갱신됨 -> 서버 재시작 후 적용")


if __name__ == "__main__":
    {"build": build, "deploy": deploy}.get(sys.argv[1] if len(sys.argv) > 1 else "build", build)()
