# 정현공책RPG 저장소 안내 (Claude 용)

설치와 실행, 게임 명령어는 `README.md` 를 본다.

## 임시 기능

아래 기능은 **시안이며 확정된 설계가 아니다.** 다른 기능의 기준으로 삼거나, 이 위에 새 시스템을 쌓거나, 확정된 것처럼 설명하지 않는다. 고치거나 정식으로 바꾸거나 지우기 전에 사용자에게 먼저 묻는다.

- **개인 땅** (`/땅`, 평지 월드 `jh_farm`): 동작하지만 틀만 잡아 둔 상태다. 크기, 개수, 가격, 권한은 바뀔 수 있다.
  - 코드 `Lands.java`, `LandGrid.java`, 설정 `config.yml` 의 `land`. 두 사람이 실제로 접속해 초대하는 것은 아직 시험하지 않았다.

## 직업

- 한 사람이 광부·농부·도부·어부 중 하나만 갖고, 승급 의뢰를 마치면 대장장이(광부) 또는 요리사(나머지)가 된다. 사용자가 정한 규칙이다.
- 코드 `Careers.java`, 설정 `careers.yml`. `Jobs.java` 의 `Job` 은 직업이 아니라 하는 일(채광·낚시·요리·대장일)이고, 자기 직업의 일만 레벨과 이점이 있다.
- 제작(`/제작`, `Craft.java`)은 누구나 하지만, 대장장이(승급한 광부)가 만들거나 도운 장비에만 세공 옵션이 붙는다 (`Smith.master`, 최저 품질 `config.yml` 의 `smithing.craft-quality`). 이미 붙은 세공이 더 좋으면 그대로 둔다.
- 만든 사람(`Smith.sign`, `Weapons.signature`): 제작한 장비에 `jhrpg:maker` = `이름 몇 번째` 로 새긴다. 대장장이의 솜씨가 들어갔으면 그 대장장이의 작품이 되고(수는 플레이어의 `jhrpg:works`), 아니면 만든 사람과 0 을 적는다. 물건에 붙는 것이라 계승해도 옮기지 않는다.
- 승급 의뢰는 `quests.yml` 에서 `job` 이 적힌 의뢰다. 레벨, 경험치, 값 같은 숫자는 아직 조정 중이다.
- 숨은 스승(`Masters.java`, `careers.yml` 의 `masters`): 직업마다 한 사람이 외딴곳에 서서, 승급한 사람에게만 수수께끼 셋을 내고 비기를 가르친다. 자리와 평소의 말은 `quests.yml` 의 `story.people`, 비기 요리는 `cooking.yml` 의 `secret`. 있는 곳은 소문으로만 알리고 지도나 길 안내에 넣지 않는다. 자리를 옮기면 걸어서 갈 수 있는 땅인지 확인한다 (남쪽은 섬이 많다). 숫자는 조정 중이다.
- 직업 도구(`Tools.java`, `careers.yml` 의 `tools`, 그림 `tools/gen_tools.py`): 물건에 `jhrpg:job_tool` = `MINER 1` 처럼 적으므로 `Career` 의 이름을 바꾸지 않는다. 강화한 곡괭이나 낚싯대를 들고 장만하면 강화가 이어진다. 도부의 손질칼은 `IRON_AXE` 이지만 도끼 무기(`Weapons.of`)가 아니다. 값과 확률은 조정 중이다.
- 손맛 요리(`Signature.java`, `cooking.yml` 의 `own`): 승급한 요리사가 효과, 모습, 이름을 정한 자기 요리 하나. 음식 id 가 `own:만든 사람|모습|여섯 자리 숫자|이름` 이고 음식, 버프, 플레이어에 이대로 저장하므로 `Taste` 의 순서를 바꾸지 않는다. 음식을 id 로 찾을 때는 `foods().get` 이 아니라 `CookingConfig.food` 를 쓴다. 상점에는 팔 수 없고 거래와 장터로만 판다. 숫자는 조정 중이다.
- 밭두더지(`Moles.java`, `careers.yml` 의 `mole`, 그림 `tools/gen_moles.py`): 농부가 대륙의 밭에서 거두다 가끔 만나는 두더지 잡기. 본인에게만 보이고 놓쳐도 잃는 것은 없다. 나올 자리는 손이 닿는 밭(`FAR`) 가운데 빈 밭부터 고른다. 개인 땅에서는 나오지 않는다. 모델의 바닥 높이는 `LIFT` 와 같아야 한다. 확률과 보상은 조정 중이다.
- `TempJobs.java` 는 이것으로 바뀌어 없어졌다. 예전 저장 값(`jhrpg:temp_job*`, `jhrpg:job_*`)은 `Careers` 가 이어받는다.

