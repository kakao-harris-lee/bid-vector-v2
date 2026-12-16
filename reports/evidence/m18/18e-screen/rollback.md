# M18 / 18E 화면 걸음 — 되돌림

## 원천과 전제

복원 원천은 **main `d678b76fcf6329456e7d541605902beb2c157f17`** 이다(이 걸음이 병합한 고정 SHA —
움직이는 `origin/main` 이 아니다).

전제: **그 SHA 에 이 걸음이 없다.** 기계로 쟀다 — 이 걸음의 첫 산출물 커밋(`98a18b195`)이 그
SHA 의 조상이 아니다(`merge-base --is-ancestor` 가 거짓).

## 복원 명령

목록은 **그 자리에서 산출해 그대로 넘긴다** — 문서의 열거를 손으로 옮겨 적지 않는다.

```
cd <worktree>
mapfile -t PATHS < <(
  git diff --name-only d678b76fcf6329456e7d541605902beb2c157f17..<마지막 산출물 커밋> \
    -- web/src web/e2e web/scripts web/config docs/usecase/captures \
       docs/discovery/capability-map.md docs/usecase/copy-guide.md \
  | grep -v '^reports/evidence/m18/18e-screen/'
)
git restore --source=d678b76fcf6329456e7d541605902beb2c157f17 --staged --worktree -- \
  "${PATHS[@]}" reports/evidence/m18/18e-screen
```

목록은 **기계 산출**이다(위 명령의 `git diff --name-only`) — 손으로 적지 않는다. 수정 라운드 1
뒤의 그 목록은 **42 경로**(evidence 디렉터리는 따로 준다)이고 그 가운데 신설은 여정 spec
하나다. 나머지는 `web/src` · `web/e2e` · `web/scripts` · `web/config` · `docs/usecase/captures`
(16 장 + manifest) · `docs/discovery/capability-map.md` 의 수정이다.

**이 evidence 디렉터리는 파일이 아니라 디렉터리로 준다** — `reports/evidence/m18/18e-screen`.
실측 뒤에 오는 장부 커밋이 그 안에 파일을 더하기 때문이다(파일 이름으로 주면 그 뒤에 생긴 파일이
남는다). 원천에 그 디렉터리는 **파일 0** 이므로 디렉터리 인자 하나가 그 전부를 지운다.

## 실측

**실측 HEAD `3f9ed80f9eaa5dbb578e0376105796e1bc88e037`** — 수정 라운드 1 뒤 이 걸음의 **마지막
산출물 커밋**이다(여정의 두 계수를 직접 읽게 한 커밋 — 그 뒤로 복원 대상이 움직이지 않았다). 이 문서 뒤의 커밋은 **이 evidence 디렉터리만** 만진다.

판정 SHA 와의 거리: `git diff --name-only <실측 HEAD>..<판정 SHA> -- <복원 목록>` 은 **빈 출력이
아니다** — 실측 뒤의 장부 커밋이 이 디렉터리에 파일을 더했다. 나온 경로는 **전부 원천에 없는 신설
파일**이고(원천의 이 디렉터리는 파일 0) 그 밖의 복원 대상은 하나도 움직이지 않았다. 열거와 원천
부재 확인은 verifier 가 한다. `git rev-list --merges <실측 HEAD>..<판정 SHA>` 는 빈 출력이다.

버릴 clone 에서 ①~⑥ 을 실측했다(그 clone 은 측정 뒤 지웠다).

| 걸음 | 결과 |
| --- | --- |
| ① 복원 명령 | exit 0 |
| ② 상태 계수 | `D` 5 · `M` 41 (= 신설 하나 + 이 디렉터리의 장부 넷 + 수정 마흔하나) |
| ③ 원천과의 diff | **빈 출력**(트리 동일성 — 복원 대상 전수) |
| ④ 컴파일 | `tsc` 둘 통과 |
| ⑤ test | vitest **84 파일 / 2,773 통과**(원천의 수) |
| ⑥ 게이트 | `lint` · `gate:src-tree` · `api:types:check` · `gate:tests` 전부 exit 0 · 중복 래칫 web 축 0 / 허용 0 |

## 표지 — 집합으로 센다

어휘 grep 이 아니라 **항목 집합**으로 센다(상류가 같은 낱말을 쓰면 어휘 grep 은 조용히 공허해진다).

**내 표지 0**(복원 뒤 전부 사라졌다 — 열둘을 셌다): 여정 등록부의 이 걸음 spec 과 그 파일 ·
표시 사전의 빼기 종류와 **짝의 곁줄 함수** · 카드의 그 줄 표지 · 배지의 새 prop · **둘째 질의
키** · **다시 담기의 가드** · **게이트의 묶음 읽기** · 목록 격자 상수 · 이 걸음이 세운 OPEN 행 ·
이 evidence 디렉터리.

**남의 표지 보존**(복원 뒤 그대로 선다): 18D 화면 걸음의 여정 등록 줄과 그 spec 파일 · 요약 카드
컴포넌트와 그 링크 표지 · 그 걸음의 OPEN 행 · 그 걸음의 evidence 디렉터리. 수집 이중체는 항목
**17**(이 걸음의 합성 공고만 빠지고 그쪽 표본 둘은 남는다) · 캡처 manifest 의 `head` 는 원천의
것으로 돌아간다.

## 지우는 범위

이 걸음의 evidence 디렉터리(`reports/evidence/m18/18e-screen/`)뿐이다. 형제 아홉(같은 마일스톤의
다른 걸음들 · `18d-screen` 포함)은 건드리지 않는다.
