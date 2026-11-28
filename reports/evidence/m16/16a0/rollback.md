# M16/16A0 — 되돌림

> 축이 **둘**이다. 저장소는 경로 한정 복원이고, 운영 DB 는 반입 직전 백업의 복원이다.
> 둘은 독립이다 — 저장소를 되돌려도 운영 DB 는 그대로이고 그 반대도 같다.

## 1. 저장소 — 경로 한정 복원

착수 base: `a4097afecbfa99ef6e524fb325681afcfb9aa92e`.

**실측 HEAD: `3e0e16703fdd6de3129db456260633b67d45811e`** (이 slice 의 마지막 산출물 커밋).

복원 목록은 `git diff --name-status <base>..HEAD` 의 **기계 산출**이고 라운드마다 다시 산출한다.
실측 시점의 산출은 일곱이고 **in_scope 경로를 뺀 차집합이 빈 출력**이다(혼입 0).

### 원천에 있던 파일 둘 — 경로 한정 restore

```
git restore --source=a4097afecbfa99ef6e524fb325681afcfb9aa92e --staged --worktree -- \
  docs/discovery/capability-map.md milestone-16.md
```

### 원천에 없던 파일 — 전부 삭제

이 slice 가 base..HEAD 에서 더한 파일은 **전부 `reports/evidence/m16/16a0/` 아래이거나 이 slice 가
처음 만든 두 파일**이다(`tools/sample-import-6g.sh` · `docs/runbook/m16-6g-sample-import.md`).
전칭식으로 적는다 — 열거하면 다음 라운드가 더하는 파일이 조용히 빠진다.

```
git rm -f -- tools/sample-import-6g.sh docs/runbook/m16-6g-sample-import.md
git rm -r -f -- reports/evidence/m16/16a0/
```

`reports/evidence/m16/` 디렉터리 자체가 원천에 **없다** — 그 디렉터리가 사라지는 것이 복원이다.

### 실측 (버릴 clone · 실측 HEAD 에서)

| 축 | 결과 |
|---|---|
| ① 명령 종료 코드 | `restore` 0 · `git rm`(신설 둘) 0 · `git rm -r`(evidence) 0 |
| ② D/M 수 | **D 5 · M 2** (신설 다섯 삭제 · 원천 둘 복원) |
| ③ `git diff --name-only <base>` | **빈 출력 — 트리가 base 와 동일하다** |
| 내 표지 0 | capability-map 의 `OPEN-16A0-` **0** · milestone-16 의 네 문단 머리 **0·0·0·0** · 신설 파일 잔존 **0** |
| 남의 표지 보존 | capability-map 의 `OPEN-M15-SIGNUP-HARDENING` **1** · milestone-16 의 16A0 계약 절 **1** |

