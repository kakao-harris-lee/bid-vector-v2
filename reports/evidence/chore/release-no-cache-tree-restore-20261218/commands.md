# commands — worktree 루트 · 마지막 산출물 커밋 `1d2aa7d22`(리뷰 반영) 에서

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| `./tools/prod-guards-check.sh`(전경) | 0 | 통과 2019 · 어긋남 0(앞 판 1989 — release 절이 서른을 더했다: 첫 커밋 스물 · 리뷰 반영 열) |
| `./gradlew --no-daemon check`(빌드 래퍼) → `python3 tools/duplication-ratchet.py` | 0 · 0 | 첫 산출물 커밋 `aed74ffef` 에서 쟀다 — 리뷰 반영 커밋의 결과는 PR 의 CI 가 정본 |
| **리허설**(`aed74ffef`) — 고친 `tools/prod-release.sh --apply`(임시 상태 디렉터리 · 시험용 태그 · 실 빌드 · 실 게이트) | 0 | 이미지 넷의 위생 · 취약점 게이트 OK · manifest 생성 — 운영 상태 디렉터리와 `rel-*` · `:local` 태그 무접촉 |
| 같은 태그로 dry-run 한 번 더(상태 디렉터리에 `current` 를 둔 뒤) | 1 | 「manifest 가 이미 있다」 뒤에 안내 넷 줄 — 현행 release 이름 · HEAD 12 자 · 조건 문장 · `git checkout --detach <40 자>` |

- **리허설의 시간**(줄마다 벽시계를 붙여 읽었다): bootJar 18 초 · **캐시 없는 compose 빌드 72 초** · 게이트 여덟 2 분 17 초 · 합 3 분 48 초
  (같은 날 새벽 캐시로 지은 release 는 2 분 30 초였다 · 계약의 73 초는 착수 때 `docker build` 넷을 나란히 돌린 수다). 빌드 로그에서
  OS 꾸러미 줄이 실제로 돌았다(apk 줄의 `r30 → r34` 상향 · apt 줄 둘). `CACHED` 로 찍힌 것은 베이스 `FROM` · `WORKDIR` 와, web 과
  proxy 가 **같은 빌드 안에서** 나눠 쓴 같은 단계뿐이다.
- **변이**(버릴 사본 — 구현 레인과 verifier): `--no-cache` 를 실행 줄에서만 뺀 판 → 어긋남 2 · 실행 · 계획 줄 둘 다 → 3 / 안내 조건을
  뒤집은 판 → 7 / trap 을 preflight 뒤로 옮긴 판 → 3 / **끝의 태그 표시 내림을 걷은 판 → 첫 커밋에서는 초록이었다**(verifier M-1) —
  리뷰 반영이 성공 갈래에 문면 0 · `image rm` 0 을 더했다(그 변이의 재측정은 verifier 의 표적 재검증이 정본).
- **§3 의 고친 줄**(임시 디렉터리 · 경로만 바꿔): `previous` 없음 → `HEAD`(stderr 0) · manifest 없음 → `HEAD` · 정상 → 40 자 · `git_sha`
  줄 없음 → 빈 값(git 이 붉게 선다).
- **주석만 바꾼 Dockerfile**: 두 파일의 diff 가 주석 줄뿐이다(`git diff ca535f53f.. -- docker/ | command grep '^[+-][^#+-]'` 빈 출력).
