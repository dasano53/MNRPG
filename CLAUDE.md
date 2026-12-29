# 정현공책RPG 저장소 안내 (Claude 용)

설치와 실행, 게임 명령어는 `README.md` 를 본다.

## 임시 기능

아래 기능은 **시안이며 확정된 설계가 아니다.** 다른 기능의 기준으로 삼거나, 이 위에 새 시스템을 쌓거나, 확정된 것처럼 설명하지 않는다. 고치거나 정식으로 바꾸거나 지우기 전에 사용자에게 먼저 묻는다.

- **개인 땅** (`/땅`, 평지 월드 `jh_farm`): 동작하지만 틀만 잡아 둔 상태다. 크기, 개수, 가격, 권한은 바뀔 수 있다.
  - 코드 `Lands.java`, `LandGrid.java`, 설정 `config.yml` 의 `land`. 두 사람이 실제로 접속해 초대하는 것은 아직 시험하지 않았다.

## 직업

- 한 사람이 광부·농부·도부·어부 중 하나만 갖고, 승급 의뢰를 마치면 대장장이(광부) 또는 요리사(나머지)가 된다. 사용자가 정한 규칙이다.
- 코드 `Careers.java`, 설정 `careers.yml`. `Jobs.java` 의 `Job` 은 직업이 아니라 하는 일(채광·낚시·요리·대장일)이고, 자기 직업의 일만 레벨과 이점이 있다.
- 제작(`/제작`, `Craft.java`)은 누구나 하지만, 대장장이(승급한 광부)가 만들거나 도운 장비에만 세공 옵션이 붙는다 (`Smith.master`, 등급마다의 품질 범위 `config.yml` 의 `smithing.craft-quality`. 싼 장비를 거듭 만들어 최고 옵션을 뽑아 위로 이어 가지 못하게 낮은 등급은 상한이 있다). 이미 붙은 세공이 더 좋으면 그대로 둔다.
- 제작 창은 모든 등급을 만든다(사용자가 정함). 첫 등급(견습, 순찰대)은 `gear.yml` 의 `raw-costs` 대로 캔 원재료로 처음부터, 그 위는 승급과 같은 재료와 아래 등급의 같은 장비로 만든다. 책갈피는 6개까지이고 칸의 자리는 `gen_gui.py` 의 `craft()` 와 같아야 한다. `craft: true`(혈월)는 강화 창에서 승급할 수 없다는 뜻이다. 원재료 값은 조정 중이다.
- 만든 사람(`Smith.sign`, `Weapons.signature`): 제작한 장비에 `jhrpg:maker` = `이름 몇 번째` 로 새긴다. 대장장이의 솜씨가 들어갔으면 그 대장장이의 작품이 되고(수는 플레이어의 `jhrpg:works`), 아니면 만든 사람과 0 을 적는다. 물건에 붙는 것이라 계승해도 옮기지 않는다.
- 승급 의뢰는 `quests.yml` 에서 `job` 이 적힌 의뢰다. 레벨, 경험치, 값 같은 숫자는 아직 조정 중이다.
- 숨은 스승(`Masters.java`, `careers.yml` 의 `masters`): 직업마다 한 사람이 외딴곳에 서서, 승급한 사람에게만 수수께끼 셋을 내고 비기를 가르친다. 자리와 평소의 말은 `quests.yml` 의 `story.people`, 비기 요리는 `cooking.yml` 의 `secret`. 있는 곳은 소문으로만 알리고 지도나 길 안내에 넣지 않는다. 자리를 옮기면 걸어서 갈 수 있는 땅인지 확인한다 (남쪽은 섬이 많다). 숫자는 조정 중이다.
- 직업 도구(`Tools.java`, `careers.yml` 의 `tools`, 그림 `tools/gen_tools.py`): 물건에 `jhrpg:job_tool` = `MINER 1` 처럼 적으므로 `Career` 의 이름을 바꾸지 않는다. 강화한 곡괭이나 낚싯대를 들고 장만하면 강화가 이어진다. 도부의 손질칼은 `IRON_AXE` 이지만 도끼 무기(`Weapons.of`)가 아니다. 값과 확률은 조정 중이다.
- `TempJobs.java` 는 이것으로 바뀌어 없어졌다. 예전 저장 값(`jhrpg:temp_job*`, `jhrpg:job_*`)은 `Careers` 가 이어받는다.

