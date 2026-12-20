# M6/6G 실수집 runbook — KONEPS 개찰 데이터 수집 → 스냅숏 → 백테스트 (초안 2026-10-01)

> 정본 계약: `reports/evidence/m6/6g/scope.md`(A-1~A-5, D-6G-1~82) · `reports/evidence/m6/6g2d/scope.md`(실행 상태 형식 v2, D-6G2d-55 실수집 시작 조건).
> 이 문서는 **절차**만 담는다. 값의 근거는 위 계약이고, 실행 결과는 `reports/evidence/m6/6g/commands.md` 「실 KONEPS 호출」 절에 **건수·비율만** 적는다(원문·키 없음).

## 0. 시작 조건 (전부 참이어야 1 로 간다)

| 조건 | 상태(2026-10-01) | 근거 |
|---|---|---|
| 6G 머지 + 6G-2d 머지 | ✓ PR #50 · #51 | 6G D-6G-77 |
| A-3 재호출 상한 | ✓ N=3 확정(단위 = 마지막 정착 뒤 일시 실패 결말 수, 끊긴 라운드 `INTERRUPTED` 하나, 관문 거부 미계수 · 창 = 디렉터리 생애) | 운영자 2026-10-01 |
| `OPEN-6G2D-MAX-PAGES-FINAL` | ✓ 유지(**50 × rows-per-page** 초과 참가 축은 확정 제외, 계수 공시 — 기본 999 에서 49,950. 쪽 수 상한 50 은 무변경이고 뜻만 행 수로 넓어졌다) | 운영자 2026-10-01 · 6G-2f D-6G2f-4 |
| `OPEN-6G-REVIEW-FOLLOWUPS` ★ 셋 | ✓ 6G-2e 가 셋을 닫는다(2026-10-02) — 찢어진 조각만 남은 꼬리 라운드는 의도 줄로 되살아나 재호출 상한에 하나로 셈(D-6G2e-3) · `incompleteAValues` 는 A 축 행 자체가 가름(D-6G2e-4) · 자리 대조가 복구보다 앞서고 기동 첫 걸음 전부가 잠금 가드 안(D-6G2e-5). **이 slice 가 머지된 뒤** 참이다 | 6G-2d D-6G2d-53 · 6G-2e |
| 운영계정 서비스 키 | ✓ **개발에서 쓰는 키와 같다**(사용자 2026-10-02) — legacy `../bid-vector/.env` 의 **원문형** 변수 `KONEPS_OPENAPI_SERVICE_KEY`(인코딩형 `KONEPS_OPENAPI_ENCODED_SERVICE_KEY` 는 쓰지 않는다, 6F-8 실측: 이중 인코딩 → `resultCode 30`). 값은 어디에도 적지 않는다 | 사용자 2026-10-02 · 6F-8 checklist 6항 |
| 개찰 갈래의 수집 범위 상한이 A-1 의 최대 16주 창을 받는가 | ✓ 6G-2e 가 갈래별 정책으로 나눴다(2026-10-02) — 개찰 갈래 **120일**(`OPENING_COLLECTION_RANGE_POLICY`, A-1 승인), 공고 목록 갈래는 31일 그대로(6F-8 D-6F8-3). 창을 쪼개 돌리는 길은 여전히 없다(확정 표본이 from/to 를 고정한다 — D-6G2e-2). **이 slice 가 머지된 뒤** 참이다 | PR #52 `/code-review` 2026-10-01 · 6G-2e D-6G2e-1 |
| 백테스트 CLI | ✓ 있음 — `python -m ml_engine.app.backtest_cli`(2-4). `OPEN-6G-BACKTEST-CLI` 닫힘. 스냅숏 **여럿**을 받는다(M16/16F-1) | 6G-2e D-6G2e-6 · M16/16F-1 D-1 |
| DEC-03 지자체 판별 | ✓ 현행 유지(판정 불가 계수 + 민감도 두 판) | 운영자 2026-09-30 |

## 1. 호스트·DB 준비 (키 없이 할 수 있는 것)

1. **호스트 점검을 별도 호출 셋으로**: `pgrep -af 'GradleWrapperMain|GradleWorkerMain|GradleDaemon|pytest'` · `free -m`(available ≥ 6 GB **그리고** Swap free ≥ 2 GB) · `ps -eo pid,rss,args --sort=-rss | head`. 수집 JVM 은 가볍지만 같은 호스트의 다른 세션(easy-doc · kis_paper · legacy `bid-vector` compose)과 겹친다.
2. **개발 DB**: 컨테이너 `bid-vector-v2-dev`(postgres:16.4, `127.0.0.1:55432`, user/db `bidvector`). 멈춰 있으면 `docker start bid-vector-v2-dev` 뒤 `pg_isready`. flyway 는 V17 까지 적용돼 있어야 한다(`SELECT version FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 1` → `17`). **legacy compose(`bid_vector_db` 5432)와 포트가 다르다 — 55432 를 쓴다.**
3. **저장소 밖 디렉터리**(자동 생성되지 않는다, 둘 다 **WSL 내부 ext4** — DrvFs/9p 는 디렉터리 fsync 가 실패해 경고가 난다):
   - 실행 상태: `~/.local/bid-vector-run-state/m6-6g/`(공고 목록 갈래와 개찰 갈래가 **같은 디렉터리**를 쓴다 — 상한 회계가 하나다)
   - 스냅숏: `~/.local/bid-vector-snapshots/` · 판정: `~/.local/bid-vector-verdicts/` · **로그: `~/.local/bid-vector-logs/m6-6g/`** — 실행 상태 디렉터리 **안**에는 아무것도 더 두지 않는다(로그·메모 포함): 무결성 검사가 장부 밖 파일을 보면 「장부가 모르는 파일이 있다」로 기동을 거부한다(2026-10-02 실측 — 첫 기동은 빈 디렉터리라 통과했고 둘째부터 거부)
