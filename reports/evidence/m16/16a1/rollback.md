# M16/16A1 — 되돌림

> 축이 **둘**이다. 운영에서 거르기를 끄는 것(재빌드 없는 인자 하나)과, 저장소를 되돌리는 것(경로 한정
> 복원)이다. 둘은 독립이다 — 키를 꺼도 코드는 남고, 코드를 되돌려도 키는 뜻을 잃을 뿐이다.
>
> DB 쓰기·마이그레이션이 **0** 이므로 되돌릴 데이터가 없다. 새 표도 새 열도 없고, 건너뜀을 영속하지
> 않으므로(계약 갱신 ①) 시도 원장·확정 표본·회계 **형식**도 그대로다.

## 1. 운영 — 키 하나

```
bidvector.opening-collection.detail-prefilter=false   (또는 그 인자를 빼면 기본이 false 다)
```

끈 **다음 실행이 걸렀던 공고를 다시 부른다.** 원장에 축 결말 줄을 남기지 않기 때문이고, 그것이 이
축을 되돌림 레버로 쓸 수 있는 근거다. 남겼더라면 끈 뒤에도 그 공고는 영영 불리지 않는다 —
`OpeningPrefilterE2ETest` 의 「켠 뒤 끄면 걸렸던 공고가 다시 불린다」가 그 왕복을 잰다.

켜짐·꺼짐은 끝 줄의 `prefilter=` 토큰이 말한다. 「꺼진 줄 알았는데 켜진 실행」(위협 모델)을 그 줄에서
가린다 — 계수 0 하나로는 「꺼져서 0」과 「물었는데 0」이 같은 모양이 된다.

## 2. 저장소 — 경로 한정 복원