## 장터와 순위

- 장터(`/장터`, `Bazaar.java`): 맡긴 물건과 판 값은 `players.db` 의 `bazaar`, `bazaar_mail` 에 있다. 물건은 가방에서 먼저 빼고 나중에 넣고, 골드와 DB 줄은 `ProfileStore.tx` 한 번으로 함께 바꾼다. 이 순서를 바꾸면 물건이 복사될 수 있다.
- 선물함(`/선물함`, `/선물 <이름>`, `Gifts.java`): 꾸러미는 `players.db` 의 `gifts` 에 있고, 물건과 골드를 옮기는 순서는 장터와 같다. 풀기 전에는 속을 보여 주지 않는다. 같은 사람에게는 풀지 않은 꾸러미 5개까지. 운영자는 `/rpg gift <이름|모두> <골드|hand> [한마디]`.
- 접속자 목록(Tab, `TabList.java`): 이름 옆에는 던전과 사냥터만 적는다. 숨은 스승이나 이름난 무기의 자리를 들키지 않게 다른 지명은 적지 않는다.
- 거래(`/거래 <이름>`, `Trades.java`): 올린 물건은 둘 다 확인할 때까지 가방에 그대로 두고, 바꾸는 순간에 가방·골드·빈 칸을 다시 살핀다. 바꾸는 순서는 장터와 같다(물건 빼기 → 두 사람 골드를 `tx` 한 번에 → 물건 넣기). 하나라도 바뀌면 확인이 풀리고 1.5초 동안 확인을 받지 않는다(바꿔치기 방지). 끝난 거래는 서버 로그에 `거래:` 로 남는다. 칸의 자리는 `gen_gui.py` 의 `trade()` 와 같아야 한다.
- 모험가 창(`/살펴보기 <이름>`, 웅크리고 우클릭, `Look.java`): 놓인 장비는 모두 사본이고, 칸의 자리는 `gen_gui.py` 의 `look()` 과 같아야 한다. 던전 월드에서는 싸우다 열리지 않게 우클릭을 받지 않는다. 초대할 수 있는지는 `Parties.cannotInvite` 하나로 정한다.
- 파티원 부르기(`PartyCall.java`): 부른 자리로 옮기기 전에 던전, 활터 놀이, 아직 열리지 않은 사냥터(`Fields.locked`)를 두 번(누를 때, 떠날 때) 확인한다. 가지 못하게 막는 곳을 새로 만들면 `stuck` 에도 더한다.
- 창 제목에 새 글자를 쓰면 `tools/gen_board.py` 의 `HEX` 에 그 글자를 더해야 하고, `continent.yml` 에 새 `kind` 를 더하면 `tools/gen_gui.py` 의 `place` 에 지도 표식을 그린다. 고친 뒤 `gen_gui.py` 를 돌려 본다.
- 순위(`/순위`, `Ranking.java`): 직업과 도감은 접속 중에만 읽을 수 있어 `players.db` 의 `ranking` 에 적어 둔다.
- 무기 겉모습(`/겉모습`, `Looks.java`, `config.yml` 의 `weapon-looks`, 그림 `tools/gen_weapons3d.py` 의 `LOOKS`): 능력치 없이 모델만 바꾼다. 산 것은 사람에게, 입힌 것은 무기에 id 로 저장하므로 id 를 바꾸지 않는다. 무기의 모델 이름을 정하는 곳은 `Weapons.redraw` 하나다. 승급하면 옛 등급의 모습은 벗겨지고 산 모습은 남는다. 새 무기 종류를 만들면 겉모습 두 벌도 그린다. 값은 조정 중이다.
- 칭호(`/칭호`, `Titles.java`): 능력치 없이 이름만 꾸민다. 얻은 칭호는 enum 이름으로 플레이어 데이터에 저장하므로 그 이름을 바꾸지 않는다.
- 자동 백업은 `Backups.java`. 되돌리는 방법은 README 에 있다.
- 성장 속도는 `python tools/growth.py` 로, 무기와 권능의 세기는 `python tools/balance.py` 로 셈한다. 경험치나 골드 숫자를 고치면 다시 돌려 본다.
- 직업 일일 의뢰는 `quests.yml` 에서 `job` 과 `daily` 가 함께 적힌 의뢰다. 직업을 바꿔도 그날 끝낸 기록은 지우지 않는다 (보상을 두 번 받지 못하게).
- 수수료, 일일 의뢰 보상, 처치 골드(`gold-soft-*`)는 아직 조정 중이다.

