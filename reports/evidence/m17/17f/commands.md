# M17/17F — commands

acceptance 와 게이트 실측만 담는다. 출력 전문은 붙이지 않는다 — 감사자는 명령을 다시 돌린다.
**마지막 HEAD 의 게이트 결과 정본은 verifier 와 PR 조치 코멘트다**(evidence 는 자기 마지막 커밋의
post-state 를 담을 수 없다). 아래 표는 그 직전까지다.

아래는 **수정 라운드 4(마무리 일괄)** 의 실측이다. 라운드 이력을 서술하지 않는다.

통로가 받는 것은 **저장소 루트 상대 경로**이고 보내는 바이트는 `HEAD` 의 blob 이다(치환 ref 를 따르지
않는다). 그래서 질의를 고치면 **커밋한 뒤에** 돌린다 — 아래 실행은 전부 그 순서다. 스크립트가 보낸
커밋 이름을 stderr 에 한 줄 찍으므로 **무엇이 나갔는지 실행 기록에 남는다**. 컨테이너의 psql 판은
**16.4** 다(`-c` 의 다중 문장 거동이 판에 달려 있어 적는다).

## 2026-12-01T18:42:50Z — acceptance ①
- cmd: `bash -n tools/census/run-readonly.sh` · `bash -n tools/census/award-method-prefilter-reading.sh`
- exit: 0 · 0

## 2026-12-01T18:43:05Z / 18:43:23Z — 칸 표 질의 두 번
- exit: 0 / 0
- 핵심 결과: 139줄 · 항등식 일곱 OK · 상한 안 공고×차수 29,905 · 상한 뒤 15,168 · 칸 511

## 2026-12-01T18:43:27Z / 18:43:30Z — 창·채움률 질의 두 번
- exit: 0 / 0
- 핵심 결과: 52줄 · 창 이전 25,498 · 운영 수집 4,407 · 상한 뒤 15,168

## 2026-12-01T18:43:31Z / 18:43:32Z — 거르기 사유 대조 두 번 (DB 호출 0)
- exit: 0 / 0

## 2026-12-01T18:43:32Z — acceptance ② 재현 + 음성 대조 둘
- exit: 0 · 0 · 0 (셋 모두 같음)
- **빼는 칸이 「질의 실행 시각」 한 줄로 줄었다** — 운영 창 길이·주 환산이 `bound − 첫 run` 이 되어
  결정적이므로 비교에 들어간다
- 핵심 결과 ⓐ: 그 한 줄을 **빼지 않으면** 두 실행이 다르다 — exit 1(기대값)
- 핵심 결과 ⓑ: 한 칸의 수를 바꿔치운 사본과 비교하면 exit 1(기대값)

## 2026-12-01T18:43Z — 산출물 문서의 수가 명령 출력과 같은지
- exit: 0
- 핵심 결과: 195줄 전부 같다(실행 시각 한 줄만 제외)

## 2026-12-01T18:4xZ — 상한을 읽는 축 전부에 건 뒤의 수 변화
- cmd: 상한을 축에 걸기 전·후의 출력을 실행 시각만 빼고 대조
- 핵심 결과: **수가 한 줄도 바뀌지 않았다**(늘어난 것은 「스냅숏 밖」 주의 줄 넷뿐). 오늘은 「상한 뒤
  관측이 상한 안 공고의 승자를 바꾸지 않는다」가 참이었다는 뜻이고, 이제는 질의가 그것을 구조로 진다

### 상한을 건 축 / 걸 수 없어 「스냅숏 밖」으로 선언한 축
| 축 | 자른 칸 |
|---|---|
| 공고 모집단 | `notice.created_at` |
| 공고 목록 원문의 걷기 | `raw_observation.observed_at` — **승자 규칙이 보는 같은 칸** |
| 개찰 행 존재(ⓕ 독립 계수 포함) | `opening_result.created_at` |
| 갱신 감사 행 | `notice_audit.recorded_at` |
| 요건 헤더·행 | `notice_requirement{,_row}.created_at` |
| 요건 상세 관측 계수 | `raw_observation.inserted_at` |
| 수집 회계(창 시작·run 계수) | `collection_run.started_at` |
| **걸 수 없음 — 스냅숏 밖** | `notice`·`opening_result` 의 **제자리 갱신 값 칸**(금액·하한율·마감·업무구분·상태·`revision`·개찰 1순위). 갱신 시각을 불변 칸으로 적지 않는다(`updated_at` 은 가변) |