**④ compile · ⑤ test · ⑥ 게이트는 트리 동일성으로 갈음한다.** ③ 이 빈 출력이므로 복원된 트리는
base 와 **바이트로 같고**, base 는 main 에 병합된 커밋이다(PR #212). 「HEAD 가 초록이다」로 갈음하지
않는다 — 갈음의 근거는 트리 동일성 하나다.

보강 측정(갈음이 섰더라도 적어 둔다): 이 slice 가 더한 두 파일 이름은 **어느 게이트 입력에도 없다**
(test·build-logic·정책 파일 전수 검색 0건). `tools/` 를 보는 test 둘은 특정 스크립트를 KDoc 산문으로
인용할 뿐 디렉터리를 훑지 않는다. 비밀값 패턴 게이트의 스캔 루트에는 이 slice 의 evidence 둘이
들어가고, 그 통과는 acceptance job 이 든다.

### 검증자가 보는 술어

실측 HEAD 와 판정 SHA 는 **영원히 다르다**(evidence 커밋이 언제나 뒤에 온다). 볼 것은
「그 사이에 되돌림 대상이 움직였는가」다.

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

앞이 빈 출력이고 뒤도 빈 출력이면 유효하다. 앞에서 **경로가 나오더라도, 나온 경로가 전부 착수
base 에 없던 신설 파일이면** 유효하다(2026-11-11 예외) — 이 문서 자신이 그 경우다. 열거와 원천 부재
확인은 검증자가 한다.

## 2. 운영 DB — 반입 직전 백업의 복원

**이번 턴에는 운영 DB 쓰기가 0 이므로 되돌릴 것이 없다.** 아래는 운영 반입을 돌린 뒤의 경로다.

| 단계가 남긴 상태 | 되돌림 |
|---|---|
| `prod-backup` 만 돌았다 | 되돌릴 것이 없다(운영 DB 무변경). 산출은 `cleanup-work` 가 지운다(백업이 있으면 추가 플래그를 요구한다) |
| `prod-import` 가 **덤프·트레일러·계수 대조 가운데** 어디서든 끊겼다 | 그 표는 **반입 전 상태**다 — 적재는 staging 표에 들어가고 계수가 맞을 때만 한 트랜잭션으로 본 표에 `INSERT` 된다. 마스킹 전 덤프도 host·싱크 컨테이너 **두 자리에서 지워진다**(실측 잔존 0). **DB 는 되돌릴 것이 없지만 자리는 하나 남는다**: 반입 시작 표식(`$WORK/prod-import-started`)이 첫 쓰기 **앞에** 쓰이므로 「표식은 있고 반입 키는 0」이 되어 `prod-import`·`prod-backup` 이 선다. 푸는 절차는 runbook 「표식만 남았을 때」다 — `status` 로 **반입 키가 0 임을 확인한 뒤** 그 표식 파일을 지우고 다시 돌린다. 스크립트는 그것을 스스로 지우지 않는다(그 판단이 「백업을 지우지 말 것」의 근거를 걷는 일이라 사람이 한다) |
| `prod-import` 가 원문은 넣고 공고에서 죽었다 | 원문만 들어간 채다 — **백업 복원**으로 간다. 원문 커밋 뒤의 **모든 종료 경로**(`_die`·`errexit`·신호)가 `EXIT` trap 한 자리를 지나며 「**원문 표는 이미 운영에 들어갔다** · 백업을 지우지 말 것」을 말한다. `prod-import`·`prod-backup` 재실행도 그 반쪽을 알아보고 **백업 삭제를 권하지 않는다 — 부분집합 사본이 없어도 그렇다**(영속 표식 · 여섯 판 실측) |
| `prod-import` 가 끝났다 | **백업 복원**으로 간다 |
| `prod-promote` 가 돌았다 · 또는 신호·137 로 끊겼다 | 같다 — canonical 행까지 백업 복원이 걷는다. 끊긴 경우 쓰기 여부는 `prod-verify` 가 잰다 |

**앞 판의 이 표는 틀렸다.** 「한 표의 `COPY` 는 한 트랜잭션이므로 중간에 죽으면 되돌릴 것이 없다」고
적었는데, 파이프 직결에서 **원천이 행 경계에서 실패하면 싱크가 그 EOF 를 정상 종료로 받아 부분을
커밋한다**(실측: 10,000 행 가운데 4,999 행 커밋 · `pipefail` rc 1). `raw_observation` 은 append-only 라
그 행을 지울 수도 없었다. 전송 기구를 세 겹으로 바꾸어(덤프 파일 · 트레일러 · 계수 대조 뒤 커밋)
그 표의 둘째 행이 이제 참이다 — 음성 대조 둘이 `commands.md` 에 있다.

복원 절차는 `tools/db-restore.sh` 이고 등식의 재료는 `prod-backup` 이 남긴 `manifest.json` 이다
(`--compare` 가 같은 스크립트로 복원본에서 다시 재어 키 단위로 맞춘다). 백업 자리는
`~/.local/bid-vector-m16-16a0/prod-backup/` 다.

**이 복원이 되돌리지 않는 것**(계약 위협 모델 「방어하지 않는 것」): 백업 시점 **뒤에** 운영이 수집한
행이다. 복원은 그 행도 함께 걷어 가고, 되찾는 길은 다시 수집하는 것뿐이다. 그래서 반입은 수집
타이머가 `inactive` 인 창에서만 돌고(`prod-import` 가 그것을 단언한다) 복원 결정은 그 손실을 알고
내린다.

**선택지 하나 더 — 경로 한정 삭제는 쓰지 않는다.** 반입한 키만 지우는 `DELETE` 는 `raw_observation`
의 append-only 트리거가 **조건 없이 거부**한다(V18 ①). 그 표를 지우는 길은 백업 복원뿐이고, 그것이
이 축의 유일한 되돌림이다.

## 3. 임시 자원

예행이 만든 것은 이름에 `m16-16a0` 이 든 컨테이너·볼륨·네트워크와 작업 디렉터리
(`~/.local/bid-vector-m16-16a0/`)뿐이다. `cleanup` 과 `cleanup-work` 가 지운다. dev 원본 볼륨과 6G
실행 상태 원본은 두 단계 모두 건드리지 않는다.
