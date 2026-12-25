# docs — 재수집이 남긴 것을 재고(완료 조건 5 · 7) 운영자 걸음 3 의 끝을 적는다

운영자 답 2026-12-18 둘: 반입 뒤 화면을 확인했다(M18 「운영자 걸음」 3) · 조건 5 · 7 을 운영에서 마저 「잰다」.
M18 종결 절이 「재지 않았다」로 남긴 둘 — 열린 후보에 남은 취소공고 아홉 · 공고 사실이 관측되지 않은 옛 행 — 을
읽기 통로로 재고, 그 수와 걸음 3 의 끝을 `milestone-18.md` 와 정본 OPEN 두 행에 적는다. 같은 파일의 낡은 문장도
함께 고친다(「M18 은 아직 운영에 없다」 · 세는 질의의 자리 두 곳 · worktree 정리).

```yaml
base_sha: 3dbb211814809537cb984c44689aba30f83a72ea   # main
in_scope:
  - tools/census/recollection-residue-census.sql     # 신설 — 읽기 통로로 도는 조사 질의(쓰기 0 · 식별 정보 0)
  - milestone-18.md                                  # 「M18 종결」 절 — 판정 표 5 · 7 행의 남은 몫 · 「재수집이 남긴 것」 · 「조건 7 에서 멈춘 것」 · 운영자 걸음 1 · 2 · 3 행 · OPEN 색인 한 행 · 낡은 문장
  - docs/discovery/capability-map.md                 # OPEN 두 행에 잰 수 한 문장씩
  - reports/evidence/docs/m18-recollection-residue-20261218/
out_of_scope:
  - 판정 표의 판정 칸(5 · 7 은 「코드 충족」 그대로) · 닫힌 slice 의 evidence · runbook · 형제 조사 질의 · 통로 스크립트
acceptance_commands:
  - bash tools/census/run-readonly.sh tools/census/recollection-residue-census.sql   # 운영 · 읽기 전용 — 팀장이 돈다
  - ./gradlew --no-daemon check        # leakPatternGate 포함
rollback: rollback.md
```

결정: 질의는 형제 질의(`effective-round-cancel-census.sql`)의 모집단 · 유효 차수 · 승자 규칙을 그대로 쓴다 · 공고
종류의 원문 키와 취소 값은 18C 가 등재한 계약 어휘라 이름으로 적고, 맞출 때 앞뒤 스페이스를 걷는다(출하의
`String.trim()` 보다 좁다 — 유니코드 공백류는 걷지 않는다) ·
「재수집이 닿았는가」는 시각이 아니라 그 행의 관측 표지로 잰다(리뷰 r1 — 데이터에서 뽑은 기준 시각은 그 행이 다시
갱신되면 뒤로 밀린다) · 거르기가 버린 후보를 따로 센다 · 게시 일시는 재지 않는다(처음에 「등재된 키가 아니라」고 적었다 — 틀렸다: `bidNtceDt` 는 공고 목록 갈래의 등재된 키다 · 2026-12-26 정정 · `milestone-18.md` 「남은 행의 출처」) · 판정 칸은 올리지 않는다(마감이 30 일 뒤인 취소공고 둘과 옛 행 아홉은
다시 걷히기 전에는 빠지지 않고, 운영 화면에서 사실 칸을 맞대 본 기록이 없다) · OPEN 둘은 한 주 뒤 같은 질의로 다시
잰 수로 정한다.