## 2026-12-01T20:5xZ — 05:30 승격 뒤 재실행 (KST 05:52 · 승격 창 ±20분 밖)
- cmd: 세 산출 명령을 다시 돌려 문서 생성 구간과 대조(실행 시각 한 줄만 제외)
- exit: 0 · 0 · 0
- 핵심 결과: **생성 구간 195줄이 그대로다**(차이 0).
- **그 비교가 공허하지 않다** — 승격은 실제로 썼다. 승격 전·후를 읽기 전용 진단으로 재면
  상한 **안**에 만들어진 개찰 행의 1순위 축이 **17,411 → 17,982** 로 571 행 늘었고(그 축의 관측
  시각이 상한 뒤인 행 = 571), 상한 전 생성·상한 뒤 갱신된 개찰 행은 3,167 이다. 새로 만들어진
  개찰 행은 0 이다(`created_at ≥ 상한` 인 개찰 행 0).
- **그런데 세는 수는 왜 안 움직였나** — 채워진 571 행의 공고가 **세는 모집단 밖**이다. 상한 안
  개찰 행 가운데 공고도 상한 안인 것의 1순위 수는 **17,364 로 전후 같고**(칸 표의 그 합과 같은 수),
  공고가 상한 뒤이거나 아예 없는 것은 618 이다. 즉 이 승격은 그 바깥만 건드렸다.
- **그래서 「스냅숏 밖」 선언은 반증되지 않고 그대로 선다** — 같은 승격이 상한 안 공고의 개찰 행을
  건드리는 날에는 그 열이 움직인다. 기제를 실측으로 보였고(571 · 3,167) 이번에는 조인이 그것을
  막았다는 것이 측정이다

## 2026-12-02T03:4x~04:0xZ — 치환 ref 와 회귀 둘 (버릴 postgres · `--network none` · 끝에 삭제)
| 꼴 | rc | 출력 | 표 행 |
|---|---|---|---|
| **치환 ref**(커밋 blob → 미커밋 악성 객체) · 출하판 | 0 | 커밋본 | 1 |
| 같은 꼴 · **플래그를 뺀 사본**(음성 대조) | 0 | **악성(777)** | **0 — 실제 삭제** |
| 회귀: 추적 + HEAD 와 다름 | 0 | 커밋본 | 1 |
| 회귀: `GIT_DIR`/`GIT_WORK_TREE` 주입 | 0 | 커밋본 | 1 |
| 통제군: 커밋된 읽기 질의 | 0 | 정상 | 1 |

플래그 없이 `cat-file` 로 읽으면 치환된 객체가 나오고 플래그를 주면 커밋본이 나오는 것을 같은
저장소에서 한 줄로 대조했다. 출하 질의 둘도 새 길에서 rc 0 이고 출력이 **바이트로 같다**(운영 DB).

## 2026-12-01T18:4xZ — 면허 쓰기 경로 네 자리의 계수 (DB 호출 0 · `SRC=$(ls -d */src/main/kotlin)`)
| 자리 | 명령 | 수 |
|---|---|---|
| ⓐ 포트 구현의 생성 | `command grep -rn 'KonepsLicenseLimitDocumentSource(' --include=*.kt $SRC \| command grep -v 'class KonepsLicenseLimitDocumentSource(' \| command grep -c ''` | 0 |
| ⓑ 조회 가치 판정의 호출 | `command grep -rn 'decideQualificationFetch(' --include=*.kt $SRC \| command grep -v 'fun decideQualificationFetch(' \| command grep -c ''` | 0 |
| ⓒ 원문→요건 행 파서 | `command grep -rl 'RequirementRow\.Parsed(' --include=*.kt $SRC` 가 2 파일 · 그 둘 가운데 요건 상세 엔드포인트 토큰을 참조하는 파일 | 2 / **0** |
| ⓓ 요건 표 writer 의 호출 | 타입 참조 지점에서 센다: `for f in $(command grep -rl 'JdbcRequirementStore' --include=*.kt $SRC); do command grep -nE '\.save\(' "$f" \| command grep -vE ':[[:space:]]*(\*\|//)'; done \| command grep -c ''` | 0 |
| ⓓ 양성 대조 | 같은 꼴을 운영자 프로필 저장 타입에 적용한 수 | 1 |