## 모험 일지와 길 안내

- 모험 일지(`/일지`, `Book.java`): 이야기를 장마다 길로 보여 주는 창. 한 장은 8단계까지, 장은 8개까지(책갈피 칸). 그림은 `tools/gen_gui.py` 의 `book()` 이고 글자 코드는 `ChestUi.BOOK_*` 와 같아야 한다. 아랫줄은 id 가 `guide_` 로 시작하는 의뢰 7개까지.
- 이야기의 진행은 가장 멀리 끝낸 단계로 정한다(`QuestConfig.storyStep`). 앞이나 중간에 단계를 끼워도 이미 지난 사람은 그대로지만, 있던 단계의 id 는 바꾸지 않는다.
- 바닥의 점선(`Trail.java`): `continent.yml` 의 길과 뱃길로 잇는다. 실제 길은 지도를 그릴 때 휘어지므로 `bend` 가 길 한가운데로 맞춘다.
- 처음 온 사람의 회복: 레벨이 오르면 체력과 배고픔이 가득 차고(`Combat.grantExp`), 요리 안내(`guide_cook`)는 첫 무기를 고르면 바로 열린다. 상점에서 음식을 팔지 않는 규칙은 그대로다.
- 이야기 인물의 곁 18칸(`Fields.beside`)에는 몬스터가 태어나지 않고, 대화 창을 읽는 동안에는 다치지 않는다(`Story.onHurt`, 움직이거나 때리면 끝난다).
- 지나가는 말(`Murmurs.java`, `quests.yml` 의 `story.murmurs`): 마을 사람(`Town.Role`)과 이야기 인물이 곁을 지나는 사람에게만 말풍선으로 한마디 한다. 이야기를 앞질러 말하지 않게 `from`, `to` 로 장을 적고, 숨은 스승이나 보물의 자리는 말하지 않는다.
- 처음 온 곳(`Continent.greet`): 지명과 사냥터에 처음 들어서면 이름과 한 줄(`continent.yml`, `dungeons.yml` 의 `intro`)을 크게 띄우고 `jhrpg:visited` 에 id 로 적는다. id 를 바꾸지 않는다. 던전 입구는 이야기가 알리므로 `intro` 를 두지 않는다. 대륙에서 다른 큰 글자를 띄우는 기능은 `Continent.hush` 로 그동안 미루게 한다. 새 지명을 더하면 `intro` 도 적는다.

- 포탈(`Portals.java`, 자리 `continent.yml` 의 `portals`, 그림 `tools/gen_portal.py`): 가 본 곳은 `jhrpg:visited` 를 그대로 쓴다. 이미 만들어진 월드에도 켤 때 한 번 세우고(월드의 `jhrpg:portals` 에 자리까지 적음), 자리를 옮기면 새로 세우지만 옛 문은 남으므로 본 서버에 올린 뒤에는 옮기지 않는다. 자리는 둘레 5칸이 평평하고, 문 앞이 막히지 않고, 사냥터와 이야기 인물에서 떨어져 있어야 한다. 던전 문, 제단, 활터, 숨은 스승과 이름난 무기의 곁에는 두지 않는다.
- 화면 아래의 막대(`Hud.java`, `tools/gen_hud.py`): 채팅은 화면 밑에서 40 위부터 그려지므로 막대와 권능 칸은 모두 그 아래, 핫바 양옆에 둔다. 액션바에 짧은 글을 띄울 때는 `sendActionBar` 대신 `Hud.say` 를 쓴다(바로 부르면 막대에 덮인다). 권능 그림의 높이는 `gen_gui.py` 의 `font/skill` 과 맞춘다.