4. **jar**: `./gradlew --no-daemon :app:bootJar` → `app/build/libs/app.jar`. 빌드 SHA 를 적는다(`git rev-parse --short HEAD`, `bidvector.release.sha` 에도 넣는다 — 갈래마다 다른 키가 아니라 **한 키**다, M9/OPS-10). 아래 명령 블록의 `<jar SHA>` 는 **손으로 돌릴 때의 리터럴 예시**다 — 세션 cron 으로 거는 실행기는 그 값을 같은 명령으로 **계산해** 넘기므로, jar 를 바꾸면 인자를 고치지 않아도 원장의 값이 바뀐다.
5. **키**: 별도 파일을 만들지 않는다 — 6F-8 과 같이 legacy `../bid-vector/.env` 의 **원문형** `KONEPS_OPENAPI_SERVICE_KEY` 를 **서브셸에서 읽어 그 프로세스 환경에만** 넘긴다(명령 문자열·argv·history·transcript 어디에도 값이 나타나지 않는 형태 — 치환 전 식만 기록에 남는다). 형태 확인은 `grep -c` 같은 계수만. `ServiceKey` 가 스스로 URL 인코딩하므로 인코딩형을 넣으면 이중 인코딩이다.

## 2. 실행 — 세 갈래, 순서 고정

모든 실행은 `SPRING_MAIN_WEB_APPLICATION_TYPE=none`(HTTP 표면 없음) + `mode=once`. 종료 코드: `0` COMPLETE · `2` INCOMPLETE(상한·쿼터·일시 실패로 멈춤, 다음 실행이 이어 돈다) · `3` ALREADY_RUNNING(같은 디렉터리를 다른 프로세스가 쥠 — 기다리면 풀린다, 호출 0) · `4` UNLOCKABLE(6G-2c — 자물쇠를 **걸 수 없다**: 잠금을 지원하지 않는 파일 시스템이거나 자물쇠 파일을 열 수 없다. 기다려도 풀리지 않는다 — 실행 상태 디렉터리 경로·권한을 고친 뒤 재기동, 호출 0). 기동 실패 출력에 `RUN_STATE_FORMAT_MISSING|MISMATCHED|LEGACY_LINE` 이 보이면 **실행 상태 디렉터리가 옛 형식**이다 — 고치지 말고 보고(실수집 전에는 그런 디렉터리가 없어야 한다).

공통 인자(값은 A-1 승인 그대로; 비밀 아님):
```
--bidvector.persistence.jdbc-url=jdbc:postgresql://127.0.0.1:55432/bidvector
--bidvector.persistence.username=bidvector
--bidvector.koneps.base-url=...(기본값, 생략 가능)
--bidvector.evaluation.candidate-cap=10   # 평가 endpoint 속성이 모드와 무관하게 필수 — 수집 모드에서는 쓰이지 않는 부팅 요건(6F-8 과 같은 값; 2026-10-02 첫 기동이 이 누락으로 거부됨)
--bidvector.release.sha=<jar SHA>         # M9/OPS-10 — **기본값이 없다.** 조립이 조건 없어 모드와 무관하게 요구되고, 주지 않으면 세 갈래가 모두 바인딩에서 거부된다. 값은 §1 4단계가 정한다
```
**릴리스 식별자는 이 블록 한 자리에만 적는다**(M9/OPS-10). 갈래마다 따로 적으면 한 호스트가 두 값을 적을 수 있고, 새 갈래를 들일 때 그 줄을 빠뜨린 채 돌린다 — 이 runbook 의 §2-3 이 실제로 그랬다(갈래 둘에만 적혀 있었다). 갈래별 블록의 `<공통 인자>` 가 이 줄을 함께 가져간다.

DB 자격(`BIDVECTOR_PERSISTENCE_CREDENTIAL`)과 운영자 토큰(`OPERATOR_CREDENTIAL_VALUE` — `BidVectorApplication` 이 모드와 무관하게 **항상** 바인딩하므로 세 갈래 모두 필수)도 키와 같은 방식으로 환경에만.

### 2-1. 공고 목록 갈래 (표본틀) — 1회
```
( BIDVECTOR_KONEPS_SERVICEKEY="$(sed -n 's/^KONEPS_OPENAPI_SERVICE_KEY=//p' ../bid-vector/.env | tr -d '\r"')" \
  SPRING_MAIN_WEB_APPLICATION_TYPE=none \
  java -jar app/build/libs/app.jar \
    --bidvector.collection.mode=once \
    --bidvector.collection.from=<업무별 하한율 변경일 중 가장 이른 날> --bidvector.collection.to=<어제> \
    --bidvector.collection.categories=construction,service \
    --bidvector.collection.calls-per-day=20000 --bidvector.collection.calls-total=80000 \
    --bidvector.collection.run-state-dir=$HOME/.local/bid-vector-run-state/m6-6g \
    <공통 인자> )
```
- 기간(A-1): 국가 공사 2026-01-30 · 용역 2026-05 이후 ~ 현재, 최대 16주. **공고 목록 갈래는 한 실행이 31일 이하**여야 한다(`SPAN_TOO_LONG`) — 31일 창을 **순서대로 여러 번** 돌린다(멱등, 같은 실행 상태 디렉터리 — 이 갈래는 표본을 고정하지 않는다).
- 끝나면 적을 것: exit · 슬롯·절단·멈춤 · 페이지 · 수신 · 정규화 · 중복 · 탈락 · `notice` 행 수 · 호출 수(원장 HTTP 줄 수 == 예산 소비).