## 2026-12-01T21:34:45Z — acceptance ③ 전건 (강제 · 마지막 산출물 커밋에서)
- cmd: `~/.local/bin/bv-build.sh ./gradlew --no-daemon check --rerun-tasks`
- exit: **0**
- 핵심 결과: `BUILD SUCCESSFUL in 40m 59s` · **424 task 전부 실행**(up-to-date·cache 0)
- 전건 앞 호스트 점검을 별도 호출로 먼저 돌렸다 — 도는 빌드를 `pgrep -a java | command grep -e
  gradle-wrapper.jar -e GradleWorkerMain` 로 세고 **cwd 로 주인을 가렸다**(17J 레인의 빌드가 돌고
  있었다) · available 13,514MB · swap free 5,073MB. **자리 직렬화의 근거는 `bv-build.sh` 의 잠금**이고
  그 래퍼가 자리를 잡는 순간 메모리를 다시 잰다
- 앞선 전건 하나가 더 있다(19:23:45Z · `BUILD SUCCESSFUL in 41m 13s` · 424/424 · exit 0). 그 뒤
  산출물 문서에 산문 한 문단이 붙어 **마지막 산출물 커밋에서 다시** 돌렸다 — 두 판 모두 초록이다

> Python `ml-engine` job 은 돌리지 않았다 — 이 slice 는 `ml-engine/**` 를 한 파일도 만지지 않고,
> 워크플로가 두 job 의 소스가 겹치지 않는다고 스스로 선언한다. 줄인 단위는 게이트가 아니라 **job** 이다.

## 2026-12-01T19:2xZ — 비밀값 스캔 (참조형)
- cmd: `command grep -rniE -f config/quality/leak-patterns.txt <in_scope 경로들> reports/evidence/m17/17f/`
- exit: 1 (신설 경로 — 매치 없음 = 통과)
- 핵심 결과: 산출물 문서 · `tools/census` · evidence 의 매치 0. `capability-map.md` 의 매치 셋은 base
  복원본에서도 같은 수다. 육안 확인 — 접속 문자열·자격값·사업자 축은 산출물에 한 칸도 없다

### 이 손 스캔이 덮는 범위가 Gradle 게이트와 다르다
저장소의 누출 어휘 게이트는 **스캔 뿌리가 `reports/evidence` 하나로 선언**돼 있어
`docs/discovery/**`·`tools/**` 를 훑지 않는다 — 캐시가 아니라 **범위**다. 등재 자리는
`OPEN-LEAKGATE-SCAN-SCOPE` 이고 넓힐 때의 비용 쪽 수도 그 행에 있다.

## 2026-12-01T19:2xZ — clean-tree 게이트 + 양성 대조
- exit: 0
- 핵심 결과: 빈 출력. **양성 대조 1회** — 한 줄을 심으니 ` M` 로 잡혔고 `head -n <원래 줄 수>` 로
  **비파괴 절삭**해 걷은 뒤 다시 빈 출력이고 `git diff` 도 0줄이다

## 2026-12-01T19:0xZ — rollback 임시 clone 실측
- cmd: `rollback.md` 의 복원 명령을 버릴 clone 의 실측 HEAD(`daa89cd5b…`)에서 끝까지 실행
- exit: 0
- 핵심 결과: D 8 · M 1 · in_scope diff 0줄 · 되돌린 트리가 base 트리와 같은 객체 SHA ·
  내 표지 넷 0 · 남의 표지 보존 · `tools/census` 빈 디렉터리

## 알려진 제한

정본은 산출물 문서의 **§6 한계** 절이다(표본 기간 · 6G 이관분 · 상한 뒤는 갈래를 가르지 못한다 ·
정정 미측정과 그 사유 · 낙찰 결과 부재 · 「값이 있다 ≠ 값이 맞다」 · corpus 등재 범위 · 읽기 전용
통로가 주는 것과 주지 않는 것 · **움직이는 것 셋과 움직이지 않는 것**). slice 쪽 제한 하나는 같은
문서 §1 끝 — 운영 DB 질의가 둘이라 **트랜잭션도 둘**이다. 통로 쪽 제한 하나는 경로 거절 술어가
`..` 를 담은 정상 이름도 막는 것이다(보수적으로 틀린 쪽 · 스크립트 주석에 적었다). 저장소 쪽 제한
하나는 위의 누출 어휘 스캔 범위다. 되돌리는 방법은 `rollback.md` 이고 되돌릴 거동은 없다.