## 숨은 보물, 대박, 계승, 세트

- 숨은 보물(`Treasures.java`, `continent.yml` 의 `treasure`): 크리스탈 9개(셋마다 대시 한 번). 황금 큐브는 사용자가 빼 달라고 해서 없앴다. 얻은 기록은 목록의 차례가 곧 비트(`jhrpg:found_crystal`)라서 순서를 바꾸거나 지우지 말고 뒤에만 더한다.
- 직업 대박(`Careers.jackpot`, `careers.yml`), 장비 계승(`Smith.inherit`, 재료 `inherit_stone`, 각인은 옮기지 않는다), 방어구 세트(`gear.yml` 의 `sets`), 첫 토벌 보상(`dungeons.yml` 의 `first-clear`).
- 이름난 무기(`Relics.java`, `gear.yml` 의 `relics`, 모델은 `gen_weapons3d.py` 의 `RELICS`): 대검 산울림(고리가 모일 때 당기기), 단검 그믐(밤에 그림자 쫓기), 창 이슬길(세 가지 못에 적셔 오기). 보통 무기에 이름, 모습, 버릇(`strike`)만 더한 것이라 강화·승급·제작은 그대로 이어진다. id 는 저장 값이라 바꾸지 않는다. 있는 곳은 소문으로만 알리고 지도나 길 안내에 넣지 않는다. 자리는 이야기가 가야 열리는 사냥터 밖이어야 한다(들어가면 밀려난다).
- 귀한 전리품(`Loot.java`, 그림 `tools/gen_loot.py`): 사냥터의 `drops` 가운데 확률이 `Loot.RARE`(2%) 이하인 것만 빛기둥으로 선다. 물건은 바닥에 놓지 않고 서버가 들고 있다가 줍거나, 멀어지거나, 1분이 지나거나, 나가거나, 서버가 꺼질 때 가방에 넣는다. 던전과 필드 보스의 보상은 바로 가방으로 간다.
- 확률과 보상 숫자는 아직 조정 중이다.

## 바람 활터

- 코드 `Archery.java`, 메달과 골드 `config.yml` 의 `archery`, 자리 `continent.yml` 의 `wind_range`(건물은 `Landmarks.range`), 활터지기 `quests.yml` 의 `hangyeol`. 과녁과 깃발 그림은 `tools/gen_range.py` 이고 고리 크기는 `Archery.INNER`, `MIDDLE` 과 같아야 한다.
- 빌린 활과 화살에는 `jhrpg:range_tool` 표시가 있고, 끝나거나 나가거나 다시 들어올 때 모두 거둔다. 물건을 옮기는 새 기능(장터 같은 것)은 `Archery.borrowed` 를 막아야 한다.
- 골드는 그날 가장 좋은 메달까지만 준다(`jhrpg:range_paid`). 점수와 골드는 조정 중이다.

## 강화와 세공 (멋공알과 같은 방식, 사용자가 정함)

- 강화(`/강화`, `EnhanceGui.java`, `config.yml` 의 `enhancement`): 골드만 든다. 기회 20번, 옵션 셋, 옵션마다 8단계, 5강부터 파괴(보호권이 막음), 초기화 버튼. 무기의 공격력은 고정치로 적고 평타에만 붙는다. 이미 가장 빠른 무기(단검)와 활은 공격 속도 대신 `fast-node`(`Weapons.nodes`).
- 도구 강화(`Tools.java`): 곡괭이와 낚싯대. 바닐라 도구에 그대로 붙는다.
- 세공(`Smith.refine`, `Rolls.Stone`): 한 번에 한 줄, 3줄까지. 세공석 등급이 옵션 품질의 범위이고 같은 등급 3개는 한 등급 위. 지우기는 최근 것부터. 일반 세공석은 예전의 강화석이라 저장 값과 설정 이름이 `enhance_stone` 이고, 전설은 `refine_stone`, 신화는 `myth_stone` 이다.
- 각인: 대장장이(승급한 광부)만. 본인은 망치질을 먼저 하고, 맡긴 사람은 좋은 망치질(6개 중 4개)로 도움받는 동안 할 수 있다.
- 상점은 포션과 음식을 팔지 않는다. 회복은 요리로 한다.