### 2-2. 개찰 갈래 (표본 확정 + 상세 축 넷) — 매일, 상한까지
```
( ... 같은 환경 ... java -jar app/build/libs/app.jar \
    --bidvector.opening-collection.mode=once \
    --bidvector.opening-collection.from=<2-1 과 같음> --bidvector.opening-collection.to=<같음> \
    --bidvector.opening-collection.categories=construction,service \
    --bidvector.opening-collection.sampling-seed=<착수 때 정한 고정 문자열, evidence 에 기록> \
    --bidvector.opening-collection.sample-size=24000 \
    --bidvector.opening-collection.calls-per-day=20000 --bidvector.opening-collection.calls-total=80000 \
    --bidvector.opening-collection.run-state-dir=$HOME/.local/bid-vector-run-state/m6-6g \
    <공통 인자> )
```
- **페이지 크기는 기본 999** 다(`bidvector.koneps.opening.rows-per-page`, D-6G2f-1) — 인자를 주지 않으면 그 값이고, 다섯 축(개찰 목록·개찰완료·예비가격 상세·기초금액·산식 A)이 그 값 하나를 쓴다. 999 수용은 **operation 별로** 실측해야 한다(두 축은 다른 서비스다) — 일곱의 결과 표와 미실측 하나는 §7 0항에 있고, 그 표가 채워지기 전에는 배포하지 않는다. 1..999 밖의 값은 기동 거부이고, 되돌림은 `--bidvector.koneps.opening.rows-per-page=100` 인자 하나다(재빌드 없이).
- **상세 전 제도 거르기는 기본 꺼짐이다**(`bidvector.opening-collection.detail-prefilter`, M16/16A1).
  켜면 확정 표본의 공고 가운데 **낙찰방법명이 사전 등록 규칙 표의 넷**(소액수의 · 중소기업자간 · 선박 ·
  적격심사 아님)에 걸리는 것의 상세 축을 **부르지 않고** 사유별로 센다 — 6G 표본 실측으로 상세가 필요한
  공고가 24,000 → 4,412(**5.44 배**)다. 표본·표본틀은 바뀌지 않는다.
  **켜기 전 전제**: 그 주의 **공고 목록이 먼저 적재돼 있어야** 한다(방법명은 공고 목록 원문의 칸이다).
  없으면 그 공고는 「행 없음」이라 거르지 않는다 — 안전하지만 아끼는 것도 0 이다.
  **확인은 끝 줄에서** 한다 — `prefilter=ENABLED|DISABLED` · `prefilteredNotices=` · `prefilteredAxes=`
  · `prefilterReasons=<네 사유:수>`. 꺼진 실행도 그 토큰을 싣고 값이 0 이다(「꺼져서 0」과 「켜졌는데 0」을
  그 줄에서 가른다).
  **되돌림은 인자 하나**다(빼거나 `=false`) — 원장에 결말 줄을 남기지 않으므로 **끈 다음 실행이 걸렀던
  공고를 다시 부른다**. 재빌드가 필요 없다.
  **운영에서 켜는 자리는 이 인자가 아니라 래퍼의 플래그다**(M16/16A1b) — `tools/prod-opening-collection.sh`
  의 `--detail-prefilter` 가 이 키를 켜고, 그 플래그가 **선행 공고 목록 단계**(위 「켜기 전 전제」를 그
  래퍼가 스스로 채우는 걸음)와 **여러 주 순회**를 함께 켠다. 운영 절차·값·끄는 법의 정본은
  `docs/runbook/m7-7f-production.md` §15 이고, 이 문서는 **키의 뜻**만 든다.
  **새 방법명이 관측될 때 corpus 를 갱신하는 절차**도 그 §15.10 이다 — 거르기의 거동 등식은
  `config/quality/award-method-corpus.tsv` 의 이름 목록 위에서만 서고 그 목록은 스스로 자라지 않는다.
- `bidvector.release.sha` 는 공통 인자 블록에서 리터럴로 보이지만 **실행기는 계산값을 넘긴다**(§1 4단계) — 원장의 그 칸이 안 바뀌면 새 jar 가 실행되지 않은 것이다.
- **이 갈래의 from/to 는 120일까지**다(D-6G2e-1, A-1 승인 2026-10-02 — 개찰 갈래 전용 정책이고 공고 목록 갈래의 31일과 다른 값이다). 넘으면 기동 거부(`SPAN_TOO_LONG`)이고, 그 상한은 설정 실수를 실 호출 전에 잡는 자리다. **창을 쪼개 돌리지 않는다** — 확정 표본이 from/to·업무를 고정하므로 조각난 창은 「표본틀 범위가 지금 설정과 다르다」로 거부된다(D-6G2e-2). A-1 기간을 **한 창으로** 준다.
- 첫 실행이 표본을 **뽑고 확정**한다(`sample-list.tsv` · `sample-scope.json`, 장부 해시). 이후 실행은 같은 seed 라도 다시 뽑지 않는다 — 확정된 목록이 정본.
- **표본틀 걷기는 매 기동 다시 돈다**(`OPEN-6G2D-FRAME-REWALK`). 비용은 행 수가 아니라 **슬롯 수**가 정한다 — 슬롯 = 공고일 × 업무이고 슬롯마다 최소 1 호출이다. A-1 창(공고일 113일) × 업무 둘이면 **하한 226**이고, 페이지 999 에서는 슬롯당 1 쪽으로 끝나므로 기대는 **약 240**이다(쪽 100 에서는 행이 100 을 넘는 슬롯마다 쪽이 늘어 더 크다). 행 수를 쪽 크기로 나눈 수(65,064 ÷ 999)는 이 축의 비용이 아니다.
- 하루 상한(20,000)에 닿으면 exit 2 로 멈춘다. **KST 자정**이 지나면 다시 돌린다(일 상한은 KST 날짜 단위). **캠페인 길이를 묶는 것은 승인 상한이 아니라 포털 한도다** — 키 × operation × 일 1,000 이고 개찰완료가 먼저 닫히므로, 페이지 999 에서 하루 약 950 공고이고 표본 24,000 이면 **약 25일**이다(승인 총 상한 80,000 은 그보다 앞서 소진되지 않는다 — 그 값은 호출 수 상한이고 묶는 축이 아니다).
- 쿼터 응답(`resultCode 22` · HTTP 429)은 실행 전체를 멈춘다(exit 2). 다음 날 재실행.
- **1일차 권고**: 첫 실행은 `calls-per-day=200` 정도로 짧게 돌려 로그·원장·DB 를 눈으로 확인한 뒤(키 흔적 0 · `raw_observation` 증가 · `attempts.jsonl` 의 PENDING/HTTP/AXIS 줄 형태), 같은 디렉터리로 상한을 20,000 으로 올려 이어 돈다(상한은 실행 인자이고 원장이 소비를 세므로 올려도 회계는 이어진다).