## 장터와 순위

- 장터(`/장터`, `Bazaar.java`): 맡긴 물건과 판 값은 `players.db` 의 `bazaar`, `bazaar_mail` 에 있다. 물건은 가방에서 먼저 빼고 나중에 넣고, 골드와 DB 줄은 `ProfileStore.tx` 한 번으로 함께 바꾼다. 이 순서를 바꾸면 물건이 복사될 수 있다.
- 구합니다(`/장터 구함`, `Wanted.java`): 사는 사람이 값을 미리 맡기고(`players.db` 의 `bazaar_want`) 누구나 가진 만큼 나눠 넘긴다. 넘긴 물건과 못 구한 골드는 장터의 받을 것으로 간다. 순서는 장터와 같다(물건 빼기 → 골드와 줄을 `tx` 한 번에). 수수료, 기한, 개수는 장터의 값을 함께 쓴다.
- 시세(`Market.rate`, `sell.yml` 의 `drift`): 물건값은 물건 이름과 때로만 정해져 저장하지 않는다. 평균이 적힌 값이어야 `growth.py` 의 셈이 맞는다. 폭과 간격은 조정 중이다.
- 선물함(`/선물함`, `/선물 <이름>`, `Gifts.java`): 꾸러미는 `players.db` 의 `gifts` 에 있고, 물건과 골드를 옮기는 순서는 장터와 같다. 풀기 전에는 속을 보여 주지 않는다. 같은 사람에게는 풀지 않은 꾸러미 5개까지. 운영자는 `/rpg gift <이름|모두> <골드|hand> [한마디]`.
- 접속자 목록(Tab, `TabList.java`): 이름 옆에는 던전과 사냥터만 적는다. 숨은 스승이나 이름난 무기의 자리를 들키지 않게 다른 지명은 적지 않는다.
- 거래(`/거래 <이름>`, `Trades.java`): 올린 물건은 둘 다 확인할 때까지 가방에 그대로 두고, 바꾸는 순간에 가방·골드·빈 칸을 다시 살핀다. 바꾸는 순서는 장터와 같다(물건 빼기 → 두 사람 골드를 `tx` 한 번에 → 물건 넣기). 하나라도 바뀌면 확인이 풀리고 1.5초 동안 확인을 받지 않는다(바꿔치기 방지). 끝난 거래는 서버 로그에 `거래:` 로 남는다. 칸의 자리는 `gen_gui.py` 의 `trade()` 와 같아야 한다.
- 모험가 창(`/살펴보기 <이름>`, 웅크리고 우클릭, `Look.java`): 놓인 장비는 모두 사본이고, 칸의 자리는 `gen_gui.py` 의 `look()` 과 같아야 한다. 던전 월드에서는 싸우다 열리지 않게 우클릭을 받지 않는다. 초대할 수 있는지는 `Parties.cannotInvite` 하나로 정한다.
- 파티원 부르기(`PartyCall.java`): 부른 자리로 옮기기 전에 던전, 활터 놀이, 아직 열리지 않은 사냥터(`Fields.locked`)를 두 번(누를 때, 떠날 때) 확인한다. 가지 못하게 막는 곳을 새로 만들면 `stuck` 에도 더한다.
- 창 제목에 새 글자를 쓰면 `tools/gen_board.py` 의 `HEX` 에 그 글자를 더해야 하고, `continent.yml` 에 새 `kind` 를 더하면 `tools/gen_gui.py` 의 `place` 에 지도 표식을 그린다. 고친 뒤 `gen_gui.py` 를 돌려 본다.
- 순위(`/순위`, `Ranking.java`): 직업과 도감은 접속 중에만 읽을 수 있어 `players.db` 의 `ranking` 에 적어 둔다.
- 공략 기록(`/공략기록`, `Records.java`): 첫 공략과 가장 빠른 공략을 `progress.yml` 의 `record` 에 적는다(`Progress.onRecord`). 시간은 보스가 움직이기 시작해 쓰러질 때까지(`Boss.seconds`)라 길을 걸은 시간은 들어가지 않는다. 기록을 지우려면 서버를 끄고 그 줄을 지운다.
- 기림길(`Honors.java`): 수도 광장 회랑(`Landmarks.arcade`)에 던전마다 첫 공략한 사람들의 동상을 세운다. 그때의 스킨과 차림은 `progress.yml` 의 `record.<던전>.0.first.looks` 에 있어 기록을 지우면 함께 없어진다. 회랑의 블록은 건드리지 않고 사람이 가까이 있을 때만 세우며, 자리는 던전 수에 맞춰 저절로 나뉜다. 회랑의 크기를 바꾸면 `Honors.R` 도 맞춘다. "회랑" 은 던전 이름(잿빛 회랑)과 헷갈리므로 이름은 기림길이라고 적는다.
- 월척(`/월척`, `Angling.java`, `jobs.yml` 의 `big-fish`, 그림 `tools/gen_fish.py`): 물고기를 낚다 가끔 걸리는 큰 놈. 도감이 아니라 기록이라 모으는 보상은 두지 않는다. 가장 긴 기록은 `progress.yml` 의 `fish` 에 물의 id 로 적으므로 id 를 바꾸지 않는다. 확률과 값은 조정 중이다.
- 탈것(`/탈것`, `Mounts.java`, `config.yml` 의 `mounts`): 게임의 말에 `tools/gen_mounts.py` 의 그림을 말 갑옷으로 입힌 것이다(모델이 아니라서 탄 사람에게도 늦게 따라오지 않는다). 대륙에서만 부르고, 싸우면 내린다. 산 말은 id 로 저장하므로 id 를 바꾸지 않는다. 새 권능이나 공격 방법을 만들면 `mounts().onSkill` 을 거치는지 확인한다. 값과 빠르기는 조정 중이다.
- 앉아 쉬기(`/앉기`, `Rest.java`): 보이지 않는 `ItemDisplay` 에 사람을 태운다. 야영지의 모닥불과 통나무, 마을의 벤치(계단)가 자리다. 말에서 내리게 하는 `Mounts.off(p)` 가 앉은 사람도 일으키므로, 사람을 옮기거나 싸우게 하는 새 기능은 이것을 부른다. 던전에서는 쉬지 못한다(요리가 쓸모를 잃지 않게). 차는 빠르기는 `Rest` 의 상수이고 조정 중이다.
- 무기 겉모습(`/겉모습`, `Looks.java`, `config.yml` 의 `weapon-looks`, 그림 `tools/gen_weapons3d.py` 의 `LOOKS`): 능력치 없이 모델만 바꾼다. 산 것은 사람에게, 입힌 것은 무기에 id 로 저장하므로 id 를 바꾸지 않는다. 무기의 모델 이름을 정하는 곳은 `Weapons.redraw` 하나다. 승급하면 옛 등급의 모습은 벗겨지고 산 모습은 남는다. 새 무기 종류를 만들면 겉모습 두 벌도 그린다. 값은 조정 중이다.
- 등 꾸밈(`/등꾸밈`, `Looks.java`, `config.yml` 의 `back-looks`, 그림 `tools/gen_backs.py`): 능력치 없이 갑옷에 게임의 겉날개 겹을 더해 그린다(따라다니는 물건이 없다). 산 것은 겉모습과 같은 목록(`jhrpg:looks`)에, 걸친 것은 갑옷(`jhrpg:back`)에 id 로 저장하므로 id 를 바꾸지 않는다. 갑옷 세트나 꾸밈을 더하면 `gen_backs.py` 를 다시 돌려 둘을 합친 `equipment/<세트>_<꾸밈>.json` 을 만든다. 값은 조정 중이다.
- 머리 꾸밈(`/머리꾸밈`, `Looks.java`, `config.yml` 의 `head-looks`, 그림 `tools/gen_heads.py`): 능력치 없이 머리에 쓴 투구 대신 보인다(가방에서는 투구 그림 그대로). 투구에 `jhrpg:head` 로 id 를 저장하므로 id 를 바꾸지 않는다. 투구나 꾸밈을 더하면 `gen_heads.py` 를 다시 돌려 `items/armor/<투구>_<꾸밈>.json` 을 만든다. 꾸미는 곳(무기, 등, 머리)의 구분은 `Looks.Part` 하나로 한다. 값은 조정 중이다.
- 칭호(`/칭호`, `Titles.java`): 능력치 없이 이름만 꾸민다. 얻은 칭호는 enum 이름으로 플레이어 데이터에 저장하므로 그 이름을 바꾸지 않는다.
- 자동 백업은 `Backups.java`. 되돌리는 방법은 README 에 있다.
- 성장 속도는 `python tools/growth.py` 로, 무기와 권능의 세기는 `python tools/balance.py` 로 셈한다. 경험치나 골드 숫자를 고치면 다시 돌려 본다.
- 직업 일일 의뢰는 `quests.yml` 에서 `job` 과 `daily` 가 함께 적힌 의뢰다. 직업을 바꿔도 그날 끝낸 기록은 지우지 않는다 (보상을 두 번 받지 못하게).
- 수수료, 일일 의뢰 보상, 처치 골드(`gold-soft-*`)는 아직 조정 중이다.

