# chore — release 걸음 보강: 캐시 없이 짓는다 · 실패한 뒤 반입 트리를 되돌리는 길을 말한다

```yaml
slice: chore/release-no-cache-tree-restore-20261218
base_sha: ca535f53f5ae489b41e4de3df45bdaa8369b48a0   # main, PR #276 머지 커밋
in_scope:
  - tools/prod-release.sh
  - tools/prod-guards-check.sh                      # release 스크립트의 거동 검사 절(신설)
  - docs/runbook/m7-7f-production.md                # §2 · §3
  - config/quality/runbook-prod-path-lines.txt      # 바뀐 · 새로 생긴 코드 블록 줄의 등재
  - docker/web.Dockerfile                           # 주석만(D-4)
  - docker/proxy.Dockerfile                         # 주석만(D-4)
  - reports/evidence/chore/release-no-cache-tree-restore-20261218/
out_of_scope: Dockerfile 의 명령 줄(이미지 불변) · 베이스 핀 · config/quality 의 다른 파일 · .github/workflows/** · tools/prod-deploy.sh · tools/prod-rollback.sh · 주기 러너의 전제 단언 · 저장소 밖의 운영자 스크립트
acceptance_commands:   # CI job 의 명령 그대로
  - ./tools/prod-guards-check.sh                    # container job 의 S-27d
  - python3 tools/duplication-ratchet.py            # 셸 축
  - ./gradlew --no-daemon check                     # runbook 이 :app:test 의 선언 입력이다 — Kotlin 전건
  - CI `container` job 이 정본
rollback: rollback.md
```

**왜**: 2026-12-17 밤과 12-18 새벽의 운영 반입에서 release 걸음이 두 번 멈췄고, 그 두 번이 약점 둘을 드러냈다.

1. **러너의 초록이 release 이미지를 말하지 않는다.** 러너는 이미지를 캐시 없이 짓고, release 는 빌드 캐시를 쓴다. OS 꾸러미 줄의
   글자가 그대로인 동안 release 는 몇 주 전에 지은 layer 를 꺼낸다 — 같은 커밋의 `vuln-scan` 이 초록인데 release 의 게이트는
   붉었다(#276 이 그 한 건을 하한 상향으로 닫았다 · 구조는 그대로 남겼다).
2. **release 가 멈추면 반입 트리가 새 커밋에 남는다.** 주기 러너는 「HEAD == 현행 release 의 커밋」을 전제로 단언하므로 그 상태에서
   전부 전제 실패로 선다 — 12-18 00:30 의 개찰 수집이 그렇게 한 번 빠졌다. release 스크립트도 runbook §2 도 그 사실을 말하지 않는다.

- **D-1 release 는 이미지를 캐시 없이 짓는다.** `tools/prod-release.sh` 의 compose 빌드 호출에 `--no-cache` 하나. dry-run 의 계획
  줄도 같은 글자를 보인다(계획과 실행이 갈리지 않는다). `--source-tag` 갈래는 짓지 않으므로 그대로다. 착수 실측(이 장비 · 전용
  태그 · 넷 병렬): 캐시 없이 **73 초**(ml-serving 39 · app 47 · proxy 47 · web 73) — 값이 싸다. OS 꾸러미 layer 만 골라 끊는
  길(빌드 인자)은 Dockerfile 넷 · compose · 게이트를 함께 움직여 표면이 크고, 얻는 것은 그 73 초의 일부다 — 고르지 않았다.
- **D-2 실패한 release 는 트리를 되돌리는 길을 말한다.** 스크립트가 0 이 아닌 코드로 끝날 때, 상태 디렉터리의 `current` 가 가리키는
  release 의 manifest `git_sha` 가 지금 HEAD 와 **다르면** stderr 에 안내를 낸다: 현행 release 이름 · 이 트리가 그 커밋이 아니라
  주기 러너가 전제 실패로 선다는 사실 · 되돌리는 명령 한 줄(`git checkout --detach <그 40 자>`). **스크립트는 트리를 스스로 움직이지
  않는다**(자기가 도는 체크아웃을 바꾸는 스크립트는 두지 않는다 — 걸음은 운영자의 것이다). `current` 가 없거나(첫 release) 커밋이
  같으면 아무것도 내지 않는다. manifest 를 읽지 못해도 조용히 넘어간다 — 이 안내는 보조이고 **실패의 종료 코드와 기존 문면(태그를
  거뒀다)을 바꾸지 않는다.** 성공한 실행(dry-run · apply)은 안내를 내지 않는다.
- **D-3 runbook**: §2 에 「캐시 없이 짓는다」와 그 사유 한 문단 · 「release 가 실패했을 때」 문단과 되돌리는 명령 블록(현행 release 의
  manifest 에서 커밋을 읽는다). §3 의 「운영 자리 사본 갱신」 줄은 `previous` 파일의 글자(release 태그)를 git 리비전으로 넘겨
  `fatal: bad revision` 으로 선다 — 그 release 의 manifest 에서 `git_sha` 를 읽어 넘기게 고친다(`previous` 가 없을 때의 물러섬은
  남긴다). 바뀐 · 새로 생긴 코드 블록 줄은 줄 집합 등재 파일에 함께 옮긴다.
- **D-4 #276 의 넘긴 지적 둘**(두 Dockerfile 의 주석만 — 명령 줄의 글자는 그대로라 이미지가 바뀌지 않는다): 「아래 줄」에 그때의 하한을
  괄호로 · release 가 캐시 없이 짓게 됐다는 한 문장(하한은 다시 하한의 일만 한다).
- **D-5 거동을 잠근다**(`tools/prod-guards-check.sh` — 가짜 트리 · 가짜 docker · 게이트 스텁): ① apply 의 빌드 호출이 `--no-cache` 를
  싣고, 싣지 않은 빌드 호출이 0 ② dry-run 의 계획 줄이 같은 글자 ③ 게이트 실패 + `current` 의 커밋 ≠ HEAD → 안내 문면과 그 40 자 ·
  종료 코드는 그대로 ④ 음성 대조 둘 — `current` 없음 → 안내 0 · 커밋이 같음 → 안내 0 ⑤ 성공 → 안내 0.

**막지 않는 것**: 빌드와 스캔 사이(분 단위)에 들어오는 공시 · 러너의 빌드와 release 의 빌드 사이에 index 가 움직이는 일(둘 다 캐시가
없어 같은 때면 같은 판이다) · 운영자가 안내를 읽고 되돌리지 않는 일 · 저장소 밖 운영자 스크립트(팀장이 따로 고친다) · 빌드가
바깥(레지스트리 · 꾸러미 index)에 닿지 못하는 날의 release(캐시가 가려 주던 실패가 드러난다 — 러너와 같은 조건이다).

**하네스 레인 변경**: 없음.