### 2-3. 스냅숏 추출 — 수집이 멈춰 있을 때(잠금을 못 잡으면 거부)
```
( ... DB 자격 + 운영자 토큰(키는 불필요) ... java -jar app/build/libs/app.jar \
    --bidvector.snapshot-extract.mode=once \
    --bidvector.snapshot-extract.from=<첫 수집 실행일> --bidvector.snapshot-extract.to=<오늘> \
    --bidvector.snapshot-extract.snapshot-id=m6-6g-<YYYYMMDD> \
    --bidvector.snapshot-extract.output-dir=$HOME/.local/bid-vector-snapshots/m6-6g-<YYYYMMDD> \
    --bidvector.snapshot-extract.run-state-dir=$HOME/.local/bid-vector-run-state/m6-6g \
    <공통 인자> )
```
- `from/to` 는 **관측 창**(`observed_at`, 공고일 창이 아니다 — 둘을 같게 두면 manifest 가 거짓을 말한다)이고 `to` 가 정책 기준일도 정한다 — 실제 수집이 돈 날짜 범위를 넣는다. `output-dir` 은 **스냅숏마다 다른 디렉터리**(러너가 `rows.jsonl` 등을 그 디렉터리에 바로 쓰므로 같은 디렉터리를 재사용하면 앞 스냅숏을 덮어쓴다; `snapshot-id` 는 manifest 안에만 들어간다).
- 산출: `rows.jsonl` · `manifest.json`(`schema_version=snapshot-v5` · `row_count` · `sample_size` · `sampled_without_detail` · `sampled_without_notice` · `incomplete_axis` · 기간·해시 칸; 네 항 항등식 `표본 = 행 + sampled_without_detail + sampled_without_notice + incomplete_axis`) · `sample-list.tsv`. `unusable_raw_rows` · `fractional_amounts` · `incomplete_a_values` 는 manifest 가 아니라 **러너 로그 마지막 줄 `snapshot-extract finished …`** 에만 있다(A-2) — 그 줄의 계수 열둘을 **나오는 순서 그대로** 적는다 — `rows sampleSize sampledWithoutDetail skippedWithoutNotice incompleteAxis unusableRawRows blankNoticeNumber malformedRound unknownEndpoint fractionalAmounts incompleteAValues outsideSample`(6G-2c 가 더한 원인 셋은 `unusableRawRows` **바로 뒤**에 서고 합이 그 값과 같다; 뒤따르는 `bytes` 는 계수가 아니다). 토큰 이름·순서의 정본은 러너 코드 `SnapshotExtractionRunner` 의 마지막 줄이다.
- 수집 **도중**에도 돌릴 수 있지만(원장을 먼저 읽어 진행 중 걷기는 미완으로 떨어진다) 잠금을 쥔 프로세스가 있으면 `ALREADY_RUNNING` 으로 거부된다 — 수집 실행 사이에 돌린다.

### 2-4. 백테스트 — Python, 저장소 밖 입력·출력

`ml_engine.app.backtest_cli` 가 진입점이다(6G-2e D-6G2e-6 — 앞 판의 heredoc 스크립트를
대신한다; `run_backtest_job(*, snapshot_uris, backtest_policy_path, inference_policy_path)
-> JobCompleted | JobFailed`, 예외 없이 결과 타입). 정책 둘(판정 정책
`strategy-backtest-v2.yaml` · 분포 엔진 정책 `inference-v1.yaml`)은 **출하 파일 그대로**이고
CLI 로 완화할 수 없다 — 임계를 받는 인자가 없다.
```
cd ml-engine && uv run python -m ml_engine.app.backtest_cli \
    --snapshot-uri $HOME/.local/bid-vector-snapshots/m6-6g-<YYYYMMDD> \
    --backtest-policy policy/strategy-backtest-v2.yaml \
    --inference-policy policy/inference-v1.yaml \
    --output-dir $HOME/.local/bid-vector-verdicts/m6-6g-<YYYYMMDD>
```
스냅숏이 여럿이면 **`--snapshot-uri` 를 그 수만큼 반복**한다(M16/16F-1 D-1 — 주 캠페인은
주마다 한 디렉터리이고 한 주 치로는 창 최소 수가 서지 않는다). 나머지 인자는 그대로다.
```
cd ml-engine && uv run python -m ml_engine.app.backtest_cli \
    --snapshot-uri $HOME/.local/bid-vector-snapshots/m16-2026-W41 \
    --snapshot-uri $HOME/.local/bid-vector-snapshots/m16-2026-W42 \
    --backtest-policy policy/strategy-backtest-v2.yaml \
    --inference-policy policy/inference-v1.yaml \
    --output-dir $HOME/.local/bid-vector-verdicts/m16-<YYYYMMDD>
```
- `--snapshot-uri` 는 `file://` URI 또는 **맨 경로**다 — 맨 경로는 절대 `file://` URI 로
  바뀌고 그 변환이 출력에 남는다(상대 경로는 부른 자리의 cwd 로 풀리므로, 어느 디렉터리를
  읽었는지 출력에 남아야 판정과 스냅숏을 사후에 맞출 수 있다). `file://` 이 아닌 scheme 은
  CLI 가 거부하고, `file://<host>/…` 는 판독기가 거부한다. **값마다 같은 검사를 지난다.**
- **준 차례는 판정에 닿지 않는다** — 합치는 자리가 스냅숏 id 로 차례를 정하므로, 같은
  스냅숏들을 다른 차례로 주면 `verdict.json` 의 바이트가 같다.