## 모험 일지와 길 안내

- 모험 일지(`/일지`, `Book.java`): 이야기를 장마다 길로 보여 주는 창. 한 장은 8단계까지, 장은 8개까지(책갈피 칸). 그림은 `tools/gen_gui.py` 의 `book()` 이고 글자 코드는 `ChestUi.BOOK_*` 와 같아야 한다. 아랫줄은 id 가 `guide_` 로 시작하는 의뢰 7개까지.
- 이야기의 진행은 가장 멀리 끝낸 단계로 정한다(`QuestConfig.storyStep`). 앞이나 중간에 단계를 끼워도 이미 지난 사람은 그대로지만, 있던 단계의 id 는 바꾸지 않는다.
- 바닥의 점선(`Trail.java`): `continent.yml` 의 길과 뱃길로 잇는다. 실제 길은 지도를 그릴 때 휘어지므로 `bend` 가 길 한가운데로 맞춘다.
- 지나가는 말(`Murmurs.java`, `quests.yml` 의 `story.murmurs`): 마을 사람(`Town.Role`)과 이야기 인물이 곁을 지나는 사람에게만 말풍선으로 한마디 한다. 이야기를 앞질러 말하지 않게 `from`, `to` 로 장을 적고, 숨은 스승이나 보물의 자리는 말하지 않는다.
- 처음 온 곳(`Continent.greet`): 지명과 사냥터에 처음 들어서면 이름과 한 줄(`continent.yml`, `dungeons.yml` 의 `intro`)을 크게 띄우고 `jhrpg:visited` 에 id 로 적는다. id 를 바꾸지 않는다. 던전 입구는 이야기가 알리므로 `intro` 를 두지 않는다. 대륙에서 다른 큰 글자를 띄우는 기능은 `Continent.hush` 로 그동안 미루게 한다. 새 지명을 더하면 `intro` 도 적는다.