## 심연과 필드 보스

- 심연(던전 난이도 단계): `dungeons.yml` 의 `abyss`, 코드는 `DungeonConfig.Abyss` 와 `Dungeons.java`. 던전마다 어디까지 깼는지를 플레이어 데이터(`jhrpg:abyss`)와 `ranking` 의 `abyss` 열에 적는다.
- 던전의 방(`DungeonDef.rooms`, `in`): 던전마다 똑같은 방이 셋이고(심연도 같은 방을 쓴다) 토벌만 하나다. 방은 x 축으로 1만 칸씩 떨어져 있어, 던전 안의 자리는 꼭 `run.def.arenaX()` 에서 센다(`cfg().dungeons()` 의 것은 첫 방). `runs` 와 몬스터에 적는 이름은 던전 id 가 아니라 방의 `Run.key`(`frost_crypt#2`)다.
- 목숨(`Dungeons.LIVES`): 보스전에서만 세 번. 다 쓴 사람은 관전하고, 모두 다 쓰면 판이 끝난다. 나갔다 와도 줄어든 채로 남는다. 필드 보스에는 없다.
- 옛이야기(`Tale.java`, `dungeons.yml` 의 `tale`): 던전 길에서 세 줄이 들리고, 보스가 체력 35% 에서 하나를 물어 맞는 색의 등불로 가게 한다(`BossMoves.riddle`). 색은 판마다 바뀐다. 심연과 보스 문 앞 재시작은 길을 걷지 않으므로 들어올 때 채팅으로 모두 들려준다. 필드 보스는 묻지 않는다.
- 던전의 목소리(`dungeons.yml` 의 `voice`): 들어올 때 이름과 한마디, 첫 무리의 외침(첫 몬스터가 말한다), 보스 문 앞, 보스의 마지막 말. 화면 가운데 한 줄이라 `이름: 말` 이 `Board.width` 로 205 를 넘지 않게 짧게 쓴다.
- 필드 보스: `dungeons.yml` 의 `field-bosses`, 코드 `FieldBosses.java`. 제단은 `continent.yml` 의 `kind: altar` 이고, 이미 만들어진 월드에도 켤 때 한 번 세운다. 보상은 깎은 체력에 따라 나눈다.
- 보스의 두뇌(`Boss.java`, `BossMoves.java`)는 던전과 필드 보스가 함께 쓰고, 싸우는 자리만 `Arena` 로 갈린다. 패턴의 windup 은 모델 동작(`tools/gen_*.py`)과 맞춰져 있어 한쪽만 고치면 어긋난다.
- 체력, 보상, 간격은 아직 조정 중이다.

## 몬스터 소리와 버릇

- 소리(`MobSounds.java`, `dungeons.yml` 의 `sounds`): 몸이 바닐라 좀비나 해골이라도 그 소리는 끄고 적어 둔 소리만 낸다. 사용자가 바닐라 좀비·해골 소리를 싫어하므로 새 몬스터에는 꼭 `sound` 를 적고, `entity.zombie`, `entity.skeleton` 같은 소리는 쓰지 않는다. 보스의 공격 소리는 `BossMoves` 에 따로 있다.
- 싸우는 버릇(`MobTricks.java`, 몬스터의 `trick`): 일반 몬스터만. 다치게 하는 버릇은 먼저 멈춰서 붉은 가루로 알린다. 그동안 평타를 치지 않아 피해는 버릇이 없을 때와 비슷하다. 보스는 자기 두뇌(`Boss.java`)가 있어 적지 않는다. 숫자는 조정 중이다.

## 무기 권능 효과

