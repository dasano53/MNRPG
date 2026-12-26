# 정현공책RPG 저장소 안내 (Claude 용)

설치와 실행, 게임 명령어는 `README.md` 를 본다.

## 임시 기능

아래 기능은 **시안이며 확정된 설계가 아니다.** 다른 기능의 기준으로 삼거나, 이 위에 새 시스템을 쌓거나, 확정된 것처럼 설명하지 않는다. 고치거나 정식으로 바꾸거나 지우기 전에 사용자에게 먼저 묻는다.

- **임시 생활 직업** (광부·농부·도부·어부 → 대장장이·요리사): `docs/temp-jobs.md`
  - 코드 `TempJobs.java`, 설정 `temp-jobs.yml`. 다른 파일에서 부르는 곳은 `tempJobs` 로 찾는다.
  - 기존 직업 `Jobs.java` (채광·낚시·요리·대장장이) 는 임시가 아니다.
- **개인 땅** (`/땅`, 평지 월드 `jh_farm`): 동작하지만 틀만 잡아 둔 상태다. 크기, 개수, 가격, 권한은 바뀔 수 있다.
  - 코드 `Lands.java`, `LandGrid.java`, 설정 `config.yml` 의 `land`. 두 사람이 실제로 접속해 초대하는 것은 아직 시험하지 않았다.

## 브랜치

- `draft`: 땅과 임시 직업을 합친 것. 틀만 잡아 둔 상태이며 `source` 에 아직 합치지 않았다.
- `ui-redesign`: 임시 직업을 뺀 것 (창 디자인, 메뉴, 땅)
- `temp-jobs`: `source` 에 임시 직업만 더한 것
- `ui-pack`: `draft` 와 `ui-redesign` 에 맞는 리소스팩. 주소는 `server/server.properties.example` 에 있다.
