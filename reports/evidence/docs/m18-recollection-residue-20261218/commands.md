# commands — 문서의 수는 둘째 운영 실행(리뷰 r1 뒤의 질의)의 출력이다

| 명령 | exit | 핵심 |
| --- | --- | --- |
| `bash tools/census/run-readonly.sh tools/census/recollection-residue-census.sql`(운영 · 2026-12-18 16:12:28 KST) | 0 | 통로가 `2c02e6278` 의 그 파일을 고정했다 · 자세 ok · 읽히지 않는 표 0 · 출력 27 줄 |
| `./gradlew --no-daemon check`(빌드 래퍼로 감싸 돌렸다 · 트리 `a1aa70550`) | 0 | BUILD SUCCESSFUL(19 분 41 초) |

문서의 수는 그 출력의 줄 그대로다 — `R5.cancel_open` 9 · `…_top` 9 · `…_facts_observed` 0 · `…_row_from_latest_walk` 5 ·
마감 축 7/2 · `R5.pop_unreadable` 0 · `R5.candidates_without_unmasked_raw` 0 · `R7.effective_candidates` 7,308 ·
`R7.facts_observed` 7,210 · `R7.facts_unobserved` 98(마감 축 65/24/9) · `R7.filled.*` 다섯 줄 · `R7.division.*` 두 줄 ·
`R7.notice_rows_observed` 45,251/113,151.
첫 실행(15:12:37 · `e5b040d0a` 의 질의 · exit 0)은 리뷰 r1 앞의 판이고 **그 판의 한 축은 틀렸다** — 「재수집 뒤」를
데이터에서 뽑은 시각으로 쟀는데 그 시각은 행이 다시 갱신되면 뒤로 밀려 조용히 덜 센다. 취소공고 9 · 관측되지 않은
옛 행 98 은 두 실행이 같다. 문서는 첫 실행의 수를 쓰지 않는다. 둘째 실행 뒤로 질의에서 바뀐 것은 머리말 주석 한
문장뿐이다(리뷰 r2 — 공백을 걷는 폭의 서술).
알려진 제한: 리뷰 r1 뒤의 트리에서는 로컬 전건을 다시 돌리지 않았다(바뀐 것은 조사 질의 · 문서 둘 · 이 evidence 다) —
그 head 의 정본은 PR 의 CI 다. 게시 일시는 재지 않았다. 출력 원문은 저장소 밖 작업 디렉터리에 있다(세션과 함께
사라진다 — 같은 질의로 다시 낼 수 있다).