- 코드 `SkillFx.java`, 도형 `tools/gen_shapes.py`(→ `shapes.yml`). 사용자가 정한 규칙 두 가지: 도형 하나는 한 권능만 쓰고, 쓰는 사람의 눈앞은 가리지 않는다(허리 아래, 머리 위, 등 뒤에 그린다). 고친 뒤 `python tools/check_fx.py` 로 겹침을 확인한다.
- 권능 연계(`config.yml` 의 `power-links`, `Skills.ready`·`finish`, 그림 `SkillFx.link`): 정해진 두 권능을 4초 안에 이어 쓰면 마무리가 하나 더 나간다. 무기마다 하나. 쓸 수 있는 칸은 테두리가 초록이 된다(글자는 띄우지 않는다). 세기는 두 권능 피해의 1/4 쯤이고 `balance.py` 가 확인한다. 연계의 id 는 저장하지 않는다. 숫자는 조정 중이다.
- 무기는 하나만 장착해서 쓴다(사용자가 정함, `Weapons.SLOT`·`equip`): 핫바 1번 칸이 장착 칸이고, 다른 칸의 무기는 평타도 권능도 되지 않는다. 1번 칸에 무기가 없으면 손에 든 무기를 자동으로 옮긴다. `Weapons.held` 는 장착한 무기를 들고 있을 때만 값이 있다.
- 권능은 한 종류의 무기로만 쓴다(사용자가 정함, `Skills.busy`): 쓴 권능의 대기가 모두 끝나야 다른 종류의 무기로 권능을 쓸 수 있다. 평타와 같은 종류의 다른 무기는 막지 않는다.
- 활은 화살이 아니라 이펙트를 쏜다(사용자가 정함): 평타는 `Combat.onShoot` 이 바닐라 화살을 막고 `Skills.shoot` 으로, 권능은 `Skills.missile`·`lob` 으로 날린다. 그림이 닿은 적만 다친다. 활은 화살이 있어야 당겨지므로 가방의 화살 하나는 그대로 둔다. 바람 활터만 진짜 화살을 쓴다.
- Effekseer 로 그린 것(`tools/gen_effects.py`, 녹화기 `tools/effekseer/Host.cs`): 활의 발사체 `assets/shots/` → `gen_shapes.py`, 보스의 폭발 `assets/fx/boom-<보스 id>.png` → `gen_sprites.py`. 내려찍기(`Boss.slam`)는 보스 id 로 폭발을 찾으므로 `slam` 을 쓰는 보스를 새로 만들면 폭발도 그린다. 발사체의 뒷모습은 이름 뒤에 `eye`, 터짐은 `pop` 을 붙인다.
- 후퇴 사격(`retreat_shot`)은 사용자가 마음에 들어 한 것이라 바꾸지 않는다.

## 갑옷 장식

- 어깨·허리 장식(`ArmorModels.java`, 그림 `tools/gen_armor_deco.py`): 보이지 않는 거치대가 장식을 머리에 쓰고 플레이어에게 올라탄다. 클라이언트가 몸과 똑같이 돌려 주므로 늦지 않는다. 서버가 각도를 보내는 방식(BetterModel)은 좌우로 움직일 때 어깨가 어긋나서 버렸다.
- 무언가 올라탄 플레이어는 다른 월드로 `teleport` 되지 않는다. 플레이어를 다른 월드로 보낼 수 있는 이동은 꼭 `ArmorModels.travel` 로 한다.

## 브랜치

- `draft`: 땅, 직업, 판매, 장터, 순위를 합친 것. 2026-12-27 에 `cb85b3d` 까지 본 코드에 합쳤다.
- `ui-redesign`: 임시 직업을 뺀 것 (창 디자인, 메뉴, 땅)
- `temp-jobs`: `source` 에 예전 임시 직업만 더한 것 (지금은 `draft` 의 `Careers.java` 로 바뀌었다)
- `ui-pack`: `draft` 에 맞는 리소스팩 (이전 커밋은 `ui-redesign` 용). 본 코드는 `main` 의 리소스팩을 쓴다 (`tools/pack.py deploy`).