착수 base: `79873c55293121c85e1503d3f00e2942cba43457`(main, PR #213 머지 커밋).

**실측 HEAD: `9abdc1e5bd50edf5303df6d6a9df7c6d4d4a5fe2`** (이 slice 의 마지막 산출물 커밋 · 수정 라운드 1 뒤).

복원 목록은 `git diff --name-status <base>..HEAD` 의 **기계 산출**이고 라운드마다 다시 산출한다.
실측 시점의 산출은 **41**(A 14 · M 27)이고, in_scope 문면을 뺀 차집합은 **한 줄**이다 —
`app/src/test/kotlin/bidvector/archfixture/violating/app/RogueDetailFetchCaller.kt`. 그 한 줄의 사유는
`commands.md` §8 이 든다(조회 가치 술어의 서명이 늘어 위반 표본이 컴파일되지 않으면 architecture
게이트의 음성 대조가 서지 않는다). 그 밖의 혼입은 **0** 이다.

### 원천에 있던 파일 27 — 경로 한정 restore

```
BASE=79873c55293121c85e1503d3f00e2942cba43457
git restore --source=$BASE --staged --worktree -- $(git diff --name-only --diff-filter=M $BASE..HEAD)
```

목록을 손으로 적지 않는다 — 다음 라운드가 만지는 파일이 조용히 빠진다.

**공유 파일 다섯**: `config/quality/gate-tests.properties` · `config/quality/architecture-policy.properties` ·
`docs/discovery/capability-map.md` · `docs/runbook/m6-6g-real-collection.md` · `milestone-16.md` 는 다른
레인도 만진다(뒤 셋은 수정 라운드 1 에서 들어왔다 — 이 PR 이 #214 보다 먼저 머지된다는 팀장 지시). **머지 뒤**에 되돌릴
때는 이 파일만 base 가 아니라 **병합된 main 커밋 SHA(고정값 — 움직이는 `origin/main` 이 아니다)** 에서
복원한다. 전제는 그 SHA 에 이 slice 가 없다는 것이다. base 에서 복원하면 그 사이 머지된 16A 의 등재
줄까지 함께 지운다. 머지 전이면 base 가 맞다(그 시점의 base 에는 두 레인의 줄이 모두 없다).

### 원천에 없던 파일 10 — 삭제

```
git rm -f -- $(git diff --name-only --diff-filter=A $BASE..HEAD | grep -v '^reports/evidence/m16/16a1/')
git rm -r -f -- reports/evidence/m16/16a1/
```

이 slice 가 base..HEAD 에서 **더한** 파일은 전부 ⓐ `reports/evidence/m16/16a1/` 아래이거나 ⓑ 이
slice 가 처음 만든 소스(거르기 배선 · 포트 구현 · 새 test 들 · 중립 정책 파일)다. 전칭식으로 적는다 —
열거하면 다음 라운드가 더하는 파일이 빠지고, 수를 적으면 라운드마다 낡는다.

`reports/evidence/m16/` 디렉터리 자체는 **남는다** — 그 아래 `16a0/` 이 base 에 있다. 사라지는 것은
`16a1/` 하나다(실측으로 확인).

### 실측 (버릴 clone · 실측 HEAD 에서)

| 축 | 결과 |
|---|---|
| ① 명령 종료 코드 | `restore` **0** · `git rm`(신설 소스) **0** · `git rm -r`(evidence) **0** |
| ② D/M 수 | **D 14 · M 27** (신설 열넷 삭제 · 원천 스물일곱 복원) |
| ③ `git diff --name-only <base>` | **빈 출력(0 줄) — 트리가 base 와 동일하다** |
| 내 표지 0 | 술어 파일의 제도 거르기 어휘 **17 → 0** · 게이트 장부의 새 test 등재 **6 → 0** · architecture 정책의 새 등재 **8 → 0** · corpus 파일 **1 → 0** · capability-map 의 `OPEN-16A1-` **6 → 0** · runbook 의 새 키 **1 → 0** · `milestone-16.md` 의 `16A1` **4 → 0** · 신설 파일 잔존 **0** · `16a1/` 디렉터리 **0** |
| 남의 표지 보존 | 게이트 장부의 16A0 등재 **1** · architecture 정책의 개찰 배선 행 **9** · capability-map 의 `OPEN-16A0-` **3** · `reports/evidence/m16/16a0/` **보존** |

**④ compile · ⑤ test · ⑥ 게이트는 트리 동일성으로 갈음한다.** ③ 이 빈 출력이므로 복원된 트리는
base 와 **바이트로 같고**, base 는 main 에 병합된 커밋이다(PR #213). 「HEAD 가 초록이다」로 갈음하지
않는다 — 갈음의 근거는 트리 동일성 하나다.

보강 측정(갈음이 섰더라도 적어 둔다): 이 slice 가 더한 소스 파일 이름은 **어느 게이트 입력에도 남지
않는다** — 두 게이트 장부(`gate-tests.properties` 의 test 등재 · `architecture-policy.properties` 의
참조 허용과 값 획득 쌍)의 줄이 같은 복원으로 사라지므로 「등재는 있는데 클래스가 없다」가 생기지
않는다. 그 어긋남이 `gateRegistrationGate` 와 대분류 **양방향 등식** 게이트를 붉게 하는 모양이고,
복원 뒤 둘 다 base 의 값이다(트리 동일). 신설 중립 정책 파일
(`config/quality/award-method-prefilter.properties`)을 읽는 자리는 이 slice 가 만든 두 test 뿐이고
그 둘도 같은 복원으로 사라진다.

### 검증자가 보는 술어

실측 HEAD 와 판정 SHA 는 **영원히 다르다**(evidence 커밋이 언제나 뒤에 온다). 볼 것은 「그 사이에
되돌림 대상이 움직였는가」다.

```
git diff --name-only <실측 HEAD>..<판정 SHA> -- <위 복원 목록의 경로들>
git rev-list --merges <실측 HEAD>..<판정 SHA>
```

앞이 빈 출력이고 뒤도 빈 출력이면 유효하다. 앞에서 **경로가 나오더라도, 나온 경로가 전부 착수 base 에
없던 신설 파일이면** 유효하다(2026-11-11 예외) — 이 slice 에서 실측 뒤에 오는 커밋은
`reports/evidence/m16/16a1/` 아래의 신설 파일뿐이다. 열거와 원천 부재 확인은 검증자가 한다.

소스 파일을 만지는 수정 라운드가 생기면 **이 절의 실측을 다시 돌리고 실측 HEAD 를 갱신한다** — 앞
라운드의 실측을 옮겨 적지 않는다.

## 3. 임시 자원

없다. 예행 측정은 16A0 이 세운 읽기 전용 사본에 **SELECT 만** 했고(TEMP 표 0) 측정 스크립트와 중간
산출은 세션 scratchpad 에 있다. 이 slice 가 만든 컨테이너·볼륨·네트워크는 **0** 이고, test 가 띄우는
Postgres 는 Testcontainers 가 거둔다.