- **확정 표본 목록의 키가 스냅숏 사이에 하나라도 겹치면 거절한다** — 판정을 내지 않는다.
  같은 디렉터리를 두 번 주는 것과 사본을 함께 주는 것이 이 하나의 술어에 걸린다(행의
  겹침은 그 부분집합이라 함께 막힌다). 어느 주를 넣을지는 채점이 모른다 — 모집단과의
  대조는 추출 래퍼의 목록과 판정 보고의 일이다(16F-2 · 16F-3).
- **스냅숏 id 가 같은 둘도 거절한다** — 표본이 서로소여도 받지 않는다. 닻은 id 로 읽히므로
  (판정 보고가 닻 목록과 추출 래퍼의 목록을 id 로 견준다) 같은 id 가 둘 실리면 그 대조가
  모호해진다. 사유는 `SNAPSHOT_ID_DUPLICATE` 다. 같은 디렉터리를 두 번 준 입력은 id 도
  같지만 **겹침이 먼저** 선다.
- `--output-dir` 은 **어느 스냅숏 디렉터리 안도 아니어야** 한다(안이면 거부 — 스냅숏은 불변 입력이고
  그 sha256 이 evidence 의 닻이다). 없으면 만든다. 산출은 그 디렉터리의 `verdict.json`
  하나이고 마지막 줄이 `verdict <경로> sha256 <hex> bytes <수>` 다 — 그 sha256·바이트 수를
  evidence 에 적는다.
- 종료 코드: `0` 성공 · `1` 실패(사유 문면이 stderr 로 나온다 — 판정은 쓰이지 않는다).
- `verdict.json` 한 파일이 **세 판**(주·민감도 a·b)을 하나의 canonical 바이트열로 담는다. 요약 한 장은 `reports/evidence/m6/6g/verdict.md`(공고 식별자 없이 집계만 — 제외 사유 계수 · 세 판의 부호 · 필요 표본 수 · `MAX_PAGES` 확정 수 · 코드 SHA · 스냅숏 닻 목록 · 정책 version·checksum).
- **판정 JSON 의 형식 version 은 `strategy-backtest-verdict-v2`** 다(M16/16F-1 D-7). v1 과 다른 자리는 하나 — 판마다의 `snapshot` 블록이 `snapshot_id`·`rows_sha256`·`sample_list_sha256` 낱개 키 셋 대신 **`snapshots` 목록**을 싣고, 항목이 스냅숏마다 `snapshot_id`·`row_count`·`rows_sha256`·`sample_list_sha256` 넷이다. 그 목록의 차례는 스냅숏 id 순이고, **멈춘 판도 같은 목록을 싣는다**. 합친 사실(표본 크기·결측 셋·업무·기간)은 키 이름도 값의 뜻도 v1 그대로이고 **합친 값**이다.
- 합친 행 수가 표본 결정식을 넘으면 지금처럼 **판정 대신 멈춘다**(호출 예산 초과 `SAMPLING_BUDGET_EXCEEDED` · 최소 미달 `SAMPLE_SIZE_BELOW_MINIMUM`). **앞의 식이 재는 것은 이번 실행의 호출이 아니다** — 주 캠페인의 호출은 주마다 각자의 상한 안에서 이미 끝났고, 이 식은 「한 캠페인의 예산으로 모을 수 있었던 표본의 크기」라는 옛 뜻을 들고 있을 뿐이다(F-3). 그래서 이 멈춤을 조달청 호출 승인으로 풀지 않는다. 식과 값은 사전 등록의 중단 조건이라 바꾸지 않는다 — 올리는 것은 사전 등록의 개정이다(16F 계약 F-3). 업무 범위가 다른 스냅숏을 섞으면 최소 문턱이 **합집합의 업무 수**로 올라간다.
- `JobFailed` 사유: `SNAPSHOT_UNREADABLE`(먼저 URI 가 `file://` 절대 경로인지, 디렉터리에 세 파일이 있는지 본다) · `SNAPSHOT_REJECTED`(판독 거부 — 추출 쪽 결함, 6G-2d 가 닫은 부류) · `SNAPSHOT_SAMPLE_OVERLAP`(위의 표본 키 겹침) · `SNAPSHOT_ID_DUPLICATE`(위의 id 중복) · `*_POLICY_REJECTED` · `PRIMARY_HYPOTHESIS_COUNT_MISMATCH`. 앞의 둘은 문면이 `snapshot[<차례>]` 로 **어느 인자인지**를 말한다(차례는 0 부터 — 경로를 싣지 않는다). 설정 오류가 아니면 고치지 말고 보고.

## 3. 일일 보고 (수집 시작 때 일정을 세운다 — 사용자 지시 2026-09-30)

매일 한 번(KST 자정 뒤 실행이 끝났을 때):
- 그날 호출 수 / 일 상한 20,000 · 누적 / 총 상한 80,000 (원장 HTTP 줄 수로)
- 끝난 표본 공고 수(네 축 정착) · 축별 실패·미완·`INTERRUPTED`·`FinalFailure(MAX_PAGES)` 계수(원장 AXIS 줄에서; manifest 의 `incomplete_axis` 는 추출 때)
- 쿼터·예상 밖 응답(`resultCode` 분포) · 종료 코드
- 다음 실행 예정 시각
값은 `attempts.jsonl` 과 `state.json` 에서 **계수만** 뽑는다(공고 키는 해시, 키·원문 없음).

## 4. 멈춤 조건과 되돌림

- 멈춘다: 기동 실패에 형식 토큰 · 키 흔적(64자 16진 패턴)이 로그에 1건이라도 · `StructureFailure` 가 한 축이 아니라 전반 · 일 상한 밖 호출(원장 HTTP 줄 수 > 20,000/일) · `incomplete_axis` 가 표본의 큰 몫(판정 전 운영자 보고).
- 되돌림: 수집 데이터는 개발 DB(`raw_observation` append-only, `notice`)에만 있다 — 폐기는 `docker rm -f -v bid-vector-v2-dev`(볼륨 포함, 운영 데이터 아님). 실행 상태 디렉터리를 지우면 **상한 회계가 0 에서 다시 선다** — 운영자 승인 없이는 지우지 않는다(6G-2d 가 닫은 사고 부류).