## 숨은 보물, 대박, 계승, 세트

- 숨은 보물(`Treasures.java`, `continent.yml` 의 `treasure`): 크리스탈 9개(셋마다 대시 한 번). 황금 큐브는 사용자가 빼 달라고 해서 없앴다. 얻은 기록은 목록의 차례가 곧 비트(`jhrpg:found_crystal`)라서 순서를 바꾸거나 지우지 말고 뒤에만 더한다.
- 직업 대박(`Careers.jackpot`, `careers.yml`), 장비 계승(`Smith.inherit`, 재료 `inherit_stone`, 각인은 옮기지 않는다), 방어구 세트(`gear.yml` 의 `sets`), 첫 토벌 보상(`dungeons.yml` 의 `first-clear`).
- 이름난 무기(`Relics.java`, `gear.yml` 의 `relics`, 모델은 `gen_weapons3d.py` 의 `RELICS`): 대검 산울림(고리가 모일 때 당기기), 단검 그믐(밤에 그림자 쫓기), 창 이슬길(세 가지 못에 적셔 오기). 보통 무기에 이름, 모습, 버릇(`strike`)만 더한 것이라 강화·승급·제작은 그대로 이어진다. id 는 저장 값이라 바꾸지 않는다. 있는 곳은 소문으로만 알리고 지도나 길 안내에 넣지 않는다. 자리는 이야기가 가야 열리는 사냥터 밖이어야 한다(들어가면 밀려난다).
- 줄행랑 궤짝(`Runaway.java`, `dungeons.yml` 의 `runaway`, 그림 `tools/gen_chests.py` 의 `run_*`): 몸은 보이지 않는 돼지이고 피해는 모두 막은 채 맞은 횟수만 센다(한 사람이 6틱에 한 번). 죽는 것으로 치지 않으니 경험치, 의뢰, 도감에 들어가지 않는다. 골드는 그 사냥터 몬스터 `worth` 마리 몫이고 `growth.py` 의 시간당 골드에 들어 있다. 다리와 경첩의 높이는 그림과 같아야 한다. 확률과 골드는 조정 중이다.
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
- 목숨(`Dungeons.LIVES`): 보스전에서만 세 번. 다 쓴 사람은 관전하고, 모두 다 쓰면 판이 끝난다. 나갔다 와도 줄어든 채로 남는다. 필드 보스에는 없다.
- 되돌아보기(`Defeat.java`): 보스에게 져서 돌아오면 남은 체력, 쓰러뜨린 공격과 피하는 법, 다시 도전 버튼을 보여 준다. 새 공격(`Pattern`)을 만들면 `Defeat.of` 에 이름과 피하는 법도 적는다(빠지면 빌드가 안 된다). 어느 공격이었는지는 `Boss.cause` 이고, 공격이 거는 예약은 `loop` 와 `later` 가 이어 주므로 스케줄러를 직접 부르지 않는다. 가장 잘한 판은 `jhrpg:best_try` 에 던전과 단계(`passKey`)로 적고 깨면 지운다. 틈의 그림자와 필드 보스에는 나오지 않는다.
- 틈(`Rift.java`, `dungeons.yml` 의 `rift`, 그림 `tools/gen_rift.py`): 보스를 잡으면 가끔 열리고, 손을 대면 토벌이 아닌 다른 던전 보스의 그림자가 이 던전 보스의 세기와 공격 간격으로 건너온다(`DungeonConfig.Rift.shadow`). 목숨 하나이고 져도 던전 보상은 그대로다. 공략 기록과 심연 기록에는 들어가지 않는다. 그림자의 몬스터 id 는 그 던전 보스의 것이라, 새 던전을 만들면 저절로 후보가 된다. 확률과 보상은 조정 중이다.
- 옛이야기(`Tale.java`, `dungeons.yml` 의 `tale`): 던전 길에서 세 줄이 들리고, 보스가 체력 35% 에서 하나를 물어 맞는 색의 등불로 가게 한다(`BossMoves.riddle`). 색은 판마다 바뀐다. 심연과 보스 문 앞 재시작은 길을 걷지 않으므로 들어올 때 채팅으로 모두 들려준다. 필드 보스는 묻지 않는다.
- 던전의 목소리(`dungeons.yml` 의 `voice`): 들어올 때 이름과 한마디, 첫 무리의 외침(첫 몬스터가 말한다), 보스 문 앞, 보스의 마지막 말. 화면 가운데 한 줄이라 `이름: 말` 이 `Board.width` 로 205 를 넘지 않게 짧게 쓴다.
- 필드 보스: `dungeons.yml` 의 `field-bosses`, 코드 `FieldBosses.java`. 제단은 `continent.yml` 의 `kind: altar` 이고, 이미 만들어진 월드에도 켤 때 한 번 세운다. 보상은 깎은 체력에 따라 나눈다.
- 보스의 두뇌(`Boss.java`, `BossMoves.java`)는 던전과 필드 보스가 함께 쓰고, 싸우는 자리만 `Arena` 로 갈린다. 패턴의 windup 은 모델 동작(`tools/gen_*.py`)과 맞춰져 있어 한쪽만 고치면 어긋난다.
- 체력, 보상, 간격은 아직 조정 중이다.

