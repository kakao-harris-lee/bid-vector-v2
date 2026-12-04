# M17 / 17K — rollback

되돌림은 **range revert 가 아니라 in_scope 경로 한정 복원**이다. 복원 원천은 **착수 base**
`01bc01c30367ea227454d084214b6c9ee7ec8314` 다 — 이 브랜치는 아직 main 에 머지되지 않았고 main 을
병합하지도 않았으므로 그 SHA 에 이 slice 의 변경이 하나도 없다. **머지 뒤에 되돌리는 길은 PR revert**
이고 이 문서가 아니다.

```bash
git restore --source=01bc01c30367ea227454d084214b6c9ee7ec8314 --staged --worktree -- \
  config/quality/runbook-collection-step4-block.txt \
  config/quality/runbook-prod-path-lines.txt \
  config/quality/runbook-relay-env-lines.txt \
  docs/discovery/capability-map.md \
  docs/runbook/m7-7f-production.md \
  milestone-17.md \
  tools/prod-alert-check.sh \
  tools/prod-alert-telegram.sh \
  tools/prod-guards-check.sh
```

신설 파일은 `git restore` 가 지우지 않는다(원천에 없다) — 그 셋은 따로 지운다. evidence 두 파일
(`commands.md`·`rollback.md`)은 이 문서가 쓰인 **뒤에** 커밋되므로 되돌리는 시점에 목록을 재산출한다
(`reports/evidence/m17/17k/` 를 통째로 지우는 것과 같다 — 그 디렉터리는 원천에 없다).

```bash
git rm -f --quiet -- config/quality/run-watch-units.txt reports/evidence/m17/17k/scope.md tools/prod-run-watch.sh
```

## 복원 목록 — 기계 산출

```
A	config/quality/run-watch-units.txt
M	config/quality/runbook-collection-step4-block.txt
M	config/quality/runbook-prod-path-lines.txt
M	config/quality/runbook-relay-env-lines.txt
M	docs/discovery/capability-map.md
M	docs/runbook/m7-7f-production.md
M	milestone-17.md
A	reports/evidence/m17/17k/scope.md
M	tools/prod-alert-check.sh
M	tools/prod-alert-telegram.sh
M	tools/prod-guards-check.sh
A	tools/prod-run-watch.sh
```

수정 9 · 신설 3.

목록은 `git diff --name-status <base>..HEAD` 의 산출이고 **라운드마다 재산출**한다. 손으로 적은
경로가 없음을 **양방향 차집합**으로 쟀다 — 문서 12 · 기계 12 · 「기계 − 문서」와 「문서 − 기계」가
둘 다 빈 집합이다(한쪽만 보면 문서가 더 많이 적은 쪽을 놓친다).

## 실측

`실측 HEAD: 3324714a8885bccf6cc3b4a6fa9af92ff40801a5`

판정 SHA 와의 사이에서 **되돌림 대상이 움직였는가**를 본다:
`git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 경로들>` 이 빈 출력이면 유효하다. 이 slice 에서
그 사이에 오는 커밋은 **evidence 커밋뿐**이고, 그것이 만지는 경로는 전부
`reports/evidence/m17/17k/` 아래의 **원천(착수 base)에 없는 신설 파일**이다 — 열거와 원천 부재 확인은
verifier 가 한다. `git rev-list --merges <실측 HEAD>..<판정 SHA>` 도 빈 출력이어야 한다(그 사이에 main
병합이 오면 실측 자리는 그 병합 커밋이다).

버릴 clone 에서 ①~⑥ 을 쟀다.

- clone HEAD: 3324714a8 (feat/m17k-missed-run-alert)
- 복원 대상: M 9 개 · A(신설 — restore 가 지우지 않는다) 3 개
- ① git restore exit 0 · git rm -f(신설) exit 0
- ② 되돌림이 움직인 것: 12 경로(기대 9 M + 3 D = 12)
-    D 3 · M 9
- ③ in_scope diff exit 0(0 = 빈 것) · **트리 전체** diff exit 0(0 = base 와 트리가 같다)
- ④ 구문 검사 전수(tools/*.sh 38 개) exit 0
- ⑤ prod-alert-check exit 0 — prod-alert-check: 87 건 전부 통과
- ⑥ prod-guards-check exit 0 — prod-guards-check: 통과 1637 · 어긋남 0
- 내 표지 — **항목 집합**으로: HEAD 16 파일 → 복원 뒤 8 파일. 사라진 8 개는 이 slice 가 만진 12 개의 부분집합이고, 남은 8 개는 base 에도 `17K` 라는 낱말이 있어서 걸린 것이다(어휘 grep 은 그래서 0 이 되지 않는다 — **되돌림의 정확성을 지는 것은 ③ 의 트리 동일성**이다)
- 남의 표지 — 복원 뒤에만 있는 파일 0 개(0 이어야 한다 · 남의 줄이 지워지지 않았다)

## 비활성화 — 되돌리지 않고 끄는 길

`sudo systemctl disable --now bidvector-run-watch.timer` 하나다(runbook §9.6 「끄는 법」). 그 뒤에는
감시가 돌지 않고 다른 갈래의 거동은 **바뀌지 않는다** — 감시는 읽기 전용이고 운영 잠금을 run 의
시작에 쥐지 않는다. 인증서 감시의 경보만 끄려면 `20-alert.conf` 를 지운다(§9.5 「끄는 법」과 같은 꼴).
상태 파일(`/var/lib/bidvector-v2/run-watch.state`)은 남겨도 아무 일도 하지 않는다.

**이 slice 는 `/etc` 를 만들지 않았으므로 되돌릴 운영 자리가 없다** — unit·timer·drop-in 은 runbook 의
문면이고 설치는 운영자 걸음이다. 설치 전이면 되돌림의 운영 쪽 몫은 0 이다.