## 5. 알려진 제한 (판정문에도 실린다)

- 재호출 상한 N=3 은 디렉터리 생애 누적이라 서로 다른 날의 일시 실패 셋이 같은 축을 확정 제외한다(계수 공시). 관문 거부(`REFUSED:*` — 쿼터·예산·자기 억제)와 호출 단위 전송 재시도(`FAILED:HTTP_429` 등)는 이 계수에 들지 않는다(D-6G2d-16).
- `MAX_PAGES` 확정: 참가 **50 × rows-per-page** 초과 축은 `incomplete_axis`(기본 999 에서 49,950). 쪽 수 상한은 폭주 방지 문턱이지 데이터 정확성 문턱이 아니다 — 페이지 크기를 올리면 같은 50 쪽이 더 많은 행을 덮는다(D-6G2f-4).
- 쿼터는 **키 × operation × 일 1,000 건**이다(day1·day2 실측: 개찰완료 `HTTP 429` · `X-RateLimit-Limit: 1000` · `returnReasonCode 22`). 업무 공통 **단일 operation 은 둘**이다 — 개찰완료와 입찰가격산식 A. 업무별로 갈리는 축(목록·예비가격 상세·기초금액)은 공사·용역이 각자 1,000 을 쓰지만 이 둘은 한 통이라 **각각 1,000/일에 닿을 수 있다**. 개찰완료가 먼저 닫히고(페이지 100 에서 하루 약 470 공고, **페이지 999 뒤 하루 약 950 공고** — 공고당 1 호출로 정착하므로), 산식 A 는 공고당 1 행이라 쪽 크기로 줄지 않는다: 다만 **공사 공고만** 부르므로 하루 소비가 정착 공고 수보다 낮다. 한도 자체는 운영계정 승인(100,000/일)으로만 움직인다.
- append 마다 fsync 셋(약 7 ms) — 80,000 호출이면 수십 분(`OPEN-6G2D-FSYNC-BATCHING`).
- **재조회 창은 0 이다(운영자 결정 2026-10-22, M6/G1-C03 D-G1C03-2 — 새 jar 부터).** 조회 가치 술어가 출하
  경로에서 판정하지만 **재조회로 건너뛰는 일은 없다**: 미완 축은 다음 기동이 **바로** 이어 걷는다(D-6G-58 의
  보증 그대로). 앞 값 48h 는 legacy 이식의 「측정 전 잠정」(`policy-values.md` P-5)이었고, 그대로 세우면
  **쪽 중간에 끊긴 축이 다음 기동에 재개되지 않는다** — 끊길 확률은 쪽 수(= 참가자 수)에 비례하므로 결손이
  **참가자 많은 공고에 몰린다**. 그래서 0 이다.
  **값을 올리기 전에 선행 설계가 필요하다**: 「끊긴 걷기는 창을 열지 않는다」를 **쓰기 시점 어휘**로 가르는
  변경(원장 형식)이 먼저다. 지금 코드로 값만 올리면 그 상관이 되살아난다. 배선 자체에는 이미 창을 **열지
  않는** 줄 둘이 들어 있다 — 관문 거부(`REFUSED:*`)와 **끊긴 라운드를 닫는 줄**(`FAILED:INTERRUPTED` —
  이번 실행이 닫았든, 앞 실행이 닫고 그 축에 닿기 전에 멈췄든)이다(둘 다 그 축에 대한 관측이 아니다,
  D-6G2d-16 과 같은 근거). 남는 것은 **쪽 중간 전송 실패 같은 일시 실패**이고 그것을 가르는 것이 위 선행 설계다. **6G 실수집은 옛 jar 로 계속 돈다** — jar 를 바꾸는
  날 이 항목을 다시 읽는다.
- 러너 마침 줄(`opening-collection finished …`)에 **건너뜀 둘이 줄 끝에** 섰다(M6/G1-C03) —
  `skippedAgeGate` · `skippedRecheckGate`. 회계 열은 하나(`backoff_skipped`)라 거기서는 속도 보호의 허가
  거부와 사유가 섞이고, 사유를 가르는 자리가 이 줄이다. **끝에 더했으므로** 그 줄에서 `frame=` 이후를
  통째로 잘라 요약에 붙이는 쪽(일일 보고)은 깨지지 않고 요약만 길어진다. `skippedAgeGate` 는 **지금은
  언제나 0** 이다(이 갈래가 개찰 일시를 싣지 못한다 — 별 slice 소관) — 0 이 아닌 값을 보면 그 자리가 바뀐 것이다.
- 「정착했으나 0 행」·빈 번호·소수 금액·반쪽 A 는 기존 사유로 떨어지고 계수로 공시(`OPEN-6G2D-EMPTY-AXIS-REASON`).
- **KONEPS 쿼터는 operation 별이다(2026-10-02 실측, 10-03 진단으로 보강 — 위 셋째 항목이 정본).** 개찰완료 조회(`getOpengResultListInfoOpengCompt`)는 이 키로 하루 1,000 건에서 HTTP 429 가 오고, 실행기는 호출 하나의 전송 재시도(`maxAttempts 4`) 뒤 `REFUSED:QUOTA_EXHAUSTED` 로 멈춘다(exit 2, `truncation=QuotaExhausted`; 이 거부는 축 재호출 상한 N=3 에 세지 않는다 — D-6G2d-16). 하루 처리량은 쪽 999 뒤 약 950 공고(day3~day5 실측 971·976·950) — 일 상한 20,000 보다 이 쿼터가 먼저 닫는다. **운영자 결정 2026-10-03 이 10-02 의 「증량 신청」을 대체했다**: 운영계정·증량 신청은 M7 뒤, 그때까지 1,000/operation 안에서 자정 뒤 재실행을 이어 간다(표본·상한 회계·디렉터리 불변).
- `OPEN-6G-RELEASE-SHA-LABEL`(릴리스 라벨 = main HEAD, jar 내용 SHA 아님 — §2-2 의 「그 칸이 안 바뀌면 새 jar 가 아니다」는 라벨 변화만으로는 jar 변화를 뜻하지 않는다; 프로브 생략 판단은 `*/src/main/**` diff 로) · `OPEN-6G-MODE-FAIL-FAST`(`mode` 가 알려진 값 밖이면 조용히 미기동·exit 0) · `OPEN-6G-EVALUATION-PROPERTIES-BINDING`(수집 모드가 `candidate-cap` 더미 값을 요구) — PR #56 리뷰, `reports/evidence/m6/6g/commands.md` 참조.

