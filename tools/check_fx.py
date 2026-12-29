"""권능마다 자기만의 도형을 쓰는지 확인한다: python -X utf8 tools/check_fx.py

SkillFx.java 의 case "권능" 갈래마다 쓰인 도형을 모아, 둘 넘는 권능이 함께 쓰는 도형과 아무도 안 쓰는 도형을 알린다.
"""
import re
import sys
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "plugin/src/main"
shapes = set(re.findall(r"^(\w+):", (ROOT / "resources/shapes.yml").read_text(encoding="utf-8"), re.M))
# 발사체의 뒷모습(eye)과 터짐(pop)은 옆모습의 이름에 붙여 부르므로 옆모습만 센다
shapes -= {q + end for q in shapes for end in ("eye", "pop")}
code = (ROOT / "java/kr/jhrpg/plugin/SkillFx.java").read_text(encoding="utf-8")
# case 밖에서 그리는 두 가지
code = re.sub(r"void backstab\(", 'case "backstab" -> \\g<0>', code)
code = code.replace('id + "eye"', '')
code = code.replace("void bolt(", 'case "bolts" -> void bolt(')
used = defaultdict(set)
parts = re.split(r'case ((?:"\w+"(?:, )?)+) ->', code)
for names, body in zip(parts[1::2], parts[2::2]):
    for shape in set(re.findall(r'"([a-z]+)"', body)) & shapes:
        used[shape] |= set(re.findall(r'"(\w+)"', names))
shared = {k: sorted(v) for k, v in used.items() if len(v) > 1}
for k, v in sorted(shared.items()):
    print("함께 쓰는 도형", k, v)
print("안 쓰는 도형", sorted(shapes - set(used)) or "없음")
print(f"도형 {len(shapes)}개, 겹침 {len(shared)}개")
sys.exit(bool(shared))
