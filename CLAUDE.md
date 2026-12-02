# Claude 구현 지침

이 저장소에서 애플리케이션 코드는 Claude 가 구현한다. Codex 는 되돌리기 어려운 경로와 계약 파일에 한정된
독립 심판이다. 이 문서는 **현행 규율만** 담는다 — 규율이 생긴 사유와 실측 이력은
`docs/harness/change-history.md`(2026-09-16 에 이 문서에서 분리, append-only)에 있고, 각 규율의 정본은
「대상」 열이 가리키는 스킬·에이전트 파일(`.claude/skills/*`, `.claude/agents/*`)이다. 예외는 없다 — 요약이
정본이던 ※ 다섯은 2026-11-11 에 스킬로 옮겼다(하네스 절 끝).

## 운영자 지시 (2026-09-04, 2026-09-11 갱신) — 아래 모든 절보다 우선

- **Codex 심판의 코드 범위는 되돌리기 어려운 경로로 한정한다(2026-09-11).** 인증·인가, 암호화·비밀값 취급, DB
  마이그레이션, 데이터 파기처럼 사고가 나면 복구가 없거나 비싼 slice 는 운영자가 범위·비용을 승인하면 Codex
  심판에 올린다. **`contracts/**` 의 proto·승인 태그 정책 변경(계약 파일)도 같은 절차**다(전역 규약 §4 ②,
  첫 적용 PR #5). 그 밖의 코드 slice 는 Codex 로 보내지 않고 Claude 측 `verifier`(저작 레인과 다른 패스)가
  본다 — milestone 계약의 「Codex approve + 사용자 승인」은 그런 slice 에서 **「verifier ready-for-review +
  사용자 승인」** 으로 읽는다. Codex 는 유료 외부 호출이므로 운영자가 명시 요청하고 범위·비용을 승인할 때만
  탄다(「리뷰해줘」는 승인이 아니라 레인 선택). **대상은 둘** — 위의 되돌리기 어려운 경로·계약 파일 slice 와
  **기획 문서(스팩·로드맵)의 계획 검토**(전역 규약 §4 ②). 그 밖의 코드 slice 는 대상이 아니다. 전역 규약
  `~/.claude/review-lane.md` — **그 파일은 2026-11-11 이 호스트에 없다.** 이 절이 인용하는 「전역 규약 §1·§2·§4」의
  내용은 이 절의 문장과 스킬 정본(`v2-slice-pipeline` Phase 4)이 대신 든다.
- **리뷰 판정은 PR 에 남긴다**(전역 규약 §2). PR 을 만드는 변경이면 머지 전에 판정을 PR 코멘트로 남긴다 —
  지적이 0건이어도 남긴다. **세션 안에만 있는 리뷰는 남에게는 없는 리뷰다.** 게이트(`privacy-gate`·
  `contract-keeper`·`migration-reviewer`)를 돌렸으면 그 판정도 같은 자리에 붙이고, 수정한 뒤에는 **조치
  코멘트를 새로** 단다(기존 코멘트를 덮어쓰지 않는다). 코드 slice 는 `code-reviewer`(호출 시 `model: sonnet`
  명시, 저자와 다른 패스)를 verifier 와 병렬로 띄운다.
- **목표·마일스톤·로드맵·스팩(명세·ADR·discovery·slice 계약)은 세션 모델(Opus 5 [1m] 또는 Fable 5.1 [1m])
  하나가 단독으로 쓴다.** 다단계 기획 파이프라인(spec-writer·deep-reasoner·legacy-scout 팬아웃)과 Codex
  검토를 붙이지 않는다. 세션 모델이 저장소를 직접 읽고 문서를 직접 쓴다.

## 시작 전 필수 읽기

1. `README.md`
2. `v2-지침서.md`
3. `agent-workflow.md`
4. `data-extract.md` (fixture/corpus 작업 시 단일 기준 문서)
5. 현재 `milestone-N.md`
6. 관련 `docs/adr/`와 `docs/discovery/`

## 구현 규칙

- 사용자 승인을 받은 마일스톤/slice 하나만 작업한다.
- 작업 전 base SHA, in/out scope, acceptance command 를 `reports/evidence/` 에 기록한다.
- `bid-vector` symlink 의 기존 프로젝트는 read-only 참고 자료다. 사용자의 별도 지시 없이 수정하지 않는다.
- 기존 Python 구조·API·DB schema·출력을 1:1 로 복제하지 않는다.
- 기대 동작은 승인된 도메인 명세와 authoritative fixture 에서 가져온다.
- 테스트를 먼저 만들고 최소 구현 후 전체 acceptance command 를 실행한다.
- 실제 DB/API/LLM/Telegram/email, push/merge/deploy 는 사용자 승인 없이 실행하지 않는다.
- Codex review 파일을 수정하거나 자신의 구현을 승인하지 않는다.

## 리뷰 요청 조건

- 구현 diff 가 커밋되어 base/head 가 고정됨
- 관련 test/lint/type/architecture/contract 명령 통과
- 변경된 fixture 와 정책 version 의 근거 기록
- 알려진 제한과 rollback 또는 비활성화 방법 기록

Codex 가 `request_changes` 를 반환하면 같은 scope 에서 Claude 가 수정하고 다시 검증한다. 두 번의 수정 라운드
뒤에도 blocker 가 남으면 자동 반복하지 말고 사용자에게 보고한다.

## 하네스: V2 slice pipeline

**목표:** 모든 마일스톤/slice 작업을 `조사 → 구현 → 검증 → (Codex 독립 리뷰) → 사용자 보고` 파이프라인으로
실행하고, 레인 간 격리(구현자/검증자/심판)를 보장한다.

**트리거:** 마일스톤/slice 작업(조사, 명세·ADR·fixture 작성, 구현, 검증, 리뷰, 수정 라운드, 부분 재실행)
요청 시 `v2-slice-pipeline` 스킬을 사용하라. 지침서에 대한 단순 질문은 직접 응답 가능.

### 현행 규율 요약 (정본은 스킬·에이전트 파일 — 여기는 색인이다)

**레인과 모델**
- 구현 레인(`kotlin-implementer`·`ml-implementer`)은 sonnet, 판정·검증·설계 레인(`verifier`·`codex-reviewer`·
  `deep-reasoner`)은 opus. 모델은 에이전트 frontmatter 가 단일 출처.
- 저작과 검토는 다른 패스. 구현 레인은 자기 결과를 승인하지 않고, verifier 는 구현 대화를 받지 않는다.
- 진행 중 slice 의 브랜치는 종결(verifier ready-for-review + 사용자 승인) 뒤에만 병합한다. 병합 전 대조는 버릴
  clone/worktree 에서.
- 구현 레인의 완료 보고와 팀장 지시가 엇갈리면 HEAD 가 움직인다 — 검증 전 **레인 동결 + 판정 대상 SHA 고정**.

**계약(Phase 1)과 설계 검토(Phase 2.5)**
- scope.md 는 base SHA·in/out scope·acceptance·rollback·**상시 「하네스 레인 변경」 절**을 갖는다. slice 의 커밋
  집합은 range 가 아니라 **in_scope 경로의 변경**이다.
- acceptance 는 **CI 워크플로 job 의 명령 그대로**(`.github/workflows/ci.yml`). 부분 게이트는 안 돌린 것과
  같다; 줄일 수 있는 단위는 job(Kotlin `check` / Python `ml-engine`)뿐이다.
- 게이트·계약형 slice 는 구현 전 설계 검토 — (0) 위협 모델 경계 문장 → (1) 열거인가 구성인가 → (2) 우회 ≥5 →
  **(2b) 값 획득 축**(새 public 표면 전수, 「경계로 처리」 행도 실측, `object` 커널 주입 자리, 수정 라운드마다
  갱신) → (3) 과잉·미달.
- **게이트 술어는 문자열이 아니라 구조로 닫는다** — 텍스트 grep·주석 문자열 술어는 스타일 하나로 열린다.
  import 계약·AST·컴파일처럼 우회하려면 게이트 자체를 바꿔야 하는 층에 건다.
- 값 한 줄 slice 도 「그 값이 wire 에 닿는가」·「그 값이 만드는 거동 변화」를 test 로 잠근다.
- 수정 라운드가 만드는 새 파일은 **in_scope 와 대조**해 계약을 갱신한다(반복 사각).

**커밋·스테이징(공유 working tree)**
- `git add <in_scope 경로> && git commit -m … -- <같은 경로들>` — `-A`·`-a`·`.` 금지, 경로는 개별 인자.
  하네스 레인은 편집 즉시 커밋. 혼입이 생기면 이력을 되쓰지 않고 evidence 에 사실로 선언.
- rollback 목록은 자기를 담은 커밋을 가리킬 수 없다 — 공유 파일을 만지는 문서 커밋과 목록 갱신 커밋을 나눈다.

**검증(Phase 4)**
- slice 끝에 한 번. 차단 문턱은 산출물 blocker/high 만(`not-ready`); 장부층·low 는 등재 후 승인 전 일괄.
  **예외**: 게이트 술어를 바꾸는 커밋은 severity 무관 표적 재검증.
- 재작업 상한 5회(not-ready + request_changes 합산) — 도달하면 「한 라운드 더」가 아니라 진단을 붙여 보고.
- verifier 의 최고 가치는 우회 고안·변이 실측이다. 표적은 구현 보고의 알려진 제한을 승인 문서 문면과 대조해
  만든다.
- Codex 라운드는 설계 검토·Phase 4 통과 뒤 의미 있는 단위로만. 장부층-only 재리뷰는 자동 라운드 없이 미승인
  정지·보고(종결 조건은 milestone 계약이 정본).

**evidence(`evidence-pack`)**
- 출력 전문 금지(핵심 결과 한 줄), 라운드 이력 절 금지, 자기 검사 하네스 금지, 크기 게이트(evidence ≤ 산출물).
- **낡는 좌표 금지** — 이 slice 가 편집하는 파일에 `file:line` 을 쓰지 않는다(인용문·절 제목·결정 ID 로).
  게이트 baseline·allowlist 키도 좌표를 쓰지 않는다. 역방향 파급(`grep -rn '<stem>:[0-9]'`)도 본다.
- **비밀값 스캔 어휘를 evidence 에 축어로 적지 않는다** — 참조형 `grep -rniE -f config/quality/leak-patterns.txt`.
  evidence 편집 커밋마다 그 HEAD 에서 Kotlin `check` 재실측하되, **마지막 HEAD 의 결과 정본은 verifier 와
  PR 조치 코멘트**다(evidence 에 넣으려는 시도가 커밋을 또 낳는다).
- clean-tree 게이트: `git status --porcelain -- <in_scope 개별 인자>` 빈 출력 + 양성 대조 1회(비파괴 절삭,
  `checkout --` 금지).

**rollback**
- range revert 가 아니라 in_scope 경로 한정 `git restore --source=<base> --staged --worktree --`. 목록은
  `git diff --name-status <base>..HEAD` 기계 산출, 라운드마다 재산출.
- 공유 파일은 **머지 전이면 병합된 main 커밋 SHA(고정, 움직이는 `origin/main` 금지)에서 복원**(전제: 그 SHA 에 이 slice 없음 — 첫 산출물 커밋 미포함 단언 · 머지 뒤 되돌림은 PR revert —
  같은 복원이 머지 순간 아무것도 안 지우며 exit 0, 2026-10-09). 커밋 해시 hunk 격리(`git diff <sha>~1..<sha> -- <파일>
  | git apply -R`)는 끝까지 실행해 완료가 실측될 때만 — 병합 커밋의 충돌 해소 줄은 `--no-merges` 목록 밖이고 `--3way`
  도 자동 해소에 실패한다. 완료는 종료 코드가 아니라 **「내 표지 0 · 남의 표지 보존」 계수**로. 같은 slice 의 자기 이력은 착수 커밋 기준 단일 역적용 + 하네스 절
  재등재. 확인은 「내 줄 사라짐」과 「남의 줄 남음」 둘 다.
- 임시 clone 에서 ①~⑥ 실측: 명령 exit · D/M 수 · diff 빈 것 · ④ compile · ⑤ test · **⑥ 게이트**(초록이 아니면
  보완 경로까지 실행). 갈음은 「HEAD 초록」이 아니라 **트리 동일성**으로만.
- 실측은 **그 slice 의 마지막 산출물 커밋**에서 돌고 `실측 HEAD: <sha>` 를 rollback.md 에 적는다. 앞 라운드
  실측을 옮기지 않는다. verifier 가 대조하는 것은 **「실측 HEAD == 판정 SHA」가 아니다**(2026-09-19 정정 —
  evidence 커밋은 언제나 뒤에 오므로 둘은 영원히 다르다). **그 사이에 되돌림 대상이 움직였는가**를 본다:
  `git diff --name-only <실측 HEAD>..<판정 SHA> -- <rollback.md 가 되돌리는 경로들>` 이 빈 출력이면 유효하고,
  한 줄이라도 나오면 미검증이다. 예외는 하나뿐이다. 나온 경로가 전부 **원천에 없는 신설 파일**일 때다
  (2026-11-11). rollback.md 에는 그 전칭식만 적고, 열거와 원천 부재 확인은 verifier 가 한다. main 병합이
  마지막 산출물 커밋 뒤에 오면 실측 자리는 그 병합 커밋이다. 이 위반은 §4 술어가 잡지 못하므로
  `git rev-list --merges <실측 HEAD>..<판정 SHA>` 가 빈 출력인지도 본다. 복원 원천을 바꾸면 **셋째 단언**을 잰다 — 복원 대상 blob 이 착수 base 와 새 원천에서 같은가이고,
  다르면 새 원천 기준으로 다시 센다. 이 확인은 **CI 텍스트 게이트로 대체되지 않는다**(2026-09-18 측정: 실제 PR
  32건 재생 FAIL 23·진짜 결함 0·오탐 1).

**Codex 레인(`codex-review-gate`)**
- 저장소 밖 clean worktree, `model_reasoning_effort=high`, 호출마다 `--disable memories`(config 의 `features.memories` 는 건드리지 않는다), 바이너리 핀(0.162.1 · WSL nvm 경로, 2026-10-14 갱신 · 호출마다 MCP·plugin·샌드박스 네트워크 비활성 — override 무따옴표 키 + `mcp list --json` 확인,
  라운드 도중 변경 금지), hooks 는 실행 실측, 종말 verdict 확인(방출 계수 = 앵커 ∩ 형태), 오프라인 Gradle 은
  RO 캐시 + `--no-daemon`(sandbox 소켓 금지로 시동 불가 — 정적 리뷰 + 사전 스모크 산출물).

**CI**
- 상시 붉은 게이트도, 안 돌린 게이트도 아무것도 막지 못한다. 러너에 도구가 없으면 로컬 초록은 의미가 없다
  (`buf` 설치·`fetch-depth: 0`). collection 선택에 따라 답이 달라지는 게이트는 서브프로세스 격리로.

**그 밖의 계열(색인 생략 — 정본과 이력만)**: 재활용 우선·두 갈래 전략(v2-지침서, ml-implementer) · Kotlin 코딩 규율
(v2-지침서 §5, kotlin-implementer) · OPEN 에스컬레이션·M0 문서 slice N/A 규칙(v2-slice-pipeline Phase 6, evidence-pack)
· codex strict 스키마·`immutable=1` preflight·누출 판독 규칙·preflight 형제 JSON·`.gradle-home/`·사전 스모크
(codex-review-gate) · CI 액션 major 정책(`.github/workflows/ci.yml` 주석).

※ **2026-11-11 이관** — 그동안 이 요약이 정본이던 다섯은 이제 스킬이 정본이다.
- 「레인 동결 + 판정 대상 SHA 고정」 → `v2-slice-pipeline` Phase 4. 근거 사건 M5/5F-1 · PR #24 는 이력 행으로 세웠다.
- 「code-reviewer(sonnet) ∥ verifier」 → `v2-slice-pipeline` Phase 4.
- 「수정 라운드 새 파일 ↔ in_scope」 → `v2-slice-pipeline` Phase 3.
- 「collection 선택 게이트는 서브프로세스 격리」 → `v2-slice-pipeline` Phase 3.
- 「rollback 갈음은 트리 동일성으로만」 → `evidence-pack` rollback 절.

## Code Quality & Anti-Slop Rules (Kotlin & Python / G2B Bid Prediction)

### 1. Open-Source & Ecosystem First (바퀴의 재발명 금지)
새로운 유틸리티, 파서, 재시도(Retry) 로직, 통계/날짜 계산 함수를 직접 구현하기 전에 반드시 `build.gradle.kts` (`pom.xml`) 및 `pyproject.toml` (`requirements.txt`)에 설치된 오픈소스 라이브러리를 우선 사용하세요.

#### Kotlin (Backend / API / Batch)
- **HTTP & 공공데이터 API 연동**: 커스텀 `HttpURLConnection` 래퍼 금지. `Ktor Client`, `Spring WebClient`, 또는 `Retrofit` + `OkHttp`의 내장 인터셉터/타임아웃 기능을 사용하세요.
- **재시도 & 장애 복구**: `while` 루프와 `Thread.sleep`으로 재시도 로직을 짜지 말고 `Resilience4j` 또는 Spring Retry를 사용하세요.
- **직렬화 & 매핑**: 수동 JSON 파싱이나 보일러플레이트 DTO 변환기 대신 `kotlinx.serialization`, `Jackson` 데이터클래스 바인딩, `MapStruct`를 사용하세요.
- **날짜/금액 계산**: 입찰 마감일·공고일 연산은 `java.time` (`LocalDateTime`, `Duration`)을, 투찰 금액·예가·사정율 계산은 부동소수점(`Double`) 오차 방지를 위해 `BigDecimal`과 표준 반올림(`RoundingMode`)을 사용하세요.

#### Python (Data Pipeline / ML / Bid Price Prediction)
- **재시도 & HTTP 요청**: API 호출 재시도 루프를 직접 짜지 말고 `tenacity`와 `httpx` (또는 `requests` + `urllib3.util.Retry`)를 사용하세요.
- **데이터 검증 & 스키마**: 딕셔너리 `.get()` 체이닝과 수동 타입 체크 대신 `Pydantic v2` 모델을 사용해 공공데이터 응답 및 피처 스키마를 검증하세요.
- **데이터 전처리 & 통계**: 순수 Python `for` 루프로 사정율 분포, 기초금액 구간별 통계, 이동평균을 구현하지 말고 `pandas`, `polars`, `numpy`, `scipy.stats` 벡터 연산을 사용하세요.
- **ML 파이프라인**: 전처리·스케일링·모델 학습·하이퍼파라미터 튜닝은 `scikit-learn` (`Pipeline`, `ColumnTransformer`), `LightGBM`, `XGBoost`, `Optuna` 등 표준 인터페이스를 그대로 사용하고 불필요한 커스텀 트레이너 래퍼 클래스를 만들지 마세요.

### 2. Structural Simplification & Dead Code Removal
- **단일 호출 래퍼 제거**: 한 곳에서만 호출되는 서비스/유틸리티 래퍼 함수는 호출부로 인라인(Inline) 통합하세요.
- **과잉 방어 코드 금지**: Kotlin의 Non-null 타입(`T`)이나 Python의 `Pydantic` 검증을 통과한 데이터에 중복 `null`/`None` 체크를 추가하지 마세요.
- **데드 코드 즉시 삭제**: 실험 후 남긴 미사용 피처 생성 함수, 주석 처리된 옛날 모델 코드, 미사용 import는 즉시 삭제하세요.

### 3. Comment Hygiene (주석 최소화)
- 코드 동작을 그대로 읽는 서술형 주석(예: `# 데이터프레임 병합`, `// 공고 목록 조회`)과 장식용 구분선(`# === Utils ===`)을 금지합니다.
- **도메인 예외만 주석 허용**: 나라장터(G2B) 특유의 입찰 규칙(예: 복수예가 산출 방식, 낙찰하한율 적용 기준, 제한경쟁/적격심사 예외 조건 등)처럼 코드만으로는 의도를 알 수 없는 도메인 비즈니스 로직에만 간결하게 주석을 남기세요.

### 4. Cleanup Execution Workflow (Kimi / Agent 실행 지침)
- 정리 작업 시 새로운 기능이나 피처를 추가하지 말고 **삭제, 인라인화, 표준 라이브러리 교체**에만 집중하세요.
- 리팩토링 대상 파일을 읽을 때 항상 의존성 명세(`build.gradle.kts`, `pyproject.toml`)를 먼저 확인해 이미 선언된 라이브러리를 활용하세요.
- 수정 후 반드시 빌드 및 테스트 명령어(`./gradlew test`, `pytest`, `ruff check`, `ktlintCheck` 등)를 실행해 계산 로직(특히 투찰가·사정율 산출 정확도)이 깨지지 않았는지 검증하세요.