## 6. 검증 기록

2026-10-01 runner 대조(읽기 전용, main `30c6659e`): 2-1~2-3 의 `mode=once` 조건(`@ConditionalOnProperty` 셋) · 속성 이름 kebab 바인딩(`callsPerDay`→`calls-per-day` 등) · `SPRING_MAIN_WEB_APPLICATION_TYPE=none`(6F-8 checklist) · `BIDVECTOR_KONEPS_SERVICEKEY`→`bidvector.koneps.serviceKey` · 러너 마지막 줄의 계수 아홉 — **당시** 코드(main `30c6659e`)와 일치, 6G-2c 뒤로는 열둘이고 §2 산출 줄이 정본(단 토큰은 `snapshot-extract finished` 이고 초판이 `snapshot finished` 로 적은 것은 PR #52 리뷰가 잡았다). 2-4 는 CLI 부재를 그 대조가 잡아 스크립트로 바꿨다. PR #52 `/code-review`(2026-10-01)가 추가로 잡은 것: 범위 상한 31일(차단) · `file://` URI · 스냅숏별 출력 디렉터리 · 운영자 토큰 상시 필수 · manifest 키 이름 · 관측 창 뜻 · 판정 출력 위치 — 전부 반영.

## 7. 배포 — 개찰 축 페이지 크기 999 교체 (6G-2f, 머지 뒤 자정 사전 확인을 거쳐 1회)

수집 캠페인 중, **실행이 없는 창**에서 jar 를 바꾸는 절차다. 페이지 크기 인자를 새로 주지 않으므로
(기본 999) 교체는 새 jar 를 놓는 것이고, `bidvector.release.sha` 는 실행기가 계산해 넘기므로 새 값이 간다.

**되돌림이 싸다는 것은 「아직 거부를 만나지 않은 실행」에만 참이다.** 게이트웨이가 `numOfRows=999` 를
거부하면 그 응답은 미지 코드가 아니라 **분류된 코드**로 온다 — `10`·`11` 은 `INPUT_ERROR`, `12`·`20`·
`30`~`32` 는 `NOT_RETRYABLE` 이고(`KONEPS_OPERATIONAL_RESULT_CODE_CATEGORIES`), 그 둘은 원장에
`FinalFailure` 로 적힌다(`CollectionAttemptLedger` 의 결말 분류). `FinalFailure` 는 **영구 정착**이라
재시도도 다음 기동의 재걷기도 없고, `--…rows-per-page=100` 으로 되돌려도 **이미 정착한 축은 복구되지
않는다**. 그래서 0항의 사전 확인과 2항의 노출 상한이 절차의 본체다.

0. **operation 별 `numOfRows=999` 수용을 실 호출로 확인한다 — 배포 전제다.** 배선은 그 값을 다섯 축
   전부에 싣고 두 축은 다른 서비스(`ad/BidPublicInfoService`)다. operation 하나의 실측을 나머지로
   일반화하지 않는다(원장 밖 `curl` 각 1건, 키는 환경에만 두고 공고 식별자는 적지 않는다).

   | operation | `totalCount` → `items` | 응답 크기 | 경과 total / TTFB | 실측일 |
   |---|---|---|---|---|
   | 개찰결과 목록 공사 | 1,522 → 999 | — | 미기록 | 2026-10-02 |
   | 개찰결과 목록 용역 | 962 → 962 | 701 KB | 2.80 s / 2.46 s | 2026-10-03 |
   | 예비가격 상세 공사 | 10,892 → 999 | 742 KB | 1.83 s / 1.65 s | 2026-10-03 |
   | 예비가격 상세 용역 | 6,135 → 999 | — | 미기록 | 2026-10-03 |
   | 기초금액 공사 | 901 → 901 | — | 미기록 | 2026-10-03 |
   | 기초금액 용역 | 544 → 544 | — | 미기록 | 2026-10-03 |
   | 입찰가격산식 A | 785 → 785 | — | 미기록 | 2026-10-03 |
   | **개찰완료** | **미실측**(10-03 쿼터 0) | — | **기록 칸** | **10-04 KST 자정 뒤 1건** |

   일곱은 전부 `resultCode 00` 이다. **go/no-go 문턱: total < 5 s**(요청 시한 10 s). 999 행이 사람이
   기다릴 만한 시간에 오는지가 이 칸의 뜻이고, 문턱을 넘으면 쪽 크기를 올리지 않는다 — 시한을 넘긴
   호출은 `Timeout` 으로 분류돼 재시도를 먹는다. 개찰완료 사전 확인 때 그 행의 크기·경과도 적는다.
   같은 창을 `numOfRows=100` 과 `999` 로 각각 받아 **앞 100 항목의 바이트가 같고 키 집합이 같다**
   (키 19 · 빈 값 0) — 쪽 크기가 항목의 모양을 바꾸지 않는다. 「최대 메시지 4000 bytes」
   (`OPEN-3B2-PAGE-SIZE-VS-MESSAGE-CAP`) 제약은 **실제로 걸리지 않았다**(999 행 742 KB 정상 수신).

1. 수집 실행이 돌지 않는 창(`pgrep -af 'java -jar .*app.jar'` 빈 출력)에서, 호스트 3단 점검을 **별도 호출**로 본 뒤 `main` 체크아웃에서 `./gradlew --no-daemon :app:bootJar`.
2. **첫 기동은 노출을 묶는다** — `--bidvector.opening-collection.calls-per-day=200` 으로 띄우고, 멈춘 뒤 원장의 AXIS 결말에 `INPUT_ERROR` 와 `NOT_RETRYABLE` 이 **0** 임을 확인한다(`grep -c` 로 계수만). 하나라도 있으면 즉시 멈추고 `--bidvector.koneps.opening.rows-per-page=100` 으로만 이어 돈다 — 그 축들은 이미 영구 정착이라 보고 대상이다.
3. 0 을 확인한 뒤 같은 디렉터리로 전량(`calls-per-day=20000`) 재기동한다. 페이지 크기 인자는 주지 않는다(기본 999). **`bidvector.release.sha` 는 인자 무변경이 아니다**: 실행기가 `git rev-parse --short HEAD` 로 계산해 넘기므로 새 jar 와 함께 새 값이 원장에 간다(그 값이 안 바뀌면 교체가 반영되지 않은 것이다). 재실행을 거는 자리는 OS crontab 이 아니라 **세션 cron(00:41, 7일 만료)** 이므로 만료 뒤에는 손으로 다시 걸어야 한다.
4. 첫 전량 실행 뒤 evidence 표에 셋을 적는다 — **개찰완료 HTTP 줄 수 ≈ 정착 공고 수**(「공고당 1 호출」의 실측) · **산식 A 의 HTTP 줄 수**(그 축도 업무 공통 단일 operation 이라 각각 1,000/일에 닿을 수 있다) · **표본틀 걷기 호출 수 ≈ 240**(슬롯 = 공고일 × 업무, 슬롯당 1 쪽 — §2-2).
5. 되돌림은 `--bidvector.koneps.opening.rows-per-page=100` 인자 하나다(재빌드 없이). 확정된 표본은 쪽 크기와 무관하므로 이 되돌림이 `sample-list.tsv` 를 건드리지 않는다. 다만 위 문단대로 **이미 `FinalFailure` 로 정착한 축은 이 인자로 복구되지 않는다**. **그 인자를 쓴 날과 값을 evidence 에 적는다** — 원장·판정문이 쪽 크기를 싣지 않아 한 디렉터리에 두 확정 제외 문턱이 섞일 수 있다(`OPEN-6G2F-MAX-PAGES-PROVENANCE`).

## 8. 입찰공고정보서비스 `02` 전환 사전 확인 (M9/portal-02 D-4 — 운영 반영 전 1회, 사용자 확인 뒤)

조달청이 입찰공고정보서비스의 BASE URL 과 오퍼레이션명 뒤에 `02` 를 붙였다(data.go.kr 공지
2026-11-03 NOTICE_0000000005128). **옛 URL 은 공지일로부터 90일**(≈2027-02-01)만 산다. 출하
기본값은 이미 `02` 판이고(문면은 `KonepsEndpointDefaultsTest` 가 잠근다) **낙찰정보서비스
(`as/ScsbidInfoService`)는 공지 대상이 아니라 불변**이다 — 그쪽에 `02` 를 붙이면 그 절반이 404 다.

**공지가 적지 않은 것**: 응답 필드가 바뀌었는지. 그래서 아래 다섯 호출이 이 절차의 본체다 —
`02` 가 200 을 내는지와 **우리가 읽는 키가 그대로 있는지**는 실 호출 없이는 모른다.

1. 호스트 3단 점검(§1-1)을 별도 호출로, 그리고 수집 실행이 돌지 않는 창(`pgrep -af 'java -jar .*app.jar'`
   빈 출력)을 확인한다.
2. **오퍼레이션 다섯을 `numOfRows=1` 로 각 1회**(총 5 호출, 원장 밖 `curl`, 키는 환경에만 두고 공고
   식별자는 적지 않는다). 다섯은 공고 목록 공사·용역 · 기초금액 공사·용역 · 입찰가격산식 A — 즉
   출하 기본 표가 입찰공고정보서비스 축으로 선언한 경로 전부다.
3. **판독 기준(둘 다 참이어야 go)**:
   - 봉투: `response.header.resultCode` == `00`.
   - 필드 계약: 그 축의 `FieldContractRow` 가 선언한 raw 키가 응답 항목에 **전부 있다**. 없어진 키
     수와 새로 생긴 키 수를 **계수로** evidence 에 적는다(원문·공고 식별자 없이).
4. 한 축이라도 봉투가 `00` 이 아니거나 읽는 키가 사라졌으면 **반영하지 않고 보고**한다.

   되돌림은 재빌드 없이 설정이고 **인자 목록의 정본은 `app/src/test/resources/rollback/koneps-portal-02-rollback-args.txt`** 이다(`#`
   줄을 뺀 14 줄에 `--` 를 붙여 넘긴다). 그 파일을 쓰는 이유: `operations` 두 축은 값 객체의 Map 이라
   **행 전수**를 줘야 하고(한 칸만 주면 나머지 칸이 null 이 되어 **프로세스가 뜨지 않는다**), 그래서
   낙찰정보서비스 경로 둘도 같은 값으로 다시 적는다. 그 목록으로 두 배선이 실제로 뜨는지는
   `KonepsRollbackArgumentsTest` 가 잰다 — **이 절과 그 test 가 한 파일을 읽으므로** 목록이 틀리면
   CI 가 먼저 붉다. 옛 URL 이 90일(≈2027-02-01) 안에 살아 있는 동안만 참인 되돌림이다.
5. 개편이 **별도 오퍼레이션으로 분리한 넷**(공동도급의무지역·가산지역·부대공종·첨부파일)은 이 절차가
   부르지 않는다(D-2) — 그 필드를 읽는 production 자리가 0 이다. 첨부 축이 열릴 때 쓸 자리는
   `OPEN-3C-ATTACHMENT-FIELD-CONTRACT` 행이 가리킨다.