## 무기 권능 효과

- 코드 `SkillFx.java`, 도형 `tools/gen_shapes.py`(→ `shapes.yml`). 사용자가 정한 규칙 두 가지: 도형 하나는 한 권능만 쓰고, 쓰는 사람의 눈앞은 가리지 않는다(허리 아래, 머리 위, 등 뒤에 그린다). 고친 뒤 `python tools/check_fx.py` 로 겹침을 확인한다.
- 권능 연계(`config.yml` 의 `power-links`, `Skills.ready`·`finish`, 그림 `SkillFx.link`): 정해진 두 권능을 4초 안에 이어 쓰면 마무리가 하나 더 나간다. 무기마다 하나. 쓸 수 있는 칸은 테두리가 초록이 된다(글자는 띄우지 않는다). 세기는 두 권능 피해의 1/4 쯤이고 `balance.py` 가 확인한다. 연계의 id 는 저장하지 않는다. 숫자는 조정 중이다.
- 후퇴 사격(`retreat_shot`)은 사용자가 마음에 들어 한 것이라 바꾸지 않는다.

## 브랜치

- `draft`: 땅, 직업, 판매, 장터, 순위를 합친 것. 2026-12-27 에 `cb85b3d` 까지 본 코드에 합쳤다.
- `ui-redesign`: 임시 직업을 뺀 것 (창 디자인, 메뉴, 땅)
- `temp-jobs`: `source` 에 예전 임시 직업만 더한 것 (지금은 `draft` 의 `Careers.java` 로 바뀌었다)
- `ui-pack`: `draft` 에 맞는 리소스팩 (이전 커밋은 `ui-redesign` 용). 본 코드는 `main` 의 리소스팩을 쓴다 (`tools/pack.py deploy`).
