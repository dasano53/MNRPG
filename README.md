# 정현공책RPG

마인크래프트 Paper 26.3 용 RPG 서버입니다. 무기가 곧 직업이고, 스킬·강화·던전·사냥터·상점·의뢰·파티가 들어 있습니다.

이 저장소에는 브랜치가 두 개 있습니다.

| 브랜치 | 내용 |
|---|---|
| `main` | 리소스팩 `pack.zip`. 서버가 접속자에게 자동으로 내려 줍니다. 직접 받을 필요가 없습니다. |
| `source` | 플러그인 코드, 설정, 모델, 도구 (지금 보는 곳) |

## 내 컴퓨터에서 서버 열기 (Windows)

### 준비물

- **Java 25 JDK**: [Adoptium](https://adoptium.net/temurin/releases/?version=25)에서 받습니다. 설치할 때 `JAVA_HOME` 설정을 켜 주세요.
- **Git**: [git-scm.com](https://git-scm.com/download/win)
- **Paper 26.3**: [papermc.io](https://papermc.io/downloads/paper)에서 받습니다. 빌드 277에서 확인했습니다.
- 마인크래프트 Java Edition 26.3 정품 계정
- 남는 메모리 4GB 이상

### 설치

1. 코드를 받습니다.

   ```powershell
   git clone -b source https://github.com/dasano53/MNRPG.git
   ```

2. 받은 폴더에서 `setup.bat`을 실행합니다. 플러그인을 빌드하고, BetterModel과 모델 파일, 서버 설정을 제자리에 넣습니다.
3. 받은 Paper 파일의 이름을 `paper.jar`로 바꿔 `server` 폴더에 넣습니다.
4. `server/run.bat`을 실행합니다. 처음에는 `eula.txt`를 만들고 꺼집니다.
5. [마인크래프트 EULA](https://aka.ms/MinecraftEULA)를 읽고 동의하면 `server/eula.txt`를 `eula=true`로 고친 뒤 `run.bat`을 다시 실행합니다.
6. `Done`이 나오면 서버 창에 아래를 입력합니다. 화이트리스트가 켜져 있어서 추가하지 않으면 접속할 수 없습니다.

   ```
   whitelist add 내닉네임
   op 내닉네임
   ```

7. 게임에서 `localhost`로 접속합니다. 리소스팩은 자동으로 받아집니다.

### 대륙 월드

서버를 처음 켜면 대륙 월드 `jh_land` 가 자동으로 만들어집니다. 성벽 수도 '하늘마루', 항구, 산마을, 광산, 등대섬, 던전 입구, 사냥터까지 함께 지어지므로 따로 입력할 명령은 없습니다. 원래 있던 `world` 는 '야생 월드'로 남고, 수도의 '야생 길잡이 솔'을 누르면 갑니다.

- 지형은 `tools/gen_continent.py` 가 그린 `continent.png`, 장소와 길은 `continent.yml` 에 있습니다. `continent.yml` 을 고치면 스크립트를 다시 돌려야 합니다.
- 이미 만들어진 땅은 바뀌지 않습니다. 새로 만들려면 서버를 끄고 `server/world/dimensions/minecraft/jh_land` 폴더를 지운 뒤 켭니다.
- 대륙의 블록은 관리자만 바꿀 수 있습니다. 광석과 다 자란 작물은 누구나 캘 수 있고 3분 뒤 다시 생깁니다.
- 이전 버전에서 올라온 서버는 `server/plugins/JHRPG/` 의 `town.yml`, `dungeons.yml` 이 자동으로 바뀌지 않습니다. 저장소의 새 파일로 바꿔 주세요.

`/rpg town build` 는 서 있는 자리에 마을을 옮겨 짓는 관리자 명령입니다. 반경 35칸의 지형을 다듬으니 수도에서는 쓰지 마세요.

### 끄기

서버 창에 `stop`을 입력합니다. 창을 그냥 닫으면 마지막 저장 이후의 진행이 사라질 수 있습니다.

## 게임 명령어

| 명령어 | 기능 |
|---|---|
| `/메뉴` | 아래 창들을 한곳에서 열기 |
| `/강화` | 손에 든 무기 강화·승급 |
| `/제작` | 보스 재료로 최종 무기·방어구·장신구 제작 |
| `/스킬` | 스킬 장착 |
| `/상점` | 상점 |
| `/장신구` | 장신구 장착 |
| `/던전` | 던전 목록, 입장, 퇴장 |
| `/의뢰` | 의뢰 게시판 |
| `/도감` | 몬스터 도감 |
| `/직업` | 생활 직업 (채광·낚시·요리) |
| `/요리` | 요리 창 (요리는 화덕인 훈연기를 우클릭) |
| `/파티` | 파티 |
| `/땅` | 평지 월드에서 20x20 땅 사기(모두 16개), 함께할 사람 초대 |
| `/rpg help` | 그 밖의 명령어 |

## 개발

| 폴더 | 내용 |
|---|---|
| `core/` | 마인크래프트와 무관한 계산 (강화 확률, 능력치 등)과 테스트 |
| `plugin/` | Paper 플러그인. 기본 설정은 `plugin/src/main/resources/` |
| `packs/rpg/` | 우리 리소스팩 원본 |
| `models/` | BetterModel 모델 (스킬 이펙트, 보스) |
| `assets/fx/` | 도트 이펙트 원본 시트 |
| `tools/` | 모델·그림 생성, 리소스팩 합치기 |

- **코드를 고쳤을 때**: 서버를 끄고 `gradlew deploy`를 실행한 뒤 다시 켭니다. 켜진 동안에는 jar가 잠겨 있어 복사되지 않습니다.
- **기본 설정을 고쳤을 때**: `server/plugins/JHRPG/`에 이미 있는 yml은 덮어쓰지 않습니다. 그 파일도 같이 고치거나 지우고 다시 켜 주세요.
- **리소스팩을 고쳤을 때**: `python tools/pack.py build`로 합치고 검사합니다. 배포(`deploy`)는 `main`에 바로 올라가므로 관리자가 합니다.
- **모델을 추가하거나 뺐을 때**: BetterModel이 모델 전체를 기준으로 번호를 매겨서, 하나만 달라도 다른 모델까지 엉뚱하게 보입니다. 리소스팩도 다시 배포해야 합니다. `server/plugins/BetterModel/config.yml`의 `player-armor`는 `false`로 둡니다 (켜 두면 서버를 켤 때 드물게 번호가 바뀝니다).
- **비밀값**: 토큰은 `.env`에만 둡니다. 절대 커밋하지 마세요.
