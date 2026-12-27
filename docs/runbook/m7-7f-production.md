# M7/7F 운영 runbook — 반입 · host nginx · 인증서 · DNS 전환 · 되돌림 (초안 2026-10-22)

> **지위**: 7F 본편(D-7F2-2, 설계 (A)). 이 문서의 명령 중 **운영 effect** 가 있는 것(host nginx 변경·reload,
> certbot 발급, DNS, Windows 포트, `--apply`)은 **운영자가 승인한 뒤 직접** 실행한다. 저장소 스크립트는
> 기본이 dry-run 이다.
>
> 운영 도메인 값은 이 문서와 host 의 운영 env 파일에만 있다: **`bidvector.kr`**. 코드·이미지·compose 에는
> 없다(테스트는 `bidvector.test`).

## 0. 구성 한눈

```
인터넷 ─► (공유기·외부 방화벽) ─► Windows 80/443 ─► WSL host nginx (0.0.0.0:80·443, 기존 공개 site 와 공존)
                                                     │  server_name bidvector.kr  (sites-enabled/zz-bidvector_kr)
                                                     │  · TLS(구매 인증서 §4.7 · certbot 은 §4.3) · 80→301 · /api/session limit_req · XFF 덮어쓰기
                                                     ▼
                                       127.0.0.1:<루프백 포트>  proxy(Caddy 운영 site, 평문)
                                          · 보안 헤더·HSTS · /actuator* 404 · 상류 둘
                                     edge 망 ▼                 ▼ default 망
                                           web(정적)           app ─► postgres
```

- compose 프로젝트 이름은 **`bidvector-v2-prod`** 다(`docker/compose.prod.yaml`). 개발 레인의 `bidvector-v2`
  스택과 컨테이너·볼륨·네트워크가 갈린다 — 개발 쪽 `down -v` 가 운영 DB 볼륨을 지우지 않는다.
- 루프백 포트는 개발 레인의 로컬 스모크 기본값(18443)을 **쓰지 않는다**. 권장 `28443`.
- ml-serving 은 **기본 기동**이다(M16/16E — 앞 판은 `--profile ml` 뒤에 두었다). 상시 app 이 부르지 않는
  것은 그대로이고, **평가 커밋 run** 이 가격 경로를 그 서비스에 묻는다(§17). `app` 에 `depends_on` 은 없다 —
  서빙이 죽어 있어도 평가는 선다.
- 운영 DB 는 **빈 DB** 로 시작한다. 개발 DB 의 데이터 이관은 「운영 DB 전환」 별도 승인 사항이다.
- 이 host 의 legacy `bid_vector_*` 컨테이너·볼륨은 읽지도 지우지도 않는다.

## 1. 운영자 선행 작업 (한 번)

1. **메모리 확인**: `free -m`(available ≥ 6GB · swap free ≥ 2GB) · `ps -eo pid,rss,args --sort=-rss | head`.
   이 host 의 earlyoom 은 `java` 를 먼저 죽인다 — 운영 app 이 첫 희생자다(§「메모리」).
2. **Windows 포트**: 기존 공개 site 가 이미 공개 중이므로 80·443 의 Windows → WSL 경로가 있을 가능성이 높다.
   **확인 → 없으면 설정** 순서로 한다: Windows 의 포트 포워딩(또는 WSL 네트워킹 모드) · Windows 방화벽 inbound
   80·443 · 공유기/외부 방화벽 포워딩. WSL 재시작 뒤 포워딩이 사라지지 않는지도 확인한다.
3. **운영 env 파일**: `docker/prod.env.template` 을 저장소 **밖**으로 복사해 값을 채운다.
   ```bash
   # 디렉터리 소유자도 **반입을 돌릴 사용자**여야 한다 — 0700 root:root 이면 그 아래 파일이 0600 "$USER" 여도
   # 지나갈 수 없어, 아래 확인 명령과 §3 의 deploy 가 「env 파일을 읽지 못했다」(exit 2)로 멈춘다(§1.4 와 같은 꼴).
   sudo install -d -m 700 -o "$USER" /etc/bidvector-v2
   # **없을 때만 설치한다**(M15/15R — §13.2 의 `relay.env` 와 같은 꼴). 앞 판은 가드 없이 `install` 해서
   # 이미 값을 채운 파일을 **말없이 템플릿으로 되돌렸다**(실측: 채운 41 바이트 → 템플릿 2911 바이트 ·
   # 운영자가 넣은 값 계수 0 · rc 0 · 출력 없음). 이 파일은 PG 암호와 운영자 자격을 담는다.
   # **재설치에서 템플릿으로 되돌리려면** 손으로 지우고(`sudo rm`) 다시 친다 — 그 삭제가 의도의 표시다.
   sudo test -e /etc/bidvector-v2/prod.env || sudo install -m 600 -o "$USER" docker/prod.env.template /etc/bidvector-v2/prod.env
   # 권한만 고칠 때는 내용을 건드리지 않는 쪽으로. `&&` 로 잇지 않는다(§13.2 와 같은 사유 — `chown` 이
   # 실패하면 `chmod` 가 건너뛰어진다). 그룹은 §1 ③ 의 기존 꼴대로 지정하지 않는다.
   sudo chown "$USER" /etc/bidvector-v2/prod.env
   sudo chmod 600 /etc/bidvector-v2/prod.env
   ```
   - 자격 값(PG 암호 · 운영자 자격)은 운영자가 생성한다(`openssl rand -hex 24` 등). 저장소·채팅·로그에 적지 않는다.
   - `BIDVECTOR_RELEASE_TAG` 는 비워 둔다(반입 스크립트가 준다).
   - `BIDVECTOR_PROXY_DOMAIN=bidvector.kr` · `BIDVECTOR_PROXY_HTTPS_PORT=28443`.
   - `BIDVECTOR_APP_JDBC_URL=jdbc:postgresql://postgres:5432/<BIDVECTOR_PG_DB 값>` — **이 형태 그대로**다.
     호스트·포트를 바꾸거나 `?currentSchema=…` 같은 매개변수를 붙이면 반입이 `exit 2` 로 멈춘다: 마이그레이션
     가드는 이 compose 의 `postgres` 를 읽으므로, app 이 다른 자리에 붙으면 **가드가 다른 DB 를 보고 통과시킨다.**
   - `BIDVECTOR_APP_JAVA_TOOL_OPTIONS` 는 **`-XX:MaxRAMPercentage=<1..100>` 하나만** 받는다(§「메모리」 표의 그
     형태 · `100` 의 소수부는 `0` 뿐이다 — 술어의 폭이 그만큼이다, cr r4 R4-3. 앞 판 문면의 `0..100` 은
     술어가 받던 `0`·`00`·`100.5` 를 그대로 옮긴 것이었다). 다른 옵션을 더하면 반입이 `exit 2` · 주기 러너가 `exit 3` 으로 멈춘다 — 이 문자열의 `-D` 시스템
     속성은 compose 가 준 env 를 **이기므로**, 여기에 `-Dbidvector.persistence.jdbcUrl=…` 를 넣으면 위 JDBC
     등식을 통과한 채 app 만 다른 DB 로 간다. 힙 말고 다른 JVM 조정이 필요하면 **이 키가 아니라** compose
     파일과 그 게이트 목록을 함께 고친다.
   - 메모리 키는 §「메모리」 표.
   - 확인: `./tools/prod-env-keys-check.sh --env-file /etc/bidvector-v2/prod.env`
4. **상태 디렉터리**(release manifest · 백업 · 이력): `sudo install -d -m 700 -o "$USER" /var/lib/bidvector-v2`
4c. **잠금 자리**(`/run/lock/bidvector-v2`) — 스크립트가 첫 실행에서 만들지만, **부팅마다 미리 만들어 둔다.**
   `/run/lock` 은 tmpfs 이고 sticky·world-writable(`1777`)이라, 재부팅과 첫 반입 사이에 같은 host 의 다른
   계정이 이 이름을 선점할 수 있다. 선점당하면 반입·되돌림은 `exit 2`, 주기 러너는 `exit 3` 으로 멈춘다
   (fail-closed지만 그때는 고칠 때까지 반입이 안 된다).
   ```bash
   # /etc/tmpfiles.d/bidvector-v2.conf  — systemd-tmpfiles 가 부팅마다 자리를 먼저 만든다
   d /run/lock/bidvector-v2 0755 deploy deploy -
   ```
   `sudo systemd-tmpfiles --create` 로 지금 한 번 적용한다. 소유자는 §1 에서 반입을 돌리는 사용자와 같아야
   한다 — 스크립트가 **소유자 == 자기 uid** 와 **group/other 쓰기 없음**을 단언하고, 어긋나면 거절한다
   (group/other 쓰기가 열린 자리는 잠금 파일을 지워 우회할 수 있다). 자리를 환경변수에서 떼어 둔 이유는
   §7.1 의 주를 본다.
   > 남은 자리: **그 사용자 자신**은 쥐어진 잠금 파일을 지워 우회할 수 있다(새 inode 가 잠긴다). 반입을
   > 돌리는 사용자는 이미 docker 소켓을 가지므로 이 경로로 늘어나는 권한은 없다 — 사고 조사에서 알아 두는 사실이다.
4b. **저장소 자리**를 한 번 정한다 — release 를 만들고(§2) 반입을 돌리고(§3) 주기 러너가 compose 파일을
   읽는(§「주기 실행」) 자리가 **모두 여기**다. 이 문서는 아래에서 `<저장소>` 로 쓴다.
   ```bash
   # 예: /srv/bidvector-v2 — 운영자가 정한다. 레인들이 브랜치를 바꾸는 작업 트리를 쓰지 않는다.
   echo /srv/bidvector-v2
   ```
   **이 자리의 쓰기 권한 집합이 자격의 신뢰 경계다**(M15/15R, S-6). 주기 러너·일회 러너는 여기 있는
   스크립트와 compose 파일을 그대로 실행하므로, **여기에 쓸 수 있는 사람이 그 unit 들이 실행하는 내용을
   정한다.** 15Q 전에는 그 권한이 사는 것이 운영 DB 자격이었고(일회 컨테이너의 env), 15Q 뒤에는 **§13.2 의
   봇 자격과 chat id 가 더해진다** — relay 래퍼가 `User=` 로 그 파일을 **직접 읽기** 때문이다(§13.3).
   그래서 이 자리는 **반입을 돌리는 사용자 소유**로 두고(이 host 에서는 `deploy`), 위의 「레인들이 브랜치를
   바꾸는 작업 트리를 쓰지 않는다」는 편의가 아니라 **그 경계를 지키는 통제**다.
5. **trivy 설치**(취약점 게이트 — release 가 요구한다. 없으면 release 는 판정 불가로 멈춘다).
6. **certbot 설치**: `sudo apt-get install certbot` — 패키지가 갱신 타이머(`certbot.timer`)를 함께 설치한다. 구매 인증서(§4.7)로 운영하면 쓰지 않는다.

## 2. release 만들기

```bash
git switch main && git pull --ff-only     # release 는 추적 파일 변경 0 인 커밋 하나에서 만든다
REL="rel-$(git rev-parse --short=12 HEAD)"
./tools/prod-release.sh --tag "$REL" --state-dir /var/lib/bidvector-v2 --env-file /etc/bidvector-v2/prod.env          # dry-run
./tools/prod-release.sh --tag "$REL" --state-dir /var/lib/bidvector-v2 --env-file /etc/bidvector-v2/prod.env --apply  # 빌드 + 게이트 + manifest
```

- 빌드는 **무거운 작업**이다 — 시작 전
  `pgrep -af 'java .*(GradleWrapperMain|GradleWorkerMain)' | grep -v -e pgrep -e 'bash -c'` · `free -m` ·
  `ps -eo pid,rss,args --sort=-rss | head` 를 **따로** 보고, 다른 빌드가 돌면 기다린다.
  `java` 로 한정하고 자기 매치를 걸러 내는 것이 술어의 일부다 — 맨
  `'GradleWrapperMain|GradleWorkerMain'` 은 **그 낱말을 담은 대기 루프·검사 셸 자신의 명령줄**에 걸려
  유령 빌드를 만든다. 걸린 pid 의 주인은 `/proc/<pid>/cwd` 로 확인한다.
  00:30~03:00 KST(수집 창)에는 하지 않는다.
- release 태그는 다시 쓰지 않는다(이미 있으면 거부). `:local` 태그는 건드리지 않는다.
- allowlist 의 가장 이른 만료가 14일 안이면 release 가 멈춘다 — 6E runbook §8.5 의 만료 처리 먼저.
- release 는 이미지를 **캐시 없이** 짓는다. 2026-12-18 에는 러너는 캐시 없이 지었는데 release 가 낡은 OS
  꾸러미 layer 를 꺼내 같은 커밋의 스캔이 초록인 채 release 게이트가 붉었다. 그 값은 이 장비에서 70 초 남짓이다
  (2026-12-18 실측 — 캐시 없는 빌드 72 초 · bootJar 와 게이트 여덟까지 합 3 분 48 초).
- **지은 뒤 거둔다** — release 는 `docker builder prune --force` 로 죽은 빌드 캐시를 거둔다(빌드를 시작한 실행만.
  실패로 끝나도 이 실행이 붙인 태그를 거둔 **뒤** 한 번 더 거둔다 — 태그가 사라져야 그 층이 거둘 수 있는 것이 된다).
  캐시 없는 빌드 한 번은 레코드 47 개 · 2.76GB 를 쓰고 그 가운데 이미지가 참조하지 않는 2.33GB 가 다시 쓰이지
  않은 채 남는다(2026-12-21 과 12-22 두 번 같은 값 · 가장 큰 것은 proxy 의 `go build` 단계 1.62GB). docker 의 자동
  정리는 문턱이 가상 디스크 크기(1TB)에서 나와 이 장비에서는 **돈 적이 없고**, 2026-12-23 에 쌓여 있던 것이
  57.4GB · 1208 레코드였다.
  - **거두는 범위는 이 빌드의 것만이 아니다** — 그 장비의 쓰이지 않는 빌드 캐시 전부다(이 빌드의 레코드만 고르는
    필터가 없다). 그래서 다른 작업의 다음 이미지 빌드가 한 번 느려진다. `--all` 은 붙이지 않으므로 이미지가
    참조하는 층은 남는다(2026-12-23 에 그 명령을 돌린 뒤 남은 3.38GB 가 전부 그런 공유 층이었고 이미지 목록은
    그대로였다). 자동 정리 문턱을 이 장비에 맞게 내리는 길(docker daemon 설정의 `builder.gc`)은 daemon 재시작이
    따르는 **운영자 선택지**다.
  - 거두기가 실패해도 release 의 판정과 종료 코드는 바뀌지 않는다 — stderr 에 손으로 칠 명령이 한 줄 뜬다.
- **짓기 전에 그 볼륨의 여유를 본다** — 붙어 있는 Windows 볼륨 각각의 여유가 **12288MB 아래면 아무것도 바꾸기
  전에 멈춘다**(exit 1). dry-run 도 같은 판정을 내고, `--source-tag` 갈래는 짓지 않으므로 보지 않는다. 재는 대상은
  mountinfo 의 9p 마운트 가운데 super 옵션에 `aname=drvfs` 를 든 것이고(같은 장비의 `aname=drivers` 9p 는 드라이브가
  아니라 세지 않는다), 그런 마운트가 0 이면 한 줄로 말하고 건너뛴다. 읽는 파일은 환경 변수 `BIDVECTOR_MOUNTINFO`
  (기본 `/proc/self/mountinfo`)가 정한다. 문턱과 대상을 넘기는 플래그는 없다.
  - **멈추면 그 볼륨을 Windows 쪽에서 비운다.** WSL 안에서 파일을 지워도 그 볼륨의 여유는 늘지 않는다 —
    2026-12-23 에는 오히려 줄었다(51GB 를 지우는 동안 1.35GB). 가상 디스크를 줄이는 것(`wsl --shutdown` 뒤 압축)은
    **운영 정지가 따르는 운영자 작업**이다.
  - **걸린 볼륨이 가상 디스크의 것이 아닐 수 있다** — 가드는 붙어 있는 볼륨 각각을 **대신** 잴 뿐이고 어느 것이
    가상 디스크를 담았는지 알지 못한다(멈춤 문면도 그것을 단언하지 않는다). 드라이브가 둘 이상 붙어 있고 가상
    디스크와 무관한 쪽이 걸렸으면, 그 볼륨을 비우거나 WSL 에서 떼어 낸 뒤 다시 돌린다. 문턱과 대상을 넘기는
    플래그는 없다.

**release 가 실패했을 때.** 게이트가 멈추면 태그는 스크립트가 거두지만 **`<저장소>` 는 방금 당긴 새 커밋에 남는다**.
주기 러너는 「HEAD == 현행 release 의 커밋」을 단언하므로 그대로 두면 다음 타이머부터 전제 실패(3)로 선다
(2026-12-18 00:30 의 개찰 수집이 그렇게 한 번 빠졌다). 원인을 고친 release 를 바로 다시 만들 것이 아니면 되돌린다.
스크립트의 실패 문면이 같은 명령을 커밋과 함께 보인다. **release 를 만들고 반입을 미룰 때도 같다** — 트리가 새
커밋에 있는 동안은 그 사이의 타이머가 선다(성공한 release 는 이 안내를 내지 않는다).

```bash
git checkout --detach "$(sed -n 's/^git_sha=//p' "/var/lib/bidvector-v2/releases/$(cat /var/lib/bidvector-v2/current).manifest")"
```

**장비가 release 도중 끊겼을 때.** 2026-12-22 22:04 에 시작한 release 가 이미지 넷을 다 지은 직후 게이트 도중
22:05:42 에 WSL 이 통째로 끊겼다 — 가상 디스크가 놓인 Windows 볼륨의 여유가 약 4GB 일 때 Windows 가 쓰기 실패로
그 디스크를 떼어 냈다. 운영이 약 47 분 섰다(22:05 ~ 22:53). 그렇게 끊기면 **release 태그 넷이 남고 manifest 는
없다**(EXIT trap 이 돌 틈이 없다). 같은 태그의 재시도는 preflight 의 「이미 있다」가 막으므로 태그를 먼저 거둔다 —
그 태그의 manifest 가 상태 디렉터리에 **없음**(위 명령이 읽는 같은 자리다)과 그 태그를 쓰는 컨테이너가 **없음**을
확인한 뒤다.

끊긴 뒤의 셸에는 §2 첫 블록의 태그 변수가 없다. 그래서 이 블록이 커밋을 **다시 읽고**, 읽지 못하면 쓰는 자리마다
멈춘다 — 빈 이름으로는 필터가 `ancestor=bidvector/app:` 가 되어 「쓰는 컨테이너 없음」 확인이 공허하게 참이 된다.
트리를 되돌리기 **전에** 쳐야 한다(이 자리에서는 HEAD 가 아직 끊긴 release 의 커밋이다). 멈춤 가드를 커밋 값에
거는 것이 요점이다 — 태그 변수에 걸면 `rel-` 만 남은 값이 「비어 있지 않다」로 읽히고, 앞 release 의 값이 그
셸에 남아 있으면 **남의 태그를 지운다**(같은 까닭으로 가드는 쓰는 자리마다 선다. 중간 변수에 한 번만 걸면
대화형 셸에서 그 대입이 거절될 때 **앞의 값이 그대로 남아** 쓰인다).
**확인과 삭제가 한 덩어리인 것도 요점이다** — 따로면 트리를 이미 되돌린 뒤에 블록을 통째로 붙여 넣은 실행에서
확인 줄이 컨테이너 이름을 내도 다음 줄이 멈추지 않는다(cr R-2 · vr R5). 같은 까닭으로 **확인 명령이 실패해도
지우지 않는다** — 실패한 확인의 **빈 출력**이 「쓰는 컨테이너 없음」으로 읽혀 삭제가 돌았다(vr R2-3). 그래서
`|| echo` 가 그 자리를 채우고, 안내 줄은 「있다」와 「확인이 실패했다」를 가르지 않고 **둘 다 멈춤 사유로** 읽는다.

```bash
REL_SHA="$(git rev-parse --short=12 HEAD)"   # 새 셸이다 — 트리를 되돌리기 전에 읽는다
USED="$(for s in app web proxy ml-serving; do
  docker ps -a --filter "ancestor=bidvector/$s:rel-${REL_SHA:?HEAD 를 읽지 못했다 — 끊긴 release 의 커밋 위인지 본다}" \
    --format '{{.Names}}' || echo "확인 실패: $s"; done)"
if [ -n "$USED" ]; then echo "지우지 않는다 — 확인이 비지 않았다(그 태그를 쓰는 컨테이너가 있거나 확인이 실패했다): $USED"; else
  for s in app web proxy ml-serving; do
    docker image rm "bidvector/$s:rel-${REL_SHA:?HEAD 를 읽지 못했다 — 끊긴 release 의 커밋 위인지 본다}"; done
fi
```

**이미 현행 release 의 커밋으로 되돌린 뒤라면 첫 줄을 반드시 바꿔 쓴다** — **끊긴 release 의 커밋**(그때 당겼던
`main` 의 것) 12 자를 `REL_SHA=` 에 손으로 넣고 둘째 줄부터 친다. 그러지 않으면 HEAD 가 현행 release 를 가리킨다.
블록이 스스로 멈추는 것은 **그 태그를 쓰는 컨테이너가 남아 있을 때뿐이고**(cr N-1), 복구 중에 `compose down` 을
했거나 컨테이너를 지웠으면 확인이 비어 블록이 **현행 release 의 태그 넷을 지운다** — 그러면 반입·되돌림이
manifest 의 이미지 ID 등식에서 선다.

그리고 실패 때와 같이 트리를 현행 release 의 커밋으로 되돌린다(바로 위 `git checkout --detach` 명령).

## 3. 반입

**반입 전 한 줄 — JVM 옵션의 「꼴」만 본다**(cr r4 R4-4 · vr r4). 그 키의 꼴 검사는 `tools/prod-env.sh`
를 source 하는 **운영 스크립트 전부**가 지나는 공유 자리(`_prod_config_surface_ok`)이고 — 수를 여기
적지 않는다: 그 집합은 늘고 줄며 세는 자리는 그 파일 하나다 — 실 운영 값은 운영자 파일에 있어 저장소가
보지 못한다. 어긋나면 그 날 그 스크립트들이 **한꺼번에** 전제 실패(`3`)로 서고 — 아무것도 건드리지
않지만 — 사유를 찾는 데 시간이 간다. 아래는 **값을 찍지 않고** 저장소의 그 술어에게 묻는다(술어를 베끼지 않는다 — 꼴의 정본은
`tools/prod-env.sh` 하나다).

```bash
( . ./tools/prod-env.sh
  _v="$(grep -m1 '^BIDVECTOR_APP_JAVA_TOOL_OPTIONS=' /etc/bidvector-v2/prod.env | cut -d= -f2-)"
  if _prod_jvm_options_ok "$_v"; then echo "JVM 옵션 꼴: 맞다"; else echo "JVM 옵션 꼴: 아니다 — 반입하지 않고 §2 의 그 줄로 고친다"; fi )
```

```bash
./tools/prod-deploy.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --release "$REL"          # dry-run
./tools/prod-deploy.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --release "$REL" --apply
```

**M16/16E 를 담은 release 에 선행 걸음은 없다 — 운영 env 파일은 한 줄도 건드리지 않는다**(수정 r1 에서
그 키를 걷었다. 가격 경로 shadow 의 켜기·주소는 운영 compose 의 리터럴이다 — `docker/compose.prod.yaml`
머리말 ④ · 끄는 길은 §17). 그 release 부터 `up -d` 가 **ml-serving 도 띄운다** — 다만 반입이 **기다리는
집합은 사용자 경로 넷**(app·postgres·proxy·web)이고 기록 축은 띄우되 기다리지 않는다(아래 「반입이
기다리는 집합」).

preflight 가 보는 것: env 파일(저장소 밖 · 0600 · 키 집합) · manifest 와 이미지 ID 등식 ·
**반입 트리가 그 release 를 만든 커밋**(HEAD == manifest `git_sha` · 추적 파일 변경 0) · compose ≥ 2.24 ·
**프로젝트 이름** · 루프백 포트 · 디스크 · **지금 DB 스키마와 가려는 release 의 마이그레이션 비교**. apply 는
**반입 직전 DB 백업**(데이터 볼륨이나 postgres 컨테이너가 있으면 — 멈춰 있으면 올려서 뜬다) → `up -d --wait` →
`tools/prod-health.sh`. 이 단계까지는 public 노출이 없다 — 루프백뿐이다.

**반입이 기다리는 집합**(M16/16E 수정 r1). `up -d --wait` 는 **사용자 경로 넷**(app·postgres·proxy·web)
에만 걸고, **기록 축**(ml-serving)은 `up -d` 로 띄우되 기다리지 않는다. 그 축이 뜨지 않거나 healthy 로
수렴하지 못하면 반입은 **경고 한 줄을 찍고 계속**하고 `tools/prod-health.sh` 는 「보고:」 줄로 말한다 —
종료 코드를 붉히지 않는다. 사유: 그 서비스는 shadow 기록 축이고 평가 run 은 `run --rm --no-deps` 로
서므로, 그 축의 장애가 **반입 수용을 막으면** `current`·`pending` 이 옮겨지지 않아 주기 러너 전부가
선다(「끝나지 않은 반입이 있다」). 그 집합의 정본은 `tools/prod-env.sh` 의
`BIDVECTOR_PROD_{BLOCKING,REPORTING}_SERVICES` 두 배열이다. **사용자 경로가 수렴하지 않으면 반입은
그대로 실패한다**(이 PR 전과 같은 거동).

**dry-run 의 DB 줄을 읽는다.** 「데이터 볼륨이 없다(반입 기록은 …)」가 나오면 **멈추고 왜 볼륨이 없는지 먼저
확인한다** — 첫 반입이 아닌데 볼륨이 없다는 것은 누가 `down -v` 를 돌렸거나 프로젝트 이름이 어긋났다는 뜻이고,
그대로 진행하면 빈 DB 위에 뜬다.

**반입은 그 release 를 만든 트리에서 돈다.** 이미지는 manifest 의 ID 로 묶이지만 **compose 파일 셋·포트·볼륨
이름·`mem_limit`·헬스체크와 이 스크립트들 자신은 checkout 에서 읽힌다** — 그래서 preflight 가 HEAD 와 manifest
의 `git_sha` 등식, 그리고 추적 파일 변경 0 을 함께 본다. §2 의 순서대로면 이미 그 커밋이다. 트리가 움직였으면
문면이 보여 주는 커밋으로 돌아간 뒤 다시 돌린다:

```bash
git checkout "$(sed -n 's/^git_sha=//p' "/var/lib/bidvector-v2/releases/${REL}.manifest")"
```

추적되지 않는 파일은 세지 않는다(§2 의 release 와 같은 규칙) — 재현 가능한 provenance 가 필요하면 §2 처럼
깨끗한 clone 에서 release 를 만든다.

**반입 뒤 — `<저장소>` 를 그 release 커밋에 둔다.** **§1.4b 대로면 이 단계는 없다** — release·반입은 `<저장소>` 에서
돈다. 아래는 그것을 어겼을 때의 복구다. 알림 훑기 러너(§9.1)는 `<저장소>` 에서 직접 돌고, 시작 전에
「HEAD == 현재 release 의 `git_sha` · 추적 파일 변경 0」을 단언한다. release·반입을 `<저장소>` 가 아닌 트리(개발
checkout 등)에서 돌렸다면 반입이 **성공한 뒤**(`pending` 이 남아 있으면 반입부터 마친다) `<저장소>` 도 같은 커밋으로
옮긴다 — 안 옮기면 **다음 주기부터 훑기가 멈춘다**.

```bash
git -C <저장소> fetch origin
git -C <저장소> checkout --detach "$(sed -n 's/^git_sha=//p' "/var/lib/bidvector-v2/releases/${REL}.manifest")"
```

_2026-11-22 사건: rel-99f2fb259890 과 rel-5a2f98ba7402 를 개발 checkout 에서 만들고 반입하는 동안 `<저장소>`
(`/srv/bidvector-v2`)는 0479e1ff 에 멈춰 있었다. 옛 트리의 compose 가 새 이미지에 release 설정을 넘기지 않아
2026-11-21 13:30 부터 훑기가 세 번 연달아 기동에서 실패했다(`ReleaseProperties` NPE). 위 두 줄로 옮겨 닫았다._

**반입 뒤 — 운영 자리 사본 갱신.** 이 release 에서 `tools/prod-cert-check.sh`·`tools/prod-alert-telegram.sh` 나
알림 훑기 호출이 바뀌었으면 `/usr/local/lib/bidvector-v2/` 의 사본을 다시 깐다(§「host nginx 조각」의 인증서
감시 · §「주기 실행」의 실패 경보). 사본은 자동으로 따라오지 않는다.

```bash
git diff --name-only "$(sed -n 's/^git_sha=//p' "/var/lib/bidvector-v2/releases/$(cat /var/lib/bidvector-v2/previous 2>/dev/null).manifest" 2>/dev/null || echo HEAD)" HEAD -- tools/prod-cert-check.sh tools/prod-alert-telegram.sh
```

`previous` 에 든 것은 release 이름이다 — 커밋은 그 manifest 가 든다(2026-12-18 반입에서 관측). `previous` 나 그
manifest 가 없으면 `HEAD` 로 물러서 빈 출력이고, manifest 에 `git_sha` 줄이 없으면 git 이 붉게 선다(조용히 넘어가지 않는다).

**반입 뒤 — 이 release 가 표를 들였으면 조사 역할을 다시 친다**(§20.2). 새 표는 `bash
tools/census/apply-readonly-role.sh --apply` 를 다시 칠 때까지 조사 질의에 읽히지 않는다. 안 쳐도
운영은 멀쩡하고 조사 질의만 권한 거절로 서므로 다음 조사 전에 해도 된다 — 통로가 접속할 때마다 그
수와 이 처방을 말한다.

## 4. host nginx 조각 (운영 effect)

**파일 이름은 `zz-bidvector_kr` 이어야 한다.** 이 host 의 443 에는 `default_server` 가 없어서 SNI 없는 요청은 이름
정렬상 첫 443 server 가 받는다. 기존 site 보다 앞에 정렬되는 이름(예: `bidvector_kr`)이면 기존 site 의 기본 대상을
가져간다. `tools/prod-nginx-render.sh` 는 `zz-` 가 아닌 이름을 거부한다.

### 4.1 배치 전 검증 (host 쓰기 0)

```bash
./tools/prod-nginx-check.sh --host-config /etc/nginx --proxy-image "bidvector/proxy:$REL"
```

host 설정을 임시 디렉터리에 복사해 같은 판의 nginx 컨테이너에서 「조각을 넣기 전후로 기존 응답이 같다」와 새
거동(301·ACME·헤더·`/actuator` 404·XFF·429·인증서 검사)을 잰다. 사본은 끝나면 지워진다. exit 0 이 아니면 배치하지
않는다.

### 4.2 첫 발급 전 — 80 만

```bash
./tools/prod-nginx-render.sh --http-only bidvector.kr 28443 /tmp/zz-bidvector_kr
sudo install -d -m 755 /var/www/bidvector-v2-acme
sudo install -m 644 /tmp/zz-bidvector_kr /etc/nginx/sites-available/zz-bidvector_kr
sudo ln -s /etc/nginx/sites-available/zz-bidvector_kr /etc/nginx/sites-enabled/zz-bidvector_kr
sudo nginx -t && sudo systemctl reload nginx
```

`nginx -t` 가 실패하면 reload 하지 않고 링크를 지운다. reload 뒤 **기존 site 를 먼저** 확인한다(브라우저와 `curl -sI`).

### 4.3 인증서 — staging 먼저

> 현행 운영은 구매 인증서다(§4.7). 이 절과 §4.5 의 certbot 경로는 Let's Encrypt 로 옮길 때 쓴다.

DNS 가 이 host 를 가리킨 뒤(§5)에만 된다.

```bash
sudo certbot certonly --webroot -w /var/www/bidvector-v2-acme -d bidvector.kr --staging \
  --email <연락 이메일> --agree-tos --no-eff-email
sudo certbot delete --cert-name bidvector.kr         # staging 인증서를 지운다
sudo certbot certonly --webroot -w /var/www/bidvector-v2-acme -d bidvector.kr \
  --email <연락 이메일> --agree-tos --no-eff-email
```

staging 이 실패하면 실 CA 로 넘어가지 않는다 — 실패를 반복하면 발급 한도에 닿는다.

### 4.4 443 포함 판으로 교체

```bash
./tools/prod-nginx-render.sh bidvector.kr 28443 /tmp/zz-bidvector_kr
sudo install -m 644 /tmp/zz-bidvector_kr /etc/nginx/sites-available/zz-bidvector_kr
sudo nginx -t && sudo systemctl reload nginx
./tools/prod-health.sh --env-file /etc/bidvector-v2/prod.env --public
```

### 4.5 갱신 — reload hook 과 타이머

```bash
sudo install -d /etc/letsencrypt/renewal-hooks/deploy
printf '#!/bin/sh\nnginx -t && systemctl reload nginx\n' | sudo tee /etc/letsencrypt/renewal-hooks/deploy/reload-nginx >/dev/null
sudo chmod 755 /etc/letsencrypt/renewal-hooks/deploy/reload-nginx
systemctl list-timers certbot.timer
sudo certbot renew --dry-run
# `renew --dry-run` 은 **deploy hook 을 돌리지 않는다** — 위에서 만든 reload hook 이 실제로 서는지는
# 따로 본다(둘 중 하나).
sudo /etc/letsencrypt/renewal-hooks/deploy/reload-nginx && echo "hook OK"
# 또는: sudo certbot renew --dry-run --run-deploy-hooks
```

reload 는 같은 nginx 를 쓰는 기존 site 에도 걸린다(graceful — 연결을 끊지 않는다). hook 이 `nginx -t` 를 먼저
보므로 깨진 설정으로 reload 하지 않는다.

**인증서 감시 타이머**(갱신 실패 감지 — 구매 인증서면 임계를 §4.7-4 의 30일로): 하루 한 번 `prod-cert-check.sh bidvector.kr` 를 돌린다(남은 21일
미만이면 exit 1). **검사 자신의 외부 발송은 없다**(R-4) — 남은 일수는 journal 에서 본다.

**그 실패는 운다**(M17/17K). 2026-12-04 까지 이 갈래에만 `OnFailure` 가 없었고, 그 조용한 실패는
**인증서 만료 = 전면 중단**이라 미실행보다 비쌌다. R-4 의 「외부 발송 없음」은 **검사가 사용자에게
무엇을 보내지 않는다**는 뜻이고, `OnFailure` 가 띄우는 것은 **운영 경보**다 — §9.5 가 세운 그 가름을
이 갈래에도 적용한다(통로·자격은 그대로이고 **새 자격이 0** 이다). 아래 drop-in 하나를 함께 깐다.

**먼저 스크립트를 운영 자리로 복사한다.** 작업 트리(`/home/deploy/project/bid-vector-v2`)를 그대로 가리키면
안 된다 — 그 트리는 레인들이 브랜치를 바꾸는 공유 자리이고, 거기에 쓸 수 있는 누구든 이 unit 이 실행하는
내용을 바꿀 수 있다. 반입한 release 의 커밋에서 한 번 복사하고, 소유자는 root 로 둔다.

```bash
sudo install -d -m 755 /usr/local/lib/bidvector-v2
sudo install -m 755 -o root -g root tools/prod-cert-check.sh /usr/local/lib/bidvector-v2/prod-cert-check.sh
```

이 검사는 **root 가 필요 없다**(443 에 붙어 인증서를 읽을 뿐이다) — unit 도 일반 사용자로 돌린다.

> `User=` 에는 **§1 에서 반입을 돌린 사용자**를 적는다. 그 절들은 `$USER` 로 쓰고 여기는 리터럴이라 — 이 host 에서는
> 둘 다 `deploy` 다. 다르면 **두 자리를 함께** 바꾼다(아래 unit 과 §「주기 실행」의 unit).

```ini
# /etc/systemd/system/bidvector-cert-check.service
[Unit]
Description=bidvector 인증서 잔여일 검사

[Service]
Type=oneshot
User=deploy
ExecStart=/usr/local/lib/bidvector-v2/prod-cert-check.sh bidvector.kr
```

```ini
# /etc/systemd/system/bidvector-cert-check.timer
[Unit]
Description=bidvector 인증서 잔여일 검사 — 매일

[Timer]
OnCalendar=*-*-* 09:00 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

```ini
# /etc/systemd/system/bidvector-cert-check.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**`10-defer.conf` 는 두지 않는다.** `prod-cert-check.sh` 에 미룸 코드가 없다 — `1`(임계 미달 또는
SAN 불일치)과 `2`(판독 불가) **둘 다 울어야 한다.** 빈 drop-in 을 두면 뒷사람이 「이 검사에도 미룸이
있나」로 읽는다. 끄는 법과 걸렸는지 보는 줄은 §9.5 와 같다.

**켜는 단계**(이것이 없으면 타이머는 영영 돌지 않고 journal 도 비어 있다 — 「갱신 실패 감지」가 설치되지
않은 채 조용한 초록이 된다):

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now bidvector-cert-check.timer
systemctl list-timers bidvector-cert-check.timer   # NEXT 가 비어 있지 않아야 한다
sudo systemctl start bidvector-cert-check.service  # 한 번 즉시 돌려 결과를 본다
```

확인: `journalctl -u bidvector-cert-check --since -2d`.

### 4.6 HSTS 값을 올릴 때

지금 값은 `max-age=86400`(하루)이고 `includeSubDomains`·`preload` 는 없다 — 되돌리기 어려운 쪽을 피한
출발값이다. **반입 뒤 2주 동안 인증서 갱신과 https 접속이 안정되면** 올리는 것을 검토한다(운영자 결정).

올릴 때 **고칠 자리는 넷**이다 — 선언 하나와 그것을 단언하는 게이트 셋:

| 자리 | 무엇 |
|---|---|
| `docker/proxy.prod.Caddyfile` | 실제로 보내는 값 |
| `tools/prod-proxy-sites-check.sh` · `tools/prod-health.sh` · `tools/prod-nginx-check.sh` | `EXPECT_HSTS` — 그 값을 단언한다 |

한쪽만 고치면 게이트가 붉어진다(fail-closed — 틀린 채 반입되지는 않는다). 넷을 같은 커밋에서 바꾸고
`prod-nginx-check.sh` 를 한 번 돌려 확인한다.

### 4.7 구매 인증서 — 운영 현행 (2026-11-02 첫 반입)

첫 반입은 §4.3~4.5(certbot) 대신 **운영자가 구매한 DV 인증서**(GoGetSSL, 기존 site 와 같은 방식)로 열었다.
그래서 §4.3·§4.5 의 certbot 발급·갱신 hook 은 쓰지 않는다 — 갱신은 **만료 전 운영자 수작업**이다.

1. 확인(배치 전): 키 ↔ 인증서 공개키 일치 · `openssl verify -untrusted <all.crt> <crt>` OK · SAN 에 `DNS:bidvector.kr`.
2. 배치: `/etc/gogetssl/bidvector.kr_<주문번호>.{all.crt,crt}.pem`(0644) · `….key.pem`(**0600**). 원본 사본의 키도 0600 으로.
3. 조각: §4.4 와 같이 렌더한 뒤 **인증서 두 줄만** 바꾼다 — `ssl_certificate` → `….all.crt.pem` ·
   `ssl_certificate_key` → `….key.pem`. 나머지 줄(헤더·유량 제한·XFF)은 그대로다. §4.1 은 **렌더 원본**을 재고
   손으로 바꾼 두 줄은 재지 않는다 — 그 두 줄은 배치 때 `sudo nginx -t` 와 배치 뒤 `prod-cert-check.sh` 가 거른다.
4. 감시: §4.5 의 감시 unit `ExecStart` 끝에 **`--min-days 30`** 을 붙인다 — 구매 인증서는 자동 갱신이 없으므로 21일이 아니라
   한 달 앞에서 붉게 한다(재발급·검증에 시간이 든다).
5. 교체: 새 파일을 **새 이름**(주문번호가 다르다)으로 놓고 조각의 두 줄을 바꾼 뒤 `sudo nginx -t && sudo systemctl
   reload nginx` → `./tools/prod-cert-check.sh bidvector.kr` 로 서빙 인증서의 남은 일수를 확인한다. 옛 파일은 그 뒤 지운다.

나중에 certbot 으로 옮길 때는 §4.2 → §4.3(staging 먼저) → §4.4 → §4.5 순서이고, 감시 임계는 기본값(21)으로 돌린다.

## 5. DNS 전환 체크리스트 (운영자)

1. 전환 **하루 전**: 기존 레코드가 있으면 TTL 을 300 으로 낮춘다.
2. `bidvector.kr` **A** 레코드 → host 의 공인 IPv4.
3. **AAAA 는 두지 않는다** — 조각의 443 은 IPv4 만 듣는다(IPv6 443 을 열면 그 주소족에서 기존 site 이름까지 받는다).
4. 선택: CAA — **실제 발급 기관**을 적는다. 구매 인증서(§4.7)를 쓰는 동안 `letsencrypt.org` 만 적으면 재발급이
   막힌다(기관의 CAA 식별자는 그 기관 안내를 따른다). 확신이 없으면 두지 않는다.
5. 확인: `dig +short bidvector.kr A` 가 공인 IP 하나 · `curl -sI http://bidvector.kr/` 가 301.
6. 그 뒤 §4.3 발급 → §4.4.

## 6. 인증서 장애 대응

| 증상 | 먼저 볼 것 | 조치 |
|---|---|---|
| exit 1 「남은 일수」 — **구매 인증서(§4.7, 현행)** | 만료일 `openssl x509 -enddate` | 재발급·구매 → §4.7-5 교체 |
| `prod-cert-check` exit 1 「남은 일수」 — certbot | `systemctl status certbot.timer` · `journalctl -u certbot` | `sudo certbot renew --dry-run` 으로 원인 → 고친 뒤 `sudo certbot renew` |
| exit 1 「SAN 에 … 없다」 | 다른 site 인증서가 나온다 — `ls /etc/nginx/sites-enabled/` 이름 정렬 | 조각 이름이 `zz-` 인지 · server_name |
| 파일은 갱신됐는데 서빙 인증서가 옛것 | reload hook 실행 여부 | `sudo nginx -t && sudo systemctl reload nginx` |
| HTTP-01 실패 | 80 이 이 host 에 오는지(Windows 포워딩·DNS) · `/.well-known/acme-challenge/` 가 301 이 아닌지 | §1.2 · §5 |
| exit 2 | 443 에 TLS 가 서지 않았다 | `sudo nginx -t` · `systemctl status nginx` |

발급 한도: 같은 이름의 실패를 반복하지 말고 `--staging` 으로 원인을 먼저 찾는다.

## 7. 되돌림

> **주의(M18/18E) — 상태 어휘를 넓힌 뒤의 되돌림은 비대칭이고, 판정은 타임라인 한 자리다.**
> 「입찰함에서 빼기」가 들어간 판 뒤로 그 어휘의 행이 생겼으면 **그 낱말을 모르는 판으로 가면 안 된다** —
> 그 판은 그 행을 읽지 못한다. 세는 질의는 둘이지만 **판정은 ② 하나**다.
>
> ① **건의 현 상태** — 그 상태의 건 수. ② **타임라인의 줄** — 그 낱말이 든 전이 줄의 수.
>
> **먼저, 그 어휘를 모르는 판으로의 이미지 되돌림은 §7.3 의 마이그레이션 가드에 막힌다** — 18E 가 V35 를
> 실었으므로 **그 낱말을 모르는 판은 모두 V35 앞**이고, `_prod_migrations_lost` 는 되돌릴 판에 **없는**
> 마이그레이션이 있을 때 거는 술어라 그 되돌림은 반드시 걸린다(어휘 행 수와 무관하다 — manifest 의
> 마이그레이션 차이만 본다). 마이그레이션 차이가 0 인 되돌림은 §7.1 의 길이고 이 소절이 묻는 것이 아니다.
> 그래서 아래 판정이 고르는 것은 「되돌릴까」가 아니라 **forward-fix 를 어느 꼴로 하는가**이고, 그 밖의
> 길은 **백업 복원**(§7.3) 하나다 — 아래 「주의(M19/19D)」가 19D 에 대해 적는 것과 같은 사실이다.
>
> **② 가 0 이면** 빼기가 한 번도 없었다는 뜻이고(그러면 ① 도 0 이다) 그 어휘를 **코드에서 걷어낸**
> forward-fix 로 가면 된다. 넓어진 제약만 남는 것은 무해하다.
> **② 가 0 이 아니면 그 어휘를 걷어낼 수 없다** — 그 건들의 타임라인 조회가 그 낱말을 모르는 판에서
> 계속 실패하고, 그 표는 추가 전용이라 그 수를 0 으로 만들 수 없다. 그때의 길은 그 어휘를 **아는 채로**
> forward-fix 하거나 **백업을 복원**하는 것이다.
>
> **① 을 세는 쓸모는 피해의 크기다.** 빼는 전이가 건의 갱신과 타임라인 줄을 한 트랜잭션에 쓰므로
> ① 이 0 이 아닌 적이 있었다면 ② 는 이미 0 이 아니다 — 그래서 ① 은 판정의 조건이 되지 못한다.
> 그래도 그 어휘를 모르는 판을 띄워야만 하는 때에, ① 이 남아 있으면 실패가 그 계정의 입찰함 목록 ·
> 그 건의 읽기 · 그 공고를 **다시 담기**와 공고 조회를 지나는 **전 계정의 알림 훑기**까지 번지고(훑기의 후보 질의에는
> 상태 축이 없어 그 한 행이 한 번의 훑기 전체를 멈춘다), 그 건들을 입찰함으로 되살려 ① 을 0 으로
> 만든 뒤라면 실패가 그 건들의 타임라인 조회로 좁아진다. 되살리는 일은 사용자 조작이다 — 운영 DB 에
> 손으로 쓰지 않으며, 그 조작 자체가 ② 의 수를 더 올린다.
>
> **이 어휘를 처음 든 release 가 빼는 조작까지 싣는다** — M18 은 한 번에 반입하기로 했으므로
> (운영자 결정 2026-12-09) 서버 걸음과 화면 걸음이 같은 release 에 든다. 그러므로 **그 release 부터 곧바로**
> 잔재가 생길 수 있다고 보고 ② 를 센다(앞 판은 「처음 든 release 에는 조작이 화면에 없다 · 잔재는 화면
> 걸음이 든 release 부터」라 적었는데, 걸음을 나눠 반입하는 세계의 이야기였다). 세는 질의는 아래 소절이
> 싣고, 실패하는 읽기의 전수는 `reports/evidence/m18/18e/rollback.md` 가 든다.

**M18/18E 잔재를 세고 판정한다.** ① 은 `bid_case` 의 현 상태가 `REMOVED_FROM_BID_BOX` 인 건 수,
② 는 `bid_case_transition` 에서 그 낱말이나 빼기·되살리기 명령이 든 전이 줄의 수다. `<저장소>` 가 현재
release 커밋이고 이 SQL 파일이 HEAD 에 있는 release 커밋에서 다음 한 호출로 실행한다.

```bash
cd <저장소>
bash tools/census/run-readonly.sh tools/census/bid-case-removal-rollback.sql
```

표준 출력은 ① · ② 차례의 수 두 줄이다(통로가 표준 오류에 찍는 자세 줄은 따로다). **판정은 둘째 수 ② 하나다.** ② 가 0 이면 그 어휘를 걷어낸 forward-fix 로 가면 되고,
0 이 아니면 그 어휘를 **아는 채로** forward-fix 하거나 백업을 복원한다. 첫째 수 ① 은 피해의 크기일 뿐 판정의 조건이 아니다.
(**그 어휘를 모르는 판으로의 이미지 되돌림은 두 갈래 어디에도 없다** — 그 판은 모두 V35 앞이라 §7.3 의
마이그레이션 가드에 걸린다. 위 인용 블록과 아래 「주의(M19/19D)」가 같은 사실을 적는다.)

```sql
-- ① 현 상태의 잔재 — **피해 범위를 가른다**. 사용자 조작으로 0 이 될 수 있다
--    (그 건들을 입찰함으로 되살리면 된다). 되돌림의 조건이 아니다.
SELECT count(*) FROM bid_case WHERE state = 'REMOVED_FROM_BID_BOX';

-- ② 타임라인의 잔재 — **이것이 판정이다**. append-only 라 0 으로 만들 수 없다.
--    되살려도 줄이 하나 더 늘 뿐이고, ① 을 0 으로 만드는 조치가 이 수를 더 올린다.
SELECT count(*) FROM bid_case_transition
 WHERE 'REMOVED_FROM_BID_BOX' IN (from_state, to_state)
    OR command IN ('REMOVE_FROM_BID_BOX', 'RESTORE_TO_BID_BOX');
```

> **주의(M19/19D) — 알림 종류 어휘를 넓힌 뒤에는 먼저 막히는 것이 가드다.**
> 19D 는 V37 을 싣는다. 그래서 **반입 뒤에는 이미지 되돌림 자체가 §7.3 의 마이그레이션 가드에
> 막힌다** — `_prod_migrations_lost` 가 되돌림 스크립트와 반입 스크립트 **둘 다**에서 exit 3 으로
> 멈추고, 그 술어는 manifest 의 마이그레이션 차이만 보므로 **알림 행 수와 무관하게** 걸린다(19A 의
> V36 이 같은 사실을 요건 수집 절에 적었다). **아래 세는 질의는 그 가드를 지나는 길이 아니다** —
> 길은 §7.3 의 둘뿐이다: **forward-fix**(고친 새 release 로 앞으로 간다) 또는 **백업 복원**.
>
> **아래 판정이 필요한 세계는 하나다** — forward-fix 로 가되 **그 종류를 코드에서 걷어내는** 경우다.
> 그러면 그 종류를 모르는 코드가 V37 스키마 위에서 돈다(스키마는 앞선 채로 남는다). 백업 복원은
> 스키마와 행을 함께 되돌리므로 이 판정이 필요 없다.
>
> **그때 실패하는 자리는 하나다** — **그 행이 결과에 드는 알림함 목록 요청**이 종류를 복원하지
> 못한다. 안읽음 배지(계수)와 읽음 처리, 그리고 그 행이 결과에 들지 않는 페이지·필터는 멀쩡하다.
> 훑기 · relay · 보존 · 계정 파기는 이 표의 종류를 읽지 않는다. 넓어진 CHECK 만 남는 것은 무해하다.
> **판정은 그 행 수 하나다.**

**M19/19D 잔재를 세고 판정한다.** `<저장소>` 의 HEAD 가 **19D 를 실은 release 커밋**이어야 한다(그
통로는 커밋된 blob 을 보낸다) — §7.1 의 `git checkout` 으로 트리를 옮기기 **전에** 센다. 질의 전문은
그 파일 하나가 든다 — 같은 글자를 두 자리에 두면 갈릴 자리가 생긴다.

```bash
cd <저장소>
bash tools/census/run-readonly.sh tools/census/notification-kind-rollback.sql
```

표준 출력은 수 **한 줄**이다. **0 이면** 그 종류를 걷어낸 forward-fix 로 그대로 가면 된다. **0 이 아니면**
길이 둘이다 — ⓐ 그 종류를 **아는 채로** forward-fix 한다(코드에서 걷어내지 않는다 — 가장 싸고, 지우는
걸음이 없다) ⓑ 행을 지우고 걷어낸다(아래).

> **ⓑ 행을 지우는 선택은 걸음에 순서가 있다.** 위 18E 의 타임라인과 달리 알림 표는 추가 전용이
> 아니다(소유자 연결의 `DELETE` — 앱 역할에는 그 권한이 없다). 지운 항목은 돌아오지 않으므로 이
> 선택은 **운영자의 것**이다. 순서가 중요한 이유는 **어느 판의 훑기가 도는가**다 — 그 종류를
> **아는 판**이 떠 있는 동안에는 훑기가 그 행을 **다시 적고**(그 공고가 여전히 취소이고 건이
> 입찰함 안이면), 전환한 뒤의 **모르는 판**은 다시 적지 않는다.
>
> ① **훑기 타이머를 멈춘다** — `sudo systemctl stop bidvector-notification-sweep.timer`(그 unit 은
>    §9.2 가, 켜고 확인하는 줄은 §9.3 이 싣는다). 멈추지 않으면 ② 와 ④ 사이에 한 번 발화해 지운
>    행이 되살아난다. **이미 돌고 있는 run 이 없는지도** 본다 —
>    `systemctl show -p ActiveState --value bidvector-notification-sweep.service` 가 `inactive` 도
>    `failed` 도 **아니면** 기다린다. 그 unit 은 `Type=oneshot` 이라(§9.2) 도는 동안의 상태가
>    `activating` 이고 **`active` 는 어느 순간에도 나오지 않는다** — `active` 와의 등식으로 물으면 도는
>    run 이 있어도 「없다」로 읽힌다. 타이머를 멈춰도 이미 시작된 run 은 끊기지 않는다. 셸에서 직접 부른
>    run(§9.1)은 이 unit 밖이라 어느 `systemctl` 술어로도 보이지 않는다 — 그 길은 unit 을 깔기 **전**의
>    확인용이고(§9.1), 타이머 run 과 겹치는 자리는 잠금이 든다.
> ② 위 세는 질의로 **센다**.
> ③ **지운다** — 소유자 연결이고, 되돌릴 수 없다.
> ④ **전환 직전에 다시 센다 — 0 이어야 한다.** ① 을 빠뜨렸거나, ① 뒤에 도는 run 이 끝나며 다시
>    적었거나, **재부팅으로 타이머가 돌아왔으면**(`stop` 은 `enable` 을 바꾸지 않는다) 여기서 0 이
>    아니다.
> ⑤ 전환 뒤 타이머를 **다시 켠다** — `sudo systemctl start bidvector-notification-sweep.timer`
>    (§9.3 의 `list-timers` 로 `NEXT` 가 비어 있지 않은지 본다).
>
> ④ 를 빠뜨린 채 전환하면 그 계정들의 알림함 **목록**만 실패하고 배지 · 로그인 · 다른 화면은
> 멀쩡해 **발견이 늦는다**.

**M16/16E 보다 앞선 release 로 되돌릴 때는 선행 걸음이 하나 있다 — 아래 명령보다 먼저 한다.**
그 release 의 compose 는 ml-serving 을 `profiles: ["ml"]` 뒤에 두므로 `up -d` 가 **떠 있는 그 컨테이너를
내리지 않는다**(실측: profile 없는 정의로 올린 뒤 profile 붙은 정의로 `up -d` 하면 `ps` 에 그대로
`running` 이다). 그 release 의 `prod-health.sh` 는 기동 서비스 집합을 `app,postgres,proxy,web` 과
**등식**으로 보므로 그 잔존 하나에 붉고, 되돌림은 `_deploy_failed` 로 끝나 `current` 가 옮겨지지 않는다.
**지금 판의 health 가 기록 축에 관대해진 것(§3)은 여기에 도움이 되지 않는다 — 되돌림은 옛 판의 health 가
판정한다.** 그래서 먼저 그 서비스를 내리고 지운다(실측: `stop`+`rm -f` 뒤 `ps` 에서 사라지고, 옛 정의의
`up -d` 는 다시 띄우지 않는다).

```bash
cd <저장소>
(
  set -euo pipefail
  . tools/prod-env.sh
  ENVF=/etc/bidvector-v2/prod.env S=/var/lib/bidvector-v2
  rel="$(cat "$S/current" 2>/dev/null || true)"; _prod_valid_tag "$rel" || { echo "반입 기록이 손상됐다"; exit 3; }
  export BIDVECTOR_RELEASE_TAG="$rel"
  C=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
  "${C[@]}" stop ml-serving
  "${C[@]}" rm -f ml-serving
  "${C[@]}" ps
)
```

이 블록은 **checkout 전 트리**(= 지금 떠 있는 release 의 커밋)에서 돌린다 — 되돌릴 release 의 트리에서는
그 서비스가 `profiles: ["ml"]` 뒤라 compose 의 모델에 없고 `stop ml-serving` 이 「no such service」로
끊긴다. 순서는 **① 이 블록 → ② §7.1 의 dry-run·`git checkout` → ③ `--apply`** 다. §7.1 로 바로 들어가
checkout 을 먼저 했다면 그 커밋에서 이 블록을 치지 말고, 지금 release 의 커밋으로 돌아와 ① 부터 한다.

프로젝트 이름은 **래퍼가 준다**(`BIDVECTOR_PROD_COMPOSE` — 손으로 적지 않는다). 운영 env 파일은
건드리지 않는다: 이 slice 는 그 파일에 키를 더하지 않았으므로 **지울 줄이 없다**(16E 수정 r1 — 키를
두었던 판에서는 그 줄 삭제가 또 하나의 선행 걸음이었다).

### 7.1 이미지 (마이그레이션 차이 0)

```bash
./tools/prod-rollback.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2           # dry-run
# 머리줄의 「되돌림 <어디서> → <어디로>」를 읽는다. 트리가 그 release 의 커밋이 아니면 dry-run 의
# 마지막 줄이 필요한 checkout 을 그대로 보여 준다 — 그것을 붙여 넣고 다시 dry-run 한 뒤 apply.
git checkout <dry-run 이 보여 준 커밋>
./tools/prod-rollback.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --apply
```

**되돌림도 「그 release 의 트리」에서 돈다**(§3 의 마지막 주와 같은 이유 — 배선은 checkout 에서 읽힌다).
되돌릴 release 의 `git_sha` 가 지금 HEAD 가 아니면 `prod-rollback.sh` 는 **exit 2** 로 멈추고 필요한
`git checkout` 을 문면에 보인다 — **스크립트가 checkout 을 대신하지 않는다**(무엇이 바뀌는지 보고 사람이 한다).
dry-run 은 그 커밋 전에도 돌려 머리줄의 from/to 를 먼저 읽을 수 있다. checkout 뒤에는 **그 release 와 함께
나간 판의 스크립트**가 돈다(그것이 그 release 의 배선이다). 되돌린 뒤 트리는 그 커밋에 머문다 — §9 의 주기
러너가 `current` 와 같은 커밋을 요구하므로 그래야 타이머가 계속 돈다. forward-fix 로 나올 때 `git switch main`
으로 돌아간다.

직전 release(`previous`)로 `prod-deploy.sh` 를 다시 부른다 — 같은 preflight·백업·헬스. 그때 「되돌림이 보았던
떠 있는 release」를 `--expect-running` 으로 함께 넘기고, 반입이 잠금을 다시 쥔 자리에서 대조해 그 사이 다른
반입이 끝났으면 멈춘다. **되돌림이 자동으로 넘긴다 — 운영자가 손으로 줄 일은 없다.**

> 반입·되돌림·**주기 러너**(§9)는 **프로젝트와 상태 디렉터리에 잠금**을 건다. 그래서 반입이 도는 동안에는
> dry-run 도 `exit 2` 로 거절된다 — 그때 「지금 무엇이 떠 있나」는 `cat /var/lib/bidvector-v2/current`(그리고
> 끝나지 않은 반입이면 `.../pending`)로 본다. 셋 다 기다리지 않으므로 교착은 생기지 않는다.
>
> 프로젝트 잠금의 자리는 `/run/lock/bidvector-v2/prod.<프로젝트>.lock` 으로 **고정**이다 — 환경변수에서
> 오지 않는다. `TMPDIR` 아래였던 앞 판은 그 변수가 다른 두 셸이 서로 다른 파일을 잠가 동시 반입이
> 열렸다. systemd unit 에 `PrivateTmp=yes` 를 붙여도 이 자리는 unit 안팎이 같은 파일을 본다 — 그 설정이
> 가리는 것은 `/tmp` 와 `/var/tmp` 뿐이다. 반대로 `ProtectSystem=strict` 처럼 `/run` 을 읽기 전용으로
> 만드는 설정을 더한다면 **이 디렉터리를 `ReadWritePaths=` 에 넣는다** — 없으면 잠금을 열지 못해
> 반입·되돌림은 `exit 2`, 주기 러너는 `exit 3` 이다.

> **반입·되돌림이 `exit 2` 인데 반입·되돌림이 돌고 있지 않다면 주기 러너를 본다.** 러너도 같은 잠금을
> 쥐고(§9.1), 매달리면 그동안 이 두 경로가 막힌다.
> ```bash
> fuser -v /run/lock/bidvector-v2/prod.bidvector-v2-prod.lock   # 누가 쥐고 있나
> systemctl status bidvector-notification-sweep                  # 러너면 여기 보인다
> sudo systemctl stop bidvector-notification-sweep               # 멈추면 fd 가 닫히고 잠금이 풀린다
> ```
> unit 의 `TimeoutStartSec=`(§9.2)이 상한을 지므로 이 손질이 필요한 경우는 상한 안에서 급한 때뿐이다.
> 러너를 멈춘 뒤에는 일회 컨테이너가 남았는지 본다 — **멈춘 것까지** 센다.
> ```bash
> docker ps -a --filter name=<프로젝트>-app-run
> docker rm -f <프로젝트>-app-run-sweep   # 남아 있으면
> ```
> 러너 자신도 시작 전에 같은 잔존을 세고 0 이 아니면 `exit 3` 으로 돌지 않는다(§9.1) — 치우지 않으면
> 다음 주기부터 훑기가 멈춘 채로 있다. 신호로 끝난 run 은 자기 일회 컨테이너를 스스로 치운다.

> **두 번째 되돌림의 대상은 「직전」이 아니라 「방금 떠난 쪽」이다.** A→B 뒤 되돌리면 B→A 가 되고
> `previous` 는 B 가 된다 — 거기서 또 되돌리면 **B 로 간다**(마이그레이션 차이가 없으면 가드도 울지
> 않는다). dry-run 이 기본이고 머리줄에 `== 되돌림 <어디서> → <어디로>` 를 찍는다 — **그 줄을 읽고**
> apply 한다. 더 옛 release 로 가려면 `prod-deploy.sh --release <그것>` 을 쓴다.

### 7.2 반입이 실패했을 때 (가장 급한 경우)

`prod-deploy.sh` 가 `up` 또는 헬스에서 실패하면 **컨테이너는 새 release 이고 마지막으로 성공한 것은 옛
release** 다. 그 사이 상태는 `<state>/pending` 에 남는다 — 실패 문면이 그 자리와 다음 명령을 함께 보인다.

```bash
./tools/prod-rollback.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2           # dry-run
./tools/prod-rollback.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --apply
```

여기서도 **돌아갈 release 의 트리**가 필요하다(§7.1) — 반입이 실패한 직후 트리는 새 release 의 커밋이므로,
dry-run 이 보여 주는 `git checkout` 을 먼저 하고 apply 한다. 급한 순간의 한 단계지만 그것이 없으면 옛 이미지가
**새 커밋의 배선**으로 뜬다.

되돌림은 `pending` 을 「떠 있는 것」으로 보고 마지막으로 성공한 release 로 간다. **새 release 가
마이그레이션을 실었으면 여기서도 exit 3 으로 멈춘다**(아래 「DB 를 넘는 경우」) — 그 검사는 `prod-deploy.sh --release <옛것>`
으로 직접 부르는 길에도 걸려 있어, 가드를 우회하는 경로가 없다.

첫 반입이 실패했다면 되돌릴 이전이 없다 — 스택을 내리고(`down`) 원인을 고친 뒤 다시 반입한다.

### 7.3 DB 를 넘는 경우 — 멈춘다

현재 release 가 직전에 없는 마이그레이션을 실었으면 `prod-rollback.sh` 는 **exit 3** 으로 멈추고 반입 직전 백업
경로를 보인다. 이미지만 되돌리면 옛 app 이 새 스키마 위에서 뜬다. 선택은 둘이고 **운영자 결정**이다:

- **forward-fix**(정본, 6B-2 runbook §1): 고친 release 를 새로 만들어 반입한다.
- **백업 복원**: 반입 직전 백업을 6B-2 runbook §3 절차로 복원한다 — **그 사이의 쓰기를 잃는다.** 이 slice 는 이
  경로를 자동화하지 않는다.

### 7.4 host nginx 조각

```bash
sudo rm /etc/nginx/sites-enabled/zz-bidvector_kr
sudo nginx -t && sudo systemctl reload nginx
```

기존 site 는 조각 배치 전과 같은 상태로 돌아간다(조각은 기존 파일을 고치지 않았다).

## 8. 백업과 복구

- 반입마다 직전 백업이 `/var/lib/bidvector-v2/backups/` 에 남는다(`index` 에 release 와 경로).
- **정기 백업은 `tools/prod-backup.sh` 가 뜨고 host 타이머가 거는 것이 M17/17J 다**(§8.7 — unit·timer·
  활성화 · 보관 · 끄는 법). 그 래퍼가 `tools/db-backup.sh` 를 감싸 잠금·반입 트리 단언·읽기 점검·
  직전 벌 대비 비교·여유 공간 하한·보관 정리를 더한다. **설치·활성화는 운영자**다(`sudo`) — 저장소에
  wiring 이 있다는 것과 이 host 에 걸려 있다는 것은 다르다. 걸리지 않은 동안의 손실 구간은 §8.4 다.
- 정기 백업의 이름 꼴은 `<KST 시각>-scheduled` 이고 반입 백업은 `<KST 시각>-pre-<release>` 다.
  **보관 정리는 정기 꼴만 본다** — 반입 백업은 되돌림의 원천이라 지우지 않는다(§8.7).
- 복원 리허설은 6B-2 runbook §4 의 절차다(자기 생성 컨테이너에만 쓴다 — 운영 컨테이너를 건드리지 않는다).

아래 §8.1~§8.6 의 수는 **2026-12-01 리허설(17G)의 실측**이다. 재지 못한 칸은 비우고 사유를 적었다.
**이 절은 SLO 를 세우지 않는다** — 파일럿의 전수 기록이 쌓이기 전에는 목표를 수로 적지 않는다(리뷰 §6.3 E).

### 8.1 백업 한 벌이 성한지 먼저 본다 (운영 무접촉 · 2 ~ 4 분)

되살리기로 결정하기 **전에** 그 백업이 실제로 복원되는지 본다. 그 절차는 **스크립트 하나**다 —
`tools/prod-restore-check.sh`. 앞 판은 이 자리에 일곱 줄의 셸 토막을 두었고, 그 토막은 네 라운드 동안
셸 의미론에서 매번 **새 구멍 하나**를 냈다(`ps -q` 가 멈춘 컨테이너를 숨긴다 · 텍스트 추출이 주석의 옛
핀을 집는다 · 대화형 셸에서 `${X:?}` 가 그 줄만 실패하고 다음 줄이 **빈 이미지로** 돈다). 산문 안에서는
가드가 잡는 것이 **줄 문자열의 등식**뿐이고 거동이 아니다 — 지금은 네 갈래와 치움이
`tools/prod-guards-check.sh` 의 가짜 `docker` 앞에서 **실행으로** 잠긴다.

`<저장소>` 는 §1 대로 **반입 트리**다(그 스크립트가 컨테이너를 못 찾았을 때 읽는 compose 가 그 트리의
파일이다 — 브랜치가 움직이는 개발 checkout 에서 펴면 그 판의 핀을 집는다).

```bash
cd <저장소>
./tools/prod-restore-check.sh --backup-dir /var/lib/bidvector-v2/backups/<백업 디렉터리>
echo "exit=$?"
```

**그 스크립트가 하는 일.** 전부 운영 무접촉이다 — 운영 컨테이너는 조회만 하고, 만드는 것은 사본
컨테이너 하나와 그 익명 볼륨이며 끝에 **자기 라벨로** 지운다. 사본은 `--network none` 이고 host 포트를
publish 하지 않는다.

| 걸음 | 무엇 |
|---|---|
| ① 백업 디렉터리 | `roles.sql`·`db.dump`·`manifest.json` 셋이 읽히는가(바이트 대조는 `db-restore.sh` 가 한다 — 두 번째 구현을 두지 않는다) |
| ② 여유 공간 | **복원본이 들어갈 자리는 docker 의 데이터 root** 다. 그 자리를 `docker info` 에게 묻고 「덤프 MB × 14」가 드는지 본다(17G 실측: 덤프 404,636,269 바이트 → 복원본 2,656 MB ≈ 6.6 배. 두 배 여유에 여유를 둔 배수다) |
| ③ 사본 격리 | 사본 이름을 **리허설 라벨이 없는** 컨테이너가 쥐고 있으면 **손대지 않고** 끝낸다(`9`). 라벨이 있고 **멈춰 있으면** 앞 시도의 잔존이므로 치우고 이어 간다 — 조건은 **라벨의 존재**이고 값이 아니다(값 등식으로 보면 앞 시도의 잔존을 영원히 치울 수 없고, 그 자리는 장애 한가운데의 막다른 길이다). 라벨이 있고 **도는 중이면 지우지 않는다**(`11`) |
| ④ 이미지 참조 | 운영과 **같은 참조**(digest 핀)를 네 갈래로 얻는다 — 아래 표 |
| ⑤ 복원·등식 | `tools/db-restore.sh` 가 복원하고 측정을 맞춘다(측정 **개수**는 그때 manifest 가 든 수라 문서에 박지 않는다) |
| ⑥ 판정 | **끝 줄을 읽어** 「전부 일치」와 「비교 불가」를 **종료 코드로** 가른다 |
| ⑦ 치움 | 이 run 의 라벨로 고른 컨테이너를 `docker rm -f -v` 한다(trap — 실패 경로에서도 돈다) |

**이미지는 운영과 같은 참조여야 한다.** 떠 있는 태그로 복원하면 다른 빌드로 떠 세션 설정이 갈리고
지문이 **거짓으로** 어긋날 수 있다(`OPEN-M16-BACKUP-DIGEST-SESSION-SETTINGS` — 그때 처방이 「복원본을
쓰지 않는다」이므로 되돌림이 급한 순간의 거짓 경보다). 문서에 digest 를 박으면 낡으므로 **뽑아 쓴다**.

| 갈래 | 상태 | 어디서 읽는가 |
|---|---|---|
| **A** | 운영 postgres 가 도는 중 | 그 컨테이너의 `.Config.Image` |
| **B** | **멈춤**(이 절을 펼 개연이 가장 큰 순간) | 같은 자리 — `ps -q` 는 도는 것만 내므로 **`-aq`** 로 묻는다 |
| **C** | 컨테이너가 아예 없음 · 또는 그 참조가 태그뿐 | 반입 트리 compose 의 postgres `image:` 를 **구조로** 읽는다(`config --no-interpolate --format json`. `grep` 으로 긁으면 주석 줄의 옛 핀이나 다른 서비스의 postgres digest 를 조용히 집는다) |
| **D** | 둘 다 없음 · digest 핀이 아님 · **보간 꼴**(`${…}`) | **복원을 시작하지 않는다** — 사유를 문면으로 낸다. 앞 판은 `&&` 이음이 그 단락을 만들었고 지금은 **구조**가 만든다(그 분기 뒤에 복원 줄이 없다) |

**종료 코드** — 판정을 코드로 읽는다(문면을 파싱하지 않는다). `db-restore.sh` 는 복원 경로에서
「전부 일치」와 「비교 불가」를 **둘 다 `0`** 으로 끝내고 사실은 끝 줄에만 있다(그 선택의 사유는 그
파일에 있다: 적법한 옛 백업의 복원이 「실패」로 읽히는 자리가 되돌림이 급한 순간이다).

| 코드 | 뜻 |
|---|---|
| `0` | **측정 전부 일치** — 그 백업은 성하다 |
| `2` | **미뤘다** — 다른 복원 점검이나 **보관 정리**가 돌고 있다(잠금 경합). 그 run 이 끝난 뒤 다시 |
| `3` | 전제 실패 — 인자 · 백업 디렉터리 · 여유 공간 · **D 갈래** · 잠금 자리의 소유·권한 · 앞 시도의 사본을 치우지 못했다 |
| `4` | **비교 불가** — 복원은 성공했고 표 내용 지문만 옛 꼴이라 그 축을 재지 않았다. 행 수와 나머지 측정은 등식이다(6B-2 runbook §3) |
| `5` · `6` · `7` | `db-restore.sh` 의 `1`(복원 실패·등식 어긋남) · `2`(도구 부재) · `3`(대상 오류) |
| `8` | 모르는 코드 — `db-restore.sh` 의 넷 밖 |
| `9` | 사본 이름을 **리허설 라벨이 없는** 컨테이너가 쥐고 있다 — 손대지 않았다. 컨테이너가 **있는데 라벨을 읽지 못한** 경우도 여기 온다(남의 것일 수 있다) |
| `10` | 복원은 끝났는데 판정 문면을 읽지 못했다(`db-restore.sh` 의 문면이 바뀌었다) |
| `11` | 사본 이름의 리허설 컨테이너가 **지금 돌고 있다** — **지우지 않았다**(다른 run 이 쓰는 중이다) |

`1` 은 이 래퍼가 내지 않는 값이다 — 나오면 셸이 `set -e`·`pipefail` 로 죽은 것이고, 그때 종료 코드는
그 자리에서 실패한 도구의 것이다. **이 표는 기계 등식의 대상이다** — `tools/prod-guards-check.sh` 가
이 블록의 코드 집합과 래퍼가 내는 집합을 맞댄다(§8.7 과 같은 꼴). 코드를 더하면 표를 함께 고쳐야 한다.

**`2` 가 미룸이다 — 다른 래퍼의 `4` 와 다르다.** 이 가족에서 `4` 는 「비교 불가」의 이름이고 그 뜻은
`db-restore.sh --compare` 와 **같아야** 하므로 자리를 옮길 수 없다. 그래서 미룸이 빈 수 `2` 를 쓴다.

**이 스크립트는 잠금 하나를 잡는다.** 프로젝트 잠금이 **아니다** — 운영 스택에 아무것도 쓰지 않는데
2~4 분 그것을 쥐면 아침 사슬과 **백업 타이머가 미뤄지고**, 백업의 미룸은 설계대로 **운다**(§8.7).
전용 잠금 하나가 둘을 닫는다: ⓐ **복원 점검끼리** — 겹치면 뒤에 온 run 이 앞 run 의 **복원 중인**
사본을 지우고 앞 run 이 성한 백업에 「복원 실패」라는 **거짓 음성**을 낸다 ⓑ **보관 정리와** — 읽는
중인 벌을 타이머 run 의 정리나 `--prune-only` 가 `rm -rf` 한다. `tools/prod-backup.sh` 가 **같은
잠금**을 비차단으로 잡고 못 잡으면 **보관 정리만 건너뛴다**(백업 자체는 끝낸다 · 그 사실을 표지 줄이
말한다). 먼저 잡은 쪽이 이기므로 창이 남지 않는다.

**라벨이 있어도 「지금 도는」 사본은 지우지 않는다**(`11`). 잠금을 거치지 않은 실행(손으로 띄운 사본 ·
SIGKILL 로 죽어 잠금만 풀린 run 의 살아 있는 컨테이너)이 그 갈래에 온다 — 지우면 그쪽이 성한 백업에
거짓 판정을 낸다. **멈춘** 사본만 치운다.

**`11` 을 받았을 때 — 고아인지 가른다.** 문면은 「그 run 이 끝난 뒤 다시」라고 안내하지만 **고아는
스스로 끝나지 않는다**(SIGKILL 로 죽은 run 의 사본은 계속 돈다). 가르는 축은 **잠금을 쥔 프로세스가
있는가**다 — 잠금이 비어 있는데 사본이 돌고 있으면 고아다.

```bash
# ① 그 사본이 얼마나 돌았는가 — 2~4 분을 크게 넘으면 고아를 의심한다
docker ps --filter name=^bv-restore-check$ --format '{{.Status}} {{.Label "bidvector.rehearsal"}}'
# ② 배제 잠금을 **쥔 프로세스가 있는가**(비차단으로 잡아 보고 바로 놓는다 — 잡히면 주인이 없다)
#    **종료 코드를 그대로 본다** — 침묵은 세 뜻을 겹친다(주인이 있다 · 열 권한이 없다 · 자리가 없다)
flock -n /run/lock/bidvector-v2/prod.restore-check.excl.lock true; echo "rc=$?"
#    rc 0 = 주인이 없다(→ ①이 돌고 있으면 고아) · rc 1 = 주인이 있다(기다린다)
#    그 밖 = **열지 못했다** — `deploy` 로 치고 있는지, 재부팅 직후로 그 자리가 비었는지를 본다
# ③ 고아로 판정했으면 치운다(라벨을 확인한 뒤 · 다음 run 이 이어서 돈다)
docker rm -f -v bv-restore-check
```

**② 가 `rc=0` 인데 ①이 돌고 있으면 고아다.** `rc=1` 이면 그 run 이 쓰는 중이므로 기다린다.
**그 밖의 rc 는 판별이 서지 않은 것이다** — 「주인이 있다」로 읽으면 고아를 영원히 기다리는 쪽으로
틀린다. 그 자리는 `deploy` 소유이고 tmpfs 라 재부팅 직후에는 디렉터리 자체가 없을 수 있다.

**라벨을 잃은 잔존**도 ③ 이 받는다 — 그 이름의 컨테이너에 리허설 라벨이 없으면 지우지 않고 선다.
운영 컨테이너는 그 라벨 키를 갖지 않으므로, 사람 눈이 아니라 술어가 가른다.

**운영 DB 로 되살리는 경로는 이 문서가 자동화하지 않는다** — 선택과 실행은 운영자 결정이다(§7.3).

### 8.2 복원에 걸리는 시간 (2026-12-01 실측)

재료는 반입 직전 백업 한 벌(`20261201T165058-pre-rel-631bf0ec919c` · 디렉터리 387 MB ·
`db.dump` 404,636,269 바이트 · 표 28 · 행 3,414,292). 복원본 DB 크기는 2,656 MB 였다.

| 걸음 | 실측 |
|---|---|
| 빈 postgres 컨테이너가 접속을 받기까지 | 2.6 초 |
| 역할 → 빈 DB 생성 → `pg_restore` | 48.3 초 — **유도된 값**(아래) |
| 복원본 재측정(등식 열 가지) | 62.1 초 |
| 앱이 그 DB 로 readiness 200 까지 | 5.1 초 (앱 자신의 기동 4.07 초) |
| **합 — 컨테이너 기동 + 복원 + 등식**(위 세 줄) | **113 초** (등식 검증을 빼면 약 1 분) |
| 합 + readiness — 앱이 요청을 받기까지 | **118 초** |

**48.3 초는 직접 잰 값이 아니다.** `db-restore.sh` 는 복원과 등식 재측정을 한 번에 하므로(끝에 복원본을
`db-backup.sh` 로 다시 잰다) 쟀을 수 있는 것은 **그 둘의 합 110.4 초**이고, 같은 재측정을 따로 돌린
62.1 초를 빼 얻었다. 뺄셈이라 **근사다** — 둘째 재측정 쪽이 캐시가 더워 조금 빠르면 48.3 은 그만큼
과대평가다. 복구를 계획할 때 쓰는 수는 **합 쪽**이다.

**host 부하가 이 수를 움직인다 — 네 번 쟀다.** 재는 것은 **컨테이너 기동 + 복원 + 등식**(위 표의 첫 세
줄)이다. 첫 줄만 「컨테이너를 미리 만든 변형」이고 나머지 셋은 §8.1 문면 그대로다.

| 실행 조건 | 벽시계 |
|---|---|
| 조용한 host · **컨테이너를 미리 만든 변형** | 113 초 |
| Gradle 빌드 둘이 도는 동안 · 문면 그대로 | 149 초 |
| 조용한 host · 문면 그대로 (**verifier r2 실측**) | 178 초 |
| 복원 시작 직후 다른 레인 Gradle 겹침 · 문면 그대로 (**verifier r1 실측**) | **232 초** |

같은 일이 **두 배까지** 벌어지고, **부하 순서대로 줄 세워지지도 않는다** — 조용한 host 의 문면 그대로
(**178 초**)가 부하 중의 문면 그대로(**149 초**)보다 느렸다. 그래서 어느 한 수를 대표로 쓰지 않고
**2 ~ 4 분**으로 읽는다.

**이 수가 재지 않은 것**(복구 전체는 이 둘의 합이고 **앞쪽이 지배할 수 있다**): 사람이 장애를 알아차리는
시간 · 운영 스택·이미지·env 파일이 이미 제자리에 있다는 전제 · host nginx·인증서·DNS · 다른 host 로의
이전 · 디스크가 식은 상태(이 측정은 같은 host · 같은 디스크 · 페이지 캐시가 더운 상태였다).

**이 표의 끝점은 readiness 200 이다** — 「앱이 선다」까지이고 「고객이 쓸 수 있다」까지가 아니다.
그 한 걸음 더는 §8.3 끝에 따로 잰다.

### 8.3 복원본이 원본과 같은가 (2026-12-01 실측)

`db-restore.sh` 가 측정 **열 가지 전부 일치**로 끝났다(종료 0). 앱이 그 DB 로 선 **뒤에** 다시 재도 운영
백업 manifest 와 등식이 그대로였다 — Flyway 이력 행 집합 해시가 백업의 값과 같아 기동이 마이그레이션을
걸지 않았음이 함께 드러났다.

**음성 대조**(등식이 빈 단언이 아님을 보인다): 복원본의 `provenance_authority` 한 칸(boolean)을 **뒤집자**
행 수는 6 으로 같은 채 그 표의 `contentDigest` 가 달라지고 비교가 **어긋남(1)** 으로 붉었다. 어긋났다고
댄 이름도 그 표 하나였다.

**Flyway** — 복원본에서 `validate` 가 29 마이그레이션을 통과하고 현재 판 31, 「up to date」였다. 이 백업은
`pre-rel-631bf0ec919c`, 곧 그 release 를 반입하기 **직전**의 것인데 그 release 가 마이그레이션을 더하지
않아 새 app 이 그대로 섰다. **마이그레이션을 더한 release 의 직전 백업을 새 app 으로 복원하면 기동이 그
마이그레이션을 건다** — 그 순간 복원본은 백업과 더 이상 등식이 아니다. §7.3 의 두 선택이 서는 자리다.

**평가 한 번 — 「앱이 선다」 다음 걸음**(2026-12-01 실측). 복원본 위에서 평가 커밋 러너를 한 번 돌렸다
(사본 DB 만 · 사본은 `--network none` 이고 러너는 그 netns 를 공유하므로 **외부 호출이 구조적으로 0**이다).

| 후보 상한 | 결과 |
|---|---|
| **3,000**(2026-12-01 14:24 **이전**의 운영 설정) | **exit 2 · `CandidateCapExceededException`** · 7.7 초 · accounts=0 skipped=1 failed=1 |
| **20,000**(그 뒤의 운영 설정 — **임시 처방**) | **exit 0** · 5.7 초 · accounts=1 · candidates=3,856 · reached=373 · notReached=3,483 · bidNow=0 |

**위 두 줄은 M17/17B **이전**의 마침 줄 꼴이다** — 그 뒤 줄에 `scanned=`(좁히기 전 수)가
**더해졌고** `candidates=` 는 **좁힌 뒤**의 수가 됐다. 이 표의 수는 그 run 이 실제로 찍은 것이라 그대로
두지만, 오늘 줄과 칸 수가 다르다는 것은 적어 둔다(기존 칸의 이름·순서는 바뀌지 않았다).

**후보 상한은 복원본에 실리지 않는다 — `prod.env` 의 값이다.** 그래서 위 두 줄의 상한은 **리허설이 인자로
준 것**이고, 복원 사본이 재현하는 것은 **백업 시점의 DB** 뿐이다. 이 표가 재는 것은 「복원했더니 평가가
터졌다」가 아니라 **「그 DB 의 후보에 상한이 얼마면 서는가」**를 두 점으로 잰 것이다(그 DB 의 후보는 3,856).

운영 쪽 사실은 이렇다: **2026-12-01 14:24 에 운영자가 `prod.env` 의 후보 상한을 3,000 → 20,000 으로
바꿨다.** 그 앞의 평가 커밋 타이머 run 둘(07:35 · 13:35)이 상한 3,000 에서 같은 예외로 실패했고(그 실패가
§8.6 표 「실패는 운다」의 실측이다), 14:26 run 은 **그 새 설정으로** 섰다 — 일회 override 가 아니다.
그러므로 **지금 운영 설정은 20,000 이고 다음 주기 run 은 그 값으로 돈다.**

**그 변경은 임시 처방이다.** `OPEN-M15-CANDIDATE-QUERY-SCOPE` 가 미리 적어 두었다 — 「**상한을 올리는
것은 처방이 아니다**: 공고 수가 그 위로 가면 다시 붉어지고, 그때 평가 타이머가 매 주기 실패한다」. 후보를
**좁히는 축**이 받는 자리이고 그것은 **M17/17B 이고, 그 slice 가 닫았다** — 그 뒤 상한은 좁힌 집합에
걸린다(§14.9). 17G 는 재고 가리킬 뿐이다.

그래서 §8.2 의 끝점(readiness 200) 다음 걸음도 수로 선다 — **현 운영 설정에서 복원본 위의 평가 한 번이
5.7 초에 끝난다.**

### 8.4 RPO — 잃는 구간과 「다시 받을 수 있는 것」

**아래는 정기 백업 타이머를 켜기 전의 사실이다.** 백업이 **반입할 때만** 뜨면 최악의 손실 구간은
**마지막 반입 이후 경과 시간 전부**이고, 반입이 뜸할수록 자란다 — **상한이 없다.** 고정된 「최악 M 시간」을
적을 수 없는 것이 그 배선의 사실이고, 그것이 `OPEN-17G-NO-BACKUP-TIMER` 였다.

**M17/17J 가 그 상한을 만들 wiring 을 저장소에 두었다**(§8.7 — `tools/prod-backup.sh` · unit · timer).
그 타이머를 **켠 뒤**의 최악 손실 구간은 **그 주기**(현행 제안 하루 한 번)이고, 켜지 않은 동안은 아래
그대로다. **설치·활성화는 운영자**이므로 이 절은 둘을 섞지 않는다 — 지금 이 host 에 걸려 있는지는
§8.7 의 「가장 최근 정기 백업의 나이」 한 줄이 답한다.

실측(이 host 의 반입 `history` 에서 기계 산출):

| 구간 | 실측 |
|---|---|
| 최근 반입 11 회 사이의 간격 10 개 | 0.1 ~ 61.8 시간 |
| 그 앞 한 번 (2026-11-02 → 11-21) | 452.0 시간 |

잃은 구간에 있던 것은 **셋으로 갈린다**(행 수는 위 백업 시점):

| 가름 | 표 | 행 |
|---|---|---|
| **다시 받는다** — 조달청 재수집(§14.7 · §15.7). `notice`·`opening_result` 는 재수집 **뒤 승격**을 거쳐야 선다(개찰은 승격 타이머 — §15.3) | `raw_observation` · `opening_reserve_price` · `notice` · `opening_result` | 3,412,939 |
| 마이그레이션이 다시 넣는다 | `provenance_authority` | 6 |
| **다시 받을 수 없다** — 이 시스템 안에서만 생긴 것 | `api_request_audit` · `collection_run` · `notice_audit` · `account` · `account_business_profile` · `operator_profile` · `operator_strategy` · `operator_strategy_revision` · `browser_session` · `edit_session` · `outbox` | 1,347 |

**오늘 「다시 받을 수 없는 것」이 작은 이유는 파일럿이 아직 안 섰기 때문이다.** 투찰·알림 쪽 표 **여덟**
(`bid_case` · `bid_draft` · `bid_record` · `bid_case_transition` · `notification_inbox` · `inbox` ·
`rejected_write` · `account_construction_capacity`)이 **전부 0 행**이다. 실 투찰이 흐르기 시작하면
**그쪽이 「다시 받을 수 없는 것」의 본체가 되고**, 그때는 반입 간격이 그대로 손실 구간이 된다. 같이 0 행인
**넷**(`notice_requirement(_row)` · `qualification_text` · `ml_shadow_prediction`)은 그 목록에 넣지
않는다 — 공고에서 다시 뽑거나 다시 계산되는 표다. **계수가 닫힌다**: 위 가름 표의 16 + 0 행 12 = **28**
(이 절이 세는 표 수).

**단서** — 「다시 받는다」는 조달청 API 가 **그 날짜를 여전히 서빙할 때만**이다. **그 서빙 한계는
미측정이다**(이 리허설은 조달청 호출이 0 이다). 2026-11-10 의 조회기간 축소(1 개월 → 7 일)는 **이 축이
아니다** — 그것은 **한 요청의 창** 제한이고 러너는 하루 창으로 부르므로, 인용원도 「저장소 범위 상한과의
직접 충돌은 아니다」로 앞선 지적을 철회했다(리뷰 §6.2 C). 거슬러 받을 수 있는 범위는 **첫 실수집에서만**
난다.

### 8.5 공백을 메우는 데 드는 시간 (추정)

**아래는 추정이다 — 실제로 돌리지 않았다**(메우기는 한도를 쓴다). 재료는 **복원한 사본**의
`collection_run` 기록(2026-11-27 ~ 12-01 · 운영 DB 를 질의하지 않았다)과 §15 머리말 ③ 의 6G 실측이다.

**공고 갈래**(§14.7) — 실측 재료: 호출당 **1.81 초**(28 run · 93 쪽) · 한 날짜 한 벌은 슬롯 둘(업종 둘)에
쪽 **2 ~ 22**, 평균 10.0. 여기서 「쪽」은 **공고 목록 오퍼레이션의 쪽 하나 = 호출 하나**이고(러너가 목록
봉투를 받을 때마다 센다), 이 갈래는 상세를 부르지 않으므로 **그 run 의 전체 호출 수와 같다**.

아래 띠는 **날짜당 평균 10 쪽 ~ 최대 22 쪽**이고 벽시계는 거기에 1.81 초를 곱한 것이다(그대로 재계산된다).

| 공백 | 호출(추정) | 벽시계(추정) | 하루 한도 1,000 안인가 |
|---|---|---|---|
| 2 일 | 20 ~ 44 | 1 분 안팎 | 든다 |
| 7 일 | 70 ~ 154 | 2 ~ 5 분 | 든다 |
| 31 일(러너의 창 상한) | 310 ~ 682 | 9 ~ 21 분 | 든다 |

「든다」는 **그날의 정기 run 몫을 뺀 뒤에도** 그렇다 — 정기 수집은 하루 두 번이고 한 run 이 날짜 둘
(최대 22 쪽)이라 하루 몫이 많아야 **88** 이다(31 일 메우기 682 + 88 ≈ **770** < 1,000). → 공고 갈래는 **한도가 아니라 벽시계가
지배하고, 31 일 한 벌이 하루 한도 안에 든다.**

**개찰 갈래**(§15.7) — 포털 한도가 키 × operation × 일 1,000 건이고 개찰완료가 단일 operation 이라 이 갈래가
비싸다. **그런데 속도가 배선에 따라 갈린다** — `--detail-prefilter`(상세 전 거르기, M16/16A1b)가 같은 쿼터로
약 **5.4 배**의 공고를 받는다(머리말 ⑤ · 상세가 필요한 공고 18%).

| 배선 | 한 주를 받는 데 | 근거 |
|---|---|---|
| **거르기 꺼짐**(16A 판 · `--detail-prefilter` 없음) | **4 ~ 6 일** | 6G 실측(머리말 ③) |
| **거르기 켜짐**(2026-12-01 교체 뒤의 **현 unit**) | **약 하루 — 추정** | 머리말 ⑤ 의 5.4 배 · ⑦ 「거르기를 켜면 한 주가 하루에 끝난다」. **켠 run 은 아직 0 회라 실측이 없다** |

**지금 운영에 깔린 unit 은 거르기가 켜져 있다**(§15.3 `ExecStart`). 그러므로 **4~6 일 표를 현 배선의 수로
읽으면 약 5 배 과대**다. 켠 배선의 주당 실측은 **첫 켠 주에서 난다**(§15.5 ③) — 그 수가 서면 이 칸을 그것으로
바꾼다.

→ 그래서 결론을 실측이 있는 쪽에만 둔다: **공고 갈래는 긴 공백도 분 단위로 메워진다**(위 표 — 실측 재료).
개찰 갈래는 **현 배선의 주당 소요가 아직 실측되지 않았고**, 꺼진 판 기준으로는 주 단위였다. 복구를 계획할
때는 §8.2 의 분 단위 수가 아니라 **이 절의 메우기 시간**을 보되, 개찰 쪽 수는 첫 켠 주까지 **추정으로**
다룬다.

### 8.6 장기 정지 — 자동으로 메워지지 않는 구간과 「미실행」

`--days-back 1` 처방 창은 한 run 이 **날짜 둘**을 받는다(실측: 2026-12-01 13:10 run 이 reference_date
2026-11-30 과 2026-12-01 을 함께 받았다). 타이머는 전부 `Persistent=yes` 라 host 가 돌아오면 밀린 run
**하나**를 띄우는데, 그 run 도 **날짜 둘**만 받는다.

→ **D 일 정지 뒤 자동으로 메워지는 것은 최근 2 일치뿐이고, 나머지 D-2 일은 §14.7 손 메우기 없이는 그
자리에 남는다.** 다만 **「영구」는 아니다**: 거르기를 켠 현 unit 은 개찰 래퍼가 주마다 **선행 공고 목록
run** 을 그 주 월~일 ±3 일 창으로 돌리므로(머리말 ⑥), 그 주가 성숙(`--maturity-lag 28`)해 처리될 때 공백
날짜가 다시 들어온다.

**그 「4~5 주」는 하한이고 실제는 더 늦다.** 수의 전제 둘을 적는다. ① 4~5 주는 **성숙 지연 28 일만으로**
나온 값이다 — 그 주가 실제로 처리되는 시점은 **캠페인 진도**가 정하고, 래퍼는 「성숙했고 아직 완결되지
않은 **가장 이른 주**」를 집는다(머리말 ②). 깔린 unit 의 선두는 `--first-week 2026-W41`(§15.3)이고 오늘은
2026-W49 이므로, 이번 주의 공백이 선행 목록 run 으로 들어오려면 **성숙 + 그 사이 주들을 다 통과**해야
한다. ② 그 선행 창은 **등록일시** 축의 ±3 일이고 개찰 틀은 **공고일시** 축이라 두 축이 어긋나며 빠진
공고는 fail-open 이다(머리말 ⑥) — 곧 **그 주의 부분 덮개**다. 켠 run 이 0 회라 이것은 **코드 경로로 본
정황이고 실측이 아니다.**

개찰 갈래 자체는 **잃지 않고 밀린다**(§15.6 — 완결 표식이 진도를 지므로 래퍼가 「성숙했고 아직 완결되지
않은 가장 이른 주」를 다시 집는다). 그쪽 비용은 공백이 아니라 §8.5 의 메우기 시간이다.

**그 공백이 경보를 부르는가 — 부른다(M17/17K 뒤). 그 전에는 부르지 않았다.** 아래 표의 「운다」는
**§9.5·§9.6 경보를 단 갈래들**의 이야기다. 이 runbook 이 세우는 bidvector 주기 타이머는 **열둘**이고
(수집 · 훑기 · 평가 커밋 · relay · 개찰 수집 · 개찰 승격 · 재승격 · 낙찰 수집 · 표본 계기판 ·
**인증서 감시** · **정기 백업** · **미실행 감시** — 뒤의 둘·셋은 M16·M17 이 더했다), 그 전수의
정본은 **등재본 `config/quality/run-watch-units.txt` 와 가드의 쌍 집합 넷**이다. 여기에 수를 적는 것은
읽는 사람을 위한 것이고, 틀리면 가드가 아니라 사람이 본다 — **감시 대상의 기준은 그 등재본이다.**

| 무엇 | 지금 배선 | 경보 |
|---|---|---|
| 실패(러너가 비-0) — **주기 갈래 전수** | `OnFailure=bidvector-alert@…` 가 그 **`.service`** 에 있다(§4.5 의 인증서 감시와 §9.6 의 감시 자신까지 — M17/17K 가 마지막 둘을 더했다) | **운다** — 2026-12-01 13:35 평가 커밋 실패가 `OnFailure=` 를 띄워 한 통 실제 발송(HTTP 200) |
| 미룸(`exit 4` · relay 는 `4`·`5`) | `SuccessExitStatus` 가 성공 집합에 **더한다**(빼는 목록이 아니다) | 울지 않는다(설계된 정상 — §9.4) |
| **설계된 무작업**(개찰 수집·개찰 승격·낙찰 수집의 `2` — 받을 것이 없었거나 **그날 몫을 받다가 예산·쿼터·절단에서 멈췄다**. §15.4·§16.4 의 표대로 개찰·낙찰 수집은 `INCOMPLETE`, 개찰 승격은 `SAMPLE_NOT_CONFIRMED` 이고 어느 쪽이든 **매일의 정상 결말**이다) | 같은 `SuccessExitStatus` 에 함께 든다 | 울지 않는다 — **미룸과 뜻이 다르다**: 이 run 은 **돌았다** |
| 미룸 — **정기 백업 · 미실행 감시** | `10-defer.conf` 가 **없다**(§8.7 · §9.6) | **운다** — 하루 한두 번인 갈래의 미룸은 그 창이 비는 날이다 |
| **미룸이 며칠 이어진다** | §9.6 의 감시가 **마지막 liveness 결말의 나이**를 잰다 — liveness = ({`0`} ∪ 그 unit 의 `SuccessExitStatus`) − 미룸(`4` · relay 의 `5`)이다. 설계된 무작업은 장부를 전진시키고 미룸은 전진시키지 않는다. systemd 는 마지막 run 하나만 알고 그 앞의 결말을 모르므로 감시가 장부를 쥔다 | **운다**(M17/17K) |
| **미실행**(타이머가 안 떴다 · host 가 꺼져 있었다 · 타이머가 깔리지 않았다) | §9.6 의 감시가 문턱을 넘긴 나이와 **뒤처짐 일수**를 함께 본다 | **운다**(M17/17K) — 돌아온 뒤 **첫 감시**에서 |
| **host 가 꺼져 있는 동안** | 감시도 그 host 에 있다 — 이 host 안에서는 닫히지 않는다. 닫는 자리는 **저장소 쪽 예약 감시**다(§9.7 · M17/17M): 밖이 공개 투영을 읽는다 | **운다** — 다만 **「대개 24 시간 안에」**이고 「반드시」가 아니다(§9.7 의 알려진 제한: 예약 실행은 best-effort 이고 **멈춘 감시는 실패 통지를 내지 않는다**) |

미실행이 `OnFailure` 로 울 수 없는 것은 배선 실수가 아니라 **구조**다: 타이머가 뜨지 않으면 service 가
돌지 않고, **돌지 않은 service 는 실패하지 않는다.** host 가 꺼져 있는 동안에는 systemd 자체가 없다.
복귀 뒤 `Persistent=yes` 가 띄우는 따라잡기 run 은 **`exit 0` 으로 성공**한다. **`.timer` 의 `OnFailure`
는 전부 비어 있고 그것은 고칠 빈칸이 아니다** — 그 자리는 **타이머 unit 자신이 실패할 때** 발화하므로
채워 넣어도 「밀린 run」을 잡지 못한다. **정기 백업도 같다** — 그 갈래의 `exit 4` 가 우는 것은 「돌았는데
못 했다」이고 「뜨지도 않았다」가 아니다.

그래서 처방은 「타이머에 `OnFailure` 달기」가 아니라 **「마지막 실행이 얼마나 오래됐는가」를 주기로 재는
watchdog** 이다. 그것이 **§9.6**(M17/17K)이고 `OPEN-17G-NO-MISSED-RUN-ALERT` 가 받는 자리다. §9.4 의
손 확인은 여전히 **왜**를 보는 창구로 남는다(감시는 「무엇이 돌지 않았는가」만 안다).

### 8.7 정기 백업 — unit · timer · 활성화 · 보관 (M17/17J)

§8.4 가 재는 것은 **손실 구간에 상한이 없다**는 사실이다. 백업이 반입에만 매달려 있으므로 반입이
뜸할수록 자란다(17G 실측: 최근 간격 0.1~61.8 시간 · 그 앞 한 번이 452.0 시간). 이 절이 그 상한을
**주기**로 묶는다. `OPEN-17G-NO-BACKUP-TIMER` 가 받는 자리다.

호출은 **저장소의 `tools/prod-backup.sh`** 가 지고, 모양은 §14·§15 의 수집 래퍼와 같다(같은 compose
파일 셋 · 같은 프로젝트 이름 · 같은 env 파일 · release 태그는 `<state>/current` · 잠금 둘 **같은 순서** ·
**반입 트리 == 그 release 의 커밋** · 값 없는 플래그 = 3). 덤프는 `tools/db-backup.sh` 가 뜬다 —
두 번째 구현이 없다. **이 스크립트도 사본으로 떼어 둘 수 없다** — compose 파일 셋을 읽으므로
`<저장소>`(§1.4b) 안에서 돈다.

**전제 셋을 수집 래퍼에서 그대로 베끼지 않았다.** 백업은 postgres 컨테이너 하나를 **읽는** 일이고, app
스택을 띄우는 데만 쓰이는 전제를 베끼면 그것이 어긋날 때마다 **백업이 없는 날**이 된다. 가름 질문은
「어긋나면 백업이 해롭거나 무가치한가」 하나다.

| 전제 | 두는가 | 사유 |
|---|---|---|
| 잠금 둘(프로젝트 → 상태 디렉터리) | **둔다** | 반입과 동시에 도는 것이 해롭다 |
| `pending` == `current` | **둔다** | 반쯤 반입된 스택은 무엇이 떠 있는지 모르는 상태다. 그 반입은 **직전에 자기 백업을 떴다** |
| 반입 트리 == release 커밋 | **둔다** | postgres 컨테이너를 찾는 compose 가 그 트리에서 읽힌다 — 다른 커밋의 배선이면 **다른 프로젝트의 postgres** 를 뜰 수 있다 |
| 해석된 프로젝트 이름 == 잠금 이름 | **둔다** | 「뜨는 컨테이너가 잠근 프로젝트의 것」을 참으로 만드는 축이다 |
| 이미지 넷의 ID == manifest | **두지 않는다** | 그 넷은 `bidvector/{app,web,proxy,ml-serving}` 이고 **postgres 는 그 집합에 없다**(compose 가 digest 로 핀한다). app 태그가 옮겨진 것이 postgres 덤프를 바꾸지 않는다 |
| 서비스 env 키 집합 등식 | **두지 않는다** | app 컨테이너를 하나도 띄우지 않는다 |
| 일회 컨테이너 잔존 | **두지 않는다** | 같은 사유 + 러너가 신호로 죽은 날마다 백업이 사라진다 |
| JDK HttpClient 로그 속성 | **두지 않는다** | JVM 을 띄우지 않고 바깥 호출이 0 이라 URL 이 없다 |

그 넷을 두지 **않았다**는 것은 `tools/prod-guards-check.sh` 가 **성공으로** 잰다 — 누가 그 가드를 더하면
그 단언이 붉어진다.

#### 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다. 깐 뒤에는 `systemctl start` 로 돈다(§9.3 과 같은 사유).

```bash
cd <저장소>
./tools/prod-backup.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --backup-dir /var/lib/bidvector-v2/backups --keep 14 --min-free-mb 10240 --max-row-drop-pct 5
echo "exit=$?"
```

**보관 정리만** 돌리려면(예: `--keep` 를 줄인 뒤 즉시 반영) `--prune-only` 를 더한다. 그 갈래는 덤프를
뜨지 않고 지우는 술어만 돈다.

```bash
./tools/prod-backup.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --backup-dir /var/lib/bidvector-v2/backups --keep 14 --min-free-mb 10240 --max-row-drop-pct 5 --prune-only
```

#### unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-backup.service
[Unit]
Description=bidvector 정기 논리 백업 (db-backup.sh 래퍼)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# **세 값에 기본값이 없다**(미설정이 기동 실패다). 근거는 아래 「값을 어디서 가져왔는가」다.
ExecStart=<저장소>/tools/prod-backup.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --backup-dir /var/lib/bidvector-v2/backups --keep 14 --min-free-mb 10240 --max-row-drop-pct 5
# 상한을 반드시 둔다(§9.2 와 같은 이유) — 이 run 은 도는 내내 프로젝트·상태 잠금을 쥔다.
TimeoutStartSec=20m
TimeoutStopSec=1m
# `ExecStopPost` 를 두지 않는다. **사유를 고쳤다**(앞 판은 「이 래퍼는 일회 컨테이너를 만들지 않는다」
# 였고 그것은 거짓이다): 덤프는 운영 postgres 안에서 뜨지만 **읽기 점검은 버릴 컨테이너에서** 돌고,
# 그 컨테이너는 `--rm` 이 신호에 발화하지 않아 **남을 수 있다**(알려진 제한 13 · 실측). 그래도 두지
# 않는 사유는 셋이다. ⓐ 남는 것이 **라벨로 찾을 수 있다**(`bidvector.readcheck` — §8.7 「서는 run 이
# 남긴 자리를 찾는다」의 두 줄이 찾고 치운다). ⓑ 그 컨테이너는 `--network none` 이고 DB 에 쓰지 않으며
# 상한(`--memory 1g --cpus 2`)이 있어 **다음 run 을 막지 않는다** — 일회 러너의 잔존처럼 이름·잠금을
# 쥐고 다음 run 을 세우는 꼴이 아니다. ⓒ `ExecStopPost` 가 라벨로 `docker rm -f` 를 치면 **그 순간
# 도는 다른 run 의 읽기 점검까지** 지운다(같은 라벨이고 한 run 에 둘이 뜬다 — 이름을 주지 않는 사유가
# 그것이다). 치우는 쪽을 운영자의 한 줄로 두는 것이 그 셋을 함께 받는다.
# 신호로 끝나면 남는 것은 staging 디렉터리와 **그 읽기 점검 컨테이너**이고, staging 이름은 정기 꼴이
# 아니라 다음 run 을 막지 않는다.
```

```ini
# /etc/systemd/system/bidvector-backup.timer
[Unit]
Description=bidvector 정기 논리 백업 — 하루 한 번

[Timer]
OnCalendar=*-*-* 06:40 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

```ini
# /etc/systemd/system/bidvector-backup.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**`10-defer.conf` 를 두지 않는다 — 다른 여섯 갈래와 반대 판단이다.** 수집·훑기의 미룸(`exit 4`)은
「다음 주기에 같은 일을 한다」라서 설계된 정상이고 §9.5 가 그것을 실패에서 뺀다. 백업의 주기는 **하루
한 번**이고 미룬 날은 **그날 백업이 없는 날**이다 — 이 절이 세우는 손실 구간의 상한이 조용히 깨진다.
그래서 **미룸도 운다.** 도달 경로는 좁다(아래 시각의 유도): 남는 것은 그 창에 운영자가 손으로 반입하는
경우이고, 그때는 **반입이 자기 백업을 뜨므로** 데이터가 빠지지 않는다 — 경보가 그 사실을 알린다.

**`After=` 도 두지 않는다.** 백업은 읽기라 사슬의 어느 쪽에 서도 옳다(앞이면 따라잡기 **전**의 상태를,
뒤면 **후**의 상태를 담는다). 간선을 더하면 새 unit 이 들어올 때마다 모든 unit 을 다시 봐야 한다.
대가는 하나다 — **장기 정지 뒤의 따라잡기**에서는 밀린 run 들이 거의 동시에 떠 백업이 잠금에서 미뤄질
수 있다. 그때 처방은 사슬이 잠잠해진 뒤 `sudo systemctl start bidvector-backup.service` 한 번이다.

#### 값을 어디서 가져왔는가

| 값 | 현행 | 유도 |
|---|---|---|
| 시각 | `06:40` | 창은 개찰 승격(05:30)과 아침 사슬(07:10) **사이**다. 그 안에서 **잠금을 쥘 수 있는 기존 unit 의 최악 종료 시각**을 피한다 — 승격은 05:30 + `TimeoutStartSec=1h` 라 **06:30** 까지 돌 수 있다. 06:40 은 그 뒤다 |
| `TimeoutStartSec` | `20m` | 실측 소요의 상한에 여유. 재료: §8.2 의 「복원본 재측정 62.1 초」가 곧 `db-backup.sh` 한 번이고, 같은 절이 host 부하에서 같은 일이 **두 배까지** 벌어짐을 쟀다. 덤프 쓰기와 읽기 점검(전수 읽기 6 초 — 아래)을 더해 최악 5 분으로 보고 네 배 여유. **06:40 + 20m = 07:00 < 07:10** 이라 상한까지 매달린 run 도 아침 사슬을 굶기지 않는다 |
| `--keep` | `14` | 한 벌 약 387 MB(17G 실측 · 데이터와 함께 자란다) × 14 ≈ **5.4 GB**. 두 주를 보관하면 「어제 것이 깨졌다」와 「지난주로 돌아간다」가 둘 다 선다. **반입 백업은 이 계수 밖이다** |
| `--min-free-mb` | `10240` | 한 벌의 약 26 배. 하는 일은 「백업이 디스크를 채워 운영 DB 를 멈추는 것」을 막는 것이고, 그 문턱은 **한 벌보다 한 자릿수 커야** 뜨는 도중에 차는 길이 좁다. 거절되는 날은 디스크가 이미 위험한 날이다 |
| `--max-row-drop-pct` | `5` | 전체 행의 지배항은 `raw_observation`(17G 실측 3,414,292 중 3,412,939)이고 그 표는 **늘기만** 한다. 5 % 는 정상 감소(세션·`outbox` 정리)로는 닿지 않고, 표 하나가 통째로 사라지면 즉시 넘는다. `100` 은 그 축을 끄는 값이다 |

**표 수 축에는 문턱이 없다** — 줄면 무조건 운다. 마이그레이션이 표를 지우는 release 가 있으면 운영자가
보고 판단한다. 서는 run 의 벌은 **staging 이름**이라 다음 run 의 기준이 되지 않으므로, **원인이 남는
동안 매일 운다**(알려진 제한 10). 조치는 둘이다 — 줄어든 쪽이 정상이면 그 벌을 정기 이름으로 손수
옮겨 **새 기준**으로 세우고(그 순간 보관 계수와 정리 후보에 든다), 아니면 원인을 고친다.

#### 뜬 것이 읽히는가 — 걸음이 둘인 사유

덤프의 sha256 은 **덤프를 뜬 뒤에** 재므로 **잘린 덤프에서도 맞는다.** 아카이브를 실제로 읽어 보는 것만이
그 축을 본다. 걸음이 둘인 사유는 실측이다(2026-12-02 · 버릴 사본 컨테이너 · 운영 백업은 읽기만):

| 걸음 | 무엇을 보는가 | 실측 |
|---|---|---|
| `pg_restore --list` | **TOC 만** 읽는다 | 404,636,269 바이트 덤프를 100 바이트·100 KB 로 자르면 rc 1 인데 **1 MB·200 MB(절반)에서는 rc 0 에 TOC 302 줄**이다 — 데이터 구간의 절삭을 보지 못한다. 이 걸음이 하는 일은 **비공허 계수**다 |
| `pg_restore -f /dev/null` | 아카이브를 **끝까지 순차로** 읽는다 | 같은 덤프에서 1 MB·200 MB·**한 바이트 모자란 404,636,268** 전부 rc 1 이고 온전한 덤프는 **6 초에 rc 0** 이다. 절삭을 **어디서든** 잡는 것은 이 걸음이다 |

둘 다 복원이 아니고 운영 DB 쓰기도 아니다. 아카이브를 컨테이너 **안으로 복사하지 않고** stdin 으로
넘기므로 운영 컨테이너의 파일 시스템에 쓰는 자리는 **그 컨테이너의 `/dev/null` 뿐**이다.
목록·SQL **내용은 어느 출력으로도 건너오지 않는다** — 줄 수만 센다.

#### 보관 정리 — 지울 수 있는 것의 모양

「지우면 안 되는 것」을 열거하지 않는다(그 목록은 새 이름 하나로 다시 열린다). 지워도 되는 것의 **모양을
하나로** 정하고 그 모양이 아닌 전부를 거절한다. 여섯이 **동시에** 참이어야 한다: 보관 디렉터리 실경로의
**직계 자식** · 이름이 정기 꼴(`<8자리>T<6자리>-scheduled`, 앵커 둘) · **디렉터리이고 심링크가 아님** ·
실경로가 그 직계 자식 · 이 run 이 방금 만든 벌이 아님 · **`index` 에 등재돼 있지 않음**.

- 후보 가운데 **하나라도** 어긋나면 **아무것도 지우지 않고** `exit 11` 이다.
- 검사 패스를 지난 뒤에도 `rm` **바로 앞에서** 같은 술어를 다시 부른다(TOCTOU 창을 좁힌다).
- **`index` 가 읽히는 파일이 아니면 뜨지도 않는다**(`exit 3`) — 그 파일이 반입 백업과 정기 벌을 가르는
  유일한 축이고, `index` 없는 보관 디렉터리는 거의 확실히 **틀린 경로**다. `index` 에 **경로 칸이 없는
  줄**이 있으면 정리를 거절한다(`exit 11`) — 그 줄이 가리키는 벌을 알 수 없다.
- 보관 디렉터리 자신이 **심링크이거나 group/other 쓰기가 열려 있거나 소유자가 다르면** 뜨지 않는다.
- **정리는 새 벌이 성한 것을 확인한 뒤에만** 돈다(읽기 점검과 비교를 모두 지난 뒤). 어느 하나라도
  어긋나면 정리는 **한 줄도** 돌지 않는다 — 새 벌이 깨졌는데 옛 벌을 지우지 않는다.
- 뜨는 도중의 자리는 `.<시각>-scheduled.partial` 이고 **정기 꼴이 아니다** — 실패가 남긴 자리는 지울
  대상도 보관 계수도 아니다. 그 자리는 **치우지 않고 남긴다**(무엇이 실패했는지의 증거다). 쌓이면
  운영자가 확인한 뒤 지운다.

#### 서는 run 이 남긴 자리를 찾는다

`9`·`10` 으로 선 run 의 벌은 **staging 이름 그대로**(`.<시각>-scheduled.partial`) 남는다 — 그래서
보관 계수에도, 정리의 후보에도, **다음 run 의 비교 기준**에도 들지 않는다. 성공 run 의 표지 줄이
`staging 자리 N 개`로 그 수를 말한다. 무엇이 얼마나 남았는지는 이 한 줄이 낸다.

```bash
find /var/lib/bidvector-v2/backups -mindepth 1 -maxdepth 1 -name '.*-scheduled.partial' -printf '%f %s\n' | sort
```

**읽기 점검 컨테이너도 남을 수 있다.** `--rm` 은 client 가 신호로 죽으면 발화하지 않는다(알려진 제한
13 · 실측). 라벨로 찾고 라벨로 치운다 — 운영 컨테이너는 이 라벨 키를 갖지 않는다.

```bash
docker ps -a --filter label=bidvector.readcheck --format '{{.Names}} {{.Status}} {{.Label "bidvector.readcheck"}}'
docker rm -f $(docker ps -aq --filter label=bidvector.readcheck)   # 돌고 있지 않은 것을 확인한 뒤
```

**치우는 것은 운영자다.** 그 자리는 「무엇이 실패했는지」의 증거이고, 래퍼는 지우지 않는다. 사유를
확인한 뒤(경보 한 통이 그 run 을 가리킨다) `rm -rf` 로 지우거나, `10` 으로 선 벌을 **의심 벌**로
보관하려면 정기 이름으로 손수 옮긴다 — 옮기는 순간 보관 계수와 정리의 후보에 들고 다음 run 의 비교
기준이 된다는 것을 알고 옮긴다. **쌓이면 `--min-free-mb` 가 먼저 선다**(백업이 없어지는 것을 막으려고
둔 문턱이 백업을 멈추는 쪽으로 돈다).

#### 가장 최근 정기 백업의 나이 (17K 가 읽는 원천)

**꼴을 앵커로 거른다** — glob 만으로 집으면 `foo-scheduled` 같은 손 디렉터리가 `LC_ALL=C sort` 의
마지막이 되어(알파벳 > 숫자) 그 자리를 집고, manifest 가 있고 더 새것이면 **실제보다 신선한 나이**를
보고한다(fail-open). 17K 가 이 원천을 읽으므로 그 방향의 오보는 「백업이 신선하다」다.

```bash
D=/var/lib/bidvector-v2/backups; B="$(ls -1A "$D" 2>/dev/null | command grep -E '^[0-9]{8}T[0-9]{6}-scheduled$' | LC_ALL=C sort | tail -n1)"; if [ -z "$B" ]; then echo "정기 백업이 없다"; elif [ ! -r "$D/$B/manifest.json" ]; then echo "$B — manifest 가 없다(그 벌을 확인한다)"; else echo "$B — $(( ( $(date +%s) - $(stat -c %Y "$D/$B/manifest.json") ) / 3600 )) 시간 전"; fi
```

**이 줄은 미실행을 잡지 않는다** — 읽는 사람이 있어야 한다. 「최근 N 일 안에 정기 백업이 있는가」를
주기로 재는 것은 `OPEN-17G-NO-MISSED-RUN-ALERT` 이고 받는 자리는 **M17/17K** 다.

**17K 가 함께 볼 후보 둘**(이 slice 가 넘긴다 — code-review r2 O-3). 둘 다 **상한이 없는 누적**이고
어느 쪽도 종료 코드로 드러나지 않는다.

| 축 | 원천 | 왜 상한이 필요한가 |
|---|---|---|
| **staging 자리 수** | 성공 run 표지 줄의 `staging 자리 N 개` · 위 「서는 run 이 남긴 자리를 찾는다」의 `find` | `9`·`10` 으로 선 run 이 날마다 하나를 남기고 **래퍼는 지우지 않는다**(증거다). 끝에서 기다리는 것은 `--min-free-mb` 거절(**`3`** — `4` 는 미룸이고 뜻이 전혀 다르다)이고, 그 순간 처방은 「백업이 멈췄다」로 읽힌다 |
| **보관 벌 수** | 성공 run 표지 줄의 `보관 N 벌` | 정리를 건너뛴 run 은 `0` 이므로(알려진 제한 11) 복원 점검이 매일 겹치면 **영구히** 건너뛰어지고 아무것도 울지 않는다. `--keep` 를 넘는 수가 그 사실을 드러낸다 |

#### 종료 코드

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | 한 벌을 뜨고 읽기 점검·비교·보관 정리까지 끝났다. **보관 정리를 건너뛴 run 도 `0` 이다**(복원 점검 경합 — 표지 줄의 `**정리 건너뜀**: <사유>` 가 말하고 **경보는 울지 않는다** · 알려진 제한 11) | — |
| `2` | **`--prune-only` 가 미뤘다** — 복원 점검이 돌고 있어 보관 정리를 **한 줄도** 못 돌렸다. 그 run 의 유일한 일이므로 `0` 이 아니다(정기 run 의 같은 상황은 `0` 이다 — 위 행). `--prune-only` 는 unit 이 없는 **손 실행**이므로 **운영자가 종료 코드를 직접 봐야 한다** | **—**(손 실행 갈래 · `OnFailure` 밖이라 **아무것도 뜨지 않는다**) |
| `3` | **래퍼의 전제 실패** — 인자 · 보관 디렉터리 · 반입 트리 · 반입 기록 · 여유 공간 하한 · **읽기 점검의 버릴 컨테이너가 뜨지 않았다**(`docker run` 125·126·127 — 덤프의 상태는 판정하지 않았다). **잠금 파일을 못 연 run 은 덤프를 뜨기 전에 서므로** 이 코드의 모든 갈래에서 **새 벌은 없다** — 단 하나의 예외가 보관 정리 안의 잠금 시험 실패이고, 그때는 벌이 정기 이름으로 **이미 옮겨졌다**(문면이 「보관 정리를 돌리지 않았다」로 그 자리를 가리킨다) | 운다 |
| `4` | **미뤘다**(잠금 경합) | **운다** — 위 「`10-defer.conf` 를 두지 않는다」 |
| `5` | `db-backup.sh` 의 `1` — 측정·덤프 실패 | 운다 |
| `6` | `db-backup.sh` 의 `2` — 도구 부재 | 운다 |
| `7` | `db-backup.sh` 의 `3` — 대상 오류(컨테이너가 안 돈다 · 출력 자리가 비어 있지 않다) | 운다 |
| `8` | **모르는 코드** — `db-backup.sh` 의 셋 밖 | 운다 |
| `9` | **뜬 것이 읽히지 않는다**(아카이브를 실제로 읽었고 어긋났다) — 그 벌은 **staging 이름 그대로** 남고 보관 정리는 돌지 않았다. `docker run` **자신의** 실패(125·126·127)는 여기 오지 않고 `3` 이다 — 그 종료는 덤프를 한 바이트도 읽지 않는다 | 운다 |
| `10` | **판정이 서지 않는다** — 표 수·행 수가 직전 정기 벌보다 줄었거나, 그 측정을 읽지 못했다(방금 뜬 벌 · 직전 벌 어느 쪽이든). 그 벌은 **staging 이름 그대로** 남고 보관 정리는 돌지 않았다 | 운다 |
| `11` | **보관 정리가 첫 패스에서 거절했다** — **아무것도 지우지 않았다** | 운다 |
| `12` | 보관 정리가 **둘째 패스에서** 멈췄다(검사 뒤에 대상이 바뀌었다) — **지운 수는 문면에 있다**(0 이 아닐 수 있다) | 운다 |

`1` 은 이 래퍼가 내지 않는 값이다 — 나오면 셸이 `set -e` 로 죽은 것이고 역시 경보 대상이다.
**`db-backup.sh` 에 종료 코드를 더하면 래퍼의 번역과 이 표를 함께 고친다** — `tools/prod-guards-check.sh`
의 등식 단언(그 스크립트의 코드 집합 == 래퍼가 이름으로 받는 집합 · 번역해 내는 값과 교집합 0)이
그것을 강제한다.

#### 활성화 — 단계와 그 자리 (운영자)

**순서를 지킨다.** 타이머를 먼저 켜면 ②~③ 의 확인 중에 주기 run 이 끼어든다.

**① 선행 확인.** 보관 디렉터리는 **첫 반입이 이미 만들었다**(§8 첫 줄 · `index` 포함). 래퍼는 그 자리를
**만들지 않는다** — 경로를 잘못 대면 보관 회계가 0 에서 다시 선다. 현물을 본다(소유자가 그 사용자이고
group/other 쓰기가 닫혀 있어야 한다):

```bash
stat -c '%U %G %a %n' /var/lib/bidvector-v2/backups /var/lib/bidvector-v2/backups/index
df -Pm /var/lib/bidvector-v2/backups | awk 'NR == 2 { print "여유 " $4 " MB" }'
```

**② 손으로 한 번 돌린다 — 타이머는 아직 켜지 않는다.** 위 「거는 법」의 명령 그대로. 끝 줄의 계수
(표·행·직전 벌 대비·읽기 점검·보관 벌 수·여유)를 보고, 첫 run 은 직전 정기 벌이 없으므로 비교를
건너뛴다는 사실까지 확인한다.

**③ 뜬 벌이 성한지 §8.1 로 본다.** 방금 뜬 `<시각>-scheduled` 를 `--backup-dir` 로 준다. 끝 줄이
「측정 전부 일치」여야 한다.

**④ unit 세 파일을 깐다 — 타이머는 아직 켜지 않는다.** 위 「unit · timer · drop-in」의 셋
(service 하나 · timer 하나 · `20-alert.conf` 하나)을 만들고 `<저장소>` 를 그 host 의 값으로 바꾼다.
`10-defer.conf` 는 **만들지 않는다**(위 사유). 그 뒤 reload 하고 **깔린 현물**을 본다 — 저장소의 문면이
아니라 systemd 가 읽은 값을 본다.

```bash
sudo systemctl daemon-reload
systemctl cat bidvector-backup.service | command grep -c '^OnFailure=bidvector-alert@%n.service$'
systemctl show -p TimeoutStartUSec -p SuccessExitStatus bidvector-backup.service
systemctl show -p TimersCalendar bidvector-backup.timer
```

첫 줄은 `1` 이어야 하고 `SuccessExitStatus=` 는 **비어 있어야** 한다(미룸이 울어야 한다).

**⑤ 타이머를 켠다.**

```bash
sudo systemctl enable --now bidvector-backup.timer
systemctl list-timers bidvector-backup.timer --no-pager
```

**⑥ 다음 날 아침에 확인한다.** 「가장 최근 정기 백업의 나이」 한 줄이 24 시간 안이어야 한다. 보관 벌
수가 `--keep` 에 닿은 뒤에는 매일 가장 오래된 한 벌이 사라진다(끝 줄의 `지움` 계수).

#### 끄는 법

```bash
sudo systemctl disable --now bidvector-backup.timer
systemctl is-active bidvector-backup.timer   # inactive
```

타이머만 끈다 — unit 파일과 drop-in 은 남겨도 아무것도 돌지 않는다. **끈 동안의 손실 구간은 §8.4 로
돌아간다**(반입 간격 전부). 보관 정리도 함께 멈추므로 쌓인 벌은 `--prune-only` 로 한 번 정리한다 —
**명령은 위 「거는 법」의 둘째 블록 그대로**이고(그것이 정본이다 · 이 갈래는 덤프의 전제를 지나지
않는다 — 알려진 제한 9), 여기에 둘째 판을 두지 않는다. 앞 판은 이 자리에 다른 판을 적었고 그 판의
`--env-file` 이 **이 host 에 없는 자리**를 가리켜 붙여 쓴 운영자가 `3` 으로 서게 했다 — 디스크 압박을
치우려는 순간에 한 라운드를 잃는 꼴이다. 판이 하나면 그 어긋남이 생길 자리가 없다.

`--env-file` 은 **이 갈래에서 읽히지 않는다**(compose 를 한 번도 부르지 않는다) — 다만 인자 검사는
`--prune-only` 분기보다 **앞**이라 **읽을 수 있어야 한다**(없으면 `3`). 복원 점검이 돌고 있으면
**`2`(미뤘다)** 로 서므로, 그 run 이 끝난 뒤 다시 낸다.

#### 알려진 제한

1. **같은 디스크다.** 디스크·host 를 잃으면 백업도 함께 잃는다 — host 밖 사본은 **17L** 이다.
2. **측정과 덤프의 시점 차.** `db-backup.sh` 는 측정 질의를 먼저 돌리고 그 뒤에 덤프를 뜬다(두
   트랜잭션이다). 잠금은 **일회 러너**만 배제하므로 상주 app(web·relay)의 쓰기가 그 사이에 들어오면
   manifest 의 행 수와 덤프 내용이 몇 행 어긋난다. 이 래퍼는 `db-backup.sh` 의 거동을 바꾸지 않는다.
3. **미실행은 잡지 않는다** — `OPEN-17G-NO-MISSED-RUN-ALERT`(M17/17K).
4. **보관 디렉터리를 쓸 수 있는 계정**은 `index` 를 고쳐 반입 백업을 정리 대상으로 만들 수 있다.
   술어가 기대는 것은 「`index` 가 참이다」이고, 그 파일을 쓸 수 있는 자는 이미 백업을 직접 지울 수
   있다 — 권한 상승이 아니다.
5. **백업 바이트의 기밀은 이 절의 몫이 아니다.** 덤프에 계정·감사 행이 들고(자격 **값**은 없다 —
   `db-backup.sh` 가 `--no-role-passwords` 로 뜬다) 보관 디렉터리의 권한이 그 경계다. 암호화는 17L 의
   물음이다.
6. **행 축은 합계라 「표 교체」를 보지 못한다.** 표 하나가 사라지고 같은 행 수의 표가 생기면 표 수·행
   합이 모두 같아 통과한다. 표마다 비교하면 마이그레이션의 정상 변경마다 울게 되므로 합계를 골랐다 —
   설계 한계다(표가 **줄면** 문턱 없이 운다).
7. **읽기 점검은 운영 컨테이너 밖에서 돈다** — 운영 postgres 컨테이너의 이미지 참조로 버릴 컨테이너를
   띄운다(`--rm --network none`). 그 참조를 읽지 못하면 **운영 컨테이너 안으로 퇴화**하고 그 사실을
   표지 줄이 말한다(거기서 멈추면 백업이 없는 날이 된다). 퇴화한 run 은 운영 DB 의 cgroup 예산을 쓴다.
8. **`20-alert.conf` 의 `OnFailure` 가 없으면 그 갈래의 모든 비-0 이 조용해진다.** 저장소 문면은
   가드가 `(unit, OnFailure)` 쌍 집합 등식으로 잠근다(일곱 unit 전수). **깔린 현물**은 활성화 ④ 의
   `systemctl cat` 한 줄이 본다 — 그 둘 사이(깐 뒤 누가 host 의 drop-in 을 지우는 경우)는 미측정이고,
   그 빈칸은 기존 여섯 unit 도 같다(이 slice 가 고치지 않았다).
9. **`--prune-only` 는 덤프의 전제를 지나지 않는다**(잠금 둘·보관 디렉터리 경화·값 검사만 지난다).
   그 설계의 사유는 「타이머를 끈 상황에서 쌓인 벌을 치우는 처방이 그 상황의 전제에 묶이면 안 된다」
   이고, 대가는 반입 기록·트리가 어긋난 셸에서도 **지우기가 돈다**는 것이다 — 지우는 범위는 여섯 조건이
   든다.
10. **행·표 감소 `10` 은 원인이 남는 동안 매일 운다.** 다음 run 은 그 벌이 staging 이름이라 **그것을
   기준으로 삼지 않으므로** 감소 전 벌과 다시 견준다(앞 판은 의심 벌이 정기 이름이라 한 번만 울었고,
   그것이 「감소를 기준으로 삼아 조용해진다」는 더 나쁜 꼴이었다). 그 대가로 서는 날마다 staging 자리가
   하나 는다(위 「서는 run 이 남긴 자리」). 끝내는 길은 위 「표 수 축」 문단의 둘이다.
11. **보관 정리를 건너뛴 정기 run 은 `0` 이다.** 복원 점검이 돌고 있으면 그 run 은 백업을 뜨고
   **정리만** 건너뛴다 — 표지 줄의 `**정리 건너뜀**: <사유>` 가 그 사실을 말하고 종료 코드는 `0`
   이므로 **경보가 울지 않는다**. 사유는 「정리는 매 run `n − keep` 를 다시 세므로 다음 run 이 그 빚을
   갚는다」이고, 백업 자체는 섰으므로 그 run 을 실패로 부를 수 없다. 대가는 **그 사실이 경보 경로에
   오지 않는다**는 것이다 — 복원 점검이 매일 06:40 과 겹치게 깔리면 정리가 **영구히** 건너뛰어지고
   보관이 무한히 는다. 그 상태는 `--min-free-mb` 가 먼저 선다(**`3`** — 전제 실패다. `4`(미룸)와 처방이 다르다: 사람이 치워야 한다). 겹치지 않게 거는 것이 전제다
   (복원 점검은 손 실행이고 17K 가 주기로 걸 때 이 자리를 본다). `--prune-only` 는 다르다 — 그 run 의
   유일한 일이 정리이므로 못 돌리면 **`2`(미뤘다)** 로 선다.
12. **`STAMP` 보다 뒤인 정기 이름은 정기 run 을 세운다**(`10`). 그런 벌이 있으면 그것이 **영원한**
   비교 기준이 되고 `--keep` 자리 하나를 영구히 차지하므로, 비교 기준을 고르는 걸음에서 거절한다.
   시계가 뒤로 갔거나 이름을 손으로 만든 자리다. **치우는 길은 `--prune-only`** 다 — 그 갈래는 비교
   걸음을 돌지 않으므로 그 이름도 평범한 후보이고, 사전식 마지막이라 `--keep` 안에 들어 남는다.
   그래서 실제 처방은 「그 벌을 손으로 걷거나 정기 이름을 고친다」다. 정기 이름의 **심링크**도 같은
   자리에서 `10` 으로 선다(비교 기준이 보관 밖을 가리키고, 정리는 심링크를 거절해 영구히 남는다).
   **그 거절은 덤프 뒤에 선다** — 비교 기준을 고르는 걸음이 덤프·읽기 점검·측정 다음이므로, 그런 벌이
   보관에 있으면 **서는 날마다 한 벌(약 387 MB)을 떠서 버리고** staging 자리가 하나 는다(제한 10 과
   같은 비용이다). 끝에서 기다리는 것은 `--min-free-mb` 거절(`3`)이다. 거절 자체는 옳은 판단이지만
   (fail-closed) 그 비용이 하루 단위로 쌓이므로, 받은 날 치우는 것이 처방이다.
13. **상한이 그 컨테이너를 죽이면 「덤프가 손상됐다」(`9`)로 읽힌다.** `docker run` **자신의** 실패
   (125·126·127)는 `3` 으로 갈랐지만, 컨테이너가 **떠서 죽은** 경우의 종료 코드(OOM kill 의 137 등
   128+n)는 그 셋 밖이라 `9` 로 간다 — 성한 덤프를 손상으로 부른다. 읽기 점검은 스트리밍 순차 읽기라
   `--memory 1g` 가 성한 덤프를 죽일 여지는 작지만(실측 6 초 · 400 MB 덤프), 죽였을 때의 번역은
   거짓이다. 그 run 의 문면에 실리는 **stderr 꼬리**와 `docker` 쪽 기록이 유일한 가름 통로다.
14. **버릴 컨테이너는 `--rm` 이 신호에 발화하지 않는다**(2026-12-02 실측 · docker 29.5.1). `docker run
   --rm` 의 **client** 를 TERM 하면 컨테이너는 **계속 돈다** — `TimeoutStartSec` 로 잘린 run 이나
   `systemctl stop` 이 읽기 점검 컨테이너를 남길 수 있다. 그래서 라벨을 붙였다(`bidvector.readcheck=<시각>`)
   — 찾는 줄은 위 「서는 run 이 남긴 자리를 찾는다」에 있다. 상한은 `--memory 1g --cpus 2` 다.
15. **가드의 가짜 `docker` 는 compose 의 보간을 흉내 내지 않는다.** 그래서 「compose 호출 꼴이 운영
   env 없이 서는가」는 가드가 아니라 **현물 실측**이 본다(evidence 의 그 줄). 이 축에서 한 번 어긋났다 —
   복원 점검이 compose 파일 셋을 함께 주던 판은 가드가 초록인데 운영 host 에서 `${VAR:?}` 보간으로
   섰다(rc 1). 지금은 `-p` 하나로 묻는다.

## 9. 주기 실행 — 알림 훑기 러너

시간이 지나서 생기는 알림(투찰 마감 D-1·D-0, 서류 기한, 담은 공고의 정정)은 **상주 스케줄러가 아니라 일회 러너**가
한 번 훑어 적는다. 주기는 이 host 의 타이머가 진다 — **등록하지 않으면 그 알림들은 하나도 발화하지 않는다.**
러너 자체의 정본은 `docs/runbook/m7-7c3b-notification-sweep.md`(호출 모양 · 종료 코드 · 로그 · 끄는 법)이고,
여기에는 **운영 반입된 스택에서 그것을 어떻게 거는가**만 적는다.

**운영자 승인 항목**: 이 타이머를 켜는 것은 「시간 기반 알림을 실제로 쓰기 시작한다」는 뜻이다 — 반입 승인과 별개로
한 번 확인한다. 러너의 외부 발송은 없다(R-4) · 결과는 알림함과 journal 에만 남는다. **실패했다는 사실**만
systemd 가 §9.5 의 경보로 내보낸다(운영자 설치 · 내용은 unit 이름과 종료 상태까지다).

### 9.1 거는 법

호출은 **저장소의 `tools/prod-notification-sweep.sh`** 가 진다 — 반입과 같은 compose 파일 셋·같은
프로젝트 이름·같은 env 파일을 쓰고, **release 태그를 `<state>/current` 에서 읽는다**(env 파일에 넣지
않는다 — §1.3 이 그 키를 비워 두라고 적는다. 그래서 반입 뒤 갱신을 잊을 수 없다). 끝나지 않은 반입이
있으면 돌리지 않고 멈춘다 — 그때 떠 있는 것은 `current` 가 아니다.

러너는 **반입과 같은 이미지 불변식**도 거친다: `<state>/releases/<current>.manifest` 의 이미지 ID 와 지금
태그가 가리키는 ID 가 같아야 하고, 일회 컨테이너는 `--pull never` 로 뜬다. 누가 태그를 옮겼거나 태그가
로컬에 없으면 **훑지 않고 `exit 3`** 이다(반입이 막는 것을 러너만 통과시키는 길이 없다). 잠금도 반입과
같은 둘을 잡는다(§7.1 의 주) — 반입이 도는 중이면 훑지 않고 다음 주기로 미룬다. 훑기는 멱등이라 그래도 된다.

**트리도 같은 release 에 묶인다**(§3 의 마지막 주): HEAD == `<current>` 의 `git_sha` 이고 추적 파일 변경이
0 이어야 훑는다. 러너는 사본이 아니라 `<저장소>` 에서 직접 도므로, 누가 트리를 옮기면 **반입 한 번이 아니라
주기마다** 다른 커밋의 배선으로 뜨게 된다. 그래서 되돌림 뒤에는 트리를 그 release 의 커밋에 둔다(§7.1).

**지난 run 의 일회 컨테이너가 남아 있으면 돌지 않는다**(`exit 3`). 러너가 신호로 끝나면 — 아래
`TimeoutStartSec` 상한이 대표 경우다 — `--rm` 이 돌지 못해 **운영 DB 자격을 받은 컨테이너가 남는다.**
그 run 은 자기 일회 컨테이너(`<프로젝트>-app-run-sweep` — 이름을 `--name` 으로 고정한다)를 스스로 치우고
그 신호로 죽는다. 그래도 남는 경우(KILL·docker 쪽 실패)는 사람이 치운다 — 무엇이 왜 남았는지 `docker logs`
로 보고 나서다. 러너는 **남의 것을 지우지 않는다**: 치우는 대상은 이름이 고정된 자기 것 하나뿐이고,
운영자가 §12 로 띄운 일회 컨테이너는 손대지 않는다(남아 있으면 위 잔존 검사가 멈추게 하고 사람을 부른다).

**이 스크립트는 사본으로 떼어 둘 수 없다** — compose 파일 셋을 읽으므로 `<저장소>`(§1.4b) 안에서
돈다. 인증서 감시(§「host nginx 조각」)가 단독 스크립트라 사본으로 떼어 둔 것과 다른 점이다. 그래서
이 unit 이 실행하는 내용은 **그 저장소에 쓸 수 있는 사람**이 정한다 — 레인들이 브랜치를 바꾸는 작업
트리를 `<저장소>` 로 쓰지 않는 이유다(§1.4b).

한 번 손으로 확인 — **unit 을 깐 뒤에는 `systemctl start` 로 돈다**(§9.3). 그래야 같은 unit 의 run 이 하나로
묶이고, 타이머가 그 사이 발화해도 systemd 가 두 번째를 띄우지 않는다. 셸에서 직접 부르는 것은 unit 을 깔기
**전**의 확인용이다(그때도 타이머가 없으므로 겹칠 것이 없다):

```bash
cd <저장소>
./tools/prod-notification-sweep.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2
```

셸에서 직접 부른 run 이 도는 중에 타이머가 발화하면, 타이머 run 은 잠금에서 `exit 3` 으로 끝난다(훑기는
멱등이라 다음 주기로 미뤄도 된다) — 그 경로에서 unit 의 `ExecStopPost`(§9.2)가 **남의 컨테이너를 지우지
않도록** 조건이 붙어 있다.

### 9.2 주기 — 하루 두세 번

마감 두 창은 각각 **그날 하루**라, 하루 한 번으로는 그날 몫을 잃을 수 있다(러너 runbook §3). 권장은 KST 이른
아침과 낮이다. 창이 달력일 단위라 한 창에서 여러 번 돌아도 항목은 하나다.

```ini
# /etc/systemd/system/bidvector-notification-sweep.service
[Unit]
Description=bidvector 알림 훑기 (일회 러너)
# **순서 — 수집이 먼저다**(M15/15U). 타이머 넷 모두 `Persistent=true` 라 창을 놓친 뒤 부팅하면 systemd 가
# 밀린 run 들을 거의 동시에 띄운다. 잠금 둘은 **직렬화는 하지만 순서를 정하지 않으므로** 훑기가 먼저
# 잠금을 쥐면 그 catch-up 사슬은 그날의 공고 없이 돈다. `After=` 는 「그 unit 도 이번에 함께 뜬다면 그
# 뒤에」이지 「먼저 띄워라」가 아니다 — 수집이 안 뜨는 주기에는 아무 일도 하지 않는다.
After=bidvector-collection.service

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
ExecStart=<저장소>/tools/prod-notification-sweep.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2
# **상한을 반드시 둔다.** 러너는 훑는 내내 프로젝트·상태 잠금을 쥔다(§7.1 의 주). `Type=oneshot` 은
# 시작 시간 제한이 기본으로 꺼져 있으므로, 러너가 매달리면 잠금이 풀리지 않고 **반입과 되돌림이
# `exit 2` 로 거절된다** — 사고 중에 가장 필요한 두 경로다. 상한이 지나면 systemd 가 러너를 죽이고
# fd 가 닫히며 잠금이 풀린다.
TimeoutStartSec=15m
TimeoutStopSec=1m
# 상한에 걸려 죽은 run 은 **자기 일회 컨테이너를 스스로 치운다**(TERM·INT·HUP trap). 아래 줄은 그래도
# 남는 경우(KILL 로 trap 이 못 돈 경우)를 위한 겹이고 **조건이 반드시 붙는다.**
#
# **조건 없이 두면 남의 run 을 지운다.** 이 unit 밖에서 같은 이름으로 도는 run 이 있으면(§9.1 의 손
# 실행) 타이머 run 은 잠금에서 `exit 4` 로 끝나는데, 조건 없는 ExecStopPost 는 그때도 돌아 **진행
# 중인 남의 컨테이너를 rm -f** 한다. 그래서 셋에서는 **아무것도 하지 않는다**:
# ⓐ 성공 종료(`--rm` 이 이미 지웠다) · ⓑ `exit 3`(전제 실패 — 그중 「일회 컨테이너 이름이 전역에서 이미
# 쓰임」은 **그 이름의 컨테이너가 남의 것**이라는 뜻이라, 조건이 없으면 바로 그것을 지운다) ·
# ⓒ `exit 4`(미뤘다 — 남의 실행이 있다는 뜻이고, 자기 일회 컨테이너를 띄우지도 않았다).
# 남는 것은 timeout·신호·그 밖의 실패뿐이다.
# `$$` 는 systemd 가 아니라 `sh` 가 펼치라는 뜻이고, stderr 를 버려 정상 경로의 「No such container」가
# journal 에 쌓이지 않게 한다(journal 이 유일한 창구다 — 무해한 오류 줄이 사람을 길들인다).
# **프로젝트 이름이 다르면 이 줄도 함께 바꾼다**(기본값은 운영 compose 의 `name:` 이다).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-sweep >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-notification-sweep.timer
[Unit]
Description=bidvector 알림 훑기 — 하루 두 번

[Timer]
OnCalendar=*-*-* 07:30 Asia/Seoul
OnCalendar=*-*-* 13:30 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**실행 사용자**: `User=` 는 §1 에서 반입을 돌린 사용자와 **같아야 한다**(docker 소켓 접근). §1.3·§1.4 가 쓰는
`$USER` 가 이 host 에서는 `deploy` 다 — 다르면 두 자리를 함께 바꾼다.

### 9.3 켜고 확인

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now bidvector-notification-sweep.timer
systemctl list-timers bidvector-notification-sweep.timer   # NEXT 가 비어 있지 않아야 한다
sudo systemctl start bidvector-notification-sweep.service  # 한 번 즉시 돌려 결과를 본다
journalctl -u bidvector-notification-sweep -n 50
```

### 9.4 실패 감지

종료 코드는 러너 runbook §4 가 정본이다 — `0` 완료 · `1` 예외 · `2` 적지 못한 알림(`failed>0`). 여기에
`tools/prod-notification-sweep.sh` 자신의 **`3` 전제 실패**와 **`4` 미룸**이 더해진다.

**`4` 는 실패가 아니다**(M15/15M). 반입·되돌림·다른 훑기·§9.1 의 손 실행이 도는 중이면 잠금을 잡지 못하고
**훑지 않고 다음 주기로 미룬다** — 훑기는 멱등이라 그래도 된다. 그래서 §9.5 의 경보 drop-in 은
`SuccessExitStatus=4` 로 그 코드를 실패에서 뺀다. 잠금 **자리·권한**이 어긋난 경우(소유자가 남이다 ·
group/other 쓰기가 열렸다 · 잠금 파일을 열지 못했다)는 미룸이 아니라 전제 실패라 `3` 에 남는다.

`3` 전제 실패: env 파일을 읽지 못했다 · compose 판이
하한 미만이다 · 잠금 자리의 소유자·권한이 어긋났다 · 반입 기록이 없거나 손상됐다 ·
끝나지 않은 반입이 있다 · release manifest 가 없다 · 태그 ID 가 manifest 와 다르다 · **트리가 그 release 의
커밋이 아니거나 추적 파일이 더럽다**(§9.1 — `git checkout` 뒤 다시) · app 설정 통로가 기대와 다르다 ·
**해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다**(`--project` 에 정규화 전 글자를 준 경우) ·
**지난 run 의 일회 컨테이너가 남아 있다**(문면의 이름을 `docker logs` 로 보고 `docker rm -f`) ·
**일회 컨테이너 이름이 전역에서 이미 쓰이고 있다**(이 프로젝트 밖의 컨테이너 — 이름 공간은 전역이다).
**`3` 은 앱 장애가 아니라 스택·설정 상태의 문제**이고, 원인은 그 run 의 마지막 줄에 그대로 적힌다.
신호로 끝난 run 은 `3` 이 아니라 **그 신호**로 끝난다(journal 의 `signal=TERM`) — 그 경로에서 이 run 의
일회 컨테이너는 스스로 치운다.
**실패했다는 사실은 §9.5 의 `OnFailure` 경보가 밀어 준다**(운영자가 설치한 뒤부터 — 그 전에는 journal 이
유일한 창구다). 경보가 나르는 것은 「무엇이 깨졌는가」까지이고, **왜**의 정본은 여전히 이 절의 journal 이다.
아래 주기 확인은 경보를 걸었더라도 그대로 둔다 — 경보는 **실패한 run** 을 알리고, 이 확인은 **아예 돌지
않은 타이머**를 잡는다(발화하지 않는 것은 실패하지 않는다):

```bash
# 최근 이틀 안에 COMPLETE(0) 로 끝난 run 이 있는가
journalctl -u bidvector-notification-sweep --since -2d | grep -c 'exit=COMPLETE(0)'
# 0 이면 셋 중 하나다: ① 타이머가 꺼졌다(§9.3 의 list-timers) ② 매 run 이 실패했다(같은 로그의 cause=)
# ③ **매 run 이 미뤘다**(`exit 4` — 잠금을 쥔 프로세스가 매달려 있다. `4` 는 경보를 부르지 않으므로
#    이 계수가 그 경우의 **유일한** 창구다. 로그의 마지막 줄이 「… 돌고 있다」면 그 쥔 쪽을 찾는다).
journalctl -u bidvector-notification-sweep --since -2d | grep -c '돌고 있다'
systemctl list-timers bidvector-notification-sweep.timer
# **감시자를 감시한다** — 경보가 못 나가면(자격 만료·봇 차단·DNS·TLS) 이 unit 이 failed 에 남을 뿐
# 아무도 모른다(경보에는 OnFailure 가 없다 — §9.5 ②). 비어 있어야 한다.
systemctl list-units 'bidvector-alert@*' --state=failed
```

「안 도는 것처럼 보일 때」의 진단은 러너 runbook §6 이다.

### 9.5 실패 경보 — OnFailure (운영자 설치, M15/15M)

§9.4 의 주기 확인은 **사람이 journal 을 본다**는 전제에 기댄다. 2026-11-21 의 세 번 연달은 실패(반입 트리가
release 커밋이 아니어서 `exit 3` — §3 의 사건)가 며칠 동안 아무에게도 닿지 않은 것이 그 전제의 값이다.
systemd 가 실패를 **아는** 자리는 `OnFailure=` 이고, 거기에 한 줄짜리 Telegram 경보를 건다.

**보내는 것**: unit 이름 · host 이름 · `Result`/`ExecMainStatus` · KST 시각 · `journalctl -u <unit> -n 50`
안내. **journal 본문은 보내지 않는다** — 훑기 로그에는 공고·계정 식별자가 들어갈 수 있고, 그것을 외부
채널로 옮기는 자리를 두지 않는다. 채널은 「무엇이 깨졌는가」만 알고 **왜**는 §9.4 가 진다.

**R-4 와의 자리**: 이것은 사용자 알림의 채널 발송이 아니라 **운영 경보**다. 자격·chat 은 §13.2 의
`relay.env` 를 그대로 쓰므로, §13 을 켜지 않았으면 두 값이 없어 경보도 서지 않는다 — 그때는 ④ 의 직접
실행이 `exit 2` 로 그 사실을 말한다(조용히 서는 길이 없다). **그 창구를 여는 것이 ② 에 `EnvironmentFile=`
을 두지 않는 쪽이다**(M15/15R): 그 줄이 있으면 파일 부재는 `-` 접두가 받아야 하는 systemd 쪽 갈래가 되고,
접두를 빠뜨린 판은 기동에서 끊겨 스크립트의 진단이 아예 돌지 않는다. 줄이 없으면 **두 갈래(파일 없음 ·
값 비었음)가 처음부터 스크립트의 `exit 2` 하나**로 모인다 — 그 unit 이 자격을 환경에 올리지 않는 쪽이
좁기도 하다(② 의 주석).

**울리지 않아야 할 것 — 미룸(`exit 4`)**. 반입·되돌림·손 실행이 타이머 창과 겹치면 훑기는 잠금을 잡지
못하고 **다음 주기로 미룬다**. 그 자리는 §9.1 이 「설계된 정상」이라고 적는 갈래이고, 2026-11-21 의 진짜
사건(`exit 3`)과 **문면이 같으면 받는 사람이 둘을 가를 수 없다** — §9.2 의 「무해한 오류 줄이 사람을
길들인다」와 같은 축이다. 그래서 미룸은 **자기 종료 코드 `4`** 를 갖고(§9.4), drop-in 이
`SuccessExitStatus=4` 로 그것을 실패에서 뺀다. 갈림은 글자가 아니라 잠금 경합 여부로 선다
(`tools/prod-env.sh` 의 `_PROD_LOCK_BUSY`) — 잠금 **자리·권한**이 어긋난 경우는 여전히 `3` 이고 경보가 운다.

**자격은 argv 에 올라가지 않는다.** Bot API 는 자격을 URL 경로에 두므로 `curl <url>` 로 부르면 그 값이
같은 host 의 `/proc/<pid>/cmdline` 에 올라간다. 스크립트는 URL 을 **설정으로** 넘기고, 응답 본문과 curl
의 글자는 어느 출력으로도 건너오지 않는다(그래서 journal 에도 남지 않는다). 그 거동은
`tools/prod-alert-check.sh` 가 가짜 Telegram 서버 앞에서 매 PR 에 잰다.

**① 스크립트를 운영 자리로 복사한다** — §4.5 의 인증서 감시와 같은 이유다(작업 트리를 가리키면 거기에
쓸 수 있는 누구나 이 unit 이 실행하는 내용을 바꾼다). 바뀌면 다시 깐다(§3 의 「반입 뒤 — 운영 자리 사본 갱신」).

```bash
sudo install -d -m 755 /usr/local/lib/bidvector-v2
sudo install -m 755 -o root -g root tools/prod-alert-telegram.sh /usr/local/lib/bidvector-v2/prod-alert-telegram.sh
```

**순서 단서 — `exit 4` 는 반입 뒤에 선다.** 미룸의 종료 코드를 담은 release 를 **반입하기 전까지는**
`<저장소>` 의 러너가 여전히 미룸도 `3` 으로 끝낸다. 그래서 그 사이에는 반입·되돌림·손 실행이 타이머
창과 겹칠 때마다 경보가 한 통 온다 — **문서가 틀린 것이 아니라 아직 그 판이 안 깔린 것**이고, 반입과
함께 저절로 바뀐다. 아래 drop-in 둘은 **먼저 깔아도 해가 없다**(없는 코드를 성공으로 보는 것뿐이다).

**② 경보 unit 템플릿** — `@` 템플릿 하나를 모든 unit 이 나눠 쓴다:

```ini
# /etc/systemd/system/bidvector-alert@.service
[Unit]
Description=bidvector 운영 경보 — %i 실패
# **여기에는 OnFailure 를 달지 않는다** — 경보가 실패하면 경보가 경보를 부른다.

[Service]
Type=oneshot
User=deploy
# 자격 두 값은 §13.2 의 파일에서 온다 — **이 unit 은 그 파일을 환경으로 올리지 않는다**(M15/15R, S-4).
# `User=deploy` 이고 §13.2 의 현물이 `deploy:deploy 0600` 이므로 **스크립트가 파일을 직접 읽고**,
# `_value_of` 는 **파일 갈래를 환경 갈래보다 먼저** 본다 — 그래서 `EnvironmentFile=` 을 걷어도 이 host 의
# 거동이 바뀌지 않는다. 걷는 이유는 §13.3 이 relay unit 에서 그 줄을 걷은 것과 **같다**: 값이 이 unit
# 프로세스의 환경에 올라가지 않는 쪽이 좁다(`/proc/<pid>/environ` 축). 그 통로를 받아들였던 사유
# (「오늘은 relay 와 같은 배선을 쓰는 쪽을 골랐다」)는 15Q 에서 전제가 사라졌다 — relay 는 더 이상
# 그 배선이 아니다.
#
# 스크립트의 해석기는 **손으로 고칠 때 생기는 artifact 넷**(CRLF · 값 뒤 공백·탭 · `=` 뒤 공백 ·
# 따옴표 뒤 CR·공백)에서 systemd 와 같은 값을 낸다. 전수 동치는 아니다 — 따옴표 **안**의 C 이스케이프·
# 줄 잇기·여러 줄 값은 풀지 않고, 세 키의 모양 검사가 그런 값을 거부한다(fail-closed).
# **파일 부재는 여전히 스크립트의 `exit 2` 한 창구로 모인다** — `[ -r "$ENVF" ]` 갈래가 같은 값을 낸다
# (`-` 접두가 하던 일이고, 그래서 그 줄이 없어도 조용히 서는 길이 생기지 않는다).
#
# **core dump 축을 좁힌다**(S-9) — 「막는다」가 아니다. 봇 자격은 스크립트의 셸 변수와 `curl` 의 메모리에
# 요청이 끝날 때까지 살아 있고, 덤프가 남으면 그 값이 디스크로 간다. 15P 의 「이 파일에는 파일로 쓰는
# 자리가 없다」 정적 술어는 스크립트의 구문을 보지 **커널이 쓰는 파일**을 보지 않는다.
#
# **`core_pattern` 이 파이프 핸들러인 host 에서는 커널이 RLIMIT_CORE 를 강제하지 않는다**
# (`core(5)`: "The RLIMIT_CORE limit is not enforced for core dumps that are piped to a program").
# `LimitCORE=` 는 그 rlimit 를 세우는 지시이므로 그런 host 에서 이 줄은 **효과가 없다** — 2026-11-25
# 실측 기준 이 host 가 그렇다. 가르는 명령은 하나다:
#
#     cat /proc/sys/kernel/core_pattern     # `|` 로 시작하면 이 겹은 없는 것이다
#
# 통로를 실제로 닫으려면 그 값을 파이프 아닌 꼴로 두어야 하고 그것은 host 결정이라 이 slice 밖이다
# (세 unit 전부 + host 의 `core_pattern` 이 hardening 묶음 slice 몫 — §11 제한 7). 줄은 남긴다: 파이프가
# 아닌 host 에서는 맞는 지시이고, 이 unit 하나에만 넣어도 세 unit 의 모양이 어긋나지 않는다.
LimitCORE=0
ExecStart=/usr/local/lib/bidvector-v2/prod-alert-telegram.sh %i
# 경보가 매달려 자리를 쥐지 않게 한다 — 스크립트 자신도 connect 5s · 전체 15s 로 끊는다.
TimeoutStartSec=2m
```

**이미 깔린 경보 unit 을 맞춘다**(2026-11-24 설치분 — 위 두 줄이 앞 판과 다르다). 저장소만 고쳐서는
host 의 unit 이 바뀌지 않는다:

**두 편집을 먼저, 멱등하게. `daemon-reload` 는 그 뒤에 한 번.** 순서가 중요하다 — `daemon-reload` 는
**그 시점의** 파일을 읽으므로, 뒤에 넣은 줄은 다음 reload 까지 적용되지 않고 아래 확인이 옛 값을 보인다.
둘 다 두 번 쳐도 같은 결과여야 한다(이 slice 가 §13.2 에서 세운 바로 그 규율이다).

```bash
U=/etc/systemd/system/bidvector-alert@.service
# ① 자격을 환경에 올리던 줄을 지운다(없으면 아무 일도 하지 않는다 — 줄 머리·전문 앵커라 과잉 매치가 없다).
sudo sed -i '/^EnvironmentFile=-\/etc\/bidvector-v2\/relay\.env$/d' "$U"
# ② core dump 축의 줄을 [Service] 아래에 넣는다 — **이미 있으면 넣지 않는다**(두 번 쳐도 한 줄).
sudo grep -qx 'LimitCORE=0' "$U" || sudo sed -i '/^User=deploy$/a LimitCORE=0' "$U"
# ③ 두 편집이 끝난 뒤 한 번.
sudo systemctl daemon-reload
# ④ **한 호출로** 묻는다. 빈 출력이 성공 신호가 되지 않게 둘을 함께 받는다 —
#    · `EnvironmentFiles` 줄이 없다 = 걷혔다   · `LimitCORE=0` = 이 호출이 그 unit 을 실제로 읽었다
#    · 아무 줄도 없다 = 측정이 안 된 것이다(속성 이름·unit 이름을 본다. 빈 속성은 줄 자체가 안 나온다)
#    · `EnvironmentFiles=…` 가 보이거나 `LimitCORE` 가 0 이 아니다 = **① · ② 의 앵커가 이 host 의 꼴과
#      다르다**(`-` 접두 없음 · 등호 앞뒤 공백 · `User=` 가 다른 값) — 둘 다 조용한 no-op 이다.
#      `cat "$U"` 로 그 줄을 눈으로 보고 손으로 고친 뒤 ③ 부터 다시 친다(앵커를 넓히지 않는다 —
#      넓힌 정규식이 남의 줄을 지우는 쪽이 더 나쁘다).
systemctl show -p EnvironmentFiles -p LimitCORE 'bidvector-alert@bidvector-notification-sweep.service.service'
# ⑤ 맨 끝 — **실제로 한 통 간다**(④ 와 같다). 받는 쪽에 미리 말해 둔다.
sudo systemctl start 'bidvector-alert@bidvector-notification-sweep.service.service'
```

**선택 — 사본 다시 깔기.** 이 slice 는 `tools/prod-alert-telegram.sh` 의 **진단 문면 한 줄**도 고쳤다
(지워진 `EnvironmentFile=` 을 가리키고 있었다). 거동은 같으므로 급하지 않다. 문면까지 맞추려면 §9.5 ① 의
줄을 다시 친다: `sudo install -m 755 -o root -g root tools/prod-alert-telegram.sh /usr/local/lib/bidvector-v2/prod-alert-telegram.sh`.

**③ 훑기 unit 에 drop-in 둘** — §9.2 의 unit 파일은 **고치지 않는다**. **둘로 나누는 것이 설계다**:
「미룸은 실패가 아니다」는 경보와 **독립인 러너의 계약**이고, 한 파일에 담으면 경보를 끄는 `rm` 한 줄이
그 계약까지 되돌려 반입과 겹친 미룸이 다시 unit failed 로 찍힌다.

```ini
# /etc/systemd/system/bidvector-notification-sweep.service.d/10-defer.conf
[Service]
# **미룸은 실패가 아니다**(§9.4 의 `4`). 이 줄이 없으면 반입·되돌림·손 실행이 타이머 창과 겹칠 때마다
# 진짜 사건과 같은 문면의 경보가 한 통씩 온다. 경보를 끄더라도 **이 파일은 남긴다.**
SuccessExitStatus=4
```

```ini
# /etc/systemd/system/bidvector-notification-sweep.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

`%n` 은 그 unit 의 전체 이름이라 인스턴스는 `bidvector-alert@bidvector-notification-sweep.service.service`
가 된다 — `.service` 로 두 번 끝나는 것이 맞다(앞은 인스턴스 이름, 뒤는 템플릿의 확장자다).

**④ 켜고 한 번 보낸다.** 배선과 경보 경로를 **나눠** 잰다 — 훑기를 일부러 깨는 것은 운영 스택을 건드리므로
하지 않는다:

```bash
sudo systemctl daemon-reload
systemctl show -p OnFailure bidvector-notification-sweep.service       # 비어 있지 않아야 한다(배선)
systemctl show -p SuccessExitStatus bidvector-notification-sweep.service  # 4 가 보여야 한다(미룸 제외)
# 아래 줄은 **실제로 메시지를 보낸다.** 받는 쪽에 「설치 확인용 한 통」이라고 미리 말해 둔다.
# 훑기를 돌리는 것이 아니라 경보만 한 번 돌린다(잠금도 잡지 않는다).
sudo systemctl start 'bidvector-alert@bidvector-notification-sweep.service.service'
journalctl -u 'bidvector-alert@bidvector-notification-sweep.service.service' -n 20
```

**끄는 법**: **`20-alert.conf` 만** 지운다 — `10-defer.conf` 는 남긴다(위 ③ 의 사유: 미룸 의미는 경보와
독립이고, 지우면 반입과 겹친 미룸이 다시 unit failed 로 찍힌다).

```bash
sudo rm /etc/systemd/system/bidvector-notification-sweep.service.d/20-alert.conf
sudo systemctl daemon-reload
# **끈 것도 실측한다** — ④ 가 「걸렸음」을 재는 것과 같은 줄로 「비었음」을 본다.
systemctl show -p OnFailure bidvector-notification-sweep.service          # 이번에는 비어 있어야 한다
systemctl show -p SuccessExitStatus bidvector-notification-sweep.service  # 4 는 **그대로** 있어야 한다
```

템플릿과 스크립트 사본은 남겨도 아무 일도 하지 않는다.

**인증서 감시에도 경보를 건다 — 선택이 아니다**(M17/17K). 블록은 §4.5 가 든다(그 절의
`20-alert.conf`). 그 검사는 하루 한 번이고 `exit 1` 이 곧 「갱신이 아흐레째 실패」이며, 그 갈래의
조용한 실패는 **인증서 만료 = 전면 중단**이다. `10-defer.conf` 는 두지 않는다(같은 절의 사유).

### 9.6 미실행 감시 — 마지막 실행의 나이 (운영자 설치, M17/17K)

§9.5 가 아는 것은 **돌다가 실패한 것**이다. §8.6 이 재는 사각은 그 반대쪽이다 — **돌지 않은 것**과
**며칠 이어진 미룸**과 **따라잡기 뒤에 남은 공백**은 어느 `OnFailure` 도 띄우지 않는다. 이 절이
재는 것을 「실패했는가」에서 **「마지막 실행이 얼마나 오래됐는가」**로 바꾼다.

**systemd 는 역사를 갖지 않는다.** `systemctl show` 가 주는 것은 **마지막 run 한 번**의
`Result`·`ExecMainStatus`·시작·마침 시각이고, 그 run 이 미룸(`4`)이면 **그 앞의 성공이 언제였는지
systemd 는 모른다.** 그래서 `tools/prod-run-watch.sh` 가 갈래마다 **마지막 liveness 결말의 시각을
단조 장부로** 쥔다(상태 파일 — 아래). 그 장부가 「미룸 사흘」과 「돌았다 한 번」을 가른다.

**재는 것은 「일을 했는가」가 아니라 「돌았는가」다.**

    liveness(unit) = ({`0`} ∪ 그 unit 에 깔린 `SuccessExitStatus`) − 미룸(`4` · relay 의 `5`)

`SuccessExitStatus` 는 실패에서 **빼는** 목록이 아니라 성공에 **더하는** 목록이고, 그 안에는 두 가지가
섞여 있다 — **설계된 무작업**(개찰 수집·개찰 승격·낙찰 수집의 `2`. 받을 것이 없었던 날도, **그날
몫을 받다가 예산·쿼터·절단에서 멈춘 날**도 같은 코드다 — §15.4·§16.4 의 표대로 개찰·낙찰 수집은
`INCOMPLETE`, 개찰 승격은 `SAMPLE_NOT_CONFIRMED` 이고 둘 다 **매일의 정상 결말**이다. 다음 run 이
이어 돈다)과 **미룸**(잠금 경합으로 **아무 일도 하지 않았고**
다음 run 이 같은 일을 한다). `0` 만 세면 그 갈래 셋이 **건강할 때 STALE 로 울고**, 영구히 우는 경보는
꺼진다. 미룸만 빼면 그 거짓 경보가 없고 「미룸이 사흘 이어짐」은 그대로 선다. 집합은 **깔린 문면에서
유도한다**(`systemctl show -P SuccessExitStatus`) — 감시에 unit 별 코드 목록이 없다. 미룸 코드 둘의
정본도 밖이다: `4` 는 공유 잠금 술어(`tools/prod-env.sh`)의 경합 코드이고 `5` 는 relay 러너의
`LEASE_BUSY`(§13.2 표)다. 깔린 갈래 가운데 `5` 를 성공 집합에 둔 것은 relay 뿐이고 다른 갈래의
`5`(`ALREADY_RUNNING`)는 성공 집합 밖에서 **운다**.

**감시 대상은 열거가 아니다.** 깔린 `bidvector-*.timer` 전수와 **등재본**
(`config/quality/run-watch-units.txt`)의 **합집합**을 돌고, 등재본에 없는 타이머는 문면으로 말한다 —
깔린 것만 보면 **안 깔린 갈래가 조용히 빠지고**(백업 타이머가 2026-12-01 까지 그랬다) 등재본만 보면
**등재되지 않은 채 깔린 것**이 안 보인다(수는 적지 않는다 — 세는 자리는 등재본과 깔린 전수다). 둘 중 하나라도 `loaded` 가 아니면 그 갈래는 `UNKNOWN` 이다.

**문턱에 손으로 적은 수가 없다.** 갈래마다

    2 × (그 unit 의 OnCalendar 최대 연속 간격) + TimeoutStartSec(없으면 0) + (감시 자신의 최대 간격)

이고 **간격은 systemd 가 계산한다**(`systemd-analyze calendar` 의 발화 시각을 모아 이웃 차의 최댓값).
달력 문법(쉼표 목록 · 요일 지정 · 시간대)을 우리가 해석하지 않는 자리다. **`OnCalendar` 가 여럿이면
합집합의 시간선을 가장 먼저 끝나는 spec 에서 끊는다** — 주기가 다른 spec 이 섞이면 뒤쪽에 느린 spec
끼리의 이웃만 남아 최댓값이 참값의 몇 배가 되고 **문턱이 그만큼 느슨해진다**(fail-open · 결과는
침묵이다). 셋째 항이 **감시 지연**이다 —
감시가 하루 두 번이면 최악 그 간격만큼 늦게 본다. **감시 타이머가 깔리지 않았으면 그 항은 0** 이고
(문턱이 그만큼 좁아진다 — fail-closed) 그 사실은 감시 자신의 갈래가 `UNKNOWN` 으로 따로 말한다.

**상태는 넷이고 바뀔 때만 운다.** `OK` · `STALE`(**축 A** — 마지막 실행이 문턱을 넘겼다 · 백업 파일
축도 이 값을 쓴다) · `GAP`(**자료 축** — 덮인 조회일이 §14.5 의 신선도 문턱을 넘겼다) ·
`UNKNOWN`(깔리지 않았다 · 마지막 liveness 결말을 모른다 · 장부가 손상됐다 · **장부의 값이
미래다** · 원천을 읽지 못했다 · **보관 벌 수 축을 재지 못했다**).
지속 중에는 시각·수가 변해도 조용하고, 회복도 **한 통**이다(되풀이 경보는 무시를 가르친다).
**첫 평가가 비정상이면 한 통 보낸다** — 장부에 없는 갈래가 비정상이면 그 run 에서 울린다.

`GAP` 은 **「받지 않은 날의 수」가 아니다.** 저장소에 그 수는 없다 — 덮임은 「잘림으로 끊기지 않은
연속 성공 구간」의 끝(`coveredThrough`)이고, 그 뒤의 날이 몇이든 **받지 않았거나 반쪽**이라는 한 가지
사실로 선다. 발송 본문의 수 칸은 그 끝이 오늘에서 며칠 뒤처졌는가이고 **표시용**이다(판정은 §14.5 의
커널이 자기 문턱으로 내린다 — 감시는 문턱을 다시 세우지 않는다). 그 문면은 **전 업종 수집 확인을
함의하지 않는다**: 덮임의 바는 조회일마다 요구하는 **슬롯의 계수**이고 업종 집합이 아니다
(`OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET`).

**상태 파일을 지워도 조용해지지 않는다.** 지운 자리의 판정은 **마지막 run 의 결말**에서 서고, 그
결말이 미룸이면 마지막 liveness 결말을 알 수 없어 `UNKNOWN` 으로, liveness 결말이어도 그 시각이 문턱을 넘겼으면
`STALE` 로 운다 — 조용한 경우는 「그 갈래가 방금 성공했다」일 때뿐이고 그것은 참말이다. 그래서
**부재는 손상이 아니다**(부재 = 첫 run · 손상 = 모든 갈래 `UNKNOWN`). 부재를 손상으로 보면 첫 run 이
모든 갈래를 울리고 참말은 둘째 run 에서야 나온다.

**보내는 것은 셋뿐이다**: 갈래 이름 · 마지막 실행 · 뒤처짐 일수. 그 둘째 칸의 뜻은
**liveness 결말**이다(「일을 한 때」가 아니다 — 위 liveness 집합) · 셋째 칸은 **표시용**이고
「받지 않은 날의 수」가 아니다. 플래그 이름(`--last-success`·`--gap-days`)은 wire 계약이라 그대로
두고, 받는 사람이 읽는 **본문의 칸 이름**만 그 뜻에 맞춘다. host 이름 · `Result`/
`ExecMainStatus` · `journalctl` 안내는 이 유형에 **없다**(§9.5 의 실패 경보와 다른 틀이다). 그 열거는
필터가 아니라 **발송기 안의 고정 틀**이고 `tools/prod-alert-telegram.sh` 에는 **문면 인자가 없다** —
호출자가 칸을 넓힐 수 없다. 통로·자격은 §13.2 의 `relay.env` 그대로이고 **새 자격이 0** 이다.

**화면과 같은 원천.** 자료 축은 감시가 셸에서 질의하지 않는다 — **17C 의 읽기 use case 를 그대로
부르는 읽기 전용 일회 러너**가 갈래마다 한 줄을 찍고 감시가 그 줄을 읽는다. 사용자 화면의 「낡음」과
운영자 경보가 **같은 코드**를 지난다(정의를 둘로 만들지 않는다 — §14.5 ④ ⓔ 의 날짜 계수는 그 정의가
아니고, 그 줄은 사람이 읽는 참고다). 러너는 `--bidvector.freshness-report.mode=once` 로만 서고
(그 속성이 없으면 빈이 없다) **쓰기가 0** 이다.

계약된 꼴이다 — 감시가 이 문법으로 읽는다.

```text
freshness-report <갈래> coveredThrough=<YYYY-MM-DD|none> verdict=<FRESH|STALE|NEVER_COLLECTED|NOT_JUDGED> notJudged=<사유|none>
freshness-report-complete branches=<N>
```

**완결 표식이 없거나 그 수가 받은 줄 수와 다르면 자료 축을 읽지 않는다**(그 갈래가 `UNKNOWN` 이 된다).
끊긴 출력과 완결이 같은 모양이면 **침묵이 초록**이 되기 때문이다. 줄은 Spring 로거의 접두(시각·수준·
클래스)를 달고 나오므로 감시는 줄머리를 앵커로 쓰지 않는다. 러너의 종료 코드는 `0`(읽었다 — `STALE`
도 0 이다)과 `1`(읽지 못했다 · 사유 토큰 한 줄)뿐이고, 비-0 은 **자료 축만** `UNKNOWN` 으로 만든다.

**두 층의 분담.** 갈래마다 **누가 재는가**가 다르고, 그 가름은 §14.5 의 정책이 든다.

| 갈래 | 자료 축(17C) | 미실행 축(이 절) |
| --- | --- | --- |
| 공고 목록(`bidvector-collection`) | **일일 지연으로 잰다** — 덮인 조회일이 문턱을 넘기면 `GAP` | 마지막 실행의 나이 |
| 개찰 결과(`bidvector-opening-collection`) | **재지 않는다**(`NOT_JUDGED` — 성숙 지연 캠페인이라 덮인 조회일이 **구조적으로** 과거다) | 마지막 실행의 나이 — **그 갈래의 미실행은 이 축이 혼자 진다** |
| 낙찰 수집(`bidvector-award-collection`) | **갈래가 없다**(17C 의 갈래는 화면의 사실 둘이다) | 마지막 실행의 나이 |
| 그 밖의 주기 갈래 | 없음 | 마지막 실행의 나이 |

개찰 갈래를 일일 문턱으로 재면 **건강한 캠페인이 영구히 「지연」**이 되고, 영구히 우는 경보는 꺼진다.
그래서 그 갈래의 신선도는 날짜가 아니라 **unit 이 돌았는가**로만 선다. 낙찰 수집에 자료 갈래를 적으면
러너가 그 줄을 찍지 못해 **매 창 `UNKNOWN`** 이 되므로, 없는 갈래는 기다리지 않는다.

#### 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다. `--dry-run` 이 **하지 않는 것은 발송뿐이다** — 이 run 은 운영에
닿는다. ⓐ 운영 자물쇠를 쥔다(같은 자물쇠를 쓰는 타이머 run 은 그 동안 `4` 로 미룬다 — 10:00·17:00
창과 겹치면 그 창이 비는 날이 된다). ⓑ 자료 축을 재려고 **읽기 전용 one-shot 컨테이너**를 띄워 운영
DB 를 읽는다(쓰기 0 — §9.6 의 축 B). ⓒ 상태 파일을 **쓴다** — 칸마다 뜻이 다르다. **마지막 실행
칸**은 그 시점의 systemd 결말(`ExecMainExitTimestamp`)로 전진하므로 **다음 타이머 창이 쓸 값과 같고
나이가 그보다 젊어지지는 않는다**. **`watchedAt` 은 손 run 시각이 된다** — 그 칸을 맥박으로
읽는 소비자에게는 타이머가 뜨지 않은 창도 맥박이 있는 것으로 보인다. **17M 은 그 칸을 읽지 않기로
했다**(§9.7 · `OPEN-17M-WATCHER-MUTUAL-PULSE`)므로 오늘 그 가름을 지는 소비자는 없고, 이 문면은
그 칸을 읽으려는 다음 소비자가 먼저 풀어야 하는 조건이다. 판정 칸만 앞 값을
그대로 둬 전이를 소비하지 않으니 손 run 뒤의 첫 창은 「앞서 무엇을 보냈는가」를 잃지 않는다. 자물쇠
때문에 창 밖에서 돌린다.

```bash
cd <저장소>
./tools/prod-run-watch.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --backup-dir /var/lib/bidvector-v2/backups --relay-env-file /etc/bidvector-v2/relay.env --dry-run
echo "exit=$?"
```

#### unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-run-watch.service
[Unit]
Description=bidvector 주기 갈래 미실행 감시 (마지막 실행의 나이)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
ExecStart=<저장소>/tools/prod-run-watch.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --backup-dir /var/lib/bidvector-v2/backups
# 상한을 둔다(§9.2 와 같은 이유) — 자료 축이 일회 컨테이너 하나를 띄우는 동안 프로젝트 잠금을 쥔다.
TimeoutStartSec=10m
TimeoutStopSec=1m
# 신호로 끝난 run 이 자료 축의 일회 컨테이너를 남기면 **다른 래퍼의 잔존 술어**가 다음 run 을 세운다.
# **제외 코드가 형제 래퍼와 다르다** — 이 감시의 코드 지도는 `2`=미룸(자기 배제 잠금 경합) ·
# `3`=전제 실패 · `4`=발송 실패 · `5`=상태 파일 쓰기 실패다. `2` 로 끝난 run 은 **다른 run-watch 가
# 돌고 있다**는 뜻이고 그 run 이 같은 이름의 일회 컨테이너를 쓰는 중일 수 있으므로, 미룬 쪽이
# 치우면 **살아 있는 남의 컨테이너**를 지운다(겹침 창은 「거는 법 — 손 실행」의 손 run 과 타이머 run
# 이다). `4`·`5` 는 컨테이너가 이미 `--rm` 으로 사라진 뒤라 둘 이유가 없다.
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 2 ] || [ "$$EXIT_STATUS" = 3 ] || docker rm -f bidvector-v2-prod-app-run-freshness-report'
```

```ini
# /etc/systemd/system/bidvector-run-watch.timer
[Unit]
Description=bidvector 미실행 감시 — 하루 두 번

[Timer]
OnCalendar=*-*-* 10:00 Asia/Seoul
OnCalendar=*-*-* 17:00 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

```ini
# /etc/systemd/system/bidvector-run-watch.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**`10-defer.conf` 를 두지 않는다 — 백업과 같은 판단이다.** 이 창을 놓친 것 자체로 잃는 것은 없으나
(상태 파일이 남아 다음 run 이 같은 사실을 다시 본다) **쥔 채 끝나지 않는 감시**는 감시를 영구히
침묵시킨다. 그 둘을 종료 코드로 가르지 않는다.

**`After=` 도 두지 않는다.** 감시는 읽기이고 **운영 잠금을 처음부터 쥐지 않는다** — 자료 축이 일회
컨테이너를 띄우는 짧은 동안만 프로젝트 잠금을 쥐고, 반입과 겹치면 **그 축을 건너뛴다**(울지 않고 앞
상태를 그대로 둔다). 축 A(systemd 결과)는 그 결과와 무관하게 판정된다.

#### 값을 어디서 가져왔는가

| 값 | 현행 | 유도 |
|---|---|---|
| 시각 | `10:00` · `17:00` | **잠금을 쥘 수 있는 기존 unit 의 최악 종료 시각**을 피한다. 아침 사슬의 최악 종료는 relay 07:40 + `15m` = 07:55 이고 오후 사슬은 13:55, 낙찰 수집은 14:30 + `35m` = 15:05, **재승격은 15:30 + `1h` = 16:30** 이다. 10:00 과 17:00 은 그 창들 밖이고, 둘 사이가 **아침 사슬과 오후 사슬을 각각 한 번씩** 따라본다. 16:00 은 쓸 수 없다 — 재승격의 최악 종료 안이다 |
| `TimeoutStartSec` | `10m` | 축 A 는 `systemctl` 질의 수십 번이라 초 단위이고, 상한을 지는 것은 자료 축의 **JVM 한 번**이다. 표본 계기판의 `20m`(§18.2)이 같은 일회 컨테이너의 상한이고 이쪽은 질의가 가벼워 그 절반으로 둔다. **감시가 상한에 걸려 끊기면 그 run 은 비-0 이라 운다** — 조용히 반쪽 판정으로 끝나는 길이 없다 |
| 감시 주기 | 하루 두 번 | 그 수가 **문턱의 셋째 항**이다(위 유도식). 더 잦게 하면 문턱이 좁아지고 경보가 빨라지지만 일회 컨테이너가 그만큼 더 뜬다 |

#### 상태 파일

`/var/lib/bidvector-v2/run-watch.state` 하나다. `0600` 이고 **원자적 rename**(같은 디렉터리의 임시
파일 + `mv`)으로 바뀐다 — 반쯤 쓰인 파일이 남아 다음 run 이 되풀이 경보를 내는 길을 없앤다.
host 재부팅에 **남는다**(`/var/lib`). 잠금(`/run/lock/bidvector-v2/prod.run-watch.excl.lock`)은 tmpfs 라
재부팅에 사라지고, 그것이 맞다(잠금은 살아 있는 프로세스의 것이다).

꼴은 줄 단위이고 **엄격하다**: 머리말 한 줄 · `watchedAt <epoch>` · 갈래마다
`branch <이름> <상태> <마지막실행 epoch|-> <뒤처짐 일수|->`. **모르는 줄이 하나라도 있으면 파일 전체를
손상으로 보고 모든 갈래가 `UNKNOWN` 이다** — 무엇을 잃었는지 알 수 없고, 손으로 고쳐 조용해지는 길을
두지 않는 쪽이다(`healthy yes` 라고 적어도 그 어휘를 읽지 않는다). **파일이 없는 것은 손상이 아니다**
(위의 가름).

**17M 은 이 칸을 읽지 않는다** — 앞 판이 「17M 이 읽는 자리가 `watchedAt` 이다」라고 적었고 그
예고는 서지 않았다. 17M 이 세운 공개 투영은 **갈래 이름과 판정 둘**만 싣는다(§9.7): 시각을 실으면
운영 리듬이 host 밖으로 나가고, 밖에서 문턱을 다시 재는 길이 열린다. 그래서 **두 감시는 서로를
보지 않는다** — 밖의 감시는 「서비스가 살아 있고 자료가 낡지 않았다」까지만 알고, 「host 안의
감시 자신이 돌고 있는가」는 모른다. 그 사각과 그것을 닫는 길(감사 장부를 쓰면 새 칸 없이 된다)은
`OPEN-17M-WATCHER-MUTUAL-PULSE` 가 받고, `OPEN-17K-WATCH-HEARTBEAT-EXPOSURE` 는 그 OPEN 으로
이어진다. 이 절이 주는 것은 그 칸의 **안정된 이름과 꼴**까지다.
한 줄로 읽는 법:

```bash
sed -n 's/^watchedAt //p' /var/lib/bidvector-v2/run-watch.state | while read -r t; do echo "$(( ( $(date +%s) - t ) / 60 )) 분 전"; done
```

#### 종료 코드

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | 평가했다. 상태가 바뀐 갈래가 있으면 **그 갈래마다 한 통** 보냈다(전부 평상이면 0 통) | — |
| `2` | **미뤘다** — 다른 감시 run 이 돌고 있다. 이 창은 보지 않았다(다음 run 이 같은 사실을 다시 본다) | **운다**(`10-defer.conf` 가 없다 — 위 사유) |
| `3` | **전제 실패** — 인자 · env 파일 · 상태·백업 디렉터리 · 등재본 · 발송기 · 도구 부재 · 잠금 자리 | 운다 |
| `4` | **보내야 했는데 보내지 못했다**(발송기가 비-0). 판정은 journal 에 남아 있다 | 운다 — 다만 **같은 통로**라 그 경보도 가지 못한다(알려진 제한 3) |
| `5` | **상태 파일을 쓰지 못했다** — 다음 run 이 장부 없이 보게 된다 | 운다 |

#### 켜고 확인

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now bidvector-run-watch.timer
systemctl list-timers bidvector-run-watch.timer    # NEXT 가 비어 있지 않아야 한다
sudo systemctl start bidvector-run-watch.service   # 한 번 즉시 돌려 판정을 본다
journalctl -u bidvector-run-watch -n 40 --no-pager
```

**끄는 법**: `sudo systemctl disable --now bidvector-run-watch.timer`. 상태 파일은 남겨도 아무 일도
하지 않는다(다음에 켜면 그 장부에서 이어 본다 — 그 사이의 공백은 각 갈래의 나이로 드러난다).

#### 알려진 제한

1. **host 가 꺼져 있는 동안은 보지 못한다.** 이 절이 주는 것은 「돌아온 뒤 **첫 감시**에서, 공백의
   크기와 함께 안다」까지다. 꺼져 있는 **동안** 아는 것은 host 밖의 맥박 수신이고 그것이 **§9.7**
   (M17/17M)이다 — 다만 그 쪽의 보장도 「대개 24 시간 안에」이고 「반드시」가 아니다.
2. **감시 타이머 자신이 뜨지 않는 경우**는 같은 사각이다. 줄이는 겹은 둘이다 — 감시가 자기 갈래를
   감시 대상에 넣어 다음 run 이 앞 run 의 나이를 보고, 깔리지 않았으면 그 갈래가 `UNKNOWN` 이다.
   같은 host 안에서 **닫히지는 않는다.** **§9.7 도 이것을 닫지 않는다** — 밖의 감시가 읽는 것은
   자료의 신선도이고 「감시 자신이 돌고 있는가」가 아니다(`OPEN-17M-WATCHER-MUTUAL-PULSE`).
   다만 수집이 **실제로** 멈추면 그 결과는 신선도로 드러나므로, 두 사각이 겹쳐 조용한 창은
   「감시가 죽었고 수집은 살아 있다」는 경우로 좁는다.
3. **통로가 죽으면 그 사실도 같은 통로로 가지 못한다.** `relay.env` 가 비었거나 Telegram 에 닿지
   못하면 감시는 `4` 로 끝나고 `OnFailure` 가 **같은 통로로** 경보를 띄우려 해 역시 실패한다 —
   그때 남는 것은 journal 이다(§9.4 가 그 창구다).
4. **journal 축은 보지 않는다.** 표본 계기판의 관문 미달이 이어지는 것, relay 의 전이가 0 으로
   이어지는 것은 종료 코드 `0` 이라 이 감시가 보지 못한다(`OPEN-17K-JOURNAL-AXES`).
5. **공백은 공고 수집 축에서만 센다.** 개찰·낙찰 갈래는 한 주를 4~6 일에 받고 `2`(미작업)가 매일의
   정상 결말이라 날짜 공백이 곧 결함이 아니다 — 그 둘은 축 A 와 조회일 신선도만 본다.
6. **감시는 메우지 않는다.** 공백을 메우는 것은 §14.7 의 사람 절차다(15U 의 결정 그대로).
7. **자료 축이 잡은 운영 잠금을 종료까지 쥔다.** 발송 루프가 그 뒤에 오고 `curl` 의 `--max-time` 이
   15 초이므로 전이가 여럿인 창의 상한은 **갈래 수 × 15 초**(지금 열둘이면 3 분)이고 바깥 상한은
   `TimeoutStartSec` 이다. 그 창에 운영자의 `prod-deploy`·`prod-backup` 은 미룸(`4`)으로 거절된다 —
   공유 술어의 해제는 묶음 전체라 「잠금만 먼저 놓기」 자리가 없다. 겹치면 **다시 걸면 된다**(그
   거절은 설계된 미룸이다).
8. **여럿 spec 타이머의 최대 간격은 주기가 같을 때만 정확하다.** 합집합의 시간선을 **가장 먼저
   끝나는 spec** 에서 끊어 느린 spec 끼리의 이웃을 빼지만, iteration 수(4)가 모자라면 끊은 뒤의
   표본이 한두 칸으로 줄어 간격이 과소평가될 수 있다(문턱이 좁아지는 쪽 — fail-closed). 지금 깔린
   여럿 spec 은 감시 자신(10:00 · 17:00)이고 주기가 같다.
9. **받는 사람은 「돌지 않았다」와 「재지 못했다」를 본문만으로 가르지 못한다.** `UNKNOWN`(깔리지
   않았다 · 장부 손상 · 자료 축 읽기 실패 · 장부의 값이 미래다 · 보관 벌 수 축을 재지 못했다)도
   `--missed-run` 한 틀로 간다 — 칸을 늘리지 않는 설계(본문은 셋)와의 교환이고, 가름은 journal 의
   판정 줄(`run-watch: <갈래> <상태> … — <사유>`)에 있다. 경보를 받으면 그 줄을 먼저 본다.
10. **같은 정상 결말로 상주하는 정지는 어느 축도 보지 않는다.** liveness 는 「돌았는가」만 보므로
    매 창 전진한다 — 개찰 수집이 예산 소진으로 `INCOMPLETE(2)` 에 상주하는 날, 낙찰 수집이 `2` 로
    상주하는 날, 개찰 승격이 `SAMPLE_NOT_CONFIRMED(2)` 로 상주하는 날이 그 꼴이다. 공고 목록은
    자료 축(17C)의 일일 지연이 잡고 개찰 수집은 **덮인 조회일이 구조적으로 과거**라 재지 않으므로,
    남는 갈래(낙찰 수집 · 개찰 승격)는 **아무 축도 보지 않는다**. 사람이 §15.4·§16.4 의 마침 줄로
    보는 것이 현재의 유일한 통로이고, 통로를 만드는 일은 `OPEN-17K-RESIDENT-NOWORK` 다.

### 9.7 host 밖 맥박 수신 — 저장소 예약 감시 (M17/17M)

§9.6 까지의 감시는 **전부 이 host 안에 있다.** host 가 꺼져 있는 동안 그것들도 꺼져 있고, 돌지 않은
감시는 실패하지 않는다(§8.6). 이 절이 그 사각을 닫는 자리다 — **밖이 안을 읽는다.**

꼴의 요점은 **방향**이다. host 는 밖으로 쏘지 않는다: 새 외부 호출도, 새 자격도, 어느 비밀값의
host 밖 사본도 생기지 않는다. 대신 host 가 **인증 없이 읽히는 칸 둘**을 내놓고 저장소의 예약
워크플로가 그것을 읽는다.

#### 무엇이 어디서 도는가

| 자리 | 무엇 | 비고 |
|---|---|---|
| app | `GET /api/public/data-freshness` — **인증 없이 200 을 내는 유일한 경로** | 싣는 것은 갈래 이름과 판정 둘. 질의 인자 0 · 쓰기 0(도메인 쓰기 0 — **감사 행은 요청마다 하나 남는다**). **앱의 기본은 꺼짐**(401)이고 **main 의 운영 조립은 켜짐**(2026-12-07 ②)이다 — 그 자리는 운영 compose 의 리터럴 하나이고, **운영에 떠 있는 판은 반입 기록이 말한다**. 끄는 길은 아래 「급히 닫는 법」 |
| host nginx | 그 경로에만 걸린 `limit_req`(주소별 · 분당 12 + 버스트 4 · `limit_req_status 429`) | app 앞에서 끊는다 — 끊긴 요청은 조회도 감사 행도 만들지 않는다 |
| GitHub | `.github/workflows/pulse.yml` — **매시간**(`37 * * * *`) · `workflow_dispatch` 로 손 실행 | `contents: read` 뿐 · `if:`·`continue-on-error:` 0 · 주기의 사유는 아래 「왜 매시간인가」 |
| 저장소 | `tools/pulse-run.sh` 가 한 걸음(신선도 + 인증서)을 지고, 판정 술어는 `tools/pulse-check.sh` 다 | 술어도 합치는 규칙도 YAML 안에 있으면 어긋났을 때 아는 길이 없다 — 워크플로는 그 스크립트를 부르는 한 줄이고, 그 꼴은 정본 구조 등식이 잠근다 |

#### 왜 매시간인가 (2026-12-09 · 2026-12-17 갱신)

처음 판은 6 시간마다(`7 */6 * * *`)였다 — 그때의 보장(「대개 6 시간 안에」)을 예약 간격으로 그대로 옮긴
셈이다. 켠 뒤 이틀을 읽어 보니 그 셈이 틀렸다: 예약 시각 아홉 번 가운데 **뜬 것은 셋**이고 둘은
1 시간 44 분 · 약 5 시간 늦었으며, 실행 사이의 공백이 **16 시간을 넘었다**. 워크플로는 켜져 있고
실패·취소도 0 이며 뜬 실행은 기다리지도 않았다 — 저장소 쪽에 실행을 막는 것이 없다. GitHub 의 예약
실행은 **요청이지 보장이 아니고**, `*/6` 이 가리키는 0·6·12·18 시(UTC)는 「날마다」·「여섯 시간
마다」로 적힌 세상의 예약이 한꺼번에 서는 자리다. 분을 비킨 것으로는 그 물결을 벗어나지 못했다.

재는 명령은 `gh run list --workflow pulse.yml --limit 100 --json databaseId,event,createdAt,conclusion`
한 줄이고, 반환에서 `schedule` 만 골라 `createdAt` 차이를 잰다.

| 조회 축(2026-12-17) | 관측 |
|---|---|
| PR #256 머지 뒤 | `schedule` 실행 **10 회** |
| 조회 직전 최근 7 일(KST) | 실제 실행 **하루 1.43 회** |
| 연속 실행 사이의 가장 긴 공백 | **20 시간 40 분** |

관측 전문은 `reports/evidence/m17/17m-pulse-observed/`(2026-12-17)와
`reports/evidence/m17/17m-pulse-cadence/scope.md` 의 「관측」(2026-12-09 — 예약 아홉 중 셋 · 16 시간)에 있다.

그 최장 공백을 덮는 가장 작은 하루 단위인 **24 시간**을 발견 지연의 문면과 계약 입력으로 택했다.
예약 간격은 그 창에서 **나누어** 얻는다: 창 안에 예약 시각을 **스물넷** 두므로 파생되는 cron 간격
상한은 **1 시간**이고, 현재 cron 은 그대로 매시간 실행을 청한다. 여기서 스물넷은 요청 수이지 실제
실행 수가 아니다 — 위 관측처럼 실제 실행은 그보다 드물 수 있다.
「대개 24 시간」은 그 관측에 맞춘 문면이지 최악 상한이 아니다.

#### 운영자가 하는 일 — **순서가 있다**

이 절의 걸음들은 **순서를 바꿀 수 없다.** 공개 표면이 열리기 전에 그 앞의 유량 제한이 서 있어야
한다 — 기존 host 에서 `tools/prod-deploy.sh` 는 **host nginx 설정을 바꾸지 않으므로**(그 자리는
`sudo` 가 필요한 운영자 걸음이다), 조각이 아직 없는 host 에 앱만 반입하면 그 경로가 상한 없는
`location /` 로 전달된다.

**그 순서는 지켜졌다**(2026-12-07): ① 의 조각이 운영 host 의 **활성 설정**에 서고 그 경로를 실제로
끊는 것까지 확인된 뒤에 ② 의 PR 이 올라갔다. 순서를 강제한 것은 문서가 아니라 **배포 단위**다 —
①은 `sudo` 가 드는 운영자 걸음이고 ②는 별도의 PR·release 다.

**그 뒤로 이 창을 닫는 것이 없다.** 앱의 기본값은 여전히 꺼짐이지만
(`bidvector.public-freshness.enabled`) **운영 조립에서 그 기본값은 한 번도 답이 아니었다** — 그 창을
닫아 주던 것은 운영 compose 의 **옛 `"false"` 리터럴**이고 이 PR 이 그것을 `"true"` 로 옮겼다. 그래서
**조각이 없는 host 에 이 판을 반입하면 그 경로가 상한 없이 열린다** — 새 host 는 §4 의 **렌더·설치
걸음**(§4.2 · §4.4)이 조각을 함께 깔므로 순서가 유지되고(§4.1 은 host 쓰기 0 의 **배치 전 검증**이라
깔지 않는다), 조각이 아직 없거나 갈아내는 중인 host 에서는 ①을 먼저 끝낸 뒤에 반입한다.

**그리고 그 리터럴을 지우는 것은 끄는 것이 아니다.** 운영 조립은 `tools/prod-env.sh` 의
`BIDVECTOR_PROD_COMPOSE_FILES` 순서로 compose 셋을 싣고 **가운데 `docker/compose.local-tls.yaml` 이
같은 키를 `"true"` 로 둔다**. 뒤 파일이 키를 쓰면 뒤가 이기고 **빼면 앞 값이 남는다** — 그래서 운영의
「꺼짐」은 앱 기본값에서 온 적이 없고, 17M 머지 뒤로는 운영 compose 의 **명시적 거짓**이 그 참을 덮고
있었던 것이다. **닫을 때는 그 줄을 지우지 말고 값을 `"false"` 로 바꾼다**(아래 「급히 닫는 법」).
CI 가 그 둘을 **다른 걸음으로** 잰다: `tools/prod-guards-check.sh` 는 「운영 compose 파일이 그 값을
**정한다**」를(그 파일을 YAML 로 읽어 그 키가 app 환경 매핑에 **직접** 있고 값이 **태그 없는 문자열
스칼라**인지를 본다), `tools/prod-proxy-sites-check.sh` 는 「**해석된** compose 의 그 값이 반입
preflight 의 단언을 통과한다」를 본다. 줄을 지우거나 값을 내려놓는 꼴(`!reset null` 따위)로 바꾸면
**앞의 걸음만** 붉는다 — 해석값은 가운데 파일의 참으로 남아 뒤의 걸음에는 보이지 않기 때문이다.

**① host nginx 조각을 먼저 적용한다**(새 host 는 §4.2·§4.4 의 렌더·설치, 기존 host 는 조각 교체).
**운영 host 에서는 2026-12-07 에 끝났다** — 아래는 새 host 와 조각을 갈아낼 때의 절차다.

```bash
# 조각을 새 판으로 갈아낸 뒤
sudo nginx -t && sudo systemctl reload nginx

# **활성 설정**에 존과 location 이 실제로 있는지 덤프에서 센다(파일이 아니라 nginx 가 읽은 것)
sudo nginx -T | grep -c 'zone=bidvector_v2_public_freshness'   # 2 — 존 선언 하나 + location 의 limit_req 하나
sudo nginx -T | grep -n 'location = /api/public/data-freshness'
```

`nginx -t` 가 실패하면 reload 하지 않는다(§4.1 과 같은 규율). 덤프의 수가 2 가 아니면 조각이 활성
설정에 들어오지 않은 것이다 — 링크 자리와 `include` 를 본다. **이 확인 없이 ② 로 가지 않는다.**

**② 공개 표면을 켜는 PR + 새 release + 반입.** **그 PR 은 올라갔다**(2026-12-07):
`docker/compose.prod.yaml` 의 `BIDVECTOR_PUBLICFRESHNESS_ENABLED` 가 `"true"` 이고
`tools/prod-env.sh` 의 같은 단언도 함께 옮겨졌다(그 게이트가 이 결정을 보는 자리다 — 지우지
않는다). **그 release 는 반입됐다**(`rel-1bf7eb7d2533` · 2026-12-07) — 아래는 다음 번 같은 걸음을
밟을 때의 절차다(§2 · §3).

운영 env 파일은 **건드리지 않는다**: 이 켜기는 env 키가 아니라 운영 compose 의 리터럴이다(사유는
그 파일의 주석 — 키가 늘면 운영자의 env 편집이 반입의 선행 걸음이 되고, 그 키를 모르는 이전
release 로의 되돌림이 preflight 에서 막힌다).

**③ 반입 뒤 그 경로가 실제로 200 인지 본다**(host 안에서 한 번).

```bash
curl -sS -o /dev/null -w '%{http_code}\n' https://<도메인>/api/public/data-freshness   # 200
```

`401` 이면 ② 가 운영에 반영되지 않은 것이다 — **main 의 리터럴은 이미 참이므로** 보는 자리는 떠 있는
release 다(§6 의 판 확인). **release 가 맞는데도 401 이면 다음 자리는 해석된 compose 의 app 환경**이다
(`docker compose … config` 에서 그 키의 값을 본다 — env 변수가 앱 설정에 닿지 않는 세계가 거기서
드러난다). `429` 는 상한이 서 있다는 뜻이고 잠시 뒤 다시 보면 된다.

**④ 저장소 변수 하나를 설정한다**(**비밀값이 아니다** — 공개 주소다. 그래서 secret 이 아니라
variable 이다).

- GitHub → 저장소 → Settings → Secrets and variables → Actions → **Variables** → New repository variable
- 이름: `BIDVECTOR_PUBLIC_ORIGIN`
- 값: 운영 서비스의 **origin**(`https://<도메인>`). 경로를 붙이지 않는다 — 스크립트가 경로를 안다.

값이 없으면 워크플로는 **실패한다**(건너뛰지 않는다). 조용한 건너뜀은 감시의 부재이고 그 상태는
초록으로 보인다. **예약 워크플로가 켜져 있는 동안** 이 걸음을 ② 의 **반입**보다 먼저 하면 그 사이의
예약 run 이 `4`(도달 불가 — 401 은 200 이 아니다)로 운다. 틀린 경보가 아니라 **아직 열지 않았다는
사실**이지만, 울음을 보고 싶지 않으면 순서를 지킨다.

**⑤ 예약 워크플로를 다시 켠다.** **2026-12-07 에 다시 켰다**(`active`). 아래는 **다시 켤 때의** 절차다(끄는 쪽은 아래
「급히 닫는 법」) — 이 워크플로는 17M 머지 뒤 **손으로 꺼 두었던** 자리이고(2026-12-06 — 공개 표면이 꺼진 동안
예약 run 이 매 주기 `4` 로 우는 것을 막으려는 것이었다), 끄는 동안에는 예약 run 이 뜨지 않으므로
**이 걸음을 건너뛰면 예약 감시가 서지 않는다** — 실패도 통지도 없이 조용하다.

```bash
gh workflow list --all          # pulse 줄이 disabled_manually 면 아직 꺼져 있다
gh workflow enable pulse.yml    # 또는 Actions → pulse → Enable workflow
gh workflow list --all          # pulse 줄이 active 여야 한다
```

**⑥ 손으로 한 번 돌려** 초록을 본다: Actions → `pulse` → Run workflow. 그 run 이 초록이면 감시가
선 것이다.

#### 급히 닫는 법 — **host 에는 끄는 자리가 없다**

이 켜기는 **운영 compose 의 리터럴**이고 운영 env 파일의 키가 아니다(사유는 위 ②). 그래서 운영자가
host 에서 값 하나로 끄는 자리는 **없다**. 정규 경로는 그 값을 `"false"` 로 **바꾸는** PR + **새
release + 반입**이고, 그 PR 이 `tools/prod-env.sh` 의 단언도 함께 `false` 로 옮긴다(지우지 않는다 —
지우면 그 값을 다시 아무도 보지 않는다).

**그 줄을 지우는 것은 끄는 것이 아니다.** 운영 조립이 싣는 가운데 파일(`docker/compose.local-tls.yaml`)
이 같은 키를 `"true"` 로 두므로, 뒤 파일에서 키를 빼면 **앞 값이 남아 경로가 열린 채**이고 반입
preflight 는 **초록**이다(값이 참이니까). 닫았다고 믿는데 열려 있는 상태가 그렇게 만들어진다 —
값을 **바꾼다**.

release 를 기다릴 수 없으면 host 에서 할 수 있는 것은 **하나**다: nginx 조각에서 그 경로를 막는
것이고, 그것도 `sudo` 가 드는 운영자 걸음이다.

```bash
# sites-available 의 그 location 블록을 `return 404;` 하나로 바꾼 뒤
sudo nginx -t && sudo systemctl reload nginx
curl -sS -o /dev/null -w '%{http_code}\n' https://<도메인>/api/public/data-freshness   # 404
```

**그 파일은 `tools/prod-nginx-render.sh` 가 만드는 자리다 — 조각을 다시 렌더·설치하면 이 편집이
아무 신호 없이 사라진다.** 그 걸음을 실제로 도는 것은 **§4.4** 와 **§4.7-3**(「§4.4 와 같이 렌더한 뒤
인증서 두 줄만 바꾼다」)이다. **§4.7-5 의 평시 교체는 렌더를 돌지 않고** 조각의 두 줄만 제자리에서
바꾸므로 이 편집을 지우지 않는다. 정규 경로로 닫을 때까지 렌더·설치 걸음을 돌리지 않는다.

그 상태에서 **밖의 예약 감시는 `4`(도달 불가)로 운다** — 닫은 것이 의도라면 ⑤ 의 반대로 워크플로도
함께 꺼 둔다(`gh workflow disable pulse.yml`). 둘 다 **임시 처방**이고, 돌아오는 길은 조각을 원래대로
되돌리는 것이거나 위의 정규 경로다.

**긴급 스위치를 새로 짓지 않는 사유**: 이 표면이 싣는 것은 갈래 이름과 판정 둘뿐이라 급히 꺼야 하는
**판정** 거동이 없다(16E 의 shadow 켜기와 같은 셈 — §17). 스위치를 env 키로 만들면 운영자의 env
편집이 반입의 선행 걸음이 되고, 그 키를 모르는 이전 release 로의 되돌림이 preflight 에서 막힌다.

#### 종료 코드 — 경보를 받으면 그 코드가 처방이다

통지는 GitHub 의 예약 실행 실패 통지(저장소 주인)로 온다. **종료 코드마다 할 일이 다르다.**

job 로그의 **마지막 줄은 둘 중 하나**다. ⓐ 신선도 축이 붉으면 `pulse-check: [표지] 사유` 이고,
표지는 코드보다 좁다 — 코드 `5`(계약 어긋남)의 표지가 `TOP_KEYS` 인가 `BRANCH_SET` 인가에 따라
어느 칸이 어긋났는지가 갈린다(그 쌍을 `tools/pulse-check-guard.sh` 가 경우마다 단언한다).
ⓑ 신선도가 성하고 **인증서 축이 붉으면** 마지막 줄은 `pulse-run: 신선도 종료 코드 0 · 인증서
종료 코드 N` 이고, 사유 줄(`prod-cert-check: …`)은 그 **바로 위**에 있다. 두 축을 한 걸음에서
재므로 두 코드가 늘 함께 찍힌다.

| 코드 | 뜻 | 먼저 보는 곳 |
|---|---|---|
| `0` | 전 갈래가 조용하다(`FRESH`·`NOT_JUDGED`)이고 인증서도 성하다. 서비스도 자료도 성하다 | — |
| `1` | **인증서 축이 붉다** — 남은 일수가 임계(`--min-days`) 미만이거나 SAN 에 그 도메인이 없다. **신선도는 성하다** | §4.7 인증서 갱신·교체 · 다른 site 의 인증서가 서빙되는가 |
| `2` | **인증서를 판독하지 못했다** — `<호스트>:443` 에 TLS 가 서지 않거나 제때 응답하지 않았다. 신선도가 0 이면 **자료는 성하고 TLS 만 이상**이다 | §5 프록시·인증서 · §3 incident 절차 |
| `3` | 설정 부재 — 변수가 없거나 `https://` 가 아니다 | 위의 변수 설정 |
| `4` | **도달 불가** — 연결·TLS 실패 또는 200 아닌 응답. **서비스가 없다** | §3 incident 절차 · 반입(`prod-deploy`)·재기동 · §5 |
| `5` | **계약 어긋남** — 응답 꼴이 공개 계약과 다르다. 판과 감시자가 어긋났다 | 운영에 올라간 판이 저장소 main 보다 오래됐는가(§6 의 판 확인) |
| `6` | **낡음** — `STALE` 또는 `NEVER_COLLECTED` 갈래가 있다. **서비스는 있고 자료가 낡았다** | §9.4 손 확인 · §14·§15 수집 unit · 공백 메우기(§8.5) |
| `7` | **이어지는 429** — 도달은 되지만 신선도 축이 미지다 | 아래 알려진 제한 1 |

`1`·`2` 는 **인증서 축**이고 `4`·`6`·`7` 은 자료·도달 축이다 — 한 걸음이 둘을 늘 함께 재고
신선도 코드를 먼저 낸다(`0` 일 때만 인증서 코드가 job 의 코드가 된다). `4` 와 `6` 을 가르는 것이
이 감시의 값이다. 둘을 접으면 「서비스가 내려갔다」와 「수집이 멈췄다」가
같은 통지가 되고, 운영자가 어느 처방을 꺼낼지 모른다.

#### 정지 리허설 — 이 감시가 실제로 우는지 보는 법

운영을 멈추지 않고 재는 길이 **둘**이다.

1. **술어 쪽**(운영 무접촉): `./tools/pulse-check-guard.sh`. fixture 로 경우를 돌려 각 경우의
   **(종료 코드, 사유 표지) 등식**을 본다(경우 수는 그 스크립트의 끝 줄이 적는다 — 여기 적으면 낡는다) — 낡음도, 도달 불가도, 이어지는 429 도 여기서 **실제로 그 코드가 나는지**
   확인된다. CI 가 매 전건에서 돌린다.
2. **배선 쪽**(한 번, 반입 뒤): 변수 값을 **닿지 않는 주소**로 잠시 바꾸고 Actions 에서 손 실행 →
   job 이 **비-0 으로 붉고** 통지가 오는지 본다 → 값을 되돌리고 다시 손 실행 → 초록. 운영 host 를
   건드리지 않고 「통지가 실제로 온다」까지 재는 유일한 길이다. 되돌리는 것을 잊으면 **매시간**
   거짓 경보가 오므로, **같은 자리에서 되돌리고 초록을 본 뒤에** 끝낸다.

#### 알려진 제한 — 이 절이 약속하지 않는 것

1. **상한에 계속 걸리면 신선도 축은 무기한 미지다.** 429 는 「닿았다」이지 「낡았다」가 아니다. 한
   번이면 조용히 한 번 더 보고, 이어지면 **운다**(`7`) — 그 상태가 신선도 감시를 **조용히 끄는**
   유일한 길이라서다. 상한은 **호출자 주소별**이므로 남이 밖의 감시자의 버킷을 태우려면 같은
   주소에서 와야 한다(GitHub 러너의 출구 주소는 run 마다 바뀌므로 그 상태가 이어질 현실적 사유는
   「우리 쪽에서 같은 주소로 과하게 두드렸다」쪽이다). 그래도 **`7` 이 오면 신선도는 모르는
   상태**이고, 그때는 §9.4 손 확인으로 자료 축을 따로 본다.
2. **실행되지 않은 감시는 실패 통지를 내지 않는다.** 예약 실행은 best-effort 라 늦게 뜨고, 오래 쉬는
   저장소에서는 GitHub 이 예약 실행을 멈춘다. **다음 실제 실행까지 모르는 사건**은 다음과 같다.
   - host·서비스 정지와 공개 경로 도달 불가.
   - 수집 정지와 그로 인한 자료 낡음·미수집.
   - 공개 계약 어긋남과 이어지는 429 로 신선도를 알 수 없는 상태.
   - 인증서 만료 접근·SAN 불일치와 인증서 판독 불가.
   그래서 이 감시의 보장은 「**대개** 24 시간 안에
   안다」이고 「**반드시**」가 아니다 — §8.6 의 「돌지 않은 service 는 실패하지 않는다」와 **같은
   구조**가 한 겹 밖에서 되풀이된다. 이 겹을 닫으려면 또 한 겹 밖이 필요하고, 그 되풀이는 끝이
   없으므로 여기서 멈춘다. 멈췄는지 보는 길은 Actions 의 `pulse` 실행 목록이다(마지막 run 의 날짜) —
   손으로 꺼 둔 상태인지는 `gh workflow list --all` 의 `pulse` 줄이 말한다.
3. **상태 전이에서만 울지 않는다 — 매 주기 운다.** GitHub 쪽에 상태 장부를 둘 자리가 없다(워크플로는
   상태가 없고, 저장소에 쓰면 `contents: write` 가 필요해 감시의 반경이 감시의 값보다 커진다).
   주기가 매시간이라 상한은 **하루 스물네 통**이고(내려가 있는 동안 실행마다 한 통이다), 울 때는
   **실제로** 그 상태다.
4. **두 감시는 서로를 보지 않는다.** 이 감시는 「서비스가 살아 있고 자료가 낡지 않았다」까지 알고,
   **§9.6 의 감시 자신이 돌고 있는가**는 모른다(그 반대도 같다). 17K 의 상태 파일에 `watchedAt`
   칸이 있지만 이 감시는 **그것을 읽지 않는다** — 시각을 공개 투영에 실으면 운영 리듬이 밖으로
   나가고, 밖에서 문턱을 다시 재는 길이 열린다. 새 칸 없이 닫는 길(감사 장부)과 그 선택은
   `OPEN-17M-WATCHER-MUTUAL-PULSE` 가 받는다.
5. **읽는 것은 자료의 신선도뿐이다.** 알림이 실제로 발송되는가 · 가격 경로가 서는가 · 백업이
   성한가는 이 감시의 축이 아니다(각각 §5·§17·§8.1).
5b. **상한은 그 경로 정확 일치에만 걸린다.** `location =` 이라 후행 슬래시 같은 변형은 상한 밖이다.
   그 변형은 매핑되지 않아 **도메인 조회를 만들지 않지만 감사 행은 남는다**(감사 필터가 인증
   필터보다 바깥이라 401 도 행 하나를 쓴다). **그 증폭은 이 절이 만든 것이 아니다** — 전에도
   `GET /api/아무경로` 가 401 + 감사 행 하나였고 상한이 없었다. 이 상한이 덮는 것은 **공개 200
   경로가 새로 만든 증폭**(조회 둘 + 행 하나)이다. 감사 표의 증가가 거슬리면 보는 자리는 §8 의
   보존 규칙이고, 일반 `/api/**` 에 상한을 거는 일은 이 절의 범위 밖이다.
6. **발견 지연의 최악은 정해지지 않는다.** 주기가 하한을 주지만 상한을 주지는 못한다 — 예약은
   요청이어서 연달아 빠질 수 있고(위 「왜 매시간인가」의 실측), 그래서 「주기 = 최악」은 셈이
   아니다. 「대개 24 시간」의 창 안에 예약 스물넷을 두어 파생 상한 1 시간을 잠그더라도, 누락된
   예약은 실제 실행과 통지를 만들지 않는다. 따라서 24 시간을 넘는 공백도 가능하고, 미실행 자체는
   외부 실패 통지를 만들지 않는다. 그 수를 `tools/pulse-workflow-contract.py` 가 보장에서
   나누어 잠근다. 문턱 자체는 느슨해지지 않는다: 판정을 host 가 내리고 공개 칸에 날짜가 없으므로,
   주기를 바꿔도 밖에 문턱 사본이 서지 않는다.

## 10. 메모리

| 서비스 | `mem_limit` | 리허설 실측(2026-10-31 · 정본은 evidence checklist 1.5 — 리허설을 다시 돌리면 여기도 같이 고친다) | 비고 |
|---|---|---|---|
| app | `1536m` | 기동 직후 300MiB · 인증 GET 300건(8 병렬) 뒤 323MiB | `BIDVECTOR_APP_JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70` — 힙 상한 약 1.05GiB |
| postgres | `1g` | 42 → 45MiB | **빈 DB** 의 수다 — 데이터가 쌓이면 늘어난다 |
| proxy | `128m` | 11 → 16MiB | |
| web | `64m` | 11 → 11MiB | |
| ml-serving | `1g` | **아직 재지 않았다** | M16/16E 로 기본 기동이 됐다 — 첫 반입 뒤 `docker stats` 로 재서 이 칸을 채운다(§17) |

실측은 빈 DB · 짧은 부하라 **상한을 낮출 근거가 아니다**. 승인된 안을 그대로 두고, 운영 중 `docker stats`
로 다시 본다. 앱 힙이 상한에 닿으면 컨테이너가 OOM 으로 재시작한다(`restart: unless-stopped`).

**위험**: 이 host 의 earlyoom 은 `--prefer '^(java)$'` 다. 개발 Gradle 빌드·다른 세션의 큰 프로세스가 메모리를
밀어 올리면 운영 app 이 먼저 죽는다 — `restart: unless-stopped` 가 되살리지만 그 사이 사이트는 502 다.
운영 반입 뒤에는 무거운 빌드 전 확인 셋에서 운영 app 의 몫(1.5GiB)을 여유로 함께 본다.

**운영자 판단 후보**(이 문서는 바꾸지 않는다): ⓐ earlyoom 의 avoid 에 `java` 를 넣으면 Gradle 까지 보호가 꺼진다 —
권하지 않는다 ⓑ 개발 빌드의 한도(`-Xmx`·workers)를 낮추는 것이 현실적이다 ⓒ 전역 지침의 「빌드 전 확인 셋」에 운영
app 여유를 더하는 문면.

## 11. 알려진 제한

1. **응답에 `Server: nginx` 이름이 보인다** — 버전은 감추지만 이름을 지우는 모듈이 없다.
2. **nginx → proxy 구간은 평문**이다 — host 루프백 안이고 publish 가 `127.0.0.1` 뿐이라는 전제(`tools/prod-proxy-sites-check.sh` 가 단언).
3. **host 위의 모든 프로세스는 proxy 에 직접 붙을 수 있다** — WSL2 의 localhost 전달로 Windows 쪽 프로세스도
   포함된다. 그 경로는 nginx 의 유량 제한을 지나지 않는다. 주소 헤더는 둘이 다르게 다뤄진다(하네스 실측):
   Caddy 는 신뢰하지 않는 출처의 `X-Forwarded-For` 를 **스스로 버리고** 접속 주소로 바꾸지만, `X-Real-IP` 는
   **그대로 통과시킨다**. 그래서 nginx 경로에서는 nginx 의 덮어쓰기가 `X-Real-IP` 위조를 막는 유일한 겹이고,
   루프백 직접 접속자는 `X-Real-IP` 를 위조할 수 있다. app 이 오늘 두 헤더 모두 읽지 않아 영향은 0 이다 —
   app 이 클라이언트 주소를 읽기 시작하면 Caddy 의 `trusted_proxies` 와 `X-Real-IP` 처리를 함께 정한다.
   또 그 결과 app 이 보는 `X-Forwarded-For` 는 클라이언트가 아니라 compose 망의 게이트웨이 주소다.
4. **유량 제한은 클라이언트 주소 단위**다 — 같은 공인 IP 뒤의 여러 사용자는 한 몫을 나눠 쓴다. app 레벨 제한은 후속 후보.
5. **DB 를 넘는 되돌림은 자동화하지 않는다**(§7 「되돌림 — DB 를 넘는 경우」).
6. **반입 묶음은 tar 가 아니라 태그 + manifest** 다 — 운영 host 가 개발 host 와 같은 기계라서다. 다른 host 로
   옮기면 `docker save`/`load` 경로를 새로 만들어야 한다. `docker image prune -a` 가 돌지 않는 이전 release 의
   이미지를 지우면 되돌림이 manifest 대조에서 멈춘다. **`<state>/releases/*.manifest` 도 지우지 않는다** —
   반입과 되돌림 **양쪽**이 읽는다(마이그레이션 가드가 떠 있는 release 의 manifest 를 못 읽으면 판정 불가로 멈춘다).
7. **TLS 와 인증서의 자동 검증은 대역까지**다 — 하네스는 자체 서명 인증서로 nginx 조각을 재고, certbot·Let's Encrypt
   발급은 운영자 수작업(§4.3)에서 처음 실측된다.
8. **ml-serving 이미지는 release 와 반입 preflight 가 요구한다** — M16/16E 로 그 서비스가 기본 기동이 되며
   이 항목의 사유가 「미기동인데도 요구한다」에서 **「기동하므로 요구한다」**로 바뀌었다. 대가는 그대로다:
   누가 그 이미지만 지우면 반입이 멈춘다. 그때는 manifest 의 `image.ml-serving` ID 로 태그를 다시 달거나
   같은 커밋에서 release 를 다시 만든다.
9. **시간이 지나서 생기는 알림은 §「주기 실행」의 타이머를 켜야 발화한다.** 그런 알림은 상주 스케줄러가 아니라
   일회 러너가 훑어 적는 구조라, 타이머를 켜지 않으면 **반입 직후 상태에서 하나도 발화하지 않는다**(요청으로
   생기는 알림은 영향 없음). 켜는 것 자체가 운영자 승인 항목이다. 그 절차는 §「주기 실행」에 있고, 러너의 호출
   모양·종료 코드·진단은 `docs/runbook/m7-7c3b-notification-sweep.md` 가 정본이다.
10. **운영 자리의 스크립트 사본은 자동으로 갱신되지 않는다.** §「host nginx 조각」의 인증서 감시는
   `/usr/local/lib/bidvector-v2/` 의 사본을 돌린다(작업 트리를 가리키지 않기 위한 선택). 그 스크립트가 바뀐 release 를
   반입하면 **사본을 다시 깔아야** 한다 — §「반입」의 마지막 단계가 그것을 묻는다. §「주기 실행」의 훑기 러너는 사본이
   아니라 `<저장소>` 에서 직접 돈다(compose 파일 셋을 읽으므로, §9.1).
11. **이 host 안에서 공인 주소로는 자기 site 에 닿지 않는다**(헤어핀 NAT — 2026-11-02 실측: 기존 site 도 같은
   시간 초과). host 의 검사 도구는 이 경로를 쓰지 않는다 — `prod-health.sh --public` 과 `prod-cert-check.sh` 는
   `127.0.0.1:443` + SNI 로 붙어 host nginx 까지를 잰다. **공인 경로(DNS → 공유기 → Windows 포워딩 → WSL)는 그
   도구들이 재지 못하므로** 바깥 망(휴대폰 LTE 등)의 브라우저나 `curl -sI https://bidvector.kr/` 로 확인한다.
12. **반입·되돌림·훑기는 「그 release 의 트리」를 요구하고, 트리를 대신 옮겨 주지는 않는다.** 그래서 되돌림은
   급한 순간에도 `git checkout` 한 단계를 사람에게 남긴다(§7.1 — 무엇이 바뀌는지 보고 하는 것이 설계다).
   묶음의 한계는 release 와 같다: **추적되지 않는 파일은 세지 않으므로** `git_sha` 등식이 이미지 내용을 다
   설명하지는 않는다(§2 의 깨끗한 clone). 또 등식이 보는 것은 **커밋**이라 같은 커밋의 서로 다른 두 checkout
   (예: 다른 worktree)은 구별되지 않는다 — 러너가 `<저장소>` 하나에서 돈다는 §9.1 의 전제가 그 자리를 지킨다.
13. **일회 컨테이너가 남으면 다음 주기부터 훑기가 멈춘다**(§9.1 의 `exit 3`). 러너는 자기 것만 치우고 남의
   것은 손대지 않으므로, KILL 로 죽거나 docker 쪽이 실패해 남은 컨테이너는 사람이 `docker rm -f` 로 치워야
   한다 — 그때까지 시간 기반 알림이 발화하지 않는다. 그 run 의 `exit 3` 은 §9.5 의 경보가 밀어 주고(설치한
   뒤부터), 걸지 않았으면 journal 이 유일한 창구다(§9.4).
   잔존 검사의 경계는 **이 프로젝트의 `app` 서비스 일회 컨테이너**다: 같은 프로젝트의 `compose run postgres`·
   `run ml-serving` 잔존과 compose 밖에서 손으로 띄운 컨테이너는 세지 않는다. 반입(`prod-deploy.sh`)도 이
   검사를 하지 않는다 — 계약이 주기 러너로 좁힌 선택이고, 남은 일회 컨테이너는 잠금의 대상이 아니라
   반입 중에도 같은 DB 를 쓸 수 있다.
14. **공고는 §14 의 타이머를 켜야 들어온다**(M15/15U). 수집도 상주 스케줄러가 아니라 일회 러너이고,
   켜지 않으면 **반입 직후 상태에서 `notice` 가 0 으로 남는다** — 그러면 평가 커밋과 relay 타이머는 매일
   빈 채로 돈다(평가 후보 질의가 `notice` 만 읽는다). 켜는 것 자체가 운영자 승인 항목이다.
15. **`--days-back 1` 의 창은 이틀 넘는 정지에 구멍을 남긴다.** `Persistent=true` 는 놓친 창의 run
   **하나**를 따라잡을 뿐 창을 넓히지 않는다. 구멍을 **재는** 자리는 §14.5 ④ ⓔ 이고 메우는 것은
   `--from/--to` 손 실행이다(§14.7) — 자동으로 메우지 않는다.
16. **~~달 경계에서 일 상한 회계가 0 에서 다시 선다~~ — 닫혔다**(M17/17I 수정 라운드 3). 그 구멍의
   실물은 「run 이 **시작할 때** 정한 기간 디렉터리」와 「**매 호출의** KST 날짜」가 갈리는 것이었다:
   기간 경계의 자정을 넘긴 run 이 쓴 다음 날 호출이 지난 기간의 원장에 남고, 그 다음 run 은 새 기간
   자리에서 같은 날을 0 에서 다시 셌다(실측: 일 상한 2 에 1+2 = 3 허가). 지금 호출 원장은 **seed 된
   날의 것**이라 날이 바뀌면 멈춘다 — 그래서 하루 합계가 상한을 넘는 길이 없다. 남은 대가는 **자정을
   넘긴 긴 run 이 일찍 끝난다**는 것이고(`INCOMPLETE` — 다음 타이머 run 이 이어 받는다), 그것은 상한을
   넘기는 쪽이 아니다. 옛 달의 디렉터리를 지우면 그 달의 호출 이력과 상한 회계가 함께 사라진다(§14.6).
17. **`raw_observation`·`collection_run` 은 run 마다 늘고 보존 러너가 파기하지 않는다** — 전자는
   **마스킹 대상**(PII 만 지우고 행은 남긴다 · 6G 백테스트 표본을 지키는 선택)이고 후자는 수집 장부로
   **면제 등재**돼 있다. 그래서 디스크 증가는 막는 자리가 아니라 **재는 자리**만 둔다(§14.5 ④ ⓒⓓ).
18. **후보 상한 초과는 수집이 켜진 뒤의 상시 위험이다.** 상한(`BIDVECTOR_EVALUATION_CANDIDATECAP`)을
   넘으면 평가 run 이 건너뜀이 아니라 **실패**로 끝나고, 상한을 올려도 공고가 그 위로 쌓이면 다시
   붉어진다. 근본 처방(후보 질의를 좁히기)은 **M17/17B 가 닫았다**(`OPEN-M15-CANDIDATE-QUERY-SCOPE`) —
   그 뒤 상한은 **좁힌 집합**에 걸린다(§14.9). 분석 예산(전략의 `candidateLimit`)을 둔 계정의 **평가
   run** 은 좁히지 않으므로 그 계정에서는 이 제한이 그대로다.
19. **래퍼는 「그 group 이 *이미지의* group 인가」만 재지 않는다**(M15/15V 로 좁아졌다). 보는 것은
   **root 와 두 층**의 mode(root·조상: setgid 있음 · group·other 쓰기 없음 / 달: group rwx 열림 · other
   닫힘) · **심링크 아님** · 그리고 **두 층의 gid == root 의 gid** 등식이다. root 의 gid 는 운영자가
   §14.1 에서 정한 값이고 `stat` 으로 권한 없이 읽히므로 그 등식은 CI 가 잰다(가드가 호출자의 **보조
   group** 으로 root 를 세운 양성까지 든다 — `chgrp` 는 디렉터리의 setgid 를 지우지 않아 그 fixture 가
   mode 축과 섞이지 않는다). 남는 한 칸은 **root 의 gid 가 app 이미지의 gid 인가**이고, 그것은 이미지
   조회가 필요해 열어 둔다(`OPEN-M15-COLLECTION-RUN-STATE-GID`). 그 한 칸이 어긋나면 **세 층의 gid 가
   일관되게 틀리고** 래퍼는 통과한다 — 컨테이너가 원장에 쓰지 못해 러너가 종료 1 로 죽는다.
21. **둘째 env 파일에는 검사와 소비 사이의 창이 있다.** 래퍼가 `koneps.env` 의 권한·키 집합을 본 뒤
   `docker compose run --env-from-file` 이 그 파일을 다시 읽기까지 release·manifest 검사와 잠금 둘과
   `docker ps` 둘이 돈다(수 초). 그 창에서 파일을 바꿀 수 있는 주체는 **그 파일에 쓸 수 있는 사람**뿐이고
   mode 술어가 other 를 닫으므로 위협 모델 경계(「`<저장소>` 에 쓸 수 있는 사람」과 같은 급) 밖이다 —
   relay(§13.3)에서 물려받은 창이고, 좁히려면 읽은 바이트를 그대로 넘기는 통로가 필요한데 `--env-from-file`
   은 **경로만** 받는다. 실행 상태 두 층의 심링크·mode 검사에도 같은 창이 있다.
   **§14.5 ③ 의 로그 이름에도 선점 창이 있다** — `/var/tmp` 는 sticky·world-writable 이라 다른 비특권
   계정이 그 이름을 미리 만들 수 있다. 그 경우 `install` 이 rc 1 로 끝나고 그 줄이 `&&` 로 이어져
   **거기서 멈춘다**(앞 판은 보지 않고 `tee` 로 갔다). 이 host 에서는 `fs.protected_regular=2` 라 `tee` 도
   거부됐지만 **운영 host 의 그 sysctl 값은 재지 않았다** — 선점된 자리는 지우지 말고 다른 이름으로
   돌린 뒤 그 파일이 왜 있는지 본다.
20. **`status` 는 재수집으로 갱신되지 않는다** — 취소·마감된 공고가 `Open` 으로 남아 후보에 들 수 있다
   (러너의 기존 거동이고 §14 가 바꾸지 않는다). 후보 질의의 둘째 조건(`deadline_at > now()`)이 마감
   지난 것은 걸러 내므로 오늘 영향은 「마감 전에 취소된 공고」로 좁다.

## 12. 운영 계정 — 처음 한 번 · 비밀 문구 교체

**가입은 열려 있다**(M15/15B — 운영자 지시 2026-11-21, 테스트 단계 진입용): 가입 화면과 HTTP endpoint 가 있고
초대 코드도 운영자 승인도 없다. 그래서 이 절에 남은 몫은 **첫 계정**(가입 화면이 설 수 있기 전의 자리)과
**비밀 문구 교체**다. 계정은 **운영자 명령**으로 만든다(M7/7D). 떠 있는 서비스를 내리지 않고 **일회
컨테이너**를 띄운다. 이 명령은 **DB 소유자 연결**로 쓰므로, 훑기 러너(§9.1)와 **같은 가드**를 같은 함수로 먼저
지난다 — compose 호출 단일 출처(`tools/prod-env.sh`: 템플릿 키·`COMPOSE_*` unset · 파일 셋 · 프로젝트 고정) ·
잠금 둘 · 반입 기록 · 끝나지 않은 반입 · manifest 이미지 ID · **반입 트리 == 그 release 의 커밋** · 설정 통로. 하나라도 어긋나면 `exit 3` 으로 멈추고 아무것도
쓰지 않는다(`exit 1` 은 앱이 낸 「계정이 이미 있다」·「계정이 없다」뿐이다). 비밀 문구는 잠금을 잡기 전에 받는다 —
프롬프트 앞에서 자리를 비워도 반입·되돌림·훑기를 막지 않는다.

블록 전체가 **서브셸**(`( … )`)이다 — 실패해도 운영자 셸이 닫히지 않고, 비밀 문구 변수는 서브셸과 함께 사라진다.
bash 에서 붙여 넣는다.

```bash
cd <저장소>
(
  set -euo pipefail
  read -rsp '비밀 문구: ' BIDVECTOR_ACCOUNT_INITIAL_VALUE; echo   # 잠금을 잡기 **전에** 받는다(입력을 기다리며 잠금을 쥐지 않게)
  . tools/prod-env.sh
  export BIDVECTOR_ACCOUNT_INITIAL_VALUE
  ENVF=/etc/bidvector-v2/prod.env S=/var/lib/bidvector-v2
  [ -r "$ENVF" ] || { echo "env 파일을 읽지 못했다: $ENVF"; exit 3; }
  _prod_compose_version_ok || { echo "$_PROD_COMPOSE_VER_ERR"; exit 3; }
  _prod_project_lock "$BIDVECTOR_PROD_PROJECT" || { echo "$_PROD_LOCK_ERR"; exit 3; }
  _prod_lock "$S/.lock" "이 상태 디렉터리" || { echo "$_PROD_LOCK_ERR"; exit 3; }
  rel="$(cat "$S/current" 2>/dev/null || true)"; [ -n "$rel" ] || { echo "반입 기록이 없다"; exit 3; }
  _prod_valid_tag "$rel" || { echo "반입 기록이 손상됐다"; exit 3; }
  p="$(cat "$S/pending" 2>/dev/null || true)"; [ -z "$p" ] || [ "$p" = "$rel" ] || { echo "끝나지 않은 반입: $p"; exit 3; }
  _prod_images_match "$S/releases/$rel.manifest" "$rel" || { echo "$_PROD_IMAGE_ERR"; exit 3; }
  _prod_git_sha_match "$S/releases/$rel.manifest" || { echo "$_PROD_GIT_SHA_ERR"; exit 3; }   # 배선은 이 트리에서 읽힌다(§3)
  export BIDVECTOR_RELEASE_TAG="$rel"
  C=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
  cfg="$("${C[@]}" config --format json 2>/dev/null)" || { echo "운영 compose 를 해석하지 못했다"; exit 3; }
  _prod_config_surface_ok "$cfg" || { echo "$_PROD_SURFACE_ERR"; exit 3; }
  "${C[@]}" run --rm --no-deps --pull never \
    -e SPRING_MAIN_WEB_APPLICATION_TYPE=none -e BIDVECTOR_ACCOUNT_INITIAL_VALUE \
    app --bidvector.account.mode=create --bidvector.account.login=<로그인 이름>
)
```

- 결과 줄: `account command=create result=created login=…`. 계정이 **하나라도** 있으면(이름과 무관)
  `result=refused cause=account-exists`(exit 1) — 둘째 계정은 이 명령으로 만들 수 **없고**, 만들 필요도 없다
  (가입 화면으로 선다 — 이 절 머리말).
- **비밀 문구 교체**는 `mode=rotate` — 그 계정의 세션을 전부 폐기하고(같은 트랜잭션) 연속 실패 잠금도 푼다
  (실패 횟수 0 · 잠금 시각 해제). 잠겨서 못 들어갈 때의 복구도 이것이다. 계정이 없으면 `cause=account-absent`.
- 값은 **환경변수로만** 넘긴다 — `-e NAME` 은 이름만 싣고 값은 셸 env 에서 읽는다(argv·프로세스 표·셸 이력에 값이
  없다). 일회 컨테이너가 떠 있는 수 초 동안은 `docker inspect` 로 그 env 가 보인다(`--rm` 으로 끝나면 지워진다) —
  docker 소켓을 가진 사람은 이미 DB 에 닿으므로 늘어나는 권한은 없다. 채팅·저장소·로그에 적지 않는다.
- `SPRING_MAIN_WEB_APPLICATION_TYPE=none` 은 선택이 아니다 — 끄지 않으면 일회 컨테이너 안에 무인증 `POST /api/session`
  을 포함한 API 표면이 수 초 뜬다(7D checklist 「운영자 명령 사용법」).
- `--no-deps` 는 postgres 가 이미 떠 있다는 전제다(반입 뒤).
- **이 명령의 일회 컨테이너가 남으면 다음 훑기가 멈춘다**(§9.1 의 잔존 검사 — 같은 프로젝트의 일회 컨테이너를
  센다). 러너는 남의 것을 지우지 않으므로 사람이 치운다: `docker ps -a --filter name=<프로젝트>-app-run` →
  `docker rm -f <이름>`. 정상 종료면 `--rm` 이 이미 지웠다.
- 로그인 실패·연속 실패 잠금은 응답에서 구분되지 않는다(401 하나).

### 12.1 비밀 문구를 잊었을 때 — 자기 복구 경로는 없다 (M17/17E)

**사용자가 스스로 되찾는 경로를 두지 않았다.** 재설정 링크를 보낼 **외부 발송 통로를 M17 에 들이지 않는다**는
운영자 결정이 선행이고, 통로가 없는데 토큰 표면(재설정 토큰 발급·저장·만료·소비)을 먼저 지으면 **아무도 쓸 수
없는 자격 발급 표면**이 하나 늘어난다. 그래서 복구는 이 절의 `mode=rotate` **하나**다.

1. 운영자가 로그인 이름을 확인한다. **신원 확인 절차는 이 문서가 정하지 않는다** — 사업자 운영 절차이고, 전화·
   대면·기존 연락 수단 가운데 무엇으로 할지는 정해진 바가 없다(`OPEN-17E-RESET-IDENTITY-PROOF`). 이 절차 없이
   이름만으로 돌리면 **이름을 아는 사람이 남의 계정을 가져간다** — 이 명령에는 그것을 막는 층이 없다.
2. 위 블록을 `mode=rotate` 로 돌린다(인자와 env 는 `create` 와 같다. `--bidvector.account.login` 에 그 계정의
   로그인 이름).
3. 결과 줄 `account command=rotate result=rotated login=…`. 그 계정이 없으면 `cause=account-absent`(exit 1).
4. 새 값을 사용자에게 **알림 통로 밖**으로 전한다(채팅·저장소·로그에 적지 않는다 — 위 bullet 과 같은 규율).
   교체는 **그 계정의 세션을 전부 폐기**하므로, 다른 기기에 남아 있던 로그인도 함께 끊긴다.
5. 사용자가 들어온 뒤 **스스로 바꾸게 한다** — 운영자가 아는 값이 계속 쓰이지 않도록. 화면의 자리는 설정 →
   계정 보안이다(17E).

**잠금(연속 실패)으로 못 들어가는 경우도 같은 명령이다** — `rotate` 가 실패 횟수와 잠금 시각을 함께 푼다.
비밀 문구를 아는데 잠긴 것뿐이라면 잠금 창이 지나면 저절로 풀린다(창의 길이는 접근 정책 설정값이다).

---

## 13. 알림 실발송 (Telegram) 활성화 — 절차만, 실행은 운영자 확인 항목

M9/STR12 가 발송 채널을 들였다. **이 문서를 쓴 slice 는 아래를 실행하지 않았다** — 실 토큰 투입과 timer
설치는 「시간 기반 알림 타이머를 켠다」(§9)와 같은 등급의 운영자 확인 항목이다. 켜는 순간부터 **운영자의
휴대폰으로 메시지가 나간다.**

판정 구조(환경 → 모드 → claim → 종료 코드, 기동 거부의 뜻)의 정본은
`docs/runbook/m6-6e-operations.md` §5 다. 여기에는 **어떻게 켜는가**만 적는다.

### 13.1 봇 만들기 (Telegram 쪽, 한 번)

1. Telegram 앱에서 `@BotFather` 와 대화해 봇을 만든다 — 받는 값이 **봇 자격**(BotFather 는 이것을
   「token」이라 부른다)이다. **그 값을 채팅·저장소·로그·전달 메시지에 남기지 않는다.**
2. 알림을 받을 대화(1:1 또는 그룹)에서 그 봇에게 아무 메시지나 한 번 보낸다 — 봇은 **먼저 말을 걸 수
   없다**(Bot API 규칙). 이 한 번이 없으면 첫 발송이 `403` 으로 거부된다.
3. 그 대화의 **chat id** 를 얻는다. 가장 좁은 방법은 `getUpdates` 한 번이다. 그 호출은 자격을
   **URL 경로에 싣는다** — `curl https://…/bot$CRED/…` 는 셸이 확장해 **argv 에 올리므로** 같은 host
   의 다른 프로세스가 `ps`·`/proc/<pid>/cmdline` 으로 읽는다. 자격 취급의 정본은
   `m6-6e-operations.md` §5.4 ② 이고 그 조건은 「명령 문자열·**argv**·history·transcript 어디에도
   값이 나타나지 않는다」다. 서비스 키는 질의 문자열이라 프로세스 환경에 넘기면 코드가 URL 을
   조립하지만, 이 절차는 사람이 `curl` 을 직접 돈다 — **환경 변수로 넘기는 것만으로는 argv 축이
   닫히지 않는다.** URL 자체를 표준 입력으로 넘긴다.

   아래는 `python3` 이 host 에 있다고 전제한다(§13 의 다른 명령은 `curl`·`systemctl` 뿐이다). 없으면
   본문을 눈으로 읽되 **그 본문이 자격을 담지 않는다는 점**은 같다(자격은 URL 에만 있다).

   ```bash
   # 자격을 **읽기** — 화면·history 에 남지 않는다.
   read -rs -p 'bot credential: ' CRED; echo
   # URL 을 `--config -` 의 `url =` 줄로 파이프에 넣는다 — argv 에는 자격이 없다.
   printf 'url = "https://api.telegram.org/bot%s/getUpdates"\n' "$CRED" \
     | curl --config - -sS \
     | python3 -c 'import json,sys
   d = json.load(sys.stdin)
   if not d.get("ok"):
       sys.exit("getUpdates 실패: " + str(d.get("description")))
   print([u["message"]["chat"]["id"] for u in d["result"] if "message" in u])'
   unset CRED
   ```

   **`ok` 를 먼저 읽는 것이 요점이다.** `result` 만 꺼내면 「자격이 틀렸다」(`ok:false`, `result` 없음)와
   「② 를 아직 하지 않았다」(`ok:true`, 빈 `result`)가 **둘 다 `[]`** 로 나와 구별되지 않는다 — 그 둘이
   이 절차의 첫 시도에서 가장 있을 법한 실패다. 401 의 본문도 정상 JSON 이라 `curl -sS` 는 성공으로
   끝난다(§13.6 의 두 행이 그 갈래를 가른다).

   확인: 이 명령이 도는 동안 다른 창에서 `ps -ef | grep curl` 을 보면 자격이 **보이지 않는다**(URL
   전체가 argv 가 아니라 표준 입력으로 간다). `printf` 는 셸 내장이라 별 프로세스를 만들지 않는다.

   **응답 본문은 chat id 를 담는다**(`result[].message.chat.id`) — 위 마지막 줄은 그 값만 뽑아 화면에
   낸다. 그 값도 §13.2 의 env 파일에만 넣고 **채팅·저장소·로그·PR·전달 메시지에 붙이지 않는다**:
   자격만큼 위험하지는 않아도 그것이 있으면 남이 이 봇의 수신 대화를 지목할 수 있다.

### 13.2 env 두 값 + 링크 도메인

세 값이 **전부 있어야** `Live` 모드 환경의 러너가 뜬다(없으면 기동 실패, 메시지가 빈 칸 이름을 말한다).

```ini
# relay 러너가 읽는 env 파일 — **저장소 밖** · 0600 · 소유자는 **러너를 돌리는 사용자**
# 예: /etc/bidvector-v2/relay.env
BIDVECTOR_NOTIFICATION_TELEGRAM_BOT_CREDENTIAL=   # §13.1 ①
BIDVECTOR_NOTIFICATION_TELEGRAM_CHAT_ID=          # §13.1 ③
BIDVECTOR_NOTIFICATION_SITE_BASE_URL=             # 예: https://<운영 도메인> — 끝에 `/` 없이
```

**소유자는 `root` 가 아니라 `User=` 다**(M15/15Q 가 고친 자리). 앞 판은 이 파일을 unit 의
`EnvironmentFile=` 로 읽었고 그것은 **systemd manager(root)** 가 읽어 환경으로 넘기므로 root 0600 이
성립했다. §13.3 의 relay 는 그 통로를 쓰지 않는다 — **스크립트와 docker CLI 가 `User=` 로 직접 읽는다.**
root:root 0600 으로 두면 매 run 이 「채널 env 파일을 읽지 못했다」로 `exit 3` 이 되고 §13.4 ② 에서 활성화가
멈춘다. §1 ③ 의 운영 env 와 **같은 꼴**로 만든다(파일을 만드는 자리가 여기다):

**디렉터리는 §1 ③ 이 만든 `0700` 을 그대로 쓴다 — 여기서 다시 만들지 않는다.** 앞 판은 이 블록에서
그 디렉터리를 `-m 755` 로 다시 만들었는데, GNU `install -d` 는 **이미 있는 디렉터리에도** `-m` 을
적용하고 `-o` 가 없으면 소유자는 그대로다 — 그래서 §1 ③ 이 깐 `0700` 이 **조용히** `0755` 로 되돌아갔다
(활성화 순서가 그렇게 만든다: §1 ③ 이 선행이고 이 절이 뒤다). 잃는 것은 셋이다 — 「같은 host 의 다른
계정은 **들어가지도 못한다**」 겹 · 파일 이름·mtime·크기 · **그 디렉터리에 생기는 편집기 부산물의 여유**
(umask 022 에서 생기는 `relay.env~` 는 `0644` 다). 파일 자신이 `0600` 이라 내용이 바로 새지는 않는다.

**파일을 만드는 줄은 멱등 꼴이다 — 이미 채운 파일을 덮지 않는다.** 앞 판의
`install … /dev/null …/relay.env` 는 **채워 둔 자격과 chat id 를 말없이 0 바이트로** 만들었다(출력 없음 ·
rc 0). 도달 경로가 가깝다: §13.3 이 「root 전용으로 조이면 매 run 이 `exit 3`」을 가리키며 **이 블록의
꼴**을 지목하므로, 권한을 고치러 여기를 다시 친 운영자가 방금 넣은 두 값을 함께 날린다. **그 사고는
경보까지 끈다** — 빈 파일 → relay 가 `exit 3` → `OnFailure` → §9.5 의 경보가 **같은 빈 파일**을 읽고
`exit 2` → 경보 unit 도 failed. 아무에게도 닿지 않고, 남는 창구는 §9.4 의 손 확인 한 줄뿐이다.

```bash
# 디렉터리는 §1 ③ 이 만든다(0700 · 소유자는 "$USER") — 여기서 다시 만들지 않는다.
sudo test -e /etc/bidvector-v2/relay.env || sudo install -m 600 -o "$USER" -g "$USER" /dev/null /etc/bidvector-v2/relay.env
# 권한만 고칠 때는 **내용을 건드리지 않는 쪽**으로 — 재설치·복구에서 여기를 다시 치는 자리다.
# 둘을 `&&` 로 잇지 않는다: 그 이름의 group 이 없는 host 에서 `chown` 이 실패하면 `chmod` 가 조용히
# 건너뛰어져, 자격 파일이 앞의 권한(예: 0644)에 남는다.
sudo chown "$USER:$USER" /etc/bidvector-v2/relay.env
sudo chmod 600 /etc/bidvector-v2/relay.env
sudo -e /etc/bidvector-v2/relay.env   # 또는 평소 쓰는 편집기로 — 값은 화면·history 에 남기지 않는다
```

**이 자리는 일반 파일이어야 한다.** 위 `chown`·`chmod` 는 심볼릭 링크를 **따라간다** — `relay.env` 가
살아 있는 링크면 `test -e` 가 참이라 생성은 건너뛰고 권한만 **대상**에 적용돼, 자격이 `0700` 울타리 밖
파일에 적히고도 래퍼의 권한 검사를 통과한다(`readlink -f` 로 푼 대상이 `600` 이므로). 그 디렉터리는
§1 ③ 이 깐 `0700 $USER` 라 링크를 심을 수 있는 주체는 `$USER` 와 root 뿐이고 그 주체는 이미 sudo 를
쥐므로 **권한 상승 축은 아니다** — 사고로만 닿는다(`sudo -e` 는 보통 링크 편집을 거부한다). 의심되면
`ls -l /etc/bidvector-v2/relay.env` 로 먼저 본다.

래퍼는 **other 에 한 비트라도 열려 있으면 거절한다**(`exit 3`) — 이 파일은 봇 자격을 담는다. 소유자
**등식**은 걸지 않는다: `root:<그 사용자의 group> 0640` 처럼 읽을 수 있고 좁은 배치도 있어서다.
**그래서 group 은 그 사용자의 전용 group 으로 둔다**(위 `install` 의 `-g "$USER"`). 잠금 자리 술어는
group 쓰기까지 거절하는데(`_prod_project_lock`) 이 자리는 그러지 않으므로, `docker` 처럼 **사람이 여럿
든 group** 을 주면 그만큼이 자격을 읽는다.

**값에 `$` 를 쓰지 않는다 — 파일 경로에도 쓰지 않는다.** compose 의 두 통로(`config` 의 `env_file:` 과
`run --env-from-file`)는 `${VAR}` 를 **서로 다른 env** 로 풀기 때문에, `$` 가 한 글자라도 있으면 같은
파일이 다르게 읽힐 수 있다. 래퍼는 **값 자리**(주석이 아닌 줄의 첫 `=` 뒤)와 **파일 경로** 양쪽에서
그 글자를 거절한다(`exit 3`). 위 일곱 값 가운데 `$` 가 필요한 것은 없고, 이 절이 적는 경로
(`/etc/bidvector-v2/relay.env`)에도 없다.

**주석의 `$` 는 줄 전체가 주석일 때만 괜찮다.** 래퍼가 건너뛰는 것은 `#` 로 **시작하는 줄**이고, 값
뒤에 붙인 **줄 끝 주석**은 첫 `=` 뒤에 있으므로 값과 함께 본다 — `KEY=v   # $메모` 는 **거절된다**
(실측). 위 템플릿의 줄 끝 주석(`# §13.1 ①` 따위)에는 `$` 가 없다. 메모에 `$` 를 쓰려면 그 줄을
통째로 주석으로 둔다.

**이 일곱 키는 두 소비자의 합집합이다**(cr L-9). `relay` 는 `…BOT_CREDENTIAL`·`…CHAT_ID`·
`…SITE_BASE_URL` 을, §9.5 의 **경보**(`prod-alert-telegram.sh`)는 `…BOT_CREDENTIAL`·`…CHAT_ID`·
`…TELEGRAM_BASE_URL` 을 읽는다. 둘 중 **더 엄한 쪽이 relay 의 키 집합 등식**이므로, 경보가 뒤에 자기
키(예: 별도 경보 chat id)를 들이면 **relay 가 이 파일을 거절하기 시작한다.** 새 키를 들일 때는 §13.3 의
허용 집합을 함께 넓힌다.

**`docker/prod.env.template` 에는 넣지 않는다.** 그 파일의 키 집합은 `tools/prod-env-keys-check.sh` 가
compose 세 파일의 `${VAR` 참조 집합과 **등식**으로 재고, relay 는 compose 서비스가 아니라 일회
러너다 — 템플릿에 넣으면 compose 가 요구하지 않는 죽은 키가 되어 그 검사가 붉어진다.

바꿀 수 있는 나머지 넷은 기본이 있다(건드릴 이유가 거의 없다). **`…_TELEGRAM_BASE_URL` 은 §9.5 의 경보도
같은 파일에서 읽는다** — 끝에 `/` 를 붙여도 되지만(경보가 하나 떼어 낸다) 경로는 붙이지 않는다:
`…_TELEGRAM_BASE_URL`(기본 `https://api.telegram.org`) · `…_TELEGRAM_ROUTE_KEY`(기본
`telegram-primary`) · `…_TELEGRAM_CONNECT_TIMEOUT`(기본 `5s`) · `…_TELEGRAM_RESPONSE_TIMEOUT`(기본 `10s`).

### 13.3 일회 러너 — 평가 커밋과 relay

둘 다 `mode=once` 일회 러너다(상주 스케줄러가 없다 — `OPEN-6F10-SCHEDULER`). **순서가 있다**: 평가
커밋이 `outbox` 에 행을 남기고, relay 가 그 행을 집어 보낸다. 그래서 타이머도 **평가 커밋이 먼저**다 —
**수집 07:10·13:10(§14)** → 훑기 07:30·13:30(§9.2) → 평가 커밋 07:35·13:35 → relay 07:40·13:40.
사슬의 머리가 수집인 이유는 §14 에 있다(평가 후보 질의가 `notice` 만 읽는다 — 그날 들어온 공고를 그
주기의 평가가 본다).

호출은 **저장소의 스크립트 둘**이 진다(M15/15Q) — `tools/prod-evaluation-commit.sh` ·
`tools/prod-notification-relay.sh`. 둘 다 §9.1 의 훑기 스크립트와 **같은 모양**이다: 같은 compose 파일
셋 · 같은 프로젝트 이름 · 같은 env 파일 · release 태그는 `<state>/current` 에서 · `--pull never` ·
잠금 둘 · manifest 이미지 ID · **반입 트리 == 그 release 의 커밋** · 설정 통로 · 일회 컨테이너 잔존과
이름 충돌 · 자기 일회 컨테이너 이름 고정(`<프로젝트>-app-run-evaluation` · `…-app-run-relay`)과 신호
trap. 그래서 §9.1 의 전제·§9.4 의 진단이 그대로 적용되고, **반입이 막는 것을 러너만 통과시키는 길이
없다.** 잔존 검사는 셋이 **같은 술어**를 쓰므로 한 러너의 일회 컨테이너가 남으면 나머지 둘도 멈춘다
(§11 제한 13).

**이 스크립트들도 사본으로 떼어 둘 수 없다** — compose 파일 셋을 읽으므로 `<저장소>`(§1.4b) 안에서
돈다(§9.1 과 같은 사유).

**그래서 이 unit 들이 실행하는 내용은 `<저장소>` 에 쓸 수 있는 사람이 정한다**(M15/15R, S-6). §9.5 ① 은
경보 스크립트를 `/usr/local/lib` 로 **복사해서** 그 경로를 막았지만(「작업 트리를 가리키면 거기에 쓸 수
있는 누구나 이 unit 이 실행하는 내용을 바꾼다」), 여기서는 그 처방을 **쓸 수 없다** — 래퍼가 compose 파일
셋을 읽어야 한다. 그리고 **15Q 부터 그 쓰기 권한 집합은 §13.2 의 두 값을 읽을 수 있는 집합과 같다**:
래퍼가 `deploy` 로 돌며 `relay.env` 를 직접 읽으므로, 그 파일을 읽는 줄 하나만 고치면 봇 자격과 chat id 가
바깥으로 나간다. 통제는 §1.4b 의 「레인들이 브랜치를 바꾸는 작업 트리를 쓰지 않는다」 하나이고, 겹을
더하는 쪽(`ProtectSystem=strict` + `ReadWritePaths=`)은 hardening 묶음 slice 몫이다(§11 제한 7).

#### 평가 커밋 — unit · timer

```ini
# /etc/systemd/system/bidvector-evaluation-commit.service
[Unit]
Description=bidvector 평가 커밋 (일회 러너)
# **순서 — 수집이 먼저다**(M15/15U). 그 run 이 들인 공고를 **이 run 이 후보로 본다**(평가 후보 질의는
# `notice` 만 읽는다). 사유와 `After=` 의 뜻은 §9.2 의 같은 줄에 있다 — relay 는 이 unit 뒤에 서므로
# 수집 간선을 다시 걸지 않는다(systemd 의 순서는 그래프다).
After=bidvector-collection.service

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# `--current-active-bids` 에는 **기본값이 없다.** 이 저장소에 실 진행 입찰 계수기가 없어
# (`OPEN-6F10-CAPACITY-SOURCE`) 그 값은 호출자가 댄다 — 일회 러너에서 그 호출자는 운영자다.
# 여력을 0 으로 지어내면 용량 보류(`CapacityHold`) 판정이 조용히 사라진다. 지금 진행 중인 투찰 수를
# 적고, 바뀌면 이 줄을 고친다.
ExecStart=<저장소>/tools/prod-evaluation-commit.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --current-active-bids <현재 진행 투찰 수>
# 상한을 반드시 둔다(§9.2 와 같은 이유) — 러너는 도는 내내 프로젝트·상태 잠금을 쥔다.
TimeoutStartSec=15m
TimeoutStopSec=1m
# 조건 넷의 사유는 §9.2 의 같은 줄에 있다(성공·`exit 3`·`exit 4` 에서는 아무것도 하지 않는다).
# **프로젝트 이름이 다르면 이 줄도 함께 바꾼다**(기본값은 운영 compose 의 `name:` 이다).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-evaluation >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-evaluation-commit.timer
[Unit]
Description=bidvector 평가 커밋 — 하루 두 번

[Timer]
OnCalendar=*-*-* 07:35 Asia/Seoul
OnCalendar=*-*-* 13:35 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

```ini
# /etc/systemd/system/bidvector-evaluation-commit.service.d/10-defer.conf
[Service]
# **미룸은 실패가 아니다**(§9.4 의 `4`). 훑기가 아직 돌고 있으면 이 run 은 잠금을 잡지 못하고 다음
# 주기로 미룬다 — 설계된 정상이다. 경보를 끄더라도 **이 파일은 남긴다**.
SuccessExitStatus=4
```

```ini
# /etc/systemd/system/bidvector-evaluation-commit.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**`OnCalendar` 은 매 달력일이다 — 요일을 넣지 않는다.** run 당 계정 상한(`max-accounts-per-run`,
기본 50) 밖의 계정은 **KST 달력일마다 한 칸씩** 회전하는 창으로 미뤄지고, 그 덮개는 **run 사이의
최대 간격 `g`** 에 달려 있다(한 바퀴 = `K-상한+g` 달력일). 평일만 거는 timer 는 `g=3` 이라 한 바퀴가
그만큼 길어진다 — 사유와 그 교환의 정본은 `docs/runbook/m6-6e-operations.md` §3.4 의 인용 블록이다.
같은 이유로 스크립트는 그 상한과 연속 실패 상한에 **플래그를 열지 않는다**(출하 기본값 50·3 그대로).

#### relay — unit · timer

```ini
# /etc/systemd/system/bidvector-notification-relay.service
[Unit]
Description=bidvector 알림 relay (일회 러너)
# **순서 — 평가 커밋이 먼저다.** 타이머 셋 모두 `Persistent=true` 라, 창을 놓친 뒤 부팅하면 systemd 가
# 밀린 run 들을 거의 동시에 띄운다. 잠금 둘은 **직렬화는 하지만 순서를 정하지 않으므로** relay 가 먼저
# 잠금을 쥐면 그 catch-up run 은 평가 커밋의 행 없이 돌고 끝난다(잃는 것은 없다 — 행은 `PENDING` 으로
# 남는다). 이 줄은 **systemd 가 함께 띄우는 run 들**의 순서를 세운다. `After=` 는 「그 unit 도 이번에
# 함께 뜬다면 그 뒤에」이지 「먼저 띄워라」가 아니다 — 평가 커밋이 안 뜨는 주기에는 아무 일도 하지 않는다.
After=bidvector-evaluation-commit.service

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# `--owner` 에는 기본값이 없다(`bidvector.relay.owner` — 공백이면 러너가 기동 실패한다). **그 값은
# 아무것도 거르지 않는다**(M15/15R): claim 질의에 owner 열이 없고 로그 줄·메시지 본문에도 없다 — 자기
# 자신과만 비교된다. 그래서 한 run 이 집는 행의 상한은 **전적으로 `--claim-limit`** 에서 온다.
# 채널은 스크립트가 `telegram` 으로 고정한다(오늘 활성 경로가 있는 채널은 그것 하나다 — §13.6 의
# `RefusedChannelWithoutActiveRoute`). `--claim-limit` 기본은 50 이고, **첫 실발송만 §13.4 ③ 의 `1`** 이다.
ExecStart=<저장소>/tools/prod-notification-relay.sh --env-file /etc/bidvector-v2/prod.env --relay-env-file /etc/bidvector-v2/relay.env --state-dir /var/lib/bidvector-v2 --owner <운영자 id> --environment production --claim-limit 50
# 상한을 반드시 둔다(§9.2 와 같은 이유). **이 상한과 아래 뒤처리가 `CLAIMED` 고아를 만드는 쪽이다**
# (M15/15R): 상한에 걸린 run 은 TERM·KILL 로 끝나고, 집어 둔 행은 `CLAIMED` 로 남는다. 다음 run 은 그
# 행을 **보내지 않고** `ISOLATED/ORPHANED_CLAIM` 으로 옮긴 뒤 `INCOMPLETE(2)` 로 끝나므로, §13.4 의
# 측정 표에서 보는 `isolated>0` 은 **그 귀결일 수 있다** — Telegram 쪽 흔들림으로 먼저 읽지 않는다.
TimeoutStartSec=15m
TimeoutStopSec=1m
# 조건 넷의 사유는 §9.2 의 같은 줄에 있다(성공·`exit 3`·`exit 4` 에서는 아무것도 하지 않는다).
# **프로젝트 이름이 다르면 이 줄도 함께 바꾼다**(기본값은 운영 compose 의 `name:` 이다).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-relay >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-notification-relay.timer
[Unit]
Description=bidvector 알림 relay — 하루 두 번

[Timer]
OnCalendar=*-*-* 07:40 Asia/Seoul
OnCalendar=*-*-* 13:40 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

```ini
# /etc/systemd/system/bidvector-notification-relay.service.d/10-defer.conf
[Service]
# 둘을 실패에서 뺀다. `4` 는 **래퍼의 미룸**(잠금 경합 — 앞의 평가 커밋이 아직 돌고 있다)이고,
# `5` 는 **러너의 `LEASE_BUSY`**(다른 relay 프로세스가 임대를 쥐고 있다 — **owner 별이 아니다**, 임대
# 키는 소비자 종류 단위다) — 둘 다 「기다리면 풀린다」다.
# **`6`(`ENV_SUPPRESSED`)은 빼지 않는다**: 기다려도 풀리지 않는 설정 오류라 경보가 울어야 한다.
# **`7`(모르는 코드)도 빼지 않는다**: 러너의 다섯 밖에서 온 값이라 그 run 은 경보가 울어야 한다.
SuccessExitStatus=4 5
```

```ini
# /etc/systemd/system/bidvector-notification-relay.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**`EnvironmentFile=` 을 쓰지 않는다 — `--relay-env-file` 이 그 자리다.** 앞 판의 이 절은 unit 에
`EnvironmentFile=/etc/bidvector-v2/relay.env` 를 두고 「둘째 `--env-file` 로 컨테이너까지 넘긴다」고
적었는데, **compose 의 최상위 `--env-file` 은 보간에만 쓰여 컨테이너에 닿지 않는다**(M15/15Q 실측 —
키가 하나도 들어가지 않는다). 컨테이너까지 가는 통로는 `run --env-from-file` 이고 스크립트가 그것을
쓴다. unit 이 파일 경로만 넘기면 되므로 `EnvironmentFile=` 은 필요 없다 — **값이 이 스크립트
프로세스의 환경에 올라가지 않는 쪽**이 좁기도 하다(`/proc/<pid>/environ` 축).

**그 대신 이 파일은 `User=` 가 직접 읽을 수 있어야 한다.** 읽는 주체가 systemd manager(root)에서
**스크립트와 docker CLI** 로 바뀌었기 때문이다 — §13.2 가 그 꼴(`install -m 600 -o "$USER"`)로 만들라고
적는다. root 전용으로 조이면 매 run 이 `exit 3` 으로 멈춘다.

**env 파일이 둘인 것은 그대로다.** `--env-file` 은 **스택 설정**(§1 ③ 의 `prod.env` — compose 가
요구하는 키 집합이고 `prod-env-keys-check.sh` 가 등식으로 잰다)이고, `--relay-env-file` 은 **알림 채널
설정**(§13.2 의 `relay.env` — compose 가 모르는 키라 템플릿에 넣지 않는다)이다. 둘을 한 파일로 합치면
그 등식 검사가 relay 키를 죽은 키로 보고 붉어진다.

**둘째 파일은 새 설정 통로다 — 키 집합으로 닫는다.** `run --env-from-file` 로 들어온 값은 서비스가
선언한 env 에 **더해지고, 같은 이름이면 이긴다**(M15/15Q 실측). 그래서 `relay.env` 에 들어온
`JAVA_TOOL_OPTIONS` 나 `BIDVECTOR_PERSISTENCE_JDBCURL` 한 줄이 **반입 가드를 거치지 않은 채** compose 가
준 값을 덮는다(`tools/prod-env.sh` 의 설정 통로 등식은 해석된 compose 만 본다 — 이 파일은 그 밖이다).
스크립트는 그 파일의 **키 집합이 §13.2 의 일곱(필수 셋 + 선택 넷) 안인지**를 보고, 밖이면 `exit 3` 으로
멈춘다. 허용 이름은 손으로 열거하지 않고 Spring 의 두 사상(dash 제거 · dash→`_`)으로 속성 이름에서
만든다 — 그래서 §13.2 의 철자와 바인딩되는 철자가 갈리지 않는다. **값은 보지 않는다**: 세 값이
비었는지는 러너가 `RefusedMissingChannelConfig` 로 말한다(§13.6).

**그 키 집합은 compose 자신에게 묻는다 — 우리 문법으로 읽지 않는다.** 첫 판은 줄마다 **첫 `KEY=` 를**
뽑았는데, compose 의 dotenv 해석기는 **따옴표로 닫힌 값 뒤의 둘째 대입을 새 변수로** 읽는다. 그래서
`…ROUTE_KEY="rk" BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:…` 한 줄이 모든 검사를 통과하고 **DB 자격 통로가
컨테이너에 들어갔다**(M15/15Q 수정 라운드 1). 술어가 소비자와 **다른 문법**에 걸려 있으면 꼴을 하나씩
막는 처방은 다음 꼴에서 다시 열린다 — 그래서 문법을 늘리지 않고 **해석기를 바꿨다**: `env_file:` 로 그
파일을 받는 stub 하나에 `docker compose config` 를 돌려 **그 서비스의 environment 키 집합**을 읽는다.
값은 어디로도 나가지 않는다(키만 뽑는다).

**해석기가 파일을 통째로 버리는 입력도 여기서 끊는다.** 닫히지 않은 따옴표 · 값 뒤의 `!!` ·
`${VAR:?…}` · `KEY=` 모양이 아닌 줄이 있으면 `run --env-from-file` 은 **rc 0 으로 파일 전체를 조용히
무시한다**. 그러면 §13.2 를 채웠는데도 러너가 `RefusedMissingChannelConfig` 로 끝나 진단이 엉뚱한 곳을
가리킨다. 같은 입력에서 `config` 쪽은 **오류로 말하므로**, 래퍼가 그것을 받아 「통째로 버렸다」로
`exit 3` 을 낸다(문면은 줄 내용을 옮기지 않는다).

**금지되는 JVM 옵션 — 전제이고 선택이 아니다.** 이 러너의 JVM 에 JDK HttpClient 의 내부 로그 속성
(`jdk.httpclient.HttpClient.log` · `jdk.internal.httpclient.debug`)을 **지정하지 않는다**. 켜면 요청
URL 이 stderr 로 나가고, 그 URL 은 **경로에 봇 자격을 싣는다** — 발송 어댑터가 로거를 쥐지 않는다는
보증은 그 축을 덮지 못한다(JDK 자신의 로그다). `JAVA_TOOL_OPTIONS` 로도 켜지므로 그 환경 변수까지
본다. 러너는 그 둘이 지정된 채로는 **기동하지 않는다**(`RefusedHttpClientLogging` — §13.6). **래퍼가
먼저 끊는다**(M15/15Q): 기동 거부는 종료 `1` 이라 러너의 「예외」와 같은 값이므로, 래퍼가 전제
실패 `3` 으로 가른다. 래퍼가 보는 자리는 해석된 compose 가 **못 보는 둘**이다 — 자기 프로세스의 JVM
옵션 통로(`JAVA_TOOL_OPTIONS`·`JDK_JAVA_OPTIONS`·`_JAVA_OPTIONS`)와 `relay.env`. compose 축은
`app.JAVA_TOOL_OPTIONS` 를 허용 형태 하나로 묶은 설정 통로 등식이 이미 닫았다. 평가 커밋 래퍼도
**같은 금지**를 진다(러너마다 「이쪽은 봐도 되나」를 다시 묻지 않는다).

**「켜지 않는다」가 아니라 「지정하지 않는다」다.** 판정은 속성의 **존재**만 본다 — `=false` 나 빈 값
(`-Djdk.internal.httpclient.debug=false`·`-Djdk.httpclient.HttpClient.log=`)처럼 JDK 가 실제로는
아무것도 찍지 않는 값도 **거부된다.** 값마다 JDK 의 해석을 이 자리에서 흉내 내지 않는 쪽이
fail-closed 라 그렇게 두었다. 그 옵션을 디버깅에 쓰려면 **비-Live 환경에서** 쓴다(거기서는 거부하지
않는다 — 보낼 자격도 찍힐 URL 도 없다).

#### 종료 코드 — 래퍼의 것과 러너의 것

평가 커밋은 러너의 코드가 셋(`EvaluationCommitExitCode` — `m6-6e-operations.md` §3.4)이라 래퍼의 둘과
겹치지 않는다. **relay 는 다섯이라 겹쳤고, 래퍼가 두 개를 옮겼다**(M15/15Q): 러너 `3`(`LEASE_BUSY` —
기다리면 풀린다)과 래퍼 `3`(전제 실패 — 고쳐야 한다), 러너 `4`(`ENV_SUPPRESSED` — 고쳐야 한다)와
래퍼 `4`(미룸 — 기다리면 풀린다)는 **뜻이 정확히 반대**다. 경보는 종료 코드로만 갈라지므로 그
겹침은 경보를 거꾸로 울린다.

| 코드 | 평가 커밋 | relay |
|---|---|---|
| `0` | `COMPLETE` | `COMPLETE` |
| `1` | `FAILED`(계정 전수를 못 읽었다) | `FAILED`(러너 예외 · 임대 상실 · **기동 거부**) |
| `2` | `INCOMPLETE`(요청 실패·계정 실패) | `INCOMPLETE`(집었는데 전달 0 등) |
| `3` | **래퍼의 전제 실패**(§9.4 의 목록 + `--current-active-bids` 결손) | **래퍼의 전제 실패**(같은 목록 + 채널 env 축 셋) |
| `4` | **래퍼의 미룸**(잠금 경합 — 설계된 정상) | **래퍼의 미룸**(같음) |
| `5` | — | 러너 `LEASE_BUSY`(옛 `3`) — 기다리면 풀린다 |
| `6` | — | 러너 `ENV_SUPPRESSED`(옛 `4`) — 기다려도 안 풀린다 |
| `7` | — | **모르는 코드**(러너의 다섯 밖 · `docker run` 자신의 실패 · **일회 컨테이너가** 신호로 죽어 돌아온 128+n) — 경보가 운다 |

그 옮김은 **래퍼 줄로 남는다**(「래퍼의 전제 실패 3 과 겹치지 않게 5 로 낸다」) — journal 에서 원래
이름을 그대로 읽을 수 있다. 러너 자신의 코드 다섯은 `m6-6e-operations.md` §3.2 가 정본이고 바뀌지
않았다.

**`5`·`6`·`7` 은 래퍼의 것이다**(M15/15R, S-3). relay 래퍼의 끝 `case` 는 러너의 다섯을 **이름으로**
받고 그 밖을 `7` 로 낸다. 앞 판은 모르는 코드를 그대로 흘렸는데, 그러면 러너에 여섯째가 `5` 로 들어오는
날 **창 셋이 한꺼번에 조용해진다** — `10-defer.conf` 가 그 값을 깨끗한 종료로 만들어 `OnFailure` 가
걸리지 않고, 래퍼는 아무 줄도 남기지 않으며, §13.4 의 미룸 계수(래퍼 문면을 센다)는 0 이다. `7` 은
`SuccessExitStatus=4 5` 밖이라 그 run 에서는 경보가 운다. **relay 러너에 값을 더하면 래퍼의 `case` 와
이 표를 함께 고친다** — `tools/prod-guards-check.sh` 의 등식 단언(`RelayExitCode` 의 값 집합 == 래퍼
`case` 가 이름으로 받는 집합)이 그것을 강제한다. 러너의 새 값에 `5`·`6`·`7` 을 쓰지 않는다.

### 13.4 운영자 활성화 — 단계와 그 자리

**여기부터는 실제로 메시지가 나간다.** 순서를 지킨다 — ① 설치 → ② 억제 환경으로 한 번 → ③
`production` 을 **한 건만** → ④ Telegram 앱에서 눈으로 → ⑤ 그때 타이머를 켠다. 타이머를 먼저 켜면
①~④ 의 확인 중에 주기 run 이 끼어든다.

**① unit·timer·drop-in 을 깐다**(타이머는 아직 켜지 않는다).

```bash
# 위 §13.3 의 여섯 파일을 만든다(unit 둘 · timer 둘 · drop-in 넷). <저장소>·<운영자 id>·
# <현재 진행 투찰 수> 를 그 host 의 값으로 바꾼다.
sudo systemctl daemon-reload
systemctl cat bidvector-evaluation-commit.service bidvector-notification-relay.service   # 눈으로 한 번
systemctl show -p SuccessExitStatus bidvector-notification-relay.service   # 4 5 가 보여야 한다
systemctl show -p SuccessExitStatus bidvector-evaluation-commit.service    # 4 가 보여야 한다
systemctl show -p OnFailure bidvector-notification-relay.service           # 비어 있지 않아야 한다
```

**② 억제 환경으로 relay 를 한 번** — 보내지 않는다. 정책표가 `staging` 에 `DryRun` 을 붙이므로
claim 0 이고, 래퍼가 옮긴 코드 **`6`**(`ENV_SUPPRESSED`)으로 끝난다. 여기서 확인하는 것은 「러너가
뜨고 **DB·잠금**에 닿는다」와 「래퍼의 전제 여덟을 지난다」뿐이다(발송 0).

**이 단계는 §13.2 의 *값*을 보지 않는다.** 배선이 `Live` 판정을 **먼저** 묻고 그때만 설정 값 객체를
짓기 때문에(§5.2), 억제 환경에서는 `RefusedMissingChannelConfig` 도 `RefusedChannelWithoutActiveRoute`
도 **발화할 수 없다.** 래퍼가 보는 것은 **키 이름**뿐이다 — 자격이 Bot API 모양인지, chat id 가 맞는지,
링크 도메인이 URI 인지는 **③ 에서 처음 하중을 받는다.** ② 의 초록을 「§13.2 가 맞다」로 읽지 않는다.

```bash
cd <저장소>
./tools/prod-notification-relay.sh \
  --env-file /etc/bidvector-v2/prod.env --relay-env-file /etc/bidvector-v2/relay.env \
  --state-dir /var/lib/bidvector-v2 --owner <운영자 id> --environment staging
echo "exit=$?"   # 6 이면 정상이다(ENV_SUPPRESSED — 억제 환경). 3 이면 §9.4·§13.6 의 전제 목록을 본다
```

**③ `production` 으로 한 번 — 단, `--claim-limit 1`.** 첫 실발송은 **많아야 한 건**이다: 설정이 틀렸을
때(chat id 오타 · 봇 차단) 거부가 전 행을 태우는 것을 한 건으로 막는다. **§13.2 의 값이 처음 하중을
받는 자리가 여기다**(② 가 아니다).

**「많아야」다 — 「한 통」이 아니다**(M15/15R). 집은 행 하나가 `sendMessage` **한 번**인 것은 맞지만
(claim 은 `PENDING` 만 `LIMIT 1` 로 집고, 행마다 발송이 한 번이며, 4096자 초과는 자르고 표지를 남기지
쪼개지 않고, 수신자 팬아웃도 run 안 재시도도 없다) **0 통인 run 도 정상이다**: 집을 `PENDING` 이 없거나,
집은 행이 멱등 키로 접히면(아래 `skippedDuplicates`) 메시지는 가지 않는다. 그리고 **그 상한은 전적으로
`--claim-limit` 에서 온다** — `--owner` 는 아무것도 거르지 않는다(§13.3 의 `ExecStart=` 주석).

**①~⑤ 는 전부 `User=` 로 지정한 그 사용자로 민다** — 이 host 에서는 `deploy` 다(§1.3·§1.4 의 `$USER`).
다른 계정으로 밟으면 잠금 자리의 소유자 단언에 걸려 relay 이야기가 아니라 **잠금 자리 이야기**로
`exit 3` 이 난다(§9.4). `sudo` 가 붙는 것은 `systemctl` 줄뿐이다.

**행이 없으면 relay 가 집을 것이 없다 — 그 전에 평가 커밋을 한 번 돌린다.** 다만 그 run 은 상한까지
(기본 50 계정) 돌아 **`outbox` 에 행을 여럿 남긴다.** ④ 가 어긋나면 그 나머지는 `PENDING` 으로 쌓였다가
고친 뒤 **첫 타이머 run 에서 한꺼번에** 나간다 — 시의성 있는 내용이면 그때는 낡았다. 급하지 않다면
**이미 `outbox` 에 있는 행으로 ③ 을 먼저 치고**, 평가 커밋은 ⑤ 뒤에 타이머에 맡기는 쪽이 조용하다.

```bash
cd <저장소>
./tools/prod-evaluation-commit.sh \
  --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 \
  --current-active-bids <현재 진행 투찰 수>
echo "exit=$?"   # 0 이면 완료. 마침 줄의 accounts·skipped·failed·deferred 를 본다(m6-6e §3.4)

./tools/prod-notification-relay.sh \
  --env-file /etc/bidvector-v2/prod.env --relay-env-file /etc/bidvector-v2/relay.env \
  --state-dir /var/lib/bidvector-v2 --owner <운영자 id> --environment production --claim-limit 1
echo "exit=$?"   # 0 과 마침 줄의 delivered=1 을 본다
```

`delivered=0` 인데 종료가 `0` 이면 **집은 행이 멱등 키로 접힌 것**이다(`skippedDuplicates`) — 실패가
아니고 메시지도 가지 않는다. 그때는 ④ 로 가지 말고 한 번 더 친다. 그 밖의 계수는 §13.6 이 읽는다.

**④ Telegram 앱에서 눈으로 본다.** 장부는 발송을 선언하지만 **읽음을 알지 못한다** — 도착을 아는
자리는 앱뿐이다. 어긋나면 §13.6 으로 가고, **타이머를 켜지 않은 채** 고친다.

**⑤ 그때 타이머를 켠다.** 상한을 평소 값(`--claim-limit 50` — unit 의 줄)으로 두고 둘을 켠다.

```bash
sudo systemctl enable --now bidvector-evaluation-commit.timer
sudo systemctl enable --now bidvector-notification-relay.timer
systemctl list-timers bidvector-evaluation-commit.timer bidvector-notification-relay.timer  # NEXT 가 비어 있지 않아야 한다
journalctl -u bidvector-evaluation-commit -u bidvector-notification-relay -n 80
```

**주기 확인은 §9.4 와 같은 모양이다** — 경보는 **실패한 run** 을 알리고, 아래 계수는 **아예 돌지
않은 타이머**를 잡는다(발화하지 않는 것은 실패하지 않는다).

```bash
journalctl -u bidvector-notification-relay --since -2d | grep -c 'relay finished'
journalctl -u bidvector-evaluation-commit --since -2d | grep -c 'evaluation-commit finished'
systemctl list-timers bidvector-evaluation-commit.timer bidvector-notification-relay.timer
# 미룸은 **래퍼의 문면**으로 센다 — unit 종료 상태는 `SuccessExitStatus` 가 가린다(아래 측정 표).
journalctl -u bidvector-notification-relay --since -2d | grep -c '돌고 있다'      # exit 4 — 잠금 경합
journalctl -u bidvector-notification-relay --since -2d | grep -c 'LEASE_BUSY'     # exit 5 — 임대 경합
journalctl -u bidvector-evaluation-commit  --since -2d | grep -c '돌고 있다'      # exit 4
```

**다섯 분 간격의 뜻**: 세 러너가 같은 프로젝트·상태 잠금을 쥔다. 앞 run 이 5 분을 넘기면 뒤 run 은
잠금을 잡지 못하고 **그 주기를 미룬다**(`exit 4`, 경보 없음 — 위 drop-in). 평가 커밋이 미루면 그 날의
창이 다음 주기로, relay 가 미루면 행이 `PENDING` 으로 남았다가 다음 주기에 나간다 — **잃는 것은
없다.** 미룸이 계속 쌓이면(위 계수가 0 이면) 간격을 넓힌다: 그때 고칠 것은 `OnCalendar` 의 분이지
`TimeoutStartSec` 이 아니다.

#### 첫 실 run 에서 재는 것 — `OPEN-M15-EVAL-COST-PER-ACCOUNT` ⓑⓒ

그 OPEN 의 남은 둘은 **타이머가 돌기 전에는 잴 수 없다**. 첫 며칠의 run 에서 아래를 적고, 그 수로
ⓑ 의 경보 술어와 ⓒ 의 상한을 다시 정한다(이 문서는 수를 박지 않는다 — 박으면 재는 날 거짓이 된다).

| 무엇 | 어디서 | 왜 |
|---|---|---|
| 마침 줄의 `scanned` · `candidates` | `evaluation-commit finished …` | **M17/17B 가 더한 칸**(`scanned`)이 모집단이고 `candidates` 가 사전 거르기를 지난 수다. 상한이 무는 것은 뒤쪽이다. **둘 다 계정 합이다**(`candidates` 와 같은 층) — 후보 모집단은 계정과 무관하므로 N 계정이면 `scanned ≈ N × 모집단`이고, 「그 계정의 비」로 읽으려면 `accounts=` 로 나눠야 한다(오늘 N=1 이라 같다). 둘이 가까우면 좁히지 못하는 설정 꼴이다(§14.5 ⑤ 의 사유 표) |
| 마침 줄의 `accounts` · `skipped` · `failed` · `deferred` | `evaluation-commit finished …` | 넷은 청중과 닫힌다. `deferred` 가 0 이 아니면 상한 50 이 실제로 물리고 있다는 뜻이고, 그때 비로소 회전의 한 바퀴(`K-50+1` 달력일)가 **운영의 수**가 된다 |
| 멈춤 줄의 유무와 `cause=` | `evaluation-commit stopped cause=…` | **ⓑ 의 핵심.** `failed=1` 은 DB 장애와 **배포 중 SIGTERM** 에서 같은 값이다 — 둘을 가르는 정보는 `cause=interrupted` 줄 하나뿐이다. 경보 술어는 「`failed>0` **이고** 그 줄이 없다」여야 한다 |
| run 하나의 벽시계 시간 | `journalctl -u bidvector-evaluation-commit` 의 run 시작·끝 | **ⓒ 의 입력.** 오늘 ML 은 `UnavailableMlAnalysis` 에 고정돼 실비가 0 에 가깝다 — 그 수는 **ML 배선이 서기 전의 바닥값**이고, 바닥값조차 5 분을 넘기면 §13.3 의 간격이 먼저 틀린 것이다 |
| relay 마침 줄의 `delivered` · `failed` · `isolated` · `skippedDuplicates` | `relay finished …` | `isolated>0` 은 **받았는지 모른다**는 뜻이라 재발송하지 않는다(§13.6). **그 고아를 만드는 쪽은 앞 run 의 `TimeoutStartSec` 상한과 뒤처리의 `docker rm -f` 다**(§13.3) — 상한에 걸려 끝난 run 의 `CLAIMED` 행을 다음 run 이 격리한다. 그 둘을 먼저 보고(앞 run 이 timeout 으로 끝났는가), 아니면 Telegram 쪽 흔들림이다 |
| 미룸 계수 — `exit 4`(잠금 경합)·`exit 5`(임대) 의 빈도 | **래퍼가 남긴 stderr 한 줄**을 센다 — `4` 는 `돌고 있다`, `5` 는 `LEASE_BUSY`. 또는 `journalctl -u <unit> -o json --output-fields=_EXIT_STATUS` | **unit 종료 상태로는 셀 수 없다.** `10-defer.conf` 가 그 코드를 **깨끗한 종료**로 만들면 systemd 는 `status=4` 를 debug 로만 내고 기본 `journalctl -u …` 에는 「Deactivated successfully」만 남는다 — 그 계수는 미룸이 0 건이든 20 건이든 **같은 값**이 된다. 래퍼의 두 문면은 서로 달라 **둘을 갈라** 셀 수 있다 |

ⓐ(회전 보폭)는 M15/15H 가 이미 닫았다 — 여기서 다시 재지 않는다.

### 13.5 끄는 법

```bash
sudo systemctl disable --now bidvector-notification-relay.timer
systemctl list-timers bidvector-notification-relay.timer   # 비어 있어야 한다
```

타이머만 끄면 **행은 `outbox` 에 `PENDING` 으로 쌓인다**(잃지 않는다) — 다시 켜면 그때 나간다. 보존
러너는 `DELIVERED` 행만 파기하므로 미발송 행은 그 대상이 아니다(보존 기간은 **정책값**이고 2026-11-05
부터 **1년**이다 — 정본은 `m6-6b3-retention.md`. 여기에 숫자를 박으면 정책이 바뀌는 날 이 문서가
거짓이 된다). 더 센 차단이 필요하면 env 의 세 값을 비운다 — 그러면 `production` 러너가 **기동
실패**한다(claim 0, 행 보존).

### 13.6 어긋날 때

| 증상 | 뜻 | 처방 |
|---|---|---|
| 기동 실패, `RefusedMissingChannelConfig(missing=…)` — 빈 칸 이름을 말한다 | env 세 값 중 결손 | §13.2 를 채운다. **채웠는데도 나면** 그 값이 스크립트 프로세스에만 있고 **컨테이너까지 가지 않은 것**이다 — §13.3 의 둘째 `--env-file` 요구를 본다 |
| 기동 실패, 「봇 자격이 Bot API 모양이 아니다」 | 자격에 공백·줄바꿈이 섞였거나 `<봇 id>:<비밀 조각>` 모양이 아니다(복사 사고) | §13.1 ① 에서 받은 값을 그대로 다시 넣는다. 메시지는 **칸 이름만** 말하고 원문도 길이도 말하지 않는다 |
| 기동 실패, 「Telegram base URL 이 URI 로 해독되지 않는다」 | `…_TELEGRAM_BASE_URL` 을 덮어썼고 그 주소가 `java.net.URI` 가 받지 않는 모양이다(`\| \ " { } ^` · 16진 두 자리가 없는 `%` · 숫자 아닌 포트 · 65535 초과 포트) | 그 값을 지워 기본값(`https://api.telegram.org`)으로 되돌린다. **이 거부가 행을 지킨다** — 그대로 떴으면 첫 발송이 모호로 기록되고 집은 행이 전부 `ISOLATED` 로 탔다 |
| 기동 실패, `RefusedChannelWithoutActiveRoute(channel=Email)` | `bidvector.relay.channel` 이 활성 경로가 없는 채널이다(Email 은 `enabled=false`) | `channel=telegram` 으로 고친다. 이 거부가 **행을 지킨다** — 그대로 떴으면 집은 행이 전부 `FAILED` 로 탔다 |
| 기동 실패, `RefusedHttpClientLogging(enabled=…)` | JVM 에 JDK HttpClient 내부 로그 속성이 **지정돼** 있다(`JAVA_TOOL_OPTIONS` 로도 들어온다) | 그 속성을 **지운다**(값을 `false`·빈 값으로 두는 것으로는 풀리지 않는다 — 판정은 존재만 본다, §13.3). 지정해 두면 **요청 URL 이 stderr 로 나가고 그 URL 에 자격이 들어 있다**(§13.1 ①). 운영에서 이 속성은 금지다 |
| 래퍼가 `exit 3`, 「채널 env 의 **값**에 '$' 가 있다」 | 값에 `${VAR}` 가 있다 — compose 의 두 통로가 **서로 다른 env** 로 풀어 같은 파일이 다르게 읽힌다 | 그 글자를 지운다. §13.2 의 일곱 값에는 `$` 가 필요 없다(**주석에는 써도 된다** — 래퍼는 주석이 아닌 줄의 첫 `=` 뒤만 본다) |
| 래퍼가 `exit 3`, 「채널 env 의 **경로**에 '$' 가 있다」 | `--relay-env-file` 로 준 경로에 `$` 가 있다 — 그 글자는 compose 가 stub 의 값에서 보간해서 **검사한 파일과 컨테이너가 받는 파일이 갈린다** | `$` 없는 경로에 둔다(§13.2 의 자리가 그 꼴이다) |
| 래퍼가 `exit 3`, 「compose 해석기가 채널 env 를 **통째로 버렸다**」 | 닫히지 않은 따옴표 · 값 뒤의 `!!` · `KEY=` 모양이 아닌 줄이 있다 — `run --env-from-file` 은 그런 파일을 **rc 0 으로 조용히 무시**한다 | 그 줄을 고친다. 이 거부가 없으면 러너가 `RefusedMissingChannelConfig` 로 끝나 **멀쩡한 자격 값**을 들여다보게 된다 |
| 래퍼가 `exit 3`, 「**도구**가 어긋났다」 | `jq`·임시 자리(`TMPDIR`) 쪽 문제다 — **채널 env 의 일이 아니다** | 그 도구를 본다. 문면이 채널 env 를 가리키지 않는 것이 요점이다 |
| 종료 코드 `4` | 그 환경이 발송 가능 모드가 아니다 | `environment=production` 인지 본다(§5 사상표) |
| 마침 줄 `failed>0` | Telegram 이 **확정 거부**했다 — chat id 가 틀렸거나(400) 봇이 차단됐거나(403) 자격이 무효(401) | §13.1 ②③ 를 다시 본다. 본문 길이는 사유가 **아니다**(발송 어댑터가 4096자 상한에서 자르고 표지를 남긴다). 그 행은 되살아나지 않는다 — 설정을 고치면 **다음** 판정이 새 행을 낳는다 |
| 메시지 끝에 「이하 생략」 | 본문이 Bot API 의 4096자 상한을 넘어 잘렸다 | 정상 거동이다(알림을 잃지 않는다). 뒷부분은 알림함·공고 상세에서 본다 |
| 마침 줄 `isolated>0` | 받았는지 **모른다**(timeout · 5xx · 429 · 응답 해독 불가) — 재시도하지 않는다 | Telegram 앱에서 중복·누락을 눈으로 본다. 모호를 재발송하지 않는 것이 at-most-once 설계다 |
| 메시지에 「저장된 공고 정보가 없습니다」 | 그 공고 행이 보존 기한에 파기됐거나 아직 수집되지 않았다 | 정상 거동이다. 알림 자체를 버리지 않고 **사실을 주장하지 않는** 본문을 보낸다 |
| §13.1 ③ 이 `getUpdates 실패: …` 를 낸다 | Bot API 가 `ok:false` 를 냈다 — 대개 자격이 무효(401)다 | §13.1 ① 의 값을 다시 넣는다 |
| §13.1 ③ 이 **빈 목록 `[]`** 을 낸다 | 호출은 성공했는데(`ok:true`) 받은 메시지가 없다 | §13.1 ② 를 아직 하지 않은 것이다 — 그 대화에서 봇에게 한 번 말을 걸고 다시 돈다 |

**로그에 자격·chat id 원문이 남지 않는다 — 단, 전제가 하나 있다.** 발송 어댑터는 로거를 쥐지 않고
(바이트코드 게이트가 잰다) 결과 타입에 provider 문자열을 담을 칸이 없다. **그러나 JDK HttpClient 자신의
내부 로그 속성을 켜면 요청 URL 이 stderr 로 나가고 그 URL 은 경로에 자격을 싣는다** — 그 축은 패키지
로거 게이트 **밖**이다. 그래서 **운영에서 그 두 속성은 금지**이고(§13.3), 켜진 채로는 러너가 **기동하지
않는다**(`RefusedHttpClientLogging`). 그 전제 위에서 「무엇이 거부됐는지」는 계수와 이 표로 읽는다.

## 14. 운영 공고 수집 — unit · timer · 활성화 (M15/15U)

운영 DB 에 공고가 **0 건이면** 평가 커밋과 relay 타이머는 매일 빈 채로 돈다(2026-11-27 읽기 전용 조회 —
`collection_run` 0 · `notice` 0). 평가 후보 질의는 `notice` 만 읽으므로(「입찰 가능 상태 · 마감 일시가
지금보다 뒤」 둘뿐이다) **공고 목록 갈래 하나**가 그 사슬의 머리다. 이 절이 그 진입점과 절차를 만든다.

러너 자체(무엇을 수집하는가 · 종료 코드 다섯 · 슬롯 줄의 회계 · 멈춤 줄)의 정본은
`docs/runbook/m6-6e-operations.md` §1.3·§3.3 이고, 실 호출 캠페인의 선례는
`docs/runbook/m6-6g-real-collection.md` §2-1 이다. 여기에는 **운영 반입된 스택에서 그것을 어떻게
거는가**만 적는다. 호출은 **저장소의 `tools/prod-collection.sh`** 가 지고, 그 모양은 §9.1 의 훑기·§13.3 의
둘과 같다(같은 compose 파일 셋 · 같은 프로젝트 이름 · 같은 env 파일 · release 태그는 `<state>/current` ·
`--pull never` · 잠금 둘 · manifest 이미지 ID · **반입 트리 == 그 release 의 커밋** · 설정 통로 · 일회
컨테이너 잔존과 이름 충돌 · 자기 일회 이름 고정(`<프로젝트>-app-run-collection`)과 신호 trap). 그래서
§9.1 의 전제와 §9.4 의 진단이 그대로 적용되고, **반입이 막는 것을 이 러너만 통과시키는 길이 없다.**
이 스크립트도 사본으로 떼어 둘 수 없다 — compose 파일 셋을 읽으므로 `<저장소>`(§1.4b) 안에서 돈다.

**운영자 승인 항목이 둘이다.** 하나는 「조달청 API 를 주기적으로 실제로 부른다」이고(승인: 2026-11-27
「운영 수집 진행해」), 다른 하나는 **③ 의 첫 손 실행 뒤 ⑤ 에서 후보 상한을 정하는 것**이다. 후보가 상한
(`BIDVECTOR_EVALUATION_CANDIDATECAP`)을 넘으면 평가 run 이 **건너뜀이 아니라 실패**로
끝나므로(`CandidateCapExceededException`), 수집을 켠 뒤 하루 이틀 안에 평가가 붉어질 수 있다.
**운영 현행 값은 20,000 이다**(2026-12-01 14:24 운영자 변경 — §8.3 이 그 경위를 든다. 이 문단이 적어
두었던 「1000」은 그 변경 전의 수였고 낡은 문면이었다). M17/17B 뒤로는 상한이 **좁힌 집합**에 걸리므로
그 수를 **테스트 단계 기본값 3,000** 으로 되돌리는 것이 권장값이다 — 실제로 되돌리는 것은 반입 뒤
걸음이고 이 문서가 값을 정하지 않는다. 그래서
**타이머는 실측 뒤에 켠다**(아래 ①~⑦ 의 순서가 그것이다).

### 14.1 선행 — 서비스 키 env 와 실행 상태 자리 (한 번)

**서비스 키 env.** 조달청 서비스 키는 compose 템플릿이 모르는 키라 `prod.env` 에 넣지 않는다(그 파일의
키 집합은 `prod-env-keys-check.sh` 가 등식으로 잰다 — 넣으면 죽은 키로 붉어진다). 둘째 env 파일에 두고
래퍼가 `--koneps-env-file` 로 받는다. 이 파일의 키는 **`bidvector.koneps.service-key` 가 받는 환경 변수
이름 둘**(`BIDVECTOR_KONEPS_SERVICEKEY` · `BIDVECTOR_KONEPS_SERVICE_KEY`)뿐이고 그 밖이면 `exit 3` 이다 —
`base-url`·`operations.*` 는 **공개 설정이고 통로가 compose** 다(여기 들어오면 반입 가드를 거치지 않고
조회 주소를 바꾸는 길이 된다).

```bash
# 2026-11-21 에 이미 만들어 두었다 — **여기서 내용을 건드리지 않는다.** 확인만 한다.
stat -c '%U %G %a' /etc/bidvector-v2/koneps.env        # deploy deploy 600
command grep -c '^BIDVECTOR_KONEPS_SERVICE' /etc/bidvector-v2/koneps.env   # 1 — 값은 보지 않는다
# 없을 때만 만든다. **`test -e` 와 `install` 을 같은 줄에 둔다** — 줄을 쪼개면 재설치·복구에서 이
# 블록을 다시 친 운영자가 이미 채운 키를 **말없이 0 바이트로** 만든다(§13.2 의 같은 꼴).
sudo test -e /etc/bidvector-v2/koneps.env || sudo install -m 600 -o "$USER" -g "$USER" /dev/null /etc/bidvector-v2/koneps.env
sudo -e /etc/bidvector-v2/koneps.env  # 또는 평소 쓰는 편집기로 — 값은 화면·history 에 남기지 않는다
```

**실행 상태 자리.** 시도 원장과 호출 상한 회계가 사는 디렉터리다. app 이미지의 사용자는 **uid/gid
10001** 이고 일회 컨테이너에 쓰기 가능한 볼륨이 없으므로 host 에서 붙여야 한다. 래퍼는 `--run-state-root`
아래 `notice-list/<YYYY-MM>`(KST) 을 만들어 그 한 자리만 붙인다.

**왜 달마다 가르는가.** `--calls-total` 은 **그 디렉터리 생애의 누적**이다(원장 전체의 줄을 센다) — 끝없이
도는 운영에서 한 디렉터리를 쓰면 언젠가 닿고 그 뒤 **매 run 이 `INCOMPLETE(2)`** 다. 달로 가르면 그 값이
월 상한이 되고 원장 크기도 달 단위로 묶인다(러너를 고치지 않고 닫는 길이다).

**왜 group 을 공유하는가.** 래퍼는 `User=`(이 host 에서는 `deploy`)로 돌며 디렉터리를 만들고, 컨테이너는
uid/gid 10001 로 그 안에 쓴다. 둘이 같은 원장에 쓰는 길은 **group 공유**뿐이다 — root 에 **setgid** 를
세워 자식이 그 group 을 물려받게 하고, 래퍼가 달 디렉터리를 `2770` 으로 만들어 group 쓰기를 보장한다.

**모드가 층마다 다르다 — `2700` / `2700` / `2770`.** 컨테이너는 host 쪽 **조상을 지나지 않는다**: bind
붙임은 데몬(root)이 붙임 시점에 경로를 풀고, 컨테이너 안에서는 **붙임 자리부터** 권한이 재어진다
(2026-11-27 실측 — 조상이 `2700` 이어도 uid 가 다르고 **gid 만 같은** 컨테이너가 달 디렉터리에 썼고,
달 디렉터리가 `2700` 이면 같은 호출이 실패했다). 그래서 **group 쓰기가 필요한 자리는 달 디렉터리
하나**이고, root 나 `notice-list` 에 group 쓰기를 열면 같은 group 의 다른 계정에게 **달 디렉터리
바꿔치기**(지운 뒤 새로 만들기 = 호출 상한 회계가 0 에서 다시 서기)를 허락하는 것뿐이다.

```bash
# 이 자리는 **저장소 밖**이어야 한다(래퍼가 저장소 안을 거절한다 — 실험 입력은 커밋되지 않는다).
getent group 10001 || echo '(없음 — 그 gid 를 쓰는 host 계정이 없다. 있으면 그 계정이 원장에 쓸 수 있다)'
sudo install -d -m 2700 -o "$USER" -g 10001 /var/lib/bidvector-v2-run-state
stat -c '%U %g %a' /var/lib/bidvector-v2-run-state     # deploy 10001 2700
```

`getent group 10001` 이 사람 group 을 내면 **그 계정도 원장에 쓸 수 있다**(상한 회계를 0 으로 되돌리는 길).
이 host 에서는 비어 있어야 하고, 아니면 그 group 을 전용으로 바꾼 뒤 이미지의 사용자와 맞춘다.

**root 의 그 셋이 래퍼의 전제다**(M15/15V). 래퍼는 **붙이기 전에** root 의 ⓐ setgid 있음 ⓑ group 쓰기
닫힘 ⓒ other 쓰기 닫힘을 보고, 어긋나면 `exit 3` 으로 이 블록을 가리킨다. 「정확히 `2700`」을 요구하지는
않는다 — 필요한 것은 그 셋이고 group 읽기를 여는 것까지 막지 않는다. root 의 **gid** 는 아래 두 층의
기대값이기도 하다(래퍼가 두 층의 gid 가 그것과 같은지를 등식으로 잰다).

**`notice-list` 와 달 디렉터리는 래퍼가 만든다 — 손으로 만들지 않는다.** 래퍼는 두 층을 **각각**
`mkdir` 한다(`umask 077` → `2700` · `umask 007` → `2770`). `-m` 을 쓰지 않는 사유는 실측이다: GNU
`mkdir -m` 은 `mkdir(2)` 가 요청 모양에 닿지 못한 자리에 **chmod 를 한 번 더** 치는데, 커널은 **그 group
의 비구성원**이 치는 chmod 에서 setgid 를 지운다. 이 host 의 `User=` 는 그 group(§14.1 의 요구대로 사람이
없는 group)의 비구성원이므로 `-m 2770` 으로 만든 달 디렉터리는 **`770`** 이 됐다 — 거동에는 영향이
없었지만(gid 는 커널이 상속하고 group 쓰기도 열린다) 이 문서가 적는 모양과 갈렸다. `mkdir(2)` 의 상속에만
기대면 **구성원·비구성원 두 구성 모두에서** `2700`/`2770` 이 나온다.

이미 있는 자리에는 모양과 **group 을 검사**한다. 어긋나면 `exit 3` 이고 문면이 고칠 자리를 말한다(§14.9).
그 두 층이 **심링크면 거절**한다 — 링크 하나로 붙임의 원천이 저장소 안이나 root 밖으로 간다.

**권한을 고치는 명령에는 `sudo` 가 필요하다.** 소유자가 그 group 의 비구성원이면 `chmod 2700` 이
setgid 를 **세우지 못한다**(커널이 지운다 — 실측: `700` 이 된다). 그래서 §14.9 의 처방은 전부 `sudo` 꼴이고,
같은 이유로 **「`chmod` 는 setgid 를 지우지 않는다」는 이 host 에서 참이 아니다**(구성원 소유자에게만 참인
문장이었다 — 걷었다).

### 14.2 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다(그때는 타이머가 없으므로 겹칠 것이 없다). 깐 뒤에는 `systemctl start`
로 돈다(§9.3 과 같은 사유 — 같은 unit 의 run 이 하나로 묶인다).

```bash
cd <저장소>
./tools/prod-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --days-back 1 --categories construction,service --calls-per-day 50 --calls-total 50
echo "exit=$?"
```

**창은 둘 중 하나다 — 기본값이 없다.** `--days-back <N>`(주기: `to` = 오늘 KST, `from` = 오늘-N) 또는
`--from/--to`(첫 적재·메우기, §14.7). 둘을 함께 주면 `exit 3` 이다. **범위 상한(31일)·미래 금지는
러너가 기동 실패로 드러낸다** — 래퍼는 같은 술어를 다시 적지 않는다(모양만 본다).

**처방 unit 은 `--days-back 1` 이다.** 창이 하루 겹쳐 자정 무렵 공고와 하루의 결손을 메우되, 같은 창의
재수집이 `raw_observation` 에 누적되는 양을 2 배로 묶는다(`notice` 에는 멱등이고, 관측 키에 관측 시각이
들어가 재수집마다 새 행이 선다. `collection_run` 도 슬롯마다 한 행씩 는다).

**낡음 판정의 문턱은 이 창이 아니라 timer 의 주기에서 온다(M17/17C).** 서버가 「수집이 지연됐다」고
말하는 문턱은 **저장소의 정책 데이터**(일일 갈래의 허용 지연 일수)이고 **환경 변수가 아니다**. 그 값은
§14.3 의 `bidvector-collection.timer` 가 **매 달력일**(`OnCalendar=*-*-* …`) 돈다는 처방에서 유도한다 —
매일 도는 수집이 건강하면 덮인 조회일은 오늘이거나(그 날 첫 run 전이면) 어제이고, **그제까지만 덮였다면
한 주기를 통째로 놓친 것**이다.

**창을 넓히는 것은 문턱을 넓히는 것이 아니다.** `--days-back` 은 한 run 이 **다시 덮는 폭**이고, 창을
3 으로 넓혀도 건강한 run 은 오늘을 덮으므로 지연은 0 이다(화면은 「최신」이다). 그래서 창만 바꾸는
변경은 이 문턱을 건드리지 않는다. 반대로 **주기를 바꾸면**(이 timer 의 `OnCalendar` 를 드물게 하거나
갈래를 늘리면) 문턱도 함께 가야 한다. 개찰 결과 갈래는 **성숙 지연 캠페인**(§15 `--maturity-lag 28`)이라
걷는 조회일이 구조적으로 과거이고, 그래서 **날짜 지연으로 재지 않는다** — 그 갈래가 돌았는지는 날짜 축이
아니라 unit 실행 축(M17/17K)의 몫이다.

이 유도를 **`CollectionFreshnessPrescriptionTest`(`:app:test`)가 이 문서 원문과 맞댄다**: 정책의 개정 항목
전수를 처방(이 절의 `ExecStart`·§14.3 의 `OnCalendar`·§15 의 `--maturity-lag`)에서 유도한 규칙 표와 견주고,
`--categories` ↔ 지원 업무 대분류도 같은 자리에서 본다. 그래서 처방 줄의 인자를 지우거나 옮기면 그 게이트가
붉다 — 주기·처방을 바꾸는 변경은 **코드 쪽 정책 데이터와 같은 PR** 로 간다.

### 14.3 unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-collection.service
[Unit]
Description=bidvector 공고 목록 수집 (일회 러너)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# **창·상한·업종에는 기본값이 없다**(러너의 여섯 값이 미설정이면 기동 실패다 — m6-6e §1.5). 아래 수의
# 근거는 §14.4 의 「상한을 어디서 가져왔는가」다. **첫 활성화에서는 ③ 이 더 작은 값으로 한 번 돈다.**
ExecStart=<저장소>/tools/prod-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --days-back 1 --categories construction,service --calls-per-day 1000 --calls-total 31000
# 상한을 반드시 둔다(§9.2 와 같은 이유) — 러너는 도는 내내 프로젝트·상태 잠금을 쥔다. **값의 근거**:
# 처방 창의 슬롯은 넷(날짜 둘 × 업종 둘)이고 쪽은 100 행이므로 기대 호출은 열 단위다. 최소 호출 간격이
# 1 초, 요청 시한이 10 초이니 **스물넷 호출이면 최악 약 4 분**이다. 15m 는 그 위에 한 자릿수 여유를 두고,
# 동시에 **훑기(07:30)까지의 20 분 안**에 끝나 그 주기의 사슬을 굶기지 않는다. 상한에 걸려 죽은 run 은
# 다음 run 이 같은 디렉터리에서 이어 돈다(멱등).
TimeoutStartSec=15m
TimeoutStopSec=1m
# 조건 넷의 사유는 §9.2 의 같은 줄에 있다(성공·`exit 3`·`exit 4` 에서는 아무것도 하지 않는다).
# **프로젝트 이름이 다르면 이 줄도 함께 바꾼다**(기본값은 운영 compose 의 `name:` 이다).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-collection >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-collection.timer
[Unit]
Description=bidvector 공고 목록 수집 — 하루 두 번

[Timer]
OnCalendar=*-*-* 07:10 Asia/Seoul
OnCalendar=*-*-* 13:10 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**왜 07:10·13:10 인가.** 사슬의 머리이고 훑기(07:30)보다 앞이어야 그 주기의 평가 커밋(07:35)이 **그 run 이
들인 공고**를 후보로 본다. 간격 20 분은 `TimeoutStartSec` 상한과 같은 자릿수가 아니라 **한 자릿수 위**다 —
수집이 매달려 상한까지 가면 그 주기의 훑기·평가·relay 는 잠금에서 `exit 4` 로 미루고 다음 주기에 돈다
(잃는 것은 없다 — §13.4 의 「다섯 분 간격의 뜻」과 같은 교환).

```ini
# /etc/systemd/system/bidvector-collection.service.d/10-defer.conf
[Service]
# **미룸은 실패가 아니다**(§9.4 의 `4`). 반입·되돌림·훑기·평가 커밋·relay 가 돌고 있으면 이 run 은 잠금을
# 잡지 못하고 다음 주기로 미룬다 — 같은 창의 재수집이 `notice` 에 멱등이라 그래도 된다. 경보를 끄더라도
# **이 파일은 남긴다.**
#
# **`5` 는 빼지 않는다 — relay 의 `5` 와 다른 판단이다.** 이 래퍼의 `5` 는 러너의
# `ALREADY_RUNNING`(실행 상태 디렉터리를 남이 쥐었다)인데, 래퍼의 잠금 둘을 지난 뒤에 그 코드가 서는
# 경로는 **래퍼를 거치지 않은 실행**(손으로 띄운 `java -jar`·컨테이너)뿐이다 — 래퍼를 거친 손 실행은
# 프로젝트 잠금에서 `4` 로 먼저 미룬다. 즉 설계된 정상이 아니라 사람이 알아야 하는 어긋남이다.
SuccessExitStatus=4
```

```ini
# /etc/systemd/system/bidvector-collection.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**깔린 unit 둘에 줄 하나씩 더한다**(§9.2 · §13.3 의 `[Unit]` 블록 — 그 문면이 정본이다). 타이머 넷이
`Persistent=true` 라 창을 놓친 뒤 부팅하면 systemd 가 밀린 run 들을 거의 동시에 띄우고, 잠금 둘은
**직렬화는 하지만 순서를 정하지 않는다.**

```bash
U=/etc/systemd/system
for u in bidvector-notification-sweep bidvector-evaluation-commit; do
  sudo grep -qx 'After=bidvector-collection.service' "$U/$u.service" \
    || sudo sed -i '/^Description=/a After=bidvector-collection.service' "$U/$u.service"
done
sudo systemctl daemon-reload
systemctl show -p After bidvector-evaluation-commit.service | tr ' ' '\n' | command grep -c bidvector-collection.service  # 1
```

relay 에는 더하지 않는다 — systemd 의 순서는 그래프이고 relay → 평가 커밋 → 수집 경로가 이미 서 있다
(간선을 겹쳐 걸면 사슬이 늘 때마다 모든 unit 을 고쳐야 한다).

### 14.4 종료 코드 — 래퍼의 것과 러너의 것

러너의 코드가 **다섯**이라 래퍼의 둘과 겹쳤고, 래퍼가 두 개를 옮겼다(relay 와 같은 축). 러너
`3`(`ALREADY_RUNNING` — 기다리면 풀린다)과 래퍼 `3`(전제 실패 — 고쳐야 한다), 러너 `4`(`UNLOCKABLE` —
기다려도 안 풀린다)와 래퍼 `4`(미룸 — 기다리면 풀린다)는 **뜻이 정확히 반대**다. 경보는 종료 코드로만
갈라지므로 그 겹침은 경보를 거꾸로 울린다.

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | `COMPLETE` — 전 슬롯이 끝까지 읽혔다 | — |
| `1` | `FAILED` — 러너 예외 · **기동 거부**(서비스 키 결손 · 범위 상한·미래 · 미지 업종 · 실행 상태 형식) | 운다 |
| `2` | `INCOMPLETE` — 일 상한·쿼터·절단으로 그날 공고가 덜 들어왔다. **다음 run 이 이어 돈다**(멱등) | **운다** — 사람이 알아야 한다 |
| `3` | **래퍼의 전제 실패** — §9.4 의 목록 + 창·상한 인자 + 서비스 키 env 축 + 실행 상태 root 축 | 운다 |
| `4` | **래퍼의 미룸**(잠금 경합 — 설계된 정상) | 울지 않는다(`10-defer.conf`) |
| `5` | 러너 `ALREADY_RUNNING`(옛 `3`) — 래퍼를 거치지 않은 실행이 실행 상태 디렉터리를 쥐었다. 호출 0 | **운다** |
| `6` | 러너 `UNLOCKABLE`(옛 `4`) — 자물쇠를 걸 수 없다. 호출 0. 기다려도 안 풀린다 | 운다 |
| `7` | **모르는 코드**(러너의 다섯 밖 · `docker run` 자신의 실패 125·126·127 · **일회 컨테이너가** 신호로 죽어 돌아온 128+n) | 운다 |

그 옮김은 **래퍼 줄로 남는다**(「래퍼의 전제 실패 3 과 겹치지 않게 5 로 낸다」) — journal 에서 원래
이름을 그대로 읽을 수 있다. **러너에 값을 더하면 래퍼의 `case` 와 이 표를 함께 고친다** —
`tools/prod-guards-check.sh` 의 등식 단언(`CollectionExitCode` 의 값 집합 == 래퍼 `case` 가 이름으로
받는 집합 · 래퍼가 번역해 내는 값 ∩ 러너 값 = ∅)이 그것을 강제한다. 러너의 새 값에 `5`·`6`·`7` 을
쓰지 않는다.

**상한을 어디서 가져왔는가.** 포털 한도는 **키 × operation × 일 1,000 건**이다(m6-6g §5 실측). 이 갈래가
부르는 operation 은 업종마다 하나씩(공고 목록 공사·용역)이고 각자 1,000/일을 쓴다. `--calls-per-day` 는
**두 operation 에 걸친 한 예산**이라 그 값이 1,000 이면 최악에도 어느 한 operation 의 포털 한도를 넘지
않는다 — 그래서 `1000` 이다. `--calls-total` 은 그 디렉터리 생애의 누적이고 디렉터리가 달마다 갈리므로
**월 상한**이다: `1,000/일 × 31일 = 31000`. **둘 다 지어낸 수가 아니라 포털 한도에서 내려온 수**이고,
처방 창의 기대 호출(열 단위)보다 두 자릿수 크다 — 상한은 폭주 방지 문턱이지 목표가 아니다.

### 14.5 활성화 — 단계와 그 자리 (운영자)

**순서를 지킨다.** 타이머를 먼저 켜면 ③·④ 의 확인 중에 주기 run 이 끼어들고, 그때 평가가 상한 초과로
붉어지면 경보가 **고치는 중에** 온다.

**① 선행(§14.1)과 unit 네 파일을 깐다 — 타이머는 아직 켜지 않는다.**

```bash
# §14.3 의 네 파일(unit 하나 · timer 하나 · drop-in 둘)을 만들고 §14.3 끝의 `After=` 토막을 돌린다.
# <저장소> 를 그 host 의 값으로 바꾼다.
sudo systemctl daemon-reload
systemctl cat bidvector-collection.service                       # 눈으로 한 번
systemctl show -p SuccessExitStatus bidvector-collection.service # 4 가 보여야 한다
systemctl show -p OnFailure bidvector-collection.service         # 비어 있지 않아야 한다
```

**② 평가 커밋 타이머를 잠시 멈춘다.** 수집 뒤 첫 평가가 **후보 상한 초과로 붉어져** 경보가 가는 것을
막는다. 멈춤과 되켬은 **한 쌍**이고 되켬은 ⑦ 이다.

```bash
sudo systemctl disable --now bidvector-evaluation-commit.timer
systemctl list-timers bidvector-evaluation-commit.timer   # 비어 있어야 한다
```

**③ 하루 창 · 작은 상한으로 손 실행 한 번.** 첫 실 호출이다. 작은 값으로 묶는 이유는 6G §7 2항과 같다 —
응답이 기대와 다르면 노출을 한 번으로 끊는다.

**출력을 파일로 남긴다 — 단 `0600` 으로 먼저 만든다**(M15/15V D-15V-5). ④ ⓕ 가 그 파일에서 호출 수를
센다(이 run 은 **손 실행**이라 journal 에 남지 않는다 — 이 unit 은 ⑦ 까지 한 번도 돌지 않는다). 그 파일은
래퍼의 stderr 와 **러너의 출력 전부**를 담고 `/var/tmp` 는 재부팅에도 남으므로, 평소 umask(0022)가 만드는
`0644` 로 두지 않는다. `tee` 는 **있는 파일의 mode 를 바꾸지 않으므로** 먼저 만드는 한 줄이 그 자리를
정한다. ④ 를 끝낸 뒤 **지운다**(아래 ④ 끝).

`install` 이 실패하면 **거기서 멈춘다**(`&&` 로 잇는다). 그 이름이 다른 비특권 계정에게 **선점**돼 있으면
(`/var/tmp` 는 sticky·world-writable 이다) `install` 이 rc 1 로 끝나는데, 앞 판은 그것을 보지 않고 `tee` 로
갔다 — 그러면 ④ ⓕ 가 빈 파일에서 멈추고 운영자는 그 사유를 로그에서 찾는다. 선점된 자리는 **지우지 말고**
다른 이름으로 돌린 뒤 그 파일이 왜 있는지 본다.

```bash
cd <저장소>
install -m 600 /dev/null /var/tmp/bidvector-collection-step3.log && \
./tools/prod-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --days-back 1 --categories construction,service --calls-per-day 50 --calls-total 50 2>&1 | tee /var/tmp/bidvector-collection-step3.log
echo "exit=${PIPESTATUS[0]}"   # 0 이면 전 슬롯이 끝까지 읽혔다. 2 면 상한·쿼터·절단이다(④ 의 수를 보고 상한을 올린다)
stat -c '%U %a' /var/tmp/bidvector-collection-step3.log   # <운영자> 600 — tee 가 mode 를 바꾸지 않는다
```

`$?` 가 아니라 `${PIPESTATUS[0]}` 를 읽는다 — `tee` 를 물렸으므로 `$?` 는 `tee` 의 것이다(래퍼의 종료
코드가 이 절차의 판정값이다). **`1` 이면 두 가지다**: 위 `install` 이 실패해 래퍼가 **아예 돌지 않았거나**
(그 자리가 이미 다른 소유자에게 잡혀 있다 — `install` 의 stderr 가 바로 위에 뜬다), 러너가 §14.9 표의
「예외」로 끝났거나다. 둘은 **같은 코드로 보고되므로** 그 줄 위의 stderr 를 먼저 본다.

마침 줄은 `collection finished slots=… truncatedSlots=… halted=… exit=…` 이고, 슬롯마다
`collection slot date=… source=… received=… normalized=… duplicate=… dropped=… … pages=… truncated=…`
한 줄이 선다. **서비스 키는 어느 줄에도 없다**(줄의 입력 타입이 계수와 열거값만 나른다).

**④ 읽기 전용 질의로 재는 것.** ⑤ 의 입력이다. 아래는 **읽기만** 한다.

```bash
# 프로젝트 이름·DB 사용자·DB 이름을 **전부 해석된 compose 에서 읽는다** — 리터럴로 적으면 `prod.env` 가
# 바뀌는 날 이 블록이 거짓이 된다(바로 윗줄만 읽고 아래는 박아 두는 꼴을 만들지 않는다).
CFG="$(docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml -f docker/compose.prod.yaml --env-file /etc/bidvector-v2/prod.env config --format json)"
P="$(printf '%s' "$CFG" | jq -r .name)"
PGUSER_="$(printf '%s' "$CFG" | jq -r '.services.postgres.environment.POSTGRES_USER')"
PGDB_="$(printf '%s' "$CFG" | jq -r '.services.postgres.environment.POSTGRES_DB')"
# **가드가 질의를 실제로 막는다**(M15/15V D-15V-6). 붙여넣는 셸에는 `set -e` 가 없어서, 앞 판의
# `… || { echo …; false; }` 는 `$?` 만 세우고 **다음 줄의 `docker exec` 가 그대로 돌았다**. 질의를
# `if … then … fi` 안에 둔다. 세 값 모두 **비어 있지 않고 `null` 이 아닌지**를 같은 꼴로 본다.
if [ -n "$P" ] && [ "$P" != null ] \
   && [ -n "$PGUSER_" ] && [ "$PGUSER_" != null ] \
   && [ -n "$PGDB_" ] && [ "$PGDB_" != null ]; then
docker exec -i "${P}-postgres-1" psql -U "$PGUSER_" -d "$PGDB_" -At <<'SQL'
-- ⓐ 들어온 공고
SELECT 'notice', count(*) FROM notice;
-- ⓑ **마감 전 후보 수** — 평가 질의와 같은 조건이다(상태 어휘는 코드의 `isBiddable` 에서 왔다:
--    `Open`·`Renoticed` 둘이고 구간은 반개구간이다). 평가 러너는 주입된 시계를 쓰고 이 질의는 DB 의
--    `now()` 를 쓰므로 그 둘은 **몇 초 다르다** — 상한을 정하는 데는 그 차가 뜻이 없다.
SELECT 'candidates', count(*) FROM notice WHERE status IN ('Open','Renoticed') AND deadline_at > now();
-- ⓒ 관측 행의 증가(재수집마다 는다 — 보존 러너는 이 표를 **파기하지 않고** PII 만 지운다)
SELECT 'raw_observation', count(*) FROM raw_observation;
-- ⓓ 수집 회계 행(보존 러너의 파기 대상이 아니다 — 수집 장부로 등재돼 있다)
SELECT 'collection_run', count(*) FROM collection_run;
-- ⓔ **구멍 재기(사람이 읽는 참고다 — 경보의 정의가 아니다)** — 최근 30일 가운데 수집 회계가 덮은
--    날짜 수. 30 보다 작으면 그만큼이 구멍이다(host 가 이틀 넘게 꺼져 있으면 `Persistent=true` 가
--    run 하나를 따라잡을 뿐 창을 넓히지 않는다).
--    **이 수는 많게 센다**(M17/17K 가 세 정의를 대조해 적었다): 갈래를 접고 `truncated` 를 보지
--    않으므로 **잘린 run 의 날짜도 덮인 것으로** 세고, 한 갈래만 받은 날도 1 로 센다. 경보가 쓰는
--    정본 정의는 **17C 의 읽기 커널**(갈래마다 `truncated = false` 인 행)이고 그 수를 내는 자리는
--    §9.6 의 감시다 — 둘이 다르면 **§9.6 쪽이 맞다.**
SELECT 'covered_days', count(DISTINCT reference_date) FROM collection_run
  WHERE reference_date > current_date - 30;
SQL
else
  echo "compose 에서 프로젝트·DB 이름을 읽지 못했다 — 질의하지 않았다" >&2
fi
# ⓕ 호출 수 — 슬롯 줄의 `pages=` 합이 이 갈래의 목록 호출 수다(쪽마다 한 호출).
# **③ 의 run 은 손 실행이라 journal 에 없다**(이 unit 은 ⑦ 까지 한 번도 돌지 않는다) — 그래서 ③ 이
# 남긴 **파일**에서 센다. 아래 `_pages` 는 입력이 비면 **조용히 0 이 아니라 멈춘다**: `paste -sd+ | bc`
# 는 빈 입력에서 아무것도 내지 않고 exit 0 이라, 그대로 두면 측정 표의 이 칸이 말없이 빈다.
_pages() {  # <로그 파일…>
  local n s
  n="$(sed -n 's/.* pages=\([0-9]\{1,\}\) .*/\1/p' "$@" | grep -c '' || true)"
  [ "$n" -gt 0 ] || { echo "ⓕ: 슬롯 줄을 한 줄도 찾지 못했다($*) — 측정 실패다(0 이 아니다). 그 run 의 출력을 본다" >&2; return 1; }
  s="$(sed -n 's/.* pages=\([0-9]\{1,\}\) .*/\1/p' "$@" | paste -sd+ | bc)"
  printf '슬롯 %s 개 · 호출 %s 회\n' "$n" "$s"
}
_pages /var/tmp/bidvector-collection-step3.log
# ⑦ 뒤부터는 같은 계수를 journal 에서 센다(그때는 unit 이 돈다).
# journalctl -u bidvector-collection --since -1d > /var/tmp/bv-col.log && _pages /var/tmp/bv-col.log
```

| 무엇 | 어디서 | 첫 run (___) | 왜 |
|---|---|---|---|
| `notice` 행 수 | ⓐ | | 사슬의 머리가 실제로 물을 넣었는가 |
| **마감 전 후보 수** | ⓑ | | **⑤ 의 입력.** M17/17B 뒤 상한이 무는 것은 이 수가 아니라 **사전 거르기를 지난 수**다(평가 마침 줄의 `candidates=`, 모집단은 같은 줄의 `scanned=`). 그 수가 `BIDVECTOR_EVALUATION_CANDIDATECAP` 을 넘으면 평가 run 이 **실패**로 끝난다 |
| 호출 수 | ⓕ | | 포털 한도(operation 별 1,000/일)와 `--calls-per-day` 를 그 수로 다시 본다 |
| `raw_observation` 증가 | ⓒ (두 run 의 차) | | 재수집 누적의 **실측 기울기**. 디스크 증가를 이 수로 본다 |
| `collection_run` 증가 | ⓓ (두 run 의 차) | | 슬롯 수 × run 수. 역시 파기되지 않는다 |
| 덮은 날짜 수 / 30 | ⓔ | | 구멍이 있는가(§14.7 로 메운다) |
| run 하나의 벽시계 시간 | `journalctl` 의 run 시작·끝 | | `TimeoutStartSec` 15m 와 간격 20 분이 맞는가 |

**수를 적기 전에는 ⑤ 로 가지 않는다** — 이 문서는 그 수를 박지 않는다(박으면 재는 날 거짓이 된다).

**표를 적은 뒤 ③ 의 로그를 지운다**(D-15V-5). 지우기 **전까지는** ⓕ 를 몇 번이든 다시 셀 수 있으므로,
표의 칸이 다 차고 ⑤ 로 넘어갈 때 지운다.

```bash
shred -u /var/tmp/bidvector-collection-step3.log 2>/dev/null || rm -f /var/tmp/bidvector-collection-step3.log
```

**④-b 운영 DB 의 서버 인코딩을 한 번 확인한다**(M17/17B · 읽기 전용 · 한 줄).

```bash
bash tools/census/run-readonly.sh tools/census/server-encoding.sql   # UTF8 이어야 한다
```

이 통로는 **조사 전용 읽기 역할**로 접속한다 — 아직 세우지 않았으면 `4` 로 서고 그 문면이 §20.1 을
가리킨다(소유자 접속으로 물러서지 않는다).

후보 질의의 업무구분 코드 칸 가드는 `octet_length <> length` 로 비-ASCII 를 가려내고, 그 등식은
**UTF-8 에서만** 그 뜻이다. 단일바이트 인코딩(`SQL_ASCII`·`LATIN1`)이면 가드가 **한 번도 발화하지
않아** 그 칸에서 「도메인 통과 ⟹ 질의 통과」가 깨진다. test DB 는 UTF8 이고 그것을 등식 test 가
단언하지만, **운영 DB 는 이 걸음에서만 확인한다**(17B 는 운영 DB 를 만지지 않았다). UTF8 이 아니면
상한을 올리는 쪽이 아니라 그 사실을 보고한다.

**⑤ 그 수로 후보 상한을 정해 `prod.env` 를 고친다**(운영자 결정 — 이 문서가 값을 정하지 않는다).

```bash
sudo -e /etc/bidvector-v2/prod.env   # BIDVECTOR_EVALUATION_CANDIDATECAP — ④ ⓑ 보다 넉넉히
./tools/prod-health.sh --env-file /etc/bidvector-v2/prod.env --public
```

`prod.env` 는 compose 의 보간에 쓰이므로 **다음 일회 run 부터** 새 값이 간다(떠 있는 서비스를 내리지
않는다 — 상주 app 에 그 값을 반영하려면 반입 절차를 쓴다). 후보가 상한을 넘는 날은 **상한을 올려도
공고가 그 위로 쌓이면 다시 붉어진다** — 근본 처방(후보 질의를 좁히기)은 **M17/17B 가 닫았다**
(`OPEN-M15-CANDIDATE-QUERY-SCOPE`). 그 뒤 상한은 **좁힌 집합**에 걸리므로(§14.9) 같은 공고 수에서
붉어지는 문턱이 올라간다. 예산을 둔 계정의 평가 run 만 그대로 모집단에 걸린다.

**⑥ 평가 커밋을 손으로 한 번 돌려 소요와 마침 줄의 계수를 적는다**(§13.4 의 측정 표 ⓑⓒ 와 같은 칸).

```bash
cd <저장소>
./tools/prod-evaluation-commit.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --current-active-bids <현재 진행 투찰 수>
echo "exit=$?"   # 0 완료 · 2 면 §13.4·m6-6e §3.4 로 사유를 읽는다(후보 상한 초과가 이 자리다) · 1 은 계정 전수를 못 읽은 경우
```

**⑦ 그때 타이머를 켠다 — 수집과 평가 커밋을 함께.** ② 의 멈춤을 되켜는 자리다.

```bash
sudo systemctl enable --now bidvector-collection.timer
sudo systemctl enable --now bidvector-evaluation-commit.timer
systemctl list-timers bidvector-collection.timer bidvector-evaluation-commit.timer  # NEXT 가 비어 있지 않아야 한다
journalctl -u bidvector-collection -n 40
```

**주기 확인은 §9.4·§13.4 와 같은 모양이다** — 경보는 **실패한 run** 을 알리고, 아래 계수는 **아예 돌지
않은 타이머**를 잡는다(발화하지 않는 것은 실패하지 않는다). 미룸은 **래퍼의 문면**으로 센다(unit 종료
상태는 `SuccessExitStatus` 가 가린다).

```bash
journalctl -u bidvector-collection --since -2d | command grep -c 'collection finished'
journalctl -u bidvector-collection --since -2d | command grep -c '돌고 있다'   # exit 4 — 잠금 경합
systemctl list-timers bidvector-collection.timer
```

### 14.6 달이 바뀔 때

달 디렉터리는 래퍼가 **run 시작 때 한 번** 정하고(창 계산과 같은 KST 「오늘」) 없으면 만든다 — 운영자가
매달 할 일은 없다. **일 상한이 달 경계에서 0 으로 되돌지 않는다**(M17/17I 수정 라운드 3 — 앞 문면은
「새 디렉터리로 넘어가 그날의 소비가 0 에서 다시 선다」였고 그것이 하루 상한을 넘기는 길이었다): 호출
원장은 seed 된 **그 날**의 것이고 날이 바뀌면 run 이 멈춘다(`INCOMPLETE`). 그래서 달이 바뀌는 날
자정을 넘겨 도는 run 은 **일찍 끝나고** 다음 타이머 run 이 새 디렉터리에서 이어 받는다 — 운영자가
할 일은 여기서도 없다. 옛 달의 디렉터리는 **지우지 않는다**: 그 안의 원장이 그 달의 호출 이력이고,
지우면 그 달의 상한 회계가 사라진다. 디스크가 문제가 되면 **옛 달만** 다른 자리로 옮긴다.

### 14.7 메우기 — 구멍이 남았을 때

`Persistent=true` 는 놓친 창의 run **하나**를 따라잡을 뿐 **창을 넓히지 않는다**. 처방 창이 `--days-back 1`
이므로 host 가 **이틀 넘게** 꺼져 있으면 그 사이 날짜가 구멍으로 남는다. 재는 자리는 §14.5 ④ ⓔ 이고,
메우는 것은 **손 실행**이다(타이머를 고치지 않는다).

```bash
cd <저장소>
# 창은 **31일 이하**여야 한다(넘으면 러너가 기동 거부 — `SPAN_TOO_LONG`). 넓으면 31일씩 나눠 **차례로**
# 돌린다(멱등, 같은 실행 상태 디렉터리 — 이 갈래는 표본을 고정하지 않는다).
./tools/prod-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --from <YYYY-MM-DD> --to <YYYY-MM-DD> --categories construction,service --calls-per-day 1000 --calls-total 31000
```

`--from/--to` 갈래의 달 디렉터리는 **`to` 의 달**이다 — 메우기를 그 달의 회계에 붙인다. 지난 달을 메우면
그 달의 누적이 다시 움직이므로, 두 달에 걸친 구멍은 **달마다 나눠** 돌린다.

### 14.7b 이미 든 취소 차수를 닫는다 — 한 번의 재수집 (M18/18C D-11′)

18C 뒤의 수집은 공고 종류가 취소인 원문을 보면 공고를 **취소 상태로** 들인다(삽입 경로는 그 자리에서,
갱신 경로는 다음 걷기에서). 그런데 **18C 반입 전에 이미 들어온** 취소 차수는 상태가 「열림」이라 제안
목록에 남는다. 그 행을 **저장된 원문으로는 고칠 수 없다**: 그 행의 관측 키가 이미 그 취소 관측의 키이고,
같은 관측으로 상태를 바꾸는 쓰기는 상태 가드(V2)가 **설계대로** 거부한다(가드를 비켜 가는 경로를 두지
않는다 — 그 거부를 `NoticeKindTransitionTest` 가 잰다).

닫는 길은 **새 관측**이다. 관측 키의 재료에 관측 시각이 들어 있어, 같은 공고를 다시 걷으면 새 키가 서고
갱신 경로가 전이를 돈다. 그래서 **그 공고가 등록된 날들을 한 번 다시 수집한다**(창이 묻는 축은 게시일이 아니라 등록일시다 — 아래 「창을 어디로 잡는가」) — §14.7 과 **같은 명령**이고 창만
다르다(새 스크립트·새 플래그가 없다). **그 명령 줄을 여기 옮겨 적지 않는다** — 운영 경로·자격 파일을
입에 담은 코드 블록 줄은 가드가 줄 집합 등식으로 받고, 같은 줄이 두 절에 서면 그 등식이 선다.

**걸음은 셋이고 가운데 하나는 블록 밖이다.** 아래 블록은 **앞뒤로 재는 블록**이다(①·③) — 통째로 붙여
돌려도 되고, 그 자체로는 아무것도 바꾸지 않는다. **그 사이에 §14.7 의 수집 명령을 이 창으로 한 번
돌린다**(②): 그 절의 블록을 그대로 쓰고 `--from <YYYY-MM-DD> --to <YYYY-MM-DD>` 두 인자만 이 구간으로
바꾼다(창은 31일 이하 · 넓으면 나눠 차례로 · 멱등 · 같은 실행 상태 디렉터리). 블록 안에 그 줄을 두지
않는 사유가 위 문단이다.

```bash
cd <저장소>
# ① 지금 수를 잰다 — 조사 질의를 읽기 통로로 돌린다(쓰기 0).
bash tools/census/run-readonly.sh tools/census/effective-round-cancel-census.sql > /tmp/c0-before.txt
grep -E '^(A\.candidates|B\.candidates_after|D\.value\.ntceKindNm\.)' /tmp/c0-before.txt
```

**여기서 ② 를 돈다**(위 문단 — §14.7 의 명령, 창만 이 구간). 끝난 뒤 아래를 돌린다.

```bash
cd <저장소>
# ③ 다시 잰다 — 취소 값의 행 수가 줄고(그 행이 후보에서 빠졌다) 마침 줄의 statusMoved 가 그 수를 말한다.
bash tools/census/run-readonly.sh tools/census/effective-round-cancel-census.sql > /tmp/c0-after.txt
grep -E '^(A\.candidates|B\.candidates_after|D\.value\.ntceKindNm\.)' /tmp/c0-after.txt
```

**창을 어디로 잡는가.** 창이 조달청에 묻는 축은 게시일이 아니라 **등록일시**다(§15 — 공고 목록은 등록일시 축).
C0 의 취소 값 분포(`D.value.ntceKindNm.*`)는 **열린 후보**만 센다 — 그 후보의 마감이 아직 남았다는 뜻이고, 공고가
등록된 날은 그보다 앞이다. 창은 ②를 **마감이 남은 공고가 등록된 구간**으로 잡는다(실무: 지난 한 달). 조달청 문서의
문면대로면 창 밖에 등록된 행에는 이 걸음이 닿지 않는다(그날을 물으면 등록일시가 그날인 공고가 온다는 것을 이 저장소가 직접 잰 적은 없다 — 2026-12-26 의 재수집이 그 문면과 어긋나지 않는 관측 하나를 냈다 · 아래) — 그 행은 **다른 길로 후보에서 빠질 때까지 남는다**(마감이 지나거나 · 같은 번호의 더 높은
차수가 들어오거나 · 뒤의 걷기가 그 취소 관측을 다시 받아 상태가 취소로 움직이거나). 다시 받는 것만으로는 빠지지 않는다 — 사실 칸이
빈 옛 행은 다시 받으면 칸이 찰 뿐 후보에 그대로 남는다(아래 D-9 문단). 마감이 먼 행은 오래 남을 수 있다. 이 걸음은 그 빠짐을 앞당기는
일이고, 돌리지 않아도 목록이 틀리지는 않는다(흐려질 뿐이다).

**한 번 돌았다(2026-12-18).** 창은 2026-11-18 ~ 12-18 이었다(달마다 나눠 두 번). 그 뒤에 남은 행을 읽기 전용으로 쟀다 — 2026-12-26 에
남아 있던 행의 등록일은 전부 그 창보다 앞이었고(그날 남은 행의 말이다 — 12-18 에 남았던 행 전부를 잰 것이 아니다), 마감이
여러 해 뒤인 행이 있었다(마감은 12-18 · 12-25 의 읽기가 낸 값이다). 수와 날은 `milestone-18.md` 의 「반입과
재수집(2026-12-18)」 · 「재수집이 남긴 것」 · 「남은 행의 등록일」이 적는다. 남은 행이 든 날은 조사 질의
`recollection-residue-origin-census.sql` 의 날별 줄이 낸다(읽기 통로 · 쓰기 0).

**그 날들을 다시 물었다(2026-12-26).** 남은 행이 든 등록일 일곱 날(2026-10-02 ~ 11-12)을 **하루씩 일곱 번** 돌렸다 — 일곱 번 다
종료 0 · 절단 0 · 조달청 호출 97 회이고, 받은 9,131 행은 전부 이미 있던 행의 갱신이었다(`inserted` 0). 뒤 읽기(같은 조사 질의 ·
읽기 통로)에서 남은 행은 두 모집단(열린 후보의 취소공고 · 유효 차수의 열린 후보 가운데 사실이 관측되지 않은 옛 행) 모두 0 이다 — 취소공고 쪽은 마스킹 전 원문이 읽히는 후보에서 센 수다(그 거르기가 버리는 후보는 다음 날 쟀다 — 아래 「그 뒤」). 「그날을 물으면 등록일시가 그날인 공고가 온다」는 위 문면과 어긋나지 않는 관측이다
— 받은 행의 등록일을 직접 잰 것은 아니다. `to` 의 달이 지난 달이면 그 달의 실행 상태 디렉터리에 회계가 붙는다(§14.7 의 끝 문단) —
없던 달의 디렉터리는 §14.6 대로 래퍼가 만든다(손으로 만들지 않는다 · §14.1). 수는 `milestone-18.md` 의 「일곱 날의 재수집」이 적는다.

**그 뒤(2026-12-27).** 형제 질의 `recollection-residue-census.sql` 로 취소공고의 거르기가 버리는 후보 두 부류를 쟀다 — 가장 늦은 원문이 판독되지 않은
후보 0 · 미마스킹 원문이 없는 후보 0 이고, 그 읽기에서도 위 두 모집단이 모두 0 이다. `OPEN-18C-STORED-CANCELLED-ROUNDS` 는 그날 닫혔다(`milestone-18.md` 의
「사각을 잰 읽기」). `OPEN-18D-STALE-ROWS-WITHOUT-FACTS` 는 열려 있다 — 남은 몫은 열린 후보 밖의 행이고(마감이 지난 건 · 마감이 없는 행 · 입찰함의 옛 건)
그 몫은 재지 않았다.

**M18/18D 뒤에는 이 한 번이 공고 사실 다섯도 채운다**(D-9) — 현장 지역 · 낙찰 방식 · 현장설명 일시·장소 ·
원문 주소. 그 행의 관측 표지가 참으로 서고, 그때까지 비어 있던 칸이 「아직 모른다」에서 「원문에 없었다」로
읽힌다. **새 명령도 새 절도 없다** — 위 ②가 그 일을 함께 한다. 마침 줄의 `noticeDetailUrlsCarried` 가 그
수를 말하고 `rejectedFactValues` 는 0 이어야 한다.

**반입 창** — 그 마이그레이션(V34)은 열 여섯을 더하고 그 가운데 넷에 CHECK 를 건다. 열 추가 자체는 표를
다시 쓰지 않지만 CHECK 추가는 기존 행을 **훑어 검증**하고 그동안 표의 쓰기·읽기가 같은 큐에 선다. 그
시간은 행 수에 비례한다 — 공고 표는 18C 의 조사(2026-12-08)에서 **77,602 행**이었다. 그 자릿수에서는
한 번의 반입 창 안에 든다. 표가 자릿수로 커지면 검증을 별 문장으로 떼는 길을 다시 본다.

**한도.** 이 걸음은 조달청 실호출이다(§8 의 한도 셈을 함께 본다). 타이머를 고치지 않고 **한 번** 돈다.

### 14.8 끄는 법

```bash
sudo systemctl disable --now bidvector-collection.timer
systemctl list-timers bidvector-collection.timer   # 비어 있어야 한다
```

타이머만 끄면 **이미 들어온 공고는 그대로** 있고 새 공고가 들어오지 않는다(평가 후보가 마감으로 말라
간다). 더 센 차단이 필요하면 `koneps.env` 의 서비스 키를 비운다 — 그러면 수집 러너가 **기동 실패**한다
(호출 0). `notice` 행의 파기는 보존 정책이 정한다(정본은 `m6-6b3-retention.md`).

### 14.9 어긋날 때

| 증상 | 뜻 | 처방 |
|---|---|---|
| 래퍼가 `exit 3`, 「실행 상태 root 가 저장소 안이다」 | `--run-state-root` 가 `<저장소>` 아래다(심링크로도 본다) | §14.1 의 자리를 준다 — 실험 입력은 커밋되지 않는다 |
| 래퍼가 `exit 3`, 「달 디렉터리에 group 읽기·쓰기·탐색이 열려 있지 않다」 | 이미 있는 달 디렉터리의 mode 가 좁다(손으로 만든 자리) | `sudo chmod 2770 <그 경로>`. **컨테이너는 그 group 으로 원장에 쓴다** |
| 래퍼가 `exit 3`, 「… 가 심링크다」 | `notice-list` 나 달 디렉터리가 링크다 — 링크 하나로 붙임의 원천이 저장소 안이나 root 밖으로 간다 | 링크를 걷고 실제 디렉터리를 둔다. 그 두 층은 **래퍼가 만든다**(§14.1) |
| 래퍼가 `exit 3`, 「실행 상태 갈래 디렉터리에 setgid 가 없다」 | `notice-list` 에 set-group-ID 가 없다 — 그 비트가 group 을 달 디렉터리로 잇는다 | **`sudo` 가 필요하다** — `sudo chmod 2700 <root>/notice-list`. 소유자가 그 group 의 비구성원이면 `sudo` 없는 `chmod` 는 커널이 setgid 를 지워 **아무것도 고치지 못한다**(실측). 없으면 **다음 달**의 자리가 래퍼의 group 으로 생겨 컨테이너가 원장에 쓰지 못한다 |
| 래퍼가 `exit 3`, 「실행 상태 갈래 디렉터리에 group 쓰기가 열려 있다」 또는 「other 에 열려 있다」 | 조상에 쓰기가 열렸다 — 그 자리에 쓸 수 있으면 **달 디렉터리를 바꿔칠 수 있고** 호출 상한 회계가 0 에서 다시 선다 | `sudo chmod 2700 <root>/notice-list`. group 쓰기가 필요한 자리는 **달 디렉터리 하나**다(§14.1) |
| 래퍼가 `exit 3`, 「실행 상태 root 에 setgid 가 없다」 | root 에 set-group-ID 가 없다 — 그 비트가 group 을 **아래 두 층으로** 잇는다. 없으면 두 층이 래퍼의 group 으로 생긴다 — **D-15V-2 뒤로는 조상이 `700` 으로 만들어져 「갈래 디렉터리에 setgid 가 없다」가 먼저 서고**(앞 판의 `-m 2700` 은 그 비트를 명시로 세워 술어를 전부 통과시킨 뒤 컨테이너 쓰기에서 러너를 종료 **1** 로 죽였다), gid 등식이 그 둘째 겹이다 | §14.1 의 `sudo install -d -m 2700 -o "$USER" -g <이미지 gid>` 로 다시 만든다. 이미 두 층이 틀린 group 으로 생겼으면 `sudo chgrp -R <그 gid> <root>` 까지 한다 |
| 래퍼가 `exit 3`, 「실행 상태 root 에 group 쓰기가 열려 있다」 또는 「other 쓰기가 열려 있다」 | root 에 쓰기가 열렸다 — 그 자리에 쓸 수 있으면 `notice-list` 를 **바꿔칠 수 있다**(조상에 건 것과 같은 논증이 한 층 위에 선다) | `sudo chmod 2700 <root>`. group 쓰기가 필요한 자리는 **달 디렉터리 하나**다(§14.1) |
| 래퍼가 `exit 3`, 「… 의 group 이 실행 상태 root 의 group 과 다르다」 | 이미 있는 자리의 group 이 틀리다 — setgid 비트는 「**앞으로** 만들 자리」만 묶으므로 그 꼴을 보지 못한다. 컨테이너는 그 group 으로 원장에 쓴다 | `sudo chgrp -R <root 의 gid> <root>` 뒤에 다시. **비트를 다시 세워도 고쳐지지 않는다** — group 은 이미 박혀 있다 |
| 래퍼가 `exit 3`, 「달 디렉터리의 실경로가 실행 상태 root 밖이다」 | 붙임의 원천이 root 밖으로 나갔다 | 그 자리의 링크·마운트를 걷는다 |
| 래퍼가 `exit 3`, 「서비스 키 env 에 … 밖의 키가 있다」 | 그 파일에 허용 집합 밖의 이름이 있다 — 그 파일은 일회 컨테이너의 env 를 **덮는다** | 그 줄을 지운다. `base-url`·`operations.*` 는 compose 축이다(§14.1) |
| 래퍼가 `exit 3`, 「compose 해석기가 … 통째로 버렸다」 | 닫히지 않은 따옴표 · 값 뒤의 `!!` · `KEY=` 모양이 아닌 줄 — `run --env-from-file` 은 그런 파일을 **rc 0 으로 조용히 무시**한다 | 그 줄을 고친다. 이 거절이 없으면 러너가 「서비스 키가 없다」로 끝나 **멀쩡한 키**를 들여다보게 된다 |
| 래퍼가 `exit 3`, 「--days-back 과 --from/--to 를 함께 줄 수 없다」 | 창을 정하는 자리가 둘이다 | 하나만 준다(§14.2) |
| 기동 실패 `1`, 범위가 `SPAN_TOO_LONG` | 창이 31일을 넘었다 | §14.7 처럼 나눠 돌린다. **래퍼는 이 술어를 복제하지 않는다** |
| 기동 실패 `1`, `RUN_STATE_FORMAT_MISSING|MISMATCHED|LEGACY_LINE` | 실행 상태 디렉터리가 **옛 형식**이다 | 고치지 말고 보고한다(m6-6e §1.5 와 같은 처분) |
| 마침 줄 `exit=INCOMPLETE(2)`, `truncated=QuotaExhausted` | 포털 쿼터(`resultCode 22`·HTTP 429)다 — operation 별 1,000/일 | **다음 날** 같은 디렉터리로 다시 돈다(이어 돈다). 타이머가 그것을 한다 |
| 마침 줄 `exit=INCOMPLETE(2)`, 멈춤 줄에 `cause=` 예산 | 일 상한에 닿았다 **또는 run 이 KST 자정을 넘었다**(둘 다 같은 사유로 온다 — 다음 행동이 같다) | **KST 자정** 뒤 재실행(타이머). 상한이 작으면 §14.5 ④ ⓕ 의 수로 올린다 |
| 평가 커밋이 `2`, 후보 상한 초과 | 수집이 켜진 뒤의 상시 위험이다 | **코드는 `2`(INCOMPLETE)다** — 상한 초과는 그 계정의 **실패**로 세어지고 `exitCodeOf` 가 `failedAccounts > 0` 에서 `2` 를 낸다(래퍼 머리말이 적은 「2 요청 실패·계정 실패」가 이 자리다. 17G 리허설 실측도 `2` 였고, 이 표가 적어 두었던 `1` 은 틀린 문면이었다). M17/17B 뒤 상한은 **좁힌 집합**에 걸리므로 먼저 마침 줄의 `scanned=` 와 `candidates=` 를 비교한다 — 둘이 가까우면 그 계정의 감시 조건이 좁히지 못하는 꼴이고(제외 축·예산 축만 걸린 전략), 그때는 상한을 올리는 것이 아니라 조건을 본다 |
| `exit 5` | 래퍼를 거치지 않은 실행이 실행 상태 디렉터리를 쥐었다. 호출 0 | 그 프로세스를 찾는다(`pgrep -af 'java -jar .*app.jar'` · `docker ps -a`). 래퍼를 거친 손 실행이면 `4` 로 미뤘을 것이다 |
| `exit 6` | 자물쇠를 **걸 수 없다** — 잠금 미지원 파일 시스템이거나 자물쇠 파일을 못 엶 | 기다려도 풀리지 않는다. §14.1 의 경로·권한을 고친다 |
| `exit 7` | 러너의 다섯 밖 · `docker run` 자신의 실패 · 일회 컨테이너가 신호로 죽어 돌아온 128+n | journal 의 그 줄이 **원래 값**을 담는다. 러너에 값이 생겼으면 §14.4 의 표와 래퍼 `case` 를 함께 고친다 |

**로그에 서비스 키 원문이 남지 않는다 — 단, 전제가 하나 있다.** 러너의 줄은 계수와 열거값만 나르고
`ServiceKey` 의 `toString` 은 원문을 내지 않는다. **그러나 JDK HttpClient 자신의 내부 로그 속성을 켜면
요청 URL 이 stderr 로 나가고 이 갈래의 URL 은 질의 문자열에 서비스 키를 싣는다** — 그래서 운영에서 그 두
속성은 **금지**이고 래퍼가 `exit 3` 으로 먼저 끊는다(§13.3 과 같은 금지·같은 술어).

## 15. 운영 개찰 수집·승격 — unit · timer · 활성화 (M16/16A)

§14 가 공고 목록 갈래를 주기 운영으로 올렸고, 개찰 갈래는 그 밖에 있었다 — 운영 DB 의 개찰 행은 16A0 이
옮긴 6G 표본(24,000)에서 멈춰 있다. 이 절이 **개찰 수집과 승격**을 매일 도는 unit 으로 만든다. 그러면
`milestone-16.md` 완료 조건 1(「운영 DB 에 승격된 개찰 행이 매일 는다」)이 선다.

호출은 저장소의 **`tools/prod-opening-collection.sh`** 와 **`tools/prod-opening-promote.sh`** 가 지고,
모양은 §14 와 같다(같은 compose 파일 셋 · 같은 프로젝트 이름 · 같은 env 파일 · release 태그는
`<state>/current` · `--pull never` · 잠금 둘 · manifest 이미지 ID · 반입 트리 == 그 release 의 커밋 ·
설정 통로 · 일회 컨테이너 잔존과 이름 충돌 · 신호 trap · 실행 상태 두 층). 실행 상태 술어는 §14 와
**같은 한 벌**이다(`tools/prod-env.sh` — 사본을 셋으로 늘리지 않는다).

**§14 와 다른 것이 일곱이다.** ⑤~⑦ 은 M16/16A1b 가 **상세 전 거르기를 운영에서 켜면서** 더한 것이다.

**① 캠페인이 주 단위다.** 개찰 갈래는 한 실행 상태 디렉터리 = 한 표본틀 범위 = **한 확정 표본**이다 —
첫 `collect` 가 표본을 못 박고 이후 실행은 다시 뽑지 않으며, 범위가 다른 설정은 러너의 대조에서 걸린다.
그래서 「매일 어제치」처럼 창을 미는 운영이 **설 수 없다**. 래퍼가 **ISO 공고주 하나**를 골라 그 주의
월~일을 창으로 주고, 디렉터리도 그 주 하나다. 창·seed·디렉터리 이름이 전부 **주 표기 하나에서 유도**되므로
운영자가 셋을 어긋나게 줄 자리가 없다.

**② 주를 고르는 것이 래퍼의 일이다.** 「성숙했고 아직 완결되지 않은 가장 이른 주」다. 성숙은
「그 주의 일요일 + 성숙 지연 L ≤ 오늘(KST)」이다. 표본이 첫 실행에서 못 박히므로 너무 이르게 시작하면
**늦게 개찰되는 공고가 틀에서 빠지고 그 층이 과소표집된다** — 느린 쪽은 **용역**이다(6G 표본 실측, 성숙
관측만: 용역 p90 23일 · p95 29일 · p99 44일 · 공사 p90 5일 · p95 9일). 완결은 표식 파일이고 러너가
`COMPLETE` 로 끝난 뒤에만 선다. 표식이 없으면 같은 주를 **이어 돈다**(끝난 축은 예산에서도 빼고 부르지도
않으므로 틀 걷기 호출만 든다).

**③ 쿼터로 멈추는 것이 매일의 정상 결말이다.** 포털 한도는 키 × operation × 일 1,000 건이고 개찰완료는
업무 공통 **단일 operation** 이라 다섯 축에서 먼저 닫힌다(6G 실측: 열여덟 KST 일이 전부 같은 모양 —
개찰완료 매일 1,004 호출 · 총 약 3,600 · 처리 공고 약 970 · 벽시계 72~88 분 · 호출당 약 1.3 초. 전송은
0.06~0.28 초이고 **간격**이 지배한다). 그래서 **한 주를 다 받는 데 4~6 일**이 들고 `INCOMPLETE(2)` 는
경보가 **아니다**(`SuccessExitStatus=2 4`) — §14.4 의 공고 갈래와 **반대**다. 그 대신 차단(401·403)을
가른다(아래 ④).

> **「4~6 일」은 사전 거르기가 꺼진 판의 수다** — 이 절에서 그 수가 나오는 자리 전부에 걸린다
> (§8.5 가 같은 가름을 쓴다). 6G 실측은 `--detail-prefilter` 가 없던 16A 판의 것이고, **지금 운영에
> 깔린 unit 은 거르기가 켜져 있다**(§15.3 `ExecStart`). 켠 판의 추정은 「한 주 약 하루」(머리말 ⑤ 의
> 약 5.4 배 · ⑦)이므로 **4~6 일을 현 배선의 수로 읽으면 약 5 배 과대**다. 켠 run 의 주당 소요는 아직
> 실측이 없다 — 첫 켠 주(§15.5 ③)가 그 칸을 채운다. 그때까지 이 절의 4~6 일은 **꺼짐 기준의 상계**로
> 읽는다.

**④ 차단은 종료 코드 `8` 이다.** 러너는 멈춤의 **사유를 종료 코드에 싣지 않는다** — 쿼터 소진(날이
바뀌면 스스로 풀린다)과 예산 소진과 `AccessBlocked`(자격·등록이 바뀌어야 풀린다)가 모두 `2` 다. 경보는
종료 코드로만 갈라지므로 그 겹침은 **차단을 매일의 정상 결말에 숨긴다.** 래퍼가 러너의 멈춤 줄에서 그
어휘를 읽어 `8` 로 낸다. 문면 의존이므로 `tools/prod-guards-check.sh` 가 「그 어휘가 러너 소스에 있다」를
등식으로 잰다 — 러너가 문면을 바꾸면 가드가 붉다.

**⑤ 상세 전 거르기는 인자로 켠다.** 표본의 공고 가운데 **낙찰방법명 하나로** 사전 등록 규칙 표에서
떨어지는 것이 6G 표본에서 19,588/24,000 이었다 — 그 공고의 상세를 부르지 않으면 **같은 쿼터로 약
5.4 배**의 공고를 받는다(상세가 필요한 공고 18%). 켜는 것은 `--detail-prefilter` 하나이고 기본은
꺼짐이다. **꺼진 호출은 앞 판과 일회 run 의 argv 까지 같다**(`tools/prod-guards-check.sh` 가 항목열
등식으로 잰다) — 되돌림은 unit 의 `ExecStart` 에서 그 플래그를 **지우는 한 줄**이다(§15.8).

**⑥ 켜진 호출은 그 주의 공고 목록을 먼저 받는다.** 거르기는 공고 목록 **원문**의 방법명을 읽는데
운영 DB 에는 공고 수집을 켠 날(2026-11-28) 뒤의 것만 있다. 그래서 래퍼가 **둘째 일회 run** 으로 공고
목록 러너를 그 주의 창으로 한 번 돌리고, 그 실행 상태는 **다른 갈래** `opening-notice-list/<주>` 에
둔다(공고 갈래의 `notice-list/<달>` 을 쓰면 선행 호출이 **그 달의 상한 회계를 먹어** 주기 공고 수집이
굶는다). 창은 그 주의 월~일에 **앞뒤 3 일**이다 — 개찰 틀은 **공고일시** 축으로 걷고(`inqryDiv=2`)
공고 목록은 **등록일시** 축이라(입찰공고정보서비스는 `1` 등록일시·`2` 공고번호) 두 축이 어긋난다.
어긋나 빠진 공고는 방법명을 「없음」으로 보아 **거르지 않을** 뿐이므로(fail-open) 표본 편향이 아니라
절감 손실이고, 그 크기는 첫 켠 주에서 잰다(§15.5 ③).
**선행이 `COMPLETE` 로 끝나지 않으면 개찰 수집을 돌지 않는다** — 반쪽 목록 위에서 거르면 방법명 없는
공고를 전부 상세로 불러 **켠 뜻이 사라지고 한도만 탄다**. 그 조용함을 막는 자리다.

**⑦ 한 호출이 여러 주를 돈다 — 상한이 닫을 때까지.** 거르기를 켜면 한 주가 하루 안에 끝날 수 있어
「한 호출 = 한 주」가 병목이 된다. 그래서 한 주가 `COMPLETE` 면 표식을 세우고 **같은 호출 안에서**
다음 성숙 주로 간다. 하루 호출 상한은 **호출 전체**에 걸린다 — 러너의 예산은 그 디렉터리의 시도
원장에서 seed 되어 주마다 새로 서므로, 래퍼가 쓴 몫을 재어(원장의 `kind=PENDING` 줄) 남은 몫을 다음
주에 넘긴다. **그 원장을 읽지 못하면 다음 주를 시작하지 않는다**(앞 판과 같은 거동으로 되돌아간다).
멈추는 사유는 이렇다: 성숙한 주 없음(`0`) · 하루 상한·쿼터(`2`) · 차단·총 상한(`8`·`9`) · **마감** ·
남은 몫 0 · 시도 원장을 못 읽음 · **마감이 없어** 한 주만(`--deadline` 없이 부르면 순회가 서지 않는다).
수를 적지 않는 것은 사유가 라운드마다 늘기 때문이다 — 적힌 수는 늘어난 사유를 가린다.
**그 넘기기는 「한 호출」 안에서만 선다**(알려진 제한) — 같은 날 둘째 호출(손 재실행·따라잡기)은 앞
호출이 **완결한 주**가 쓴 몫을 세지 않고 새 주에 상한을 통째로 준다. 러너는 그 주 디렉터리의 오늘치만
빼므로 그만큼 넘을 수 있다. 그것을 닫는 것은 **포털 쿼터**(키·operation 당 1,000/일 — 실효 상한이다)와
**마감 판정**(늦게 뜬 run 을 미룬다)이고, 래퍼의 넘기기가 막는 것은 **한 호출 안에서 주 수만큼 부푸는
것**이다. 기구는 16A 와 같지만 **도달 가능성은 이 slice 가 바꾼다** — 16A 에서는 한 주를 4~6 일에 받아 같은 날
둘째 호출이 「새 주」를 만날 일이 사실상 없었고, **거르기를 켜면 한 주가 하루에 끝나므로 그 창이 처음으로
실제로 열린다**(순회가 `TimeoutStartSec` 에 끊긴 뒤의 손 재실행도 같은 자리다). 마감은 `--deadline`(KST 시각)이고 판정은 주를 **시작하기 전**이다 — **그 실행이 뜬 KST
날짜**의 그 시각이며 이미 지났으면 호출 0 으로 **미룬다(`4`)**.

**운영자 승인 항목이 둘이다.** 하나는 「조달청 개찰 축 API 를 주기적으로 실제로 부른다」이고(운영 수집
승인 2026-11-27 · M16 승인 2026-11-28 · 테스트 단계 값 위임), 다른 하나는 **③ 의 첫 주 실측 뒤 밀림을
받아들일지**다(아래 §15.5 ⑥).

### 15.1 선행 — 실행 상태 자리 (한 번)

**새로 만들 것이 없다.** 개찰 갈래는 §14.1 이 세운 **같은 root** 를 쓴다(`/var/lib/bidvector-v2-run-state`).
래퍼가 그 아래 `opening/<YYYY-Www>` 를 만들고 그 한 자리만 붙인다 — 공고 갈래의 `notice-list/<YYYY-MM>`
과 **형제**다. 거르기를 켠 호출은 **셋째 형제** `opening-notice-list/<YYYY-Www>` 도 만든다(선행 공고
목록의 실행 상태 — 머리말 ⑥). 세 갈래 이름은 래퍼 안의 **상수**이고 인자가 아니다.

**왜 root 를 공유해도 되는가.** 호출 상한 회계는 **그 디렉터리의 시도 원장**에서만 seed 된다(16A 착수
실측) — `notice-list/2026-11` 과 `opening/2026-W41` 은 서로 다른 원장이므로 서로 다른 예산이다. 섞이는
것은 **포털 쿼터**(키 단위)이고 그것은 경로로 가를 수 없다. 그래서 갈래를 가르는 것은 래퍼 안의 **상수**
이고 인자가 아니다 — 운영자가 고를 수 있는 자리를 두지 않는 것이 그 거부를 등식이 아니라 구조로 만든다.
남는 오지정 하나(`--run-state-root` 를 갈래 디렉터리 자신에 겹쳐 대기)는 래퍼가 basename 으로 거절한다.

```bash
# §14.1 이 이미 만들었다 — 확인만 한다(모드 셋과 gid 가 개찰 갈래의 전제이기도 하다).
stat -c '%U %g %a' /var/lib/bidvector-v2-run-state     # deploy 10001 2700
stat -c '%U %G %a' /etc/bidvector-v2/koneps.env        # deploy deploy 600
```

**서비스 키 env 도 §14.1 의 그 파일이다.** 개찰 갈래의 operation 은 공고 목록 갈래와 다르지만 키는 하나다
(`bidvector.koneps.service-key`). 승격 래퍼는 그 파일을 **받지 않는다** — 조달청을 부르지 않는다.

**`opening/<주>`·`opening-notice-list/<주>` 와 그 표식은 래퍼가 만든다 — 손으로 만들지 않는다.** 모드는
§14.1 과 같은 수다(갈래 `2700` · 주 `2770`). 표식 셋(`opening/<주>.complete` ·
`opening/<주>.promoted` · `opening-notice-list/<주>.complete`)은 **주 디렉터리 밖**, 갈래 디렉터리
안이다. 그 자리는 `2700` 이라 표식은 래퍼 소유자만 쓸 수 있고 일회 컨테이너(gid 공유)는 쓸 수 없다 —
러너가 자기 완결을 선언하는 길이 없다는 뜻이고, 그래서 표식은 「래퍼가 러너의 `COMPLETE` 를 보았다」만
뜻한다.

### 15.2 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다. 깐 뒤에는 `systemctl start` 로 돈다(§14.2 와 같은 사유).

```bash
cd <저장소>
./tools/prod-opening-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --sample-size 12000 --categories construction,service --calls-per-day 200 --calls-total 2000 --notice-calls-per-day 200 --notice-calls-total 2000 --deadline 05:00
echo "exit=$?"
```

**첫 손 실행은 상한을 작게 준다**(위의 하루 `200`) — 틀 걷기와 상세 몇 건으로 「인자가 러너에 닿는가」만
본다. 처방 값은 §15.3 이다. **이 명령에는 `--detail-prefilter` 가 없다** — 거르기를 켜기 전에 꺼진
경로가 그대로 서는지를 먼저 보는 자리다.

**거르기를 켠 손 실행은 선행 공고 목록이 먼저 돈다**(머리말 ⑥). 그 run 은 일회 컨테이너를 **둘**
띄우고(먼저 `…-app-run-opening-notice-list`, 그다음 `…-app-run-opening-collection`) 선행이 `COMPLETE`
가 아니면 개찰 쪽을 **부르지 않는다**.

```bash
cd <저장소>
./tools/prod-opening-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --sample-size 12000 --categories construction,service --calls-per-day 200 --calls-total 2000 --notice-calls-per-day 200 --notice-calls-total 2000 --deadline 05:00 --detail-prefilter
echo "exit=$?"
```

**마감은 손 실행에서도 판정에 든다.** 마감은 **그 실행을 띄운 KST 날짜**의 그 시각이고, 이미 지났으면
그 run 은 호출 0 으로 `exit 4` 다(미룸). 낮에 손으로 한 번 돌려 보려면 그때의 시각보다 뒤이면서
`07:00` 보다 앞인 값을 준다 — 그 상한 밖의 값은 `exit 3` 이다(아침 사슬을 넘겨 잠금을 쥐는 길을 막는다).

**총 상한은 하루 상한보다 크게 준다**(위의 `2000`). 예산 소진은 **총 상한을 먼저** 본다 — 두 값이 같으면
멈춤 사유가 `budgetLimit=TOTAL` 이 되고 래퍼는 그것을 **`exit 9`(영구 정지 · 경보)** 로 읽는다(§15.4).
이 run 의 설계된 결말은 「하루 상한에 닿아 `exit 2`」이고, 그래서 두 수를 가른다. 타이머의
`--calls-total 40000` 은 이 손 실행이 그 디렉터리에 남긴 누적 위에서 이어 돈다.

**승격은 수집 뒤다**(표본이 확정돼 있어야 한다):

```bash
cd <저장소>
./tools/prod-opening-promote.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --promote-mem 4g --heap 3g
echo "exit=$?"
```

**`--first-week` 와 `--maturity-lag` 는 두 래퍼에 같은 값을 준다** — 다르면 두 래퍼가 다른 주를 본다.
`--first-week` 는 **2026-W41**(2026-10-05 월)이다: 6G 가 공고일 2026-06-11~2026-10-01 을 이미 표본으로
걷었고 그 표본은 **다른 실행 상태 디렉터리**에 확정돼 있다. 두 캠페인이 한 공고를 나눠 가진 모양은
승격의 걷기 선택을 먼저 설계해야 서므로, 래퍼가 그 창의 끝보다 이른 주를 **거부**한다
(`OPEN-16A-6G-WINDOW-TOPUP` 이 풀릴 때까지).

### 15.3 unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-opening-collection.service
[Unit]
Description=bidvector 개찰결과 수집 (일회 러너 · 주 단위 캠페인)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# **값의 근거는 §15.5 ⑥ 의 실측 표다.** 창·seed·디렉터리는 인자가 아니라 주 표기에서 유도된다.
# **`--detail-prefilter` 가 상세 전 거르기를 켠다**(머리말 ⑤ · M16/16A1b). 그 플래그를 **지우면** 그
# 순간부터 꺼진 거동이고 일회 run 의 argv 가 앞 판과 같아진다(선행 공고 목록도 돌지 않는다) — 되돌림이
# 이 한 줄인 사유다. `--deadline` 은 순회가 아침 사슬 앞에서 스스로 그만두는 시각이다(승격 05:30 앞).
ExecStart=<저장소>/tools/prod-opening-collection.sh --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --sample-size 12000 --categories construction,service --calls-per-day 4000 --calls-total 40000 --notice-calls-per-day 1000 --notice-calls-total 2000 --deadline 05:00 --detail-prefilter
# 상한을 반드시 둔다 — 러너는 도는 내내 프로젝트·상태 잠금을 쥔다. **값의 근거**: 하루 상한 4,000 ×
# 호출당 약 1.3 초 ≈ 87 분이고 6G 의 최악 하루가 118.9 분이었다. 3h 는 그 위에 여유를 두고, 00:30 에
# 시작해 **03:30 에는 끝나므로** 아침 사슬(07:10)과 세 시간 반 떨어진다.
#
# **끊긴 run 이 원장·표본을 깨지 않는다**(근거 셋): ⓐ 표본 확정은 staged 쓰기 → 원자적 교체 →
# 디렉터리 fsync 라 반쪽 표본 파일이 남는 창이 없다 ⓑ 원장이 장부보다 **먼저** 굳고 찢어진 끝 줄은
# 복구가 감싼다 ⓒ 결말 없는 (공고, 축)은 다음 실행이 `INTERRUPTED_ROUND` 로 닫고 그 축은 **다시 불린다**
# (그 줄의 시각은 재조회 게이트의 관측에서 빠진다). 그래서 상한을 안전판으로 쓸 수 있다.
#
# **`--deadline 05:00` 이 먼저 선다**(M16/16A1b · 머리말 ⑦). 래퍼는 주를 **시작하기 전에** 「남은 몫 ×
# 호출당 2 초」가 마감에 드는지 재고, 들지 않으면 그 주를 시작하지 않는다. 00:30 에 뜬 run 의 실질 상한은
# 그래서 이 `TimeoutStartSec` 이 아니라 마감이고, 이 값은 **그 뒤의 안전판**으로 남는다. 00:30 시작에서
# 켠 호출의 첫 주 판정은 (4000+1000)×2 초 ≈ 167 분을 요구하므로 **02:13 까지 뜬 run 만 주를 시작한다** —
# 그보다 늦게 따라잡기로 뜬 run 은 호출 0 으로 `exit 4` 다(그날 한도를 잃는 쪽을 고른 값이다: 낮의
# 사슬 13:10 과 잠금으로 부딪치는 것이 더 비싸다).
TimeoutStartSec=3h
TimeoutStopSec=1m
# 조건의 사유는 §9.2·§14.3 의 같은 줄에 있다. **`exit 8` 도 치운다** — 차단으로 끝난 run 의 일회
# 컨테이너는 남을 이유가 없다(성공·`3`·`4` 에서만 아무것도 하지 않는다).
#
# **줄이 둘이다**(M16/16A1b) — 거르기를 켠 이 unit 은 일회 컨테이너를 둘 띄운다(선행 공고 목록과 개찰
# 수집). **선행 쪽도 서비스 키를 받은** 컨테이너라 남겨 두면 다음 run 이 잔존에서 `exit 3` 으로 서고
# 그 사이 그것이 떠 있다. 이름을 **각각** 지운다(접두·필터로 지우지 않는다 — 남의 컨테이너를 지우는 길).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-opening-collection >/dev/null 2>&1 || true'
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-opening-notice-list >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-opening-collection.timer
[Unit]
Description=bidvector 개찰결과 수집 — 하루 한 번(KST 자정 뒤)

[Timer]
OnCalendar=*-*-* 00:30 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**왜 00:30 인가.** 포털 쿼터가 **KST 자정**에 새로 서므로 그 뒤여야 하루 몫을 온전히 쓴다. 그리고 최악
벽시계(119 분)에도 02:30 에 끝나 아침 사슬(수집 07:10 · 훑기 07:30 · 평가 커밋 07:35 · relay 07:40)과
네 시간 이상 떨어진다. **이 간격이 핵심이다** — 개찰 수집은 운영 잠금을 쥐고 도므로 07:10 까지 쥐고 있으면
공고 수집·평가 커밋이 `exit 4` 로 **조용히** 미뤄진다(경보 없음).

```ini
# /etc/systemd/system/bidvector-opening-promote.service
[Unit]
Description=bidvector 개찰 결과 canonical 승격 (일회 러너)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
ExecStart=<저장소>/tools/prod-opening-promote.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --promote-mem 4g --heap 3g
# 승격은 외부 호출 0 이라 쿼터·간격에 묶이지 않는다 — 소요는 **읽는 행 수**가 정한다(예행 실측: 표본
# 4,191 공고에 32 초 · 24,000 공고에 89 초). 1h 는 두 자릿수 여유다.
#
# **그 소요는 보존 창의 행 수에도 비례한다**(cr r1 A-M3). 한정이 묶은 것은 **클라이언트 힙·전송·정렬**
# 이고, 식별 걸음은 표본과 무관하게 **보존 창 전체를 `GROUP BY`** 한다 — 서버측 작업과 벽시계는 여전히
# 표 크기의 함수다. 위 두 점은 **예행 사본**(6G 표본만 든 작은 DB)에서 났다: 운영에서는 같은 표본
# 크기에서도 창이 자라면 소요가 자란다. 그 축의 증상은 §15.9 에 있고 처방(복합 색인 또는 식별 걸음의
# 표본 조인)은 **마이그레이션**이라 이 slice 의 범위 밖이다(`OPEN-16A-PROMOTE-SCAN`).
TimeoutStartSec=1h
TimeoutStopSec=1m
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-opening-promote >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-opening-promote.timer
[Unit]
Description=bidvector 개찰 결과 승격 — 수집 뒤 · 아침 사슬 앞

[Timer]
OnCalendar=*-*-* 05:30 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**왜 05:30 인가.** 수집의 최악 종료(03:30)보다 뒤이고 아침 사슬(07:10)보다 앞이다. 수집이 아직 돌고 있으면
승격은 잠금에서 `exit 4` 로 미루고 다음 날 같은 주를 다시 승격한다(멱등) — 잃는 것이 없다.

```ini
# /etc/systemd/system/bidvector-opening-collection.service.d/10-defer.conf
[Service]
# **미룸(4)도 「덜 받았다」(2)도 실패가 아니다.** `4` 는 잠금 경합(설계된 정상)이고, `2` 는 예산·쿼터로
# 그날 몫을 다 쓴 것이다 — 개찰 갈래는 **한 주를 4~6 일에 걸쳐** 받으므로 `2` 가 매일의 정상 결말이다.
# 그것을 울리면 경보가 매일 아침 온다. **그래서 §14.4 의 공고 갈래와 반대다** — 그쪽의 `2` 는 「그날
# 공고가 덜 들어왔다」로 사람이 알아야 하는 사실이고, 이쪽의 `2` 는 설계된 진도다.
# **차단은 `2` 가 아니라 `8` 이다** — 그 값은 여기 없으므로 경보가 운다(위 ④).
# `5`·`6`·`7` 도 빼지 않는다(§14.3 의 같은 판단).
SuccessExitStatus=2 4
```

```ini
# /etc/systemd/system/bidvector-opening-promote.service.d/10-defer.conf
[Service]
# `2` 는 `SAMPLE_NOT_CONFIRMED`(쓰기 0 · 수집이 먼저다 — 틀 걷기에서 멈춘 날이 그 꼴이다)이고 `4` 는
# 잠금 경합이다. 둘 다 다음 run 이 스스로 따라잡는다.
SuccessExitStatus=2 4
```

```ini
# /etc/systemd/system/bidvector-opening-collection.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

```ini
# /etc/systemd/system/bidvector-opening-promote.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**순서 간선을 건다** — 두 unit 은 운영 잠금을 §9.2·§14.3 의 사슬과 공유한다. `Persistent=true` 라 창을
놓친 뒤 부팅하면 systemd 가 밀린 run 들을 거의 동시에 띄우고, 잠금 둘은 **직렬화는 하지만 순서를 정하지
않는다.**

```bash
U=/etc/systemd/system
sudo grep -qx 'After=bidvector-opening-collection.service' "$U/bidvector-opening-promote.service" \
  || sudo sed -i '/^Description=/a After=bidvector-opening-collection.service' "$U/bidvector-opening-promote.service"
sudo grep -qx 'After=bidvector-opening-promote.service' "$U/bidvector-collection.service" \
  || sudo sed -i '/^Description=/a After=bidvector-opening-promote.service' "$U/bidvector-collection.service"
sudo systemctl daemon-reload
systemctl show -p After bidvector-opening-promote.service | tr ' ' '\n' | command grep -c bidvector-opening-collection.service  # 1
systemctl show -p After bidvector-collection.service | tr ' ' '\n' | command grep -c bidvector-opening-promote.service          # 1
```

### 15.4 종료 코드 — 래퍼의 것과 러너의 것

러너의 다섯(`CollectionExitCode`)은 §14.4 와 **같은 열거**이고 번역도 같다 — 더해진 것은 `8` 하나다.

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | `COMPLETE` — 표본 전체를 받았다(수집) · 승격이 끝났다(승격). **수집의 `0` 이 완결 표식을 세운다** | — |
| `1` | `FAILED` — 러너 예외 · 기동 거부. **승격의 힙 부족(cgroup 밖 OOM)도 여기 온다** | 운다 |
| `2` | 수집: `INCOMPLETE`(예산·쿼터 — **매일의 정상 결말**) · 승격: `SAMPLE_NOT_CONFIRMED`(쓰기 0) | 울지 않는다(`10-defer.conf`) |
| `3` | **래퍼의 전제 실패** — §14.4 의 목록 + 주 표기·L 하한·6G 겹침·표본 크기·상한·메모리 인자 + 승격의 「주 디렉터리가 없다」 | 운다 |
| `4` | **래퍼의 미룸**(잠금 경합 — 설계된 정상) | 울지 않는다(`10-defer.conf`) |
| `5` | 러너 `ALREADY_RUNNING`(옛 `3`) — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다. 호출·쓰기 0 | **운다** |
| `6` | 러너 `UNLOCKABLE`(옛 `4`) — 자물쇠를 걸 수 없다. 호출·쓰기 0. 기다려도 안 풀린다 | 운다 |
| `7` | **모르는 코드** — 러너의 다섯 밖 · `docker run` 자신의 실패(125·126·127) · 일회 컨테이너가 신호로 죽어 돌아온 128+n(`137` 이면 승격의 cgroup OOM 이 가장 흔하다) | 운다 |
| `8` | **원천이 차단했다**(401·403, 수집만) — 쿼터와 달리 날이 바뀌어도 풀리지 않는다 | **운다** |
| `9` | **총 상한을 소진했다**(`budgetLimit=TOTAL`, 수집만) — 그 주 디렉터리의 누적이 `--calls-total` 에 닿았다. 다음 run 의 예산은 **같은 원장에서 seed** 되므로 매 run 이 즉시 멈춘다: 주가 끝나지도, 다음 주로 가지도 않는 **영구 정지** | **운다** |

**러너에 값을 더하면 래퍼의 `case` 와 이 표를 함께 고친다** — `tools/prod-guards-check.sh` 의 등식 단언이
그것을 강제한다(러너 값 집합 == 래퍼 `case` 가 이름으로 받는 집합 · 래퍼가 번역해 내는 값 ∩ 러너 값 = ∅).
러너의 새 값에 `5`·`6`·`7`·`8`·`9` 를 쓰지 않는다.

**승격에 `-XX:+ExitOnOutOfMemoryError` 를 주지 않는다**(16A 예행 실측). 그 플래그가 켜진 JVM 은 OOM 에서
**종료 코드 3** 으로 죽고, 3 은 러너의 `ALREADY_RUNNING` 자리다 — 번역이 그것을 `5`(「남이 디렉터리를
쥐었다」)로 바꿔 **진단을 정확히 틀리게** 만든다. 플래그가 없으면 OOM 이 러너의 실패 경로를 지나 `1` 로
오고, 그 값은 경보 대상이며 문면이 사유를 말한다.

**상한을 어디서 가져왔는가.** 포털 한도는 키 × operation × 일 1,000 건이고 개찰 축에서 먼저 닫는 것은
**개찰완료**(업무 공통 단일 operation)다 — 6G 실측에서 매일 1,004 호출에 붙었고 그때의 처리 공고가 약
970 이었다(공고당 호출 **3.543** = 72,276 / 20,398. 축 수는 공사 4 · 용역 3 이고 개찰완료가 공고당 1.081
쪽이다). 그래서 **실효 멈춤은 포털 쿼터(약 3,600 호출/일)가 낸다.** `--calls-per-day 4000` 의 근거는
쿼터가 아니라 **벽시계**다: 4,000 × 1.3 초 ≈ 87 분이고 그것이 00:30~07:10 창에 든다. `--calls-total` 은
그 디렉터리 생애의 누적이고 디렉터리가 주마다 갈리므로 **주 상한**이다: 전수 캠페인의 기대 호출이
약 22,000(틀 6,231 × 3.543)이고 최악(전부 공사 · 틀 8,000)이 약 32,600 이므로 `40000` 은 그 위의 여유이면서
**한 주의 캠페인을 약 11 일로 묶는다**(폭주 방지 문턱이지 목표가 아니다).

**`--sample-size 12000` 의 근거.** 표집기는 「표본 크기 ≥ 틀」을 **전수로 접는다**(거부하지 않는다 —
비례 배분이 모집단 ≤ 목표면 각 층의 크기를 그대로 목표로 둔다). 6G 의 층별 틀에서 **온전한 주의 최댓값은
6,231**(2026-W25)이고 범위는 3,337~6,231 이다. 12,000 은 그 두 배라 전수에서 멈춘다 — 여유를 크게 잡는
비용은 **0** 이고, 반대로 틀이 이 값을 넘는 날 **조용히 표집으로 돌아가는** 것이 유일한 위험이다.
전수 캠페인은 매 run 끝 줄에 `short=true` 를 싣는다(요청한 수보다 적게 뽑혔다는 사실이고 정상이다).

**선행 상한 둘과 마감의 근거**(M16/16A1b). 선행이 부르는 것은 **공고 목록 operation**(업종마다 하나)이고
개찰 축과 **다른 한도**를 쓴다 — 그래서 개찰 상한을 나눠 쓰지 않고 자기 상한을 받는다. 한 주의 창은
13 일(월−3 ~ 일+3)이고 조회일마다 업종 둘을 걸으므로 슬롯은 26, 쪽은 100 행이다(공고 목록 갈래의
`rows-per-page` 기본값) — 기대 호출은 **백 단위**다. `--notice-calls-per-day 1000` 은 그 operation 의
포털 한도와 같은 수이고(§14.4 의 논증 그대로: 최악에도 어느 한 operation 의 한도를 넘지 않는다),
`--notice-calls-total 2000` 은 **그 주 디렉터리 생애의 누적**이라 한 주를 두 번 걸을 여유다.
**그 상한은 주기 공고 수집(07:10·13:10)과 쿼터를 나눈다** — 그쪽의 처방 창은 `--days-back 1` 이라 기대
호출이 열 단위이므로 00:30 의 선행이 백 단위를 써도 남는다. 경로로는 가를 수 없는 축이고(포털 쿼터는
키 단위다) 가르는 것은 **시각**이다.

`--deadline 05:00` 의 근거는 **승격 timer(05:30)보다 앞**이라는 것이다. 마감을 그 뒤로 밀면 순회가
승격의 시각까지 잠금을 쥘 수 있고, 그러면 승격이 `exit 4` 로 미뤄져 **그날 운영 DB 의 개찰 행이 늘지
않는다**(경보 없이). 상한은 `07:00` 이고 그보다 늦은 값은 기동 거절(`exit 3`)이다 — 아침 사슬의 머리가
07:10 이다. 판정의 「호출당 초」는 **2** 이고 근거는 6G 실측 1.3 초/호출(전송 0.06~0.28 초이고 간격이
지배한다)에 여유를 둔 값이다. 그 수를 낮추면 순회가 사슬에 더 가까이 간다.

**`--maturity-lag 28` 의 근거.** 6G 표본의 「개찰일 − 공고주 일요일」 분포에서, 표본틀 걷기(2026-10-02)
까지의 **절단 지평이 60 일 이상인 주만** 모아 보면(n=9,212) 누적이 L≤21 에 94.0% · **L≤28 에 97.5%** ·
L≤35 에 98.8% 다. 28 이면 그 주의 최종 틀 가운데 97.5% 가 못 박히고, 느린 층(용역)의 p95(29)에 거의
닿는다. 21 은 용역 p90(23) 아래라 그 층이 체계적으로 얇아진다. **하한은 14** 이고 래퍼가 그보다 작은
값을 거부한다(L≤14 는 88.4% 다). L 을 키우는 비용은 **밀린 주가 하나 더 늘어나는 것**뿐이다.

**`--promote-mem 4g --heap 3g` 의 근거.** 승격의 읽기는 **확정 표본의 적격 행**을 공고별 지도에 올린다
(M16/16A 계약 갱신 ① 로 한정이 질의로 내려갔다 — 그 전에는 보존 창 안의 **전부**였고, 주기 운영에서
하루 약 12 만 행씩 늘어 host 메모리를 몇 주 안에 넘었다). 예행 실측: 표본 **4,191** 공고에서 GC 뒤 최대
사용 힙 **1,310 MB** · 표본 **24,000** 에서 **6,971 MB**(거의 선형이다). 온전한 주의 최댓값 6,231 공고면
약 1,950 MB 이므로 `-Xmx3g` 가 그 위의 여유이고, 컨테이너 한도는 **힙보다 커야** 한다(한도가 힙보다
작거나 같으면 JVM 이 `OutOfMemoryError` 가 아니라 **커널 SIGKILL(137)** 로 죽는다 — 16A0 실측).
**운영 app 서비스의 `mem_limit`(2 GiB)로는 주 하나도 서지 않는다**: 그 한도의 기본 힙은 512 MiB 이고 그
아래에서 주 하나가 OOM 이다(실측). 그래서 래퍼가 **그 한 호출에만** 한도를 덮는다. 래퍼는 host 여력을
`한도 + 2 GB` 와 swap 여유 2 GB 로 먼저 재고 못 미치면 `exit 3` 이다 — 이 host 는 earlyoom 이 java 를
먼저 죽인 기록이 있다.

### 15.5 활성화 — 단계와 그 자리 (운영자)

**순서를 지킨다.** 타이머를 먼저 켜면 ③~⑤ 의 확인 중에 주기 run 이 끼어든다.

**① 선행(§15.1)을 확인하고 unit 여덟 파일을 깐다 — 타이머는 아직 켜지 않는다.**
§15.3 의 여덟(service 둘 · timer 둘 · drop-in 넷 — `10-defer.conf` 둘과 `20-alert.conf` 둘)을 만들고
그 절 끝의 `After=` 토막을 돌린다. `<저장소>` 를 그 host 의 값으로 바꾼다.

**② 수집을 손으로 한 번 — 작은 상한으로.** §15.2 의 첫 명령(하루 `200` · 총 `2000`)이다.
`exit 0` 이나 `2` 면 지나간다 — 주당 틀은 3,337~6,231 이므로 200 호출로는 **반드시** 멈추고, 그 멈춤은
하루 상한이라 `2` 다. **`9` 가 나오면 두 상한이 같은 값이거나 총 상한이 더 작은 것이다**(예산 소진은
총 상한을 먼저 본다 — §15.2 가 그래서 두 수를 가른다). 그때는 명령의 `--calls-total` 을 고치고 다시
돈다. **여기서 보는 것은 셋**이다: 고른 주가 `2026-W41` 인가 · 창이 그 주의
월~일(`2026-10-05`~`2026-10-11`)인가 · 주 디렉터리가 `opening/2026-W41` 로 생겼는가.

```bash
stat -c '%a %g' /var/lib/bidvector-v2-run-state/opening                 # 2700 10001
stat -c '%a %g' /var/lib/bidvector-v2-run-state/opening/2026-W41        # 2770 10001
```

**②-b 거르기를 켠 손 실행을 한 번 더**(§15.2 의 둘째 명령). 보는 것은 셋이다: 선행 run 이 **먼저**
돌았는가 · 선행 창이 `2026-10-02`~`2026-10-14` 인가 · 선행 자리와 표식이 생겼는가.

```bash
stat -c '%a %g' /var/lib/bidvector-v2-run-state/opening-notice-list               # 2700 10001
stat -c '%a %g' /var/lib/bidvector-v2-run-state/opening-notice-list/2026-W41      # 2770 10001
ls -1 /var/lib/bidvector-v2-run-state/opening-notice-list/2026-W41.complete       # 선행이 COMPLETE 로 끝났을 때만 있다
```

**③ 첫 run 에서 재는 것 일곱.** 여섯은 끝 줄 하나에 있고(`opening-collection finished …`) 하나는 래퍼의
줄이다.

```bash
sudo journalctl -u bidvector-opening-collection.service -n 200 --no-pager | command grep -E 'opening-collection(:| (start|halted|finished))'
```

| 재는 것 | 어디서 | 왜 |
|---|---|---|
| **그 주의 틀 크기** | `frame=` | 6G 의 온전한 주는 3,337~6,231 이었다. 이 수가 `--sample-size` 를 넘으면 **전수가 아니라 표집**이 된다(그때 `--sample-size` 를 올린다) |
| **표본 수** | `sampled=` · `requested=` · `short=` | 전수면 `sampled == frame` 이고 `short=true` 다(요청보다 적게 뽑힌 것이고 정상이다) |
| **그 run 의 호출 수와 소요** | 시도 원장의 줄 수 · journal 의 run 시각 양끝 | 6G 는 하루 약 3,600 호출 · 72~88 분이었다. 크게 다르면 쿼터 정책이나 쪽 크기가 바뀐 것이다 |
| **승격 계수** | `opening-promote finished …` 의 `groupsRead` · `promoted` · `skippedUnchanged` | `groupsRead` 가 **그 주의 표본 수**여야 한다(표 전체가 아니다 — 한정이 질의에 있다는 측정이다). `outsideSample` 은 **0** 이어야 한다(0 이 아니면 읽기 한정이 깨졌다) |
| **승격 벽시계** | journal 의 그 run 시각 양끝 | 표본 수가 같아도 **보존 창이 자라면 늘어난다**(식별 걸음이 창 전체를 `GROUP BY` 한다 — §15.3 주석). 그 값을 적어 두면 다음 달의 증가를 읽을 수 있다 |
| **거른 공고 수와 사유** | `prefilter=` · `prefilteredNotices=` · `prefilterReasons=` | `prefilter=ENABLED` 가 **켜졌다**는 증인이다(「꺼져서 0」과 「켜졌는데 0」을 가른다). 6G 비율이면 틀의 약 82% 가 거른 쪽이다 — 크게 작으면 **선행 공고 목록이 그 주를 덜 덮은 것**이다(머리말 ⑥ 의 등록일시/공고일시 어긋남). 그 크기가 앞뒤 3 일의 여유를 다시 보는 입력이다 |
| **상세 호출 수** | `detailCalls=` | 거르기 전/후의 비(6G 추정 약 5.4 배)를 그 수로 본다. 켜기 전 run 의 같은 칸과 맞댄다 |
| **끝난 주 수와 순회가 멈춘 사유** | 래퍼의 마지막 줄 | 그 줄의 **꼴**이 사유를 든다 — 「`<n>` 개 주를 받고 멈춘다 — …」(시간 여유 없음 · 남은 몫 0 · **시도 원장을 읽지 못했다**) · 「주 `<주>` 를 받고 끝낸다 — **마감이 없어** …」(`--deadline` 없이 부른 호출이고 순회가 서지 않는다) · 「성숙한 주가 없다 — …」 · 「시간 여유가 없어 **미룬다**(4) — …」 · 러너의 비-0(§15.9 의 종료 코드 표). 사유에 수를 적지 않는 것은 그것이 라운드마다 늘기 때문이다. **원장 사유가 매일 나오면 순회가 한 주에 묶여 있다** — 주 디렉터리의 소유·권한과 컨테이너가 `attempts.jsonl` 에 주는 모드를 본다(그 모드는 이 slice 에서 측정하지 못했다 — 첫 run 이 그 자리다) |

**④ 승격을 손으로 한 번.** §15.2 의 둘째 명령이다. `exit 0`(승격함) 또는 `2`(표본 미확정 — 수집이 틀
걷기에서 멈춘 날)면 지나간다. 운영 DB 의 개찰 행이 **늘었는지**를 센다:

**세 값을 해석된 compose 에서 읽는다 — §14.5 ④ 의 토막과 같은 꼴이다.** 앞 판의 이 줄은 셋이 틀렸고
(서비스 이름을 `db` 로 적었다 — 그 이름은 `postgres` 다 · `BIDVECTOR_PERSISTENCE_USERNAME` 은 **컨테이너
안** env 라 운영자 셸에서는 빈 값이다 · DB 이름을 박았다) 그 줄이 allowlist 에 축어로 등재돼 게이트가
**틀린 줄을 잠그고** 있었다(cr r1 A-M1). `--env-file` 은 보간에만 쓰여 호출자 셸을 채우지 않는다.

**`BIDVECTOR_RELEASE_TAG` 는 해석의 전제다** — `compose.prod.yaml` 의 이미지 태그가 `:?` 로 그것을
요구하므로 그 변수가 없으면 `config` 자체가 실패한다. 반입 기록에서 읽어 **그 한 호출에만** 준다.

```bash
# 읽기 전용 — 행 수만 본다(행 값을 꺼내지 않는다). 리터럴로 적으면 `prod.env` 가 바뀌는 날 이 블록이
# 거짓이 된다(바로 윗줄만 읽고 아래는 박아 두는 꼴을 만들지 않는다).
REL_="$(cat /var/lib/bidvector-v2/current)"
CFG="$(BIDVECTOR_RELEASE_TAG="$REL_" docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml -f docker/compose.prod.yaml --env-file /etc/bidvector-v2/prod.env config --format json)"
P="$(printf '%s' "$CFG" | jq -r .name)"
PGUSER_="$(printf '%s' "$CFG" | jq -r '.services.postgres.environment.POSTGRES_USER')"
PGDB_="$(printf '%s' "$CFG" | jq -r '.services.postgres.environment.POSTGRES_DB')"
# **가드가 질의를 실제로 막는다**(§14.5 ④ 와 같은 사유) — 붙여넣는 셸에는 `set -e` 가 없으므로 질의를
# `if … then … fi` 안에 둔다. 네 값 모두 비어 있지 않고 `null` 이 아닌지 같은 꼴로 본다.
if [ -n "$REL_" ] && [ -n "$P" ] && [ "$P" != null ] \
   && [ -n "$PGUSER_" ] && [ "$PGUSER_" != null ] \
   && [ -n "$PGDB_" ] && [ "$PGDB_" != null ]; then
docker exec -i "${P}-postgres-1" psql -U "$PGUSER_" -d "$PGDB_" -At -c 'select count(*) from opening_result'
else
  echo "반입 기록이나 compose 에서 프로젝트·DB 이름을 읽지 못했다 — 질의하지 않았다" >&2
fi
```

**⑤ 타이머 둘을 켠다.**

```bash
sudo systemctl enable --now bidvector-opening-collection.timer bidvector-opening-promote.timer
systemctl list-timers 'bidvector-opening-*' --no-pager
```

**⑥ 하루~한 주 뒤 밀림을 본다 — 운영자 결정 지점.** 전수 캠페인은 한 주를 4~6 일에 받고(거르기 꺼짐
기준 — **§15 머리말 ③** 의 주의) 새 성숙 주는 7 일마다 온다. 16A 착수 실측의 추정:

| 주당 틀 | 한 주 소요 | 순 소화율 | L=28 의 밀린 주(2026-11-29 기준 4 주) 해소 |
|---|---|---|---|
| 4,000 | 4.1 일 | 0.101 주/일 | 약 40 일 |
| 5,000 | 5.2 일 | 0.050 주/일 | 약 80 일 |
| 6,231 | 6.4 일 | 0.013 주/일 | 약 300 일 |

**틀이 5,000 을 넘는 주가 이어지면 사실상 제자리다.** 그때 고를 것 셋 — ⓐ 전수를 유지하고 밀림을
받아들인다(가장 이른 주부터 도므로 자료는 **연속**이다 — **현행 결정이 이것이다**) ⓑ `--sample-size` 를
틀보다 작게 줘 깊이를 포기하고 따라잡는다 ⓒ 포털 한도 증액(운영자 몫 · `milestone-16.md` 열린 물음).
**ⓑ 는 표본 설계의 변경이므로 승인 문서를 고친 뒤에 한다.**

### 15.6 주가 바뀔 때

아무것도 하지 않는다. 래퍼가 완결 표식을 보고 다음 주로 가고, 그 주의 디렉터리를 만든다. **`--first-week`
를 올리지 않는다** — 그 값은 캠페인의 시작점이고 진도는 표식이 진다. 값을 올리면 그 사이의 주가 영구히
빠진다(그리고 그 주의 디렉터리는 남은 채 아무도 읽지 않는다).

**이 release 는 `ExecStart` 의 인자를 늘린다.** 선행 상한 둘과 마감은 **거르기를 켠 호출에서만** 필수라
(래퍼가 그렇게 가른다) 깔려 있는 16A 판 unit 은 그대로 돌아간다 — 반입과 unit 교체 사이에 타이머가
발화해도 `exit 3` 이 나지 않는다. 거르기를 **켜는** 것은 §15.3 의 문면으로 바꾸고 `daemon-reload` 한
뒤부터다.

**거르기를 켠 뒤로는 그 넘어감이 같은 호출 안에서도 일어난다**(머리말 ⑦) — 한 주가 `COMPLETE` 면 표식을
세우고 바로 다음 성숙 주로 간다. 옛 주의 디렉터리 셋(`opening/<주>` · `opening-notice-list/<주>` ·
그 표식들)은 **지우지 않는다**: 그 안의 원장이 그 주의 호출 이력이고 표식이 진도다.

### 15.7 밀린 주를 빨리 받고 싶을 때

하루 상한은 포털 쿼터가 실효 상한이라 **올려도 늘지 않는다**(6G 실측: `--calls-per-day` 20,000 이 한 번도
걸리지 않았다 — 매일 개찰완료 1,000 에서 닫혔다). 늘릴 수 있는 축은 **셋**이다 — **상세 전 거르기**
(`--detail-prefilter`: 같은 쿼터로 약 5.4 배 · 머리말 ⑤) · 포털 한도 증액(운영자) · 표본 크기 축소
(승인 문서 변경). **타이머를 하루 두 번으로 늘리는 것은 듣지 않는다**: 쿼터는 KST 일 단위라 둘째 run 이
받을 몫이 없다(그 run 은 틀 걷기 호출만 태우고 `2` 로 끝난다).

**거르기를 켠 뒤에도 하루 한도는 그대로다** — 늘어나는 것은 그 한도로 **처리하는 공고 수**이고, 한 주가
하루에 끝나면 같은 호출이 다음 주로 간다(머리말 ⑦). 그 순회가 한도를 주 수만큼 늘리지 않는 것은 래퍼가
쓴 몫을 재어 남은 몫을 넘기기 때문이고, **그 측정이 안 되면 순회가 한 주에서 멈춘다**(§15.5 ③ 의 마지막 행).

### 15.8 끄는 법

```bash
sudo systemctl disable --now bidvector-opening-collection.timer bidvector-opening-promote.timer
systemctl list-timers 'bidvector-opening-*' --no-pager   # 비어 있어야 한다
```

타이머만 끄면 **이미 들어온 원문과 승격된 행은 그대로** 있다. 더 센 차단이 필요하면 `koneps.env` 의
서비스 키를 비운다 — 그러면 **수집** 러너가 기동 실패한다(호출 0). 승격은 그 키를 쓰지 않으므로 계속
돈다(이미 적재된 원문만 읽는다). 승격만 끄려면 그 타이머만 끈다. 원문·canonical 의 파기는 보존 정책이
정한다(정본은 `m6-6b3-retention.md`).

**거르기만 끄는 길은 한 줄이다**(머리말 ⑤). unit 의 `ExecStart` 에서 `--detail-prefilter` 를 **지우고**
`daemon-reload` 한다 — 그 run 부터 선행 공고 목록도 돌지 않고 일회 run 의 argv 가 앞 판과 같아진다.
`=false` 를 주는 꼴은 **없다**(켜는 값과 끄는 값 두 꼴이 생기면 unit 문면에서 둘이 섞인다).
걸러진 공고는 **원장에 결말 줄을 남기지 않으므로**, 끈 다음 run 이 그 공고의 상세를 다시 부른다
(표본은 그대로이고 잃은 것이 없다).

```bash
sudo sed -i 's/ --detail-prefilter$//' /etc/systemd/system/bidvector-opening-collection.service
sudo systemctl daemon-reload
systemctl cat bidvector-opening-collection.service | command grep -c -- '^ExecStart=.* --detail-prefilter'   # 0
```

셋째 줄은 **`ExecStart` 줄만** 센다 — unit 의 주석 줄도 그 플래그를 이름으로 말하므로 문면 전체를 세면
끈 뒤에도 1 이 나온다(켠 문면은 2). 같은 술어가 켠 상태에서는 1 을 낸다.

**순회만 좁히려면 마감을 앞으로 당긴다 — 다만 「첫 주는 받고 둘째 주는 안 받는」 값을 지어내지
않는다.** 판정은 주를 시작할 때마다 **그때의 시계**로 「남은 몫 × 호출당 초」가 마감에 드는지 보므로,
어느 주에서 멈출지는 그 run 이 **실제로 쓴 시간**이 정한다(앞 주가 느리면 더 이른 주에서 멈춘다).
그래서 마감을 당기는 것은 「순회의 꼬리를 자르는」 레버이고, 값을 고를 때 먼저 보아야 하는 것은
**첫 주가 설 수 있는가**다 — 그 판정은 `(하루 상한 + 선행 상한) × 호출당 초` 를 요구하고, 처방 값에서
그것이 §15.3 주석의 「02:13 까지 뜬 run 만 주를 시작한다」를 낸다. 마감을 `01:30` 으로 주면 00:30 에 뜬
run 은 **첫 주조차 서지 못하고** `exit 4`(호출 0)다 — 그 값은 순회를 좁히는 것이 아니라 그날을 통째로
버린다. 마감은 `07:00` 보다 앞이어야 하고, 당길 때는 `--calls-per-day` 를 함께 낮춰 첫 주의 요구를
그 창에 맞춘다.

**되돌림은 그 한 줄이다** — 두 러너는 `bidvector.opening-collection.mode=once`·
`bidvector.opening-promote.mode=once` 일 때만 배선 전체가 올라온다. 그 인자가 없으면 러너도, 어댑터도,
canonical 저장소도 서지 않는다.

### 15.9 어긋날 때

§14.9 의 행은 실행 상태 축에서 **그대로** 적용된다(술어가 같은 한 벌이다 — 문면의 「달 디렉터리」가
「주 디렉터리」로 읽힌다). 여기 더하는 것은 개찰 갈래의 것뿐이다.

| 증상 | 뜻 | 처방 |
|---|---|---|
| `exit 0`, 「성숙한 주가 없다」 | 다음 미완결 주가 아직 성숙하지 않았다(L 이 안 지났다). 호출 0 | **정상이다.** 그 주의 일요일 + L 이 지나면 다음 run 이 받는다. 자주 보이면 밀림이 해소된 것이다(§15.5 ⑥) |
| 한 주의 **첫** run 이 `exit 1` | 첫 확정은 **표본틀의 모든 슬롯이 끝까지 읽혔을 때만** 한다 — 한 슬롯이라도 절단되면(timeout·5xx·전송 실패) 반쪽 틀에서 표본을 굳히지 않으려고 거부한다. **쓰기 0 · 표본 미확정** | **자기 치유다** — 다음 run 이 다시 걷는다. 이틀 이상 이어지면 원천 쪽 문제다(journal 의 슬롯 줄에서 절단 사유를 본다) |
| `exit 8` | 원천이 **차단**했다(401·403). 쿼터와 달리 날이 바뀌어도 풀리지 않는다 | 서비스 키의 등록·자격·IP 를 본다. 그 run 의 호출은 거절만 쌓았고 **승인 상한을 태웠다** — 고치기 전에는 타이머를 끈다(§15.8) |
| `exit 3`, 「--maturity-lag 가 하한보다 작다」 | L 이 14 보다 작다 | 28 을 준다(§15.4 의 근거). 두 래퍼에 **같은 값**을 준다 |
| `exit 3`, 「--first-week 가 6G 창과 겹친다」 | 시작 주가 2026-W41 보다 이르다 | 2026-W41 을 준다. 6G 창의 덧채움은 `OPEN-16A-6G-WINDOW-TOPUP` 이다 |
| `exit 3`, 「--first-week 가 그 해에 없는 주다」 | 그 해의 ISO 주 수를 넘었다(해마다 52 또는 53) | 그 해의 실제 주 표기를 준다(`date -d <날짜> +%G-W%V`) |
| `exit 3`, 「--run-state-root 가 갈래 디렉터리를 가리킨다」 | root 를 `…/opening` 이나 `…/notice-list` 로 줬다 | root 는 갈래들의 **부모**다(§15.1) |
| `exit 3`, 「주 디렉터리가 없다」(승격) | 그 주의 수집이 아직 안 돌았다 | 수집을 먼저 돌린다(§15.2). 승격은 **만들지 않는다** — 빈 디렉터리를 만들면 그 결말이 「수집이 아직 안 돌았다」와 구별되지 않는다 |
| `exit 3`, 「--promote-mem … 가 --heap … 보다 크지 않다」 | 한도 ≤ 힙이다 | 한도를 힙 + 1 GB 이상으로 준다(§15.4) |
| `exit 3`, 「available 메모리가 … 미만이다」 | host 여력이 `한도 + 2 GB` 에 못 미친다 | 다른 무거운 작업이 끝난 뒤 다시. 매일 나오면 한도를 낮추고 **주당 틀**을 본다(힙은 표본 크기에 거의 선형이다) |
| `exit 7`, 러너 종료 `137`(승격) | **cgroup OOM** 이다 — 커널 SIGKILL 이라 Java 예외가 없다 | `--promote-mem` 를 올린다(힙보다 커야 한다). **canonical 쓰기가 일어났을 수 있다** — 다음 run 이 이어 올리고 이미 올라간 행은 `skippedUnchanged` 다 |
| `exit 1`, 승격 로그에 `OutOfMemoryError` | 힙이 모자랐다(cgroup 한도 **안**에서 났다) | `--heap` 을 올린다(한도도 함께). 표본 수 대비 필요 힙은 §15.4 의 두 점에서 외삽한다 |
| `exit 9` | **총 상한 소진 — 영구 정지다.** 그 주 디렉터리의 누적 호출이 `--calls-total` 에 닿았고 다음 run 의 예산은 같은 원장에서 seed 되므로 매 run 이 즉시 멈춘다(주가 끝나지도, 다음 주로 가지도 않는다) | 그 주의 틀이 처방보다 컸는지 본다(끝 줄의 `frame=`). 올릴 값은 `--calls-total` 이고 그 근거는 §15.4 다. **상한을 올리면 그 디렉터리가 이어 돈다**(표본은 못 박혀 있고 끝난 축은 건너뛴다). 올리지 않기로 하면 그 주의 표식을 손으로 세워 다음 주로 보낸다 — 그 주는 **반쪽 표본**으로 남고 16B 의 수가 그것을 본다 |
| `exit 3`, 「available 메모리가 … 미만이다」가 **매일** 온다 | 이 host 의 여력이 그 한도에 늘 모자란다 | **이 값은 경보다 — 일시 조건이지만 사람이 알아야 한다**(cr r1 A-L5). 미룸(`4`)으로 두면 승격이 며칠 조용히 안 돌고 운영 DB 의 개찰 행이 늘지 않는 것을 아무도 모른다. 처방: 다른 무거운 작업과 시각을 가르거나, `--promote-mem` 를 그 주의 틀에 맞게 낮춘다(힙은 표본 크기에 거의 선형이다 — §15.4) |
| 승격 벽시계가 **표본 수와 무관하게** 늘어난다(`TimeoutStartSec` 에 닿아 `exit 7`·러너 `143`) | 식별 걸음이 **보존 창 전체**를 `GROUP BY` 한다 — 표가 자라면 그 걸음이 자란다(cr r1 A-M3) | 단기 처방은 `TimeoutStartSec` 를 올리는 것이다. 근본 처방은 복합 색인 또는 식별 걸음의 표본 조인이고 **마이그레이션**이라 별 slice 다(`OPEN-16A-PROMOTE-SCAN`) |
| `exit 7`, 러너 종료 `141` | `tee` 가 실패했다(`/tmp` 가 찼다) — `docker compose run` 이 SIGPIPE 로 죽어 돌아온 값이다. 그 경보는 **사유를 틀리게** 말한다(「러너에 새 코드가 생겼다」로 읽힌다) | `/tmp` 의 여유를 본다(cr r1 A-L6 ⓑ). 임시 자리는 run 마다 `EXIT` trap 이 치운다 |
| 끝 줄 `outsideSample=` 가 0 이 아니다 | **읽기 한정이 깨졌다** — port 가 확정 표본 밖의 공고를 돌려줬다 | 그 행은 승격되지 않았다(use case 의 둘째 겹이 막았다). 보고 대상이다 — 읽기 어댑터의 한정 질의를 본다 |
| 끝 줄 `groupsRead` 가 표본 수보다 훨씬 크다 | 한정이 듣지 않고 표 전체를 읽고 있다 | 같은 자리를 본다. 그 꼴은 힙이 표 크기를 따라가므로 **며칠 안에 OOM 이 된다** |
| 완결 표식이 서지 않고 같은 주가 계속 돈다 | 러너가 `0` 으로 끝나지 못한다(매일 `2`) | 정상일 수 있다(한 주에 4~6 일 — 거르기 꺼짐 기준이고 켠 판은 약 하루 추정이다, **§15 머리말 ③** 의 주의). 일주일을 넘으면 그 주의 틀이 큰 것이거나 `--calls-total` 에 닿은 것이다(끝 줄의 멈춤 사유를 본다) |
| `opening/<주>.complete` 를 손으로 지웠다 | 그 주를 다시 돈다 | 해는 없다 — 표본은 못 박혀 있고 끝난 축은 건너뛴다(틀 걷기 호출만 든다). 다시 `0` 으로 끝나면 표식이 다시 선다 |
| `opening/<주>.promoted` 를 손으로 지웠다 | 그 주를 다시 승격한다 | 해는 없다 — 멱등이다(`skippedUnchanged`) |
| `exit 4`, 「시간 여유가 없어 **미룬다**」 | 마감까지 남은 시간이 「남은 몫 × 호출당 2 초」에 못 미친다. **호출 0** — 마감이 지난 뒤 따라잡기로 뜬 run 이 가장 흔하다 | **정상이다.** 다음 주기(00:30)가 이어 돈다. **매일 나오면** 타이머 시각과 마감이 어긋난 것이다(00:30 · 05:00 이 처방) — `systemctl list-timers` 로 발화 시각을 본다 |
| `exit 2`, 「**선행 공고 목록**이 INCOMPLETE 로 끝났다」 | 그 주의 공고 목록을 다 읽지 못했다. **개찰 수집은 호출 0** 이다(반쪽 목록 위에서 거르면 켠 뜻이 사라진다) | 다음 run 이 그 창을 이어 읽는다(공고 목록은 `notice` 에 멱등이다). **매일 이 결말이면** `--notice-calls-per-day`·`--notice-calls-total` 이 그 주의 창에 모자란 것이다(§15.4 의 근거로 올린다) |
| `exit 8`·`exit 9` 인데 문면이 「**선행 공고 목록** 러너가 …」 | 차단·총 상한을 **선행 단계**가 맞았다 | 개찰 쪽과 같은 처방이다(`8` 은 서비스 키의 등록·자격 · `9` 는 `--notice-calls-total`). 선행이 앞에 서므로 그 둘을 여기서 가르지 않으면 「매일의 정상 결말(2)」에 숨는다 |
| 끝 줄 `prefilter=DISABLED` 인데 켠 줄 알았다 | `ExecStart` 에 `--detail-prefilter` 가 없다(또는 지워졌다) | `systemctl cat bidvector-opening-collection.service` 로 그 줄을 본다. 켜진 run 은 `prefilter=ENABLED` 이고 **선행 run 이 먼저** 돈다 |
| 끝 줄 `prefilteredNotices=` 가 틀 크기에 비해 **너무 작다** | 그 주의 공고 목록이 덜 덮였다 — 방법명이 없는 공고는 거르지 않는다(fail-open) | 선행 표식과 창을 본다(`opening-notice-list/<주>.complete` · `--detail-prefilter` 가 켜진 run 의 선행 창은 월−3 ~ 일+3). 등록일시/공고일시 어긋남이 큰 주면 앞뒤 여유를 다시 본다(머리말 ⑥ · 그 값은 래퍼 안의 상수다) |
| 「… 개 주를 받고 멈춘다 — **시도 원장을 읽지 못했다**」가 매일 온다 | 래퍼가 `<주 디렉터리>/attempts.jsonl` 을 읽을 수 없다 — 하루 몫을 넘기지 못해 **순회가 한 주에 묶인다** | 해는 없다(앞 판과 같은 거동이다) 그러나 거르기의 배수를 못 쓴다. 그 파일의 소유·모드를 본다: 만드는 것은 컨테이너(uid/gid 10001)이고 읽는 것은 래퍼 사용자이며 주 디렉터리는 `2770` 이라 **other 비트로만** 읽는다. 컨테이너의 umask 가 `022` 면 `644` 로 읽힌다 |
| 「… 개 주를 받고 멈춘다 — **하루 몫이 다음 주 `<주>` 를 받기에 모자라다**」 | 남은 개찰 몫이 0 이거나, 그 주에 선행이 필요한데 선행 몫이 0 이다 | **정상이다.** 다음 주기가 이어 돈다. 괄호의 두 수가 남은 몫이다 |
| 「주 `<주>` 를 받고 끝낸다 — **마감이 없어** 다음 주로 가지 않는다」 | `ExecStart` 에 `--deadline` 이 없다(16A 판 unit 이 그대로다) | **정상이다** — 순회는 마감과 함께만 선다(시간 상한 없이 주를 이어 돌면 아침 사슬까지 잠금을 쥔다). 거르기를 켜려면 §15.3 의 문면으로 바꾼다 |
| `exit 3`, 「--deadline 이 아침 사슬보다 늦다」 | 마감이 `07:00` 이거나 그보다 늦다 | `05:00` 을 준다(§15.4). 그 상한이 막는 것은 순회가 07:10 의 공고 수집까지 잠금을 쥐는 길이다 |
| `exit 3`, 「선행 창의 끝이 미래다」 | 성숙 지연이 선행 창의 여유(3 일)보다 작다 — 러너가 미래 창을 기동 거부(1)로 끝내는 것을 래퍼가 앞에서 끊었다 | `--maturity-lag 28` 을 준다(하한 14 가 이미 그것을 요구한다 — 이 거절에 닿았다면 그 하한이 바뀐 것이다) |
| 일회 컨테이너가 `…-app-run-opening-notice-list` 로 남았다 | 선행 단계가 신호로 끝났다 | 수집 쪽과 같다 — `ExecStopPost` 가 치우고(§15.3) 남으면 `docker rm -f <이름>` 이다. 잔존이 있으면 다음 run 이 `exit 3` 으로 선다 |

**승격이 쓰는 표는 `opening_result` 하나다.** 원문·시도 원장에 쓰지 않고 조달청을 부르지 않는다. 그래서
승격을 되돌리는 것은 그 표의 행을 되돌리는 것이고, 그 처방은 백업이다(§8) — 러너에는 되돌림 경로가 없다.

### 15.10 새 낙찰방법명이 관측될 때 — corpus 갱신 (M16/16A1b)

거르기의 술어는 **방법명 표지**로 돌고, 그 거동을 양쪽(Kotlin 수집 · Python 규칙 표)이 같은 답을 내는지
잠그는 것은 `config/quality/award-method-corpus.tsv` 의 이름 목록이다. **그 목록은 스스로 자라지 않는다** —
원천에 새 방법명이 나타나면 그 이름은 corpus 밖이고, 그 이름에만 걸리는 술어 차이는 게이트가 보지 못한다
(`OPEN-16A1-WALK-DRIFT`·`OPEN-16A1B-UNFILTERED-REASON-COUNTS`).

**끝 줄로는 그 수를 알 수 없다.** 끝 줄의 `prefilterReasons=` 는 **거른** 공고를 사유별로 세고, 「거르지
않음」 셋(공고 목록 행이 없다 · 방법명이 비었다 · **이름은 있는데 어느 규칙도 걸리지 않았다**)은 한 칸도
없이 접힌다. 그 칸을 더하는 것은 러너 변경이라 별 slice 다(위 OPEN). 그래서 **읽기 전용 질의 하나**로
센다 — 아래는 `notice` 를 쓰지 않고 공고 목록 **원문**의 가장 늦은 걷기에서 이름만 뽑는다(거르기가 보는
그 행과 같은 선택이다).

**파일을 남기지 않는다** — 이름은 자격이 아니지만 원문에서 꺼낸 값이고, `/var/tmp` 에 sink 를 하나 더
만들면 그것을 0600 으로 만들고 지우는 규율이 또 하나 늘어난다(§14.5 ③ 이 그 대가를 치렀다). 그래서 그
자리에서 corpus 와 맞대고 **차집합만 화면에 낸다**.

```bash
cd <저장소>
# 세 값은 §15.5 ④ 의 토막처럼 해석된 compose 에서 읽는다(리터럴로 적으면 prod.env 가 바뀌는 날 이
# 블록이 거짓이 된다). 꺼내는 것은 **방법명 열뿐**이다 — 공고 식별자·사업자 축은 꺼내지 않는다.
REL_="$(cat /var/lib/bidvector-v2/current)"
CFG="$(BIDVECTOR_RELEASE_TAG="$REL_" docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml -f docker/compose.prod.yaml --env-file /etc/bidvector-v2/prod.env config --format json)"
P="$(printf '%s' "$CFG" | jq -r .name)"
PGUSER_="$(printf '%s' "$CFG" | jq -r '.services.postgres.environment.POSTGRES_USER')"
PGDB_="$(printf '%s' "$CFG" | jq -r '.services.postgres.environment.POSTGRES_DB')"
if [ -n "$REL_" ] && [ -n "$P" ] && [ "$P" != null ] \
   && [ -n "$PGUSER_" ] && [ "$PGUSER_" != null ] \
   && [ -n "$PGDB_" ] && [ "$PGDB_" != null ]; then
docker exec -i "${P}-postgres-1" psql -U "$PGUSER_" -d "$PGDB_" -At <<'SQL' | LC_ALL=C sort -u | LC_ALL=C comm -23 - <(command grep -vE '^#|^[[:space:]]*$' config/quality/award-method-corpus.tsv | cut -f1 | sed 's/^.//; s/.$//' | LC_ALL=C sort -u)
-- 공고마다 **가장 늦은 걷기**의 방법명 하나 — 늦은 `observed_at`, 같으면 이른 `inserted_at` 이다.
-- **어댑터보다 넓다**: 빈 값 거르기가 `DISTINCT ON` **앞**에 서므로, 가장 늦은 걷기의 방법명이 비어 있고
-- 이전 걷기에 이름이 있는 공고는 그 **이전** 이름을 낸다(어댑터는 가장 늦은 걷기만 본다). 방향은 과잉
-- 포함이라 해가 없다 — corpus 에 없어도 될 이름이 더해질 뿐이고, 모자라는 쪽으로는 틀리지 않는다.
SELECT DISTINCT ON (r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd')
       r.payload_fields ->> 'sucsfbidMthdNm'
  FROM raw_observation r
 WHERE r.source_endpoint = 'NOTICE_LIST'
   AND btrim(coalesce(r.payload_fields ->> 'sucsfbidMthdNm', '')) <> ''
 ORDER BY r.payload_fields ->> 'bidNtceNo', r.payload_fields ->> 'bidNtceOrd',
          r.observed_at DESC, r.inserted_at ASC;
SQL
else
  echo "반입 기록이나 compose 에서 프로젝트·DB 이름을 읽지 못했다 — 질의하지 않았다" >&2
fi
```

**출력이 비면 할 일이 없다.** 한 줄이라도 나오면 그 이름들을 corpus 에 더하고 **핀 두 줄을 다시 적는다** —
그 둘이 없으면 corpus 를 줄이거나 바꾸는 편집이 게이트를 지난다(16A1 verifier r2 F-9). 값은 **명령
출력으로** 적는다(손으로 세지 않는다):

```bash
cd <저장소>
# 사유 열은 산출이다 — 재생성 명령은 ml-engine/tests/evaluation/test_award_method_prefilter_parity.py 의
# 모듈 docstring 에 있다. 이름을 더한 뒤 그것으로 파일을 다시 내고, 아래 두 수를 핀에 적는다.
command grep -vE '^#|^[[:space:]]*$' config/quality/award-method-corpus.tsv | cut -f1 | sed 's/^.//; s/.$//' | command grep -c ''
command grep -vE '^#|^[[:space:]]*$' config/quality/award-method-corpus.tsv | cut -f1 | sed 's/^.//; s/.$//' | sha256sum
```

그 두 값을 `config/quality/award-method-prefilter.properties` 의 `award-method-corpus.rows` ·
`award-method-corpus.names-sha256` 에 적고 **양쪽 parity test 를 돌린다**(Kotlin `check` 의
`AwardMethodPrefilterParityTest` · `ml-engine` 의 `test_award_method_prefilter_parity.py`). 그 변경은
저장소 커밋이므로 **반입 절차**를 지나야 운영에 간다(§3) — 그 사이에도 거르기는 돌고, corpus 밖의 이름은
규칙 표가 보는 대로 처리된다(게이트의 덮개만 그 이름에 없다).

**이 절차는 운영 DB 를 읽는다** — 그래서 운영자가 돌리고, 이 저장소의 어느 게이트도 그것을 대신하지
않는다. 「운영 실측 이름 ⊆ corpus」를 CI 가 재려면 그 목록이 커밋돼야 하고 그것은 원문 값을 저장소에
들이는 일이다(그 판단은 이 slice 밖이다 — `OPEN-16A1B-UNFILTERED-REASON-COUNTS`).

## 16. 운영 낙찰 목록 수집 — unit · timer · 활성화 (M16/16A2)

낙찰정보서비스의 **낙찰 목록**(`getScsbidListSttus{Cnstwk,Servc}`)을 개찰일 창으로 걷어 **원문만**
적재하는 일회 러너를 주기로 돌린다. 러너 자체(무엇을 걷는가 · 창 상한 · 미완 슬롯의 판독 · 개인정보 ·
승격과의 관계)의 정본은 `docs/runbook/m9-award-collection.md` 이고, 이 절은 **운영 스택에서 그것을 거는
법**만 담는다.

**이 갈래의 원문을 canonical 로 올리는 것은 §16.9 의 재승격 패스다 — 평시 승격(05:30)이 아니다.**
canonical `opening_result` 의 낙찰 칸(낙찰자 상호·낙찰금액·낙찰률)을 채우는 러너는 개찰 승격 러너(§15)가
맞고 그 러너의 목록 축 둘 가운데 하나가 이 갈래가 적재하는 축(`OPENING_AWARD_LIST`)이다. 그러나 **평시
승격은 그 원문에 닿지 못한다**: 평시 갈래는 공고주 W 를 `.promoted` 로 마감한 뒤 그 주를 다시 읽지 않고,
이 래퍼는 개찰 완결 표식이 **선 뒤에야** 그 주를 걷으므로 적재 시각에는 관련 공고주가 **이미 마감**돼 있다.

**그 사실은 실측이다**(M16/16A2 verifier F-1 · 모의로 재현했고 개찰 캠페인 속도 세 판에서 전부 0 이다).
앞 판의 이 자리는 「이 갈래가 적재한 원문은 다음 승격 run 이 집는다」로 적혀 있었고 **그 문장은 거짓이었다** —
canonical 에 닿는 행이 0 이었다. 지금은 `--repromote` 갈래(§16.9)가 그 주를 **한 번 더** 올린다.

**주를 고르는 것은 개찰 갈래의 완결 표식이다.** 받는 주는 `<root>/opening/<주>.complete` 가 **있고**
`<root>/award-list/<주>.complete` 가 **없는** 가장 이른 주다. 낙찰자는 개찰 뒤에 나므로 「언제부터 받아도
되는가」에 이 갈래가 자기 수를 지어내지 않는다 — 그 표식은 개찰 갈래가 「그 주 일요일 + 성숙 지연
L(처방 28) ≤ 오늘」을 지난 뒤에만 세우고, 실제로는 한 주를 4~6 일에 걸쳐 받으므로 더 늦게 선다.
그래서 이 래퍼에는 `--maturity-lag` 가 **없다**.

**두 축의 뜻이 다르다.** 개찰 갈래의 주는 **공고일** 축이고 이 갈래의 창은 **개찰일** 축이다. 같은 주
라벨이 두 축에서 다른 공고 집합을 가리키므로, 표식에서 읽는 것은 「그 주가 성숙했고 개찰 갈래가 끝냈다」는
**시각**뿐이다. 덮임은 그래서 **수렴**한다: 공고일 주 W 의 공고는 개찰일 주 W..W+4 에 흩어지고 그 주들의
표식이 차례로 서면서 이 갈래가 따라 걷는다 — **한 공고의 낙찰 원문이 여러 주에 걸쳐 들어온다.**

**한 호출이 한 주만 받는다.** 새 표식은 닷새에 하나쯤 서므로 정상 상태에서 받을 주가 0 또는 1 이다.
그래서 순회·마감·하루 몫 넘기기가 **없다**(§15 의 개찰 갈래와 다른 자리다). 설치 직후의 밀린 주는
하루 한 주씩 빠진다.

### 16.1 선행 — 실행 상태 자리 (한 번)

**새로 만들 것이 없다.** §14.1 이 세운 **같은 root** 를 쓰고, 래퍼가 그 아래 `award-list/<YYYY-Www>` 를
만들어 그 한 자리만 붙인다 — 공고 갈래의 `notice-list/<YYYY-MM>` · 개찰 갈래의 `opening/<YYYY-Www>` 와
**형제**다. 갈래 이름은 래퍼 안의 **상수**이고 인자가 아니다.

**서비스 키 env 도 §14.1 의 그 파일이다**(키는 하나다 — `bidvector.koneps.service-key`). 다만 조달청
활용 신청이 **낙찰정보서비스의 목록 오퍼레이션 둘**(공사·용역)에 승인돼 있어야 한다 — 승인되지 않은 키로
돌면 원천이 차단으로 답하고 래퍼가 `exit 8`(경보)로 낸다.

```bash
# §14.1 이 이미 만들었다 — 확인만 한다.
stat -c '%U %g %a' /var/lib/bidvector-v2-run-state # deploy 10001 2700
```

**`award-list/<주>` 와 그 표식은 래퍼가 만든다 — 손으로 만들지 않는다.** 모드는 §14.1 과 같은 수다
(갈래 `2700` · 주 `2770`). 표식은 **주 디렉터리 밖**, 갈래 디렉터리 안이다. 그 자리는 `2700` 이라 표식은
래퍼 소유자만 쓸 수 있고 일회 컨테이너(gid 공유)는 쓸 수 없다 — 러너가 자기 완결을 선언하는 길이 없다는
뜻이고, 그래서 표식은 「래퍼가 러너의 `COMPLETE` 를 보았다」만 뜻한다.

**개찰 갈래의 자리는 읽기만 한다.** 이 래퍼는 `<root>/opening/` 아래에 아무것도 만들지 않고 **있는
표식을 다시 쓰지도 않는다**(표식 하나가 그 갈래의 한 주를 건너뛰게 한다 — `tools/prod-guards-check.sh` 가
그 자리의 지문을 run 앞뒤로 맞댄다).

### 16.2 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다. 깐 뒤에는 `systemctl start` 로 돈다(§14.2 와 같은 사유).

```bash
cd <저장소>
./tools/prod-award-collection.sh --first-week 2026-W41 --categories construction,service --calls-per-day 10 --calls-total 500 --run-state-root /var/lib/bidvector-v2-run-state --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2
echo "exit=$?"
```

**첫 손 실행은 하루 상한을 작게 준다**(위의 `10`) — 한 주의 바닥 호출이 `7 × 업종 수`(업종 둘이면 14)
이므로 10 에서 **반드시** 멈추고, 그 멈춤은 하루 상한이라 `exit 2` 다. 그 run 이 보이는 것은 셋이다:
고른 주가 `2026-W41` 인가 · 창이 그 주의 월~일(`2026-10-05`~`2026-10-11`)이고 문면이 **개찰일**이라
말하는가 · 주 디렉터리가 `award-list/2026-W41` 로 생겼는가.

**총 상한은 하루 상한보다 크게 준다**(위의 `500`). 예산 소진은 **총 상한을 먼저** 보므로 두 값이 같으면
멈춤 사유가 `budgetLimit=TOTAL` 이 되고 래퍼는 그것을 `exit 9`(영구 정지 · 경보)로 읽는다(§16.4).

**개찰 표식이 없으면 이 명령은 호출 0 으로 `exit 0` 이다** — 실패가 아니고, 문면이 기다리는 주를 말한다.
§15 의 캠페인이 한 주를 끝내기 전에는 그것이 정상 결말이다.

```bash
ls -1 /var/lib/bidvector-v2-run-state/opening/2026-W41.complete # 개찰 갈래가 그 주를 끝냈을 때만 있다
stat -c '%a %g' /var/lib/bidvector-v2-run-state/award-list # 2700 10001
stat -c '%a %g' /var/lib/bidvector-v2-run-state/award-list/2026-W41 # 2770 10001
```

**`--first-week` 는 §15 와 같은 값을 준다**(**2026-W41**). 그보다 이른 주는 래퍼가 **거부**한다 —
개찰 갈래가 그 주를 받지 않으므로 그 표식이 영원히 서지 않고, 받으면 이 래퍼가 매일 호출 0 으로
`exit 0` 하며 **조용히 아무것도 받지 않는다**.

### 16.3 unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-award-collection.service
[Unit]
Description=bidvector 낙찰 목록 수집 (일회 러너 · 주 단위 · 개찰 갈래를 뒤따른다)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# **값의 근거는 §16.5 ⑤ 의 실측 표다.** 창·디렉터리는 인자가 아니라 주 표기에서 유도되고, 주 표기는
# 개찰 갈래의 완결 표식이 고른다. `--maturity-lag`·`--sample-size`·`--deadline` 이 **없다**(그 셋이
# 하는 일을 이 갈래에서는 표식과 하루 몫이 한다).
ExecStart=<저장소>/tools/prod-award-collection.sh --first-week 2026-W41 --categories construction,service --calls-per-day 800 --calls-total 8000 --run-state-root /var/lib/bidvector-v2-run-state --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2
# **상한을 반드시 둔다** — 러너는 도는 내내 프로젝트·상태 잠금을 쥔다. **값의 근거**: 하루 상한 800 ×
# 호출당 약 2 초 ≈ 27 분이다(호출당 초는 6G 실측 1.3 초의 여유분이고, 전송 gate 와 속도 정책이 개찰
# 갈래와 **같은 자리**에서 온다). 35m 는 그 위의 여유이고, 14:30 에 시작해 **15:05 에는 끝난다** —
# 다음으로 잠금을 쥘 수 있는 unit 은 개찰 수집(00:30)이라 아홉 시간이 남는다.
TimeoutStartSec=35m
TimeoutStopSec=1m
# 조건의 사유는 §9.2·§14.3 의 같은 줄에 있다. **`exit 8`·`9` 도 치운다** — 차단·총 상한으로 끝난 run 의
# 일회 컨테이너는 남을 이유가 없다(성공·`3`·`4` 에서만 아무것도 하지 않는다).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-award-collection >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-award-collection.timer
[Unit]
Description=bidvector 낙찰 목록 수집 — 하루 한 번(오후 사슬 뒤)

[Timer]
OnCalendar=*-*-* 14:30 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**왜 14:30 인가 — 아침이 아니다.** 이 갈래의 쿼터는 operation 별이고 개찰·공고 갈래와 겹치지 않아
(§16.4 의 셋째 문단) 자정 경계에 붙을 이유가 **없다**. 묶는 것은 **운영 잠금뿐**이고, 아침에는 그 잠금을
쥘 수 있는 창이 없다 — 실측한 세 사실이다.

| 사실 | 값 | 왜 아침이 막히는가 |
|---|---|---|
| 개찰 승격 | 05:30 + `TimeoutStartSec=1h` | **06:30** 까지 잠금을 쥘 수 있다 |
| 표본 계기판 | 06:10 + `TimeoutStartSec=20m` | **06:30** 까지 쥔다(§18.2) — 승격이 늦게 끝나면 그 뒤를 이어 쥘 수 있다 |
| 정기 백업 | 06:40 + `TimeoutStartSec=20m` | 07:00 까지 쥔다. 그 unit 의 `SuccessExitStatus=` 는 **비어 있다**(§8.7) — 미룸(`4`)이 **경보로 운다**. 이 갈래가 06:40 에 잠금을 쥐고 있으면 백업이 매일 아침 울린다 |
| 아침 사슬 | 수집 07:10 · 훑기 07:30 · 평가 07:35 · relay 07:40 | 07:10 까지 쥐고 있으면 그 셋이 조용히 `exit 4` 로 미뤄진다 |

**오후에는 그 창이 열려 있다.** 오후 사슬의 최악 종료는 relay 13:40 + `TimeoutStartSec=15m` = **13:55**
이고, 그 뒤로 잠금을 쥘 수 있는 unit 은 **개찰 수집 00:30** 하나다(09:00 의 인증서 검사는 운영 잠금을
쥐지 않는다). 14:30 은 13:55 보다 35 분 뒤이고 상한까지 매달려도 15:05 에 끝난다.

```ini
# /etc/systemd/system/bidvector-award-collection.service.d/10-defer.conf
[Service]
# **미룸(4)도 「덜 받았다」(2)도 실패가 아니다.** `4` 는 잠금 경합(설계된 정상)이고, `2` 는 멈췄거나
# 끝내지 못한 슬롯이 있다는 뜻으로 **다음 run 이 같은 주를 다시 돈다**. 그 값을 울리면 한 주가 하루에
# 끝나지 않는 날마다 경보가 온다. **차단은 `2` 가 아니라 `8`** 이고 총 상한 소진은 `9` 라 그 둘은 운다.
# `5`·`6`·`7` 도 빼지 않는다(§14.3 의 같은 판단).
#
# **다만 이 갈래의 `2` 는 「매일의 정상」이 아니다** — 개찰 갈래와 다르다. 한 주의 바닥 호출이 14 이고
# 하루 몫이 800 이라 쿼터·예산이 먼저 닫을 자리가 아니다. `2` 가 **상주하면** §16.8 을 본다.
SuccessExitStatus=2 4
```

```ini
# /etc/systemd/system/bidvector-award-collection.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**순서 간선은 걸지 않는다.** 14:30 은 어느 사슬에도 붙어 있지 않고, 밀린 run 이 겹칠 수 있는 창
(`Persistent=true` + 부팅)에서는 잠금 둘이 직렬화한다 — 그 경합의 결말이 `4`(미룸)이고 다음 주기가
같은 주를 받으므로 잃는 것이 없다.

### 16.4 종료 코드 — 래퍼의 것과 러너의 것

러너의 다섯(`CollectionExitCode`)은 §14.4·§15.4 와 **같은 열거**이고 번역도 같다.

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | `COMPLETE` — 그 주의 모든 슬롯이 원천이 말한 만큼 받았다. **이 run 이 완결 표식을 세운다** | — |
| `1` | `FAILED` — 러너 예외 · 기동 거부(설정 미설정 · 창 위반 · 미지 업종 · 실행 상태 디렉터리 부재) | 운다 |
| `2` | `INCOMPLETE` — 멈췄거나(예산·쿼터) **끝내지 못한 슬롯이 있다**. 다음 run 이 같은 주를 다시 돈다 | 울지 않는다(`10-defer.conf`) |
| `3` | 래퍼의 전제 실패 | 운다 |
| `4` | **미뤘다**(잠금 경합 — 설계된 정상) | 울지 않는다 |
| `5` | 러너 `ALREADY_RUNNING` — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다 | 운다 |
| `6` | 러너 `UNLOCKABLE` — 자물쇠를 걸 수 없다 | 운다 |
| `7` | **모르는 코드** — 러너의 다섯 밖(`docker run` 자신의 실패 · 상한에 걸려 죽은 128+n) | 운다 |
| `8` | **원천이 차단했다**(401·403) — 자격·등록이 바뀌어야 풀린다 | 운다 |
| `9` | **총 상한을 소진했다**(`budgetLimit=TOTAL`) — 날이 바뀌어도 풀리지 않는다 | 운다 |

**`8`·`9` 를 래퍼가 내는 사유**: `awardExitCodeOf` 는 멈춤의 **사유를 보지 않는다**(`halted` 의 유무만
본다) — 쿼터 소진과 차단과 예산 소진이 모두 `2` 다. 경보는 종료 코드로만 갈라지므로 그 겹침은 차단을
「정상 결말」에 숨긴다. 가를 수 있는 자리는 러너의 멈춤 줄 하나다.

**멈춤 줄의 어휘가 개찰 갈래와 다르다.** 이 갈래는 `truncationCodeOf` 의 **닫힌 어휘 토큰**을 적고
(`truncation=ACCESS_BLOCKED` · `QUOTA_EXHAUSTED`) 개찰 갈래는 타입 단순 이름(`AccessBlocked`)을 적는다.
한쪽 어휘로 찾으면 다른 쪽이 0 건이다. 회계 행의 `truncation_cause` 열은 **또 다른 어휘**(타입 단순
이름)이고, 그 대응표는 `m9-award-collection.md` §3.1 이 든다.

**쿼터는 이 갈래를 묶지 않는다.** 포털 한도는 키 × operation × 일 1,000 건이고 이 갈래의 두 operation
(`getScsbidListSttus{Cnstwk,Servc}`)은 개찰 갈래(`getOpengResultListInfo*` · `getBidPblancList*`)와 공고
갈래(`getBidPblancListInfo*02`)의 것과 **겹치지 않는다**. 그래서 하루 800 은 어느 갈래의 몫도 줄이지
않는다(최악에도 한 operation 의 1,000 을 넘지 못한다 — `--calls-per-day` 가 두 operation 에 걸친 한
예산이다).

### 16.5 활성화 — 단계와 그 자리 (운영자)

**순서를 지킨다.** 타이머를 먼저 켜면 ③~⑤ 의 확인 중에 주기 run 이 끼어든다.

**① §16.1 을 확인하고 unit 네 파일을 깐다 — 타이머는 아직 켜지 않는다.** §16.3 의 넷(service · timer ·
drop-in 둘)을 만들고 `<저장소>` 를 그 host 의 값으로 바꾼 뒤 `daemon-reload` 한다.

**② 개찰 갈래가 한 주를 끝냈는지 본다.** `<root>/opening/<주>.complete` 가 하나도 없으면 이 갈래는
아무것도 받지 않는다(그것이 정상이다) — §15 의 캠페인이 먼저 한 주를 끝내야 한다.

**③ 손으로 한 번 — 작은 상한으로.** §16.2 의 명령이다. `exit 0`·`2` 면 지나간다. **`9` 가 나오면 두
상한이 같은 값이거나 총 상한이 더 작은 것이다.** 개찰 표식이 없어 `exit 0` + 「받을 주가 없다」로 끝나면
② 로 돌아간다.

**④ 타이머를 켠다.**

```bash
sudo systemctl enable --now bidvector-award-collection.timer
systemctl list-timers 'bidvector-award-*' --no-pager
```

**⑤ 첫 주기 run 에서 재는 것 넷.** 셋은 끝 줄 하나에 있고 하나는 래퍼의 줄이다.

```bash
sudo journalctl -u bidvector-award-collection.service -n 200 --no-pager | command grep -E 'award-collection(:| (start|halted|finished))'
```

| 재는 것 | 어디서 | 왜 |
|---|---|---|
| **그 주의 슬롯 수와 호출 수** | 끝 줄의 `slots=` · 시도 원장의 줄 수 | 슬롯은 `7 × 업종 수`(업종 둘이면 **14**)여야 한다. 호출 수가 슬롯 수보다 크게 많으면 쪽이 여러 장인 슬롯이 있다는 뜻이고, 그 비가 하루 몫 800 을 다시 보는 입력이다. **이 수는 이 slice 에서 실측되지 않았다** — 6G 에 낙찰 갈래의 실 수집 기록이 없다(§11 의 알려진 제한) |
| **받은 수와 적재된 수** | `received=` · `stored=` · `duplicates=` · `dropped=` | `duplicates>0` 또는 `dropped>0` 이면 **받았지만 적재되지 않은 항목**이 있다(종료 코드는 0 일 수 있다). 판독은 `m9-award-collection.md` §3.1 ③ 이다 |
| **미완 슬롯** | `unfinishedSlots=` · `exit=` | `0` 이 아니면 그 주를 다시 돈다. 사유는 수집 회계 행이 말한다(같은 문서 §3.1) |
| **그 run 의 결말** | 래퍼의 마지막 줄 | 그 줄의 **꼴**이 사유를 든다 — 「주 `<주>` 를 다 받았다(COMPLETE …)」 · 「받을 주가 없다 — 개찰 갈래가 아직 주 `<주>` 를 끝내지 않았다 …」 · 러너의 비-0(§16.4) |

**⑥ 재승격 unit 을 함께 켠다 — 평시 승격(05:30)은 이 갈래의 원문에 닿지 못한다.** 절차는 §16.9 다.
canonical 에 닿았음을 보는 자리는 **재승격 run 의 결말 줄**이고(`opening-promote finished … promoted=`)
그 수가 0 보다 커야 한다. 평시 run 의 `promoted` 를 보는 것은 **틀린 확인**이다(앞 판이 그렇게 적었고
그 확인은 언제나 실패한다).

**첫 재승격은 낙찰 수집이 `k+1` 개 주를 끝낸 뒤다** — 그때까지 재승격 run 은 매일 「재승격할 주가 없다」로
`exit 0` 한다(정상이다).

### 16.6 주가 바뀔 때

아무것도 하지 않는다. 래퍼가 두 표식을 보고 다음 주로 가고, 그 주의 디렉터리를 만든다. **`--first-week`
를 올리지 않는다** — 그 값은 캠페인의 시작점이고 진도는 표식이 진다. 값을 올리면 그 사이의 주가 영구히
빠진다. 옛 주의 디렉터리와 표식은 **지우지 않는다**(그 안의 원장이 그 주의 호출 이력이고 표식이 진도다).

**이 갈래는 개찰 갈래를 앞서지 않는다.** 개찰 캠페인이 멈추면(쿼터·차단) 이 갈래도 그 자리에서 멈추고
매일 「받을 주가 없다」로 `exit 0` 한다 — 그것이 맞는 거동이다(앞서 걷은 원문은 적재만 되고 canonical 로
올라가지 않는다). 개찰 갈래를 먼저 고친다.

### 16.7 끄는 법

```bash
sudo systemctl disable --now bidvector-award-collection.timer
systemctl list-timers 'bidvector-award-*' --no-pager # 비어 있어야 한다
```

러너 쪽을 끄는 법은 `bidvector.award-collection.mode` 를 주지 않는 것이고(그 한 줄이 없으면 러너도,
서비스 키 바인딩도, 이 갈래의 어댑터 생성도 일어나지 않는다) 그 값은 래퍼가 준다 — **래퍼를 돌리지
않는 것이 곧 그것이다.** 적재된 원문을 되돌리는 절차는 `m9-award-collection.md` §6 이다(원문 표는
append-only 라 운영자 승인과 별도 절차다).

### 16.8 어긋날 때

| 증상 | 뜻 | 처방 |
|---|---|---|
| 매일 `exit 0` + 「받을 주가 없다 — … 주 `<주>` 를 끝내지 않았다」 | 개찰 갈래가 그 주를 아직 끝내지 않았다 | 그 주가 **시작 주**이고 날이 오래 지났으면 §15 의 캠페인이 멈춰 있다(그쪽 §15.9). `--first-week` 가 개찰 갈래보다 이른 주면 래퍼가 `exit 3` 으로 거부하므로 이 증상이 아니다 |
| `exit 2` 가 같은 주에서 **상주한다** | 멈춤이 아니라 **끝내지 못한 슬롯**이 되돌이다(원천이 총수를 말하고 그만큼 주지 않는다) | `m9-award-collection.md` §3.1 의 세 판독으로 사유를 가른다. `truncation_cause` 가 비었는데 `received < source_total` 이면 짧은 걷기이고 재실행이 처방이다. 같은 수가 반복되면 그 문서 §3.2 의 사각이다 |
| `exit 2` + 멈춤 줄 `budgetLimit=DAILY` | 하루 몫을 다 썼다 | 한 주의 바닥 호출이 14 인데 800 을 다 썼다면 쪽이 매우 많은 것이다. `slots=` 와 호출 수의 비를 보고(§16.5 ⑤) 하루 몫을 올린다 — 포털 한도 1,000 이 그 위의 상한이다 |
| `exit 8` | 원천이 차단했다(401·403) | 서비스 키의 **낙찰정보서비스** 활용 신청 상태를 본다(§16.1). 날이 바뀌어도 풀리지 않는다 |
| `exit 9` | 총 상한을 소진했다 | 그 주 디렉터리의 누적 호출이 `--calls-total` 에 닿았다. 다음 run 의 예산은 **같은 원장에서 seed** 되므로 매 run 이 즉시 멈춘다 — `--calls-total` 을 올린다(하루치의 10 배가 처방이다) |
| `exit 5` | 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다 | 손으로 띄운 러너·컨테이너를 찾는다. 래퍼의 잠금 둘을 지난 뒤의 결말이다 |
| `exit 3` + 「시작 주가 개찰 갈래의 허용 하한보다 이르다」 | `--first-week` 가 §15 보다 이르다 | 두 래퍼에 **같은 시작 주**를 준다(§16.2). 그 주는 표식이 영원히 서지 않는 자리다 |
| 정기 백업(06:40)이 미룸으로 울기 시작했다 | 이 갈래가 아침에 잠금을 쥐었다 | `OnCalendar` 이 §16.3 의 `14:30` 인지 본다. 아침 창에는 이 갈래가 들어갈 자리가 없다(그 절의 표) |
| 승격의 `promoted` 가 늘지 않는다 | 적재는 됐지만 그 공고가 개찰 갈래의 **확정 표본 밖**이다 | 설계된 결말이다 — 낙찰 원문은 창 전체를 받고 승격은 표본만 올린다(`m9-award-collection.md` §4 의 알려진 제한). 표본 밖 공고의 낙찰자를 화면에 띄우는 것은 별 slice 다 |

### 16.9 재승격 — 낙찰 원문을 canonical 로 올리는 패스 (M16/16A2 · verifier F-1)

**왜 따로 있는가.** 평시 승격은 공고주 W 를 `.promoted` 로 마감하면 그 주를 다시 읽지 않는다. 낙찰 수집은
개찰 완결 표식이 선 뒤에 그 주를 걷으므로 **언제나 그 마감 뒤**에 적재한다 — 그래서 평시 승격만으로는
낙찰 칸이 영구히 빈다(실측: 모의 60 주 × 캠페인 속도 세 판에서 canonical 에 닿는 행 **0**).

**승격 러너는 바뀌지 않았다.** 같은 러너·같은 인자·같은 실행 상태 디렉터리(`opening/<주>`)로 그 주를
**한 번 더** 돌린다. 올라가는 이유는 세 겹이다 — ⓐ 승격의 읽기 축 집합에 낙찰 축이 있다 ⓑ 승격 항목의
관측 시각이 **기여한 행의 최댓값**이고 낙찰 행이 늦으므로 멱등 술어와 upsert 의 신선도 조건을 둘 다
지난다 ⓒ canonical 의 낙찰 칸 트리거는 **빈 칸을 채우는 UPDATE 를 막지 않는다**(값이 있는 자리를 비우는
것만 막는다).

**고르는 주.** `<주>.promoted` 가 있고 `<주>.award-promoted` 가 **없으며** 그 주를 덮는 낙찰 주
`W..W+k` 의 `award-list/<X>.complete` 가 **전부** 선 가장 이른 주다. `k` 는 `--award-cover-weeks`
이고 **5 ~ 26** 이며 기본이 5 다(16A 성숙 실측: 용역의 개찰 지연 p95 가 29 일 ≈ 4.14 주 — 그보다 작은
k 는 늦게 개찰된 공고의 낙찰 칸을 **조용히** 빠뜨린다). **주마다 한 번이다** — 그 뒤에 확정된 낙찰자는
놓친다(`OPEN-16A2-AWARD-WINNER-MATURITY`).

**큰 k 는 「더 안전」이 아니다**(상한이 있는 사유). 재승격은 덮는 주가 **전부** 완결인 뒤에만 돌므로
k 가 커질수록 아무것도 올리지 않는 날이 길어지고, 그 무작동은 매일 `exit 0` 이라 **경보가 울지 않는다**.
더 센 쪽도 있다: 승격의 읽기는 **보존 창** 안의 원문만 보므로 재승격이 그 창보다 늦으면 그 주의 낙찰
원문이 **영구히** 빠진다. 상한 26 주는 그 창(1년 ≈ 52 주)의 절반이다.

**캠페인이 끝나면 마지막 k 주는 재승격되지 않는다**(verifier r2 R2-5). 그 주들을 덮을 `W+k` 의 낙찰
완결 표식이 서지 않기 때문이다 — 캠페인을 멈출 때 마지막 k 주의 낙찰 칸이 빈 채로 남는다. 그때의
처방은 `--award-cover-weeks` 를 **그 주까지 덮이는 값으로 낮춰** 손으로 한 번 더 돌리는 것이고(하한
5 가 그 바닥이다), 그래도 남는 주는 낙찰 수집을 그만큼 더 돌려 표식을 세우는 것이다.

**정책 개정과 겹칠 때 — 재승격은 `reference-date` 를 오늘로 쓴다**(`OPEN-16A2-REPROMOTE-POLICY-EPOCH`).
평시 승격과 재승격 사이가 약 `k` 주이고 그 사이에 **수집 정책 개정이 발효되면** 마감한 주의 정책 유래
칸이 새 정책으로 다시 derive 되어 덮인다(upsert 의 `COALESCE` 는 비지 않은 값을 교체한다). 그래서
**정책 개정을 발효시키는 PR 은 재승격 대기 주가 있는지 본다** — 있으면 그 주들을 먼저 재승격으로
마감시키거나, 개정의 발효일을 그 뒤로 둔다. 대기 주를 세는 자리는 아래 두 표식의 차집합이다.

```bash
ls -1 /var/lib/bidvector-v2-run-state/opening/*.promoted | wc -l
ls -1 /var/lib/bidvector-v2-run-state/opening/*.award-promoted | wc -l
```

**평시 갈래는 낙찰 갈래의 상태를 읽지 않는다.** 표본 시계를 낙찰 계정에 묶지 않는 결정이다(낙찰 쪽이
차단되거나 멈춰도 개찰 승격은 그대로 선다). `--award-cover-weeks` 를 `--repromote` 없이 주면 **거절**한다.

```bash
cd <저장소>
./tools/prod-opening-promote.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --promote-mem 4g --heap 3g --repromote --award-cover-weeks 5
echo "exit=$?"
```

```ini
# /etc/systemd/system/bidvector-opening-repromote.service
[Unit]
Description=bidvector 개찰 결과 재승격 (낙찰 원문 · 일회 러너)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# 평시 승격 unit 과 **같은 러너·같은 인자**에 `--repromote` 와 `--award-cover-weeks` 둘만 더한다.
# 그 둘을 지우면 그 순간부터 평시 갈래이고 argv 가 §15.3 의 것과 같아진다 — 되돌림이 그 한 줄인 사유다.
ExecStart=<저장소>/tools/prod-opening-promote.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --first-week 2026-W41 --maturity-lag 28 --promote-mem 4g --heap 3g --repromote --award-cover-weeks 5
# 평시 승격과 **같은 값**이다(같은 러너·같은 읽기 범위 — 소요는 표본 수가 정한다).
TimeoutStartSec=1h
TimeoutStopSec=1m
# 일회 컨테이너 이름은 평시와 **같다**(같은 래퍼다). 두 unit 이 겹칠 수 없는 것은 시각(05:30 ↔ 15:30)과
# 운영 잠금 둘이 함께 든다 — 겹치면 뒤엣것이 `exit 4`(미룸)로 물러선다.
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-opening-promote >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-opening-repromote.timer
[Unit]
Description=bidvector 개찰 결과 재승격 — 하루 한 번(낙찰 수집 뒤)

[Timer]
OnCalendar=*-*-* 15:30 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**왜 15:30 인가.** 낙찰 수집(14:30)의 최악 종료가 `TimeoutStartSec=35m` 로 **15:05** 이고, 그 뒤로 운영
잠금을 쥘 수 있는 unit 은 개찰 수집(00:30) 하나다 — 15:30 + 1h = 16:30 까지 다 들어간다. **같은 unit 에
둘째 run 을 붙이지 않는 사유**: 평시 승격은 05:30 + 1h 라 둘째 run 이 붙으면 상한이 2h 가 되어 06:40
정기 백업(그 unit 은 미룸이 **경보로 운다** — §8.7)과 07:10 아침 사슬을 침범한다. 그리고 15:30 이면
**같은 날** canonical 에 닿는다.

```ini
# /etc/systemd/system/bidvector-opening-repromote.service.d/10-defer.conf
[Service]
# `4` 는 잠금 경합(설계된 정상)이고 `2` 는 `SAMPLE_NOT_CONFIRMED` 다 — 재승격이 고르는 주는 평시가
# 마감한 주이므로 `2` 는 서지 않아야 하지만, 보존 창이 지나 표본이 읽히지 않는 날이 그 꼴이다(§16.8).
SuccessExitStatus=2 4
```

```ini
# /etc/systemd/system/bidvector-opening-repromote.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**활성화(§16.5 ⑥ 의 자리).** ① unit 네 파일을 깐다(service · timer · drop-in 둘) → `daemon-reload`
② **손으로 한 번** 위 명령으로 돌린다 — 낙찰 수집이 `k+1` 개 주를 끝내기 전이면 「재승격할 주가 없다」로
`exit 0` 이고 그것이 정상이다 ③ 타이머를 켠다
(`sudo systemctl enable --now bidvector-opening-repromote.timer`) ④ 첫 재승격 run 의 결말 줄에서
`promoted=` 가 **0 보다 큰지** 본다 — 그 수가 이 갈래의 값이 canonical 에 닿은 유일한 증인이다.

**끄는 법**: `sudo systemctl disable --now bidvector-opening-repromote.timer`. 평시 승격은 그대로
돌고(두 unit 이 독립이다) 낙찰 원문은 적재만 된다.

**어긋날 때**

| 증상 | 뜻 | 처방 |
|---|---|---|
| 매일 「재승격할 주가 없다 — 평시 승격이 아직 주 `<주>` 를 마감하지 않았다」 | 평시 승격이 그 주에 닿지 않았다 | §15.9 로 간다(재승격은 평시를 앞서지 않는다) |
| 매일 「재승격할 주가 없다 — … 낙찰 주 `<주>` 가 아직 미완이다」 | 낙찰 수집이 덮는 주에 닿지 않았다 | 정상이다(첫 재승격은 `k+1` 개 주 뒤다). 오래 멈춰 있으면 §16.8 |
| `promoted=0` 인 재승격 run | 그 주의 표본 공고에 낙찰 원문이 없다 | 낙찰 수집의 그 주 결말 줄에서 `received`·`stored` 를 본다(§16.5 ⑤). 표본 밖 공고의 낙찰 원문은 올라가지 않는다(설계) |
| `exit 2`(`SAMPLE_NOT_CONFIRMED`) | 그 주의 확정 표본을 읽지 못했다 | 보존 창이 지나 원문이 마스킹됐을 수 있다 — `k` 가 보존 창보다 길면 그 꼴이다 |
| `exit 7` + 러너 `137` | cgroup OOM | `--promote-mem` 를 올린다(§15.9 와 같은 처방) |
## 17. 가격 경로 shadow — 켜기 · 끄기 · 읽기 (M16/16E)

**무엇이 도는가.** 평가 **커밋** run(§「주기 실행」의 러너가 부르는 그것)이 후보마다 가격 경로 단계
(경쟁 표본 조회 → 예측 호출)를 ml-serving 에 따로 묻고 그 답을 `ml_shadow_prediction` 에 적는다.
**판정은 바뀌지 않는다** — 알림 요청과 화면의 판정은 ML 없는 경로의 것 그대로다(16C D-16C-1). 그래서
이 축의 장애는 「알림이 틀린다」가 아니라 「기록이 쉰다」다.

| 축 | 자리 |
|---|---|
| 켜기 여부 | **운영 compose 의 리터럴** `BIDVECTOR_ML_SHADOW_ENABLED: "true"`(운영 env 파일에 키가 **없다**) |
| 주소 | 운영 compose 의 리터럴 `ml-serving:50051`(둘 다 운영자가 고르지 않는다 — `docker/compose.prod.yaml` 머리말 ④) |
| 서비스 | `ml-serving`(기본 기동 · 반입이 기다리지 않는 **기록 축** §3 · `mem_limit` §10) |
| 기록 표 | `ml_shadow_prediction`(추가 전용 — UPDATE·DELETE 가 트리거로 거부된다) |
| run 끝 줄 | `evaluation-commit shadow attempted=… predicted=…`(마침 줄 **뒤**에 따로 선다) |

**끄는 법은 env 가 아니라 PR 이다**(M16/16E D-1 · 수정 r1). 운영 env 파일에 그 키를 두지 않았으므로
운영자가 host 에서 끌 자리가 없다 — 끄려면 ⓐ 그 release 를 되돌리거나 ⓑ 운영 compose 의 그 리터럴을
`"false"` 로 바꾸는 PR 을 낸다(그 PR 은 `tools/prod-env.sh` 의 「리터럴이 true 다」 단언도 함께 고친다).
그렇게 둔 사유 셋: 배선 조건이 `havingValue = "true"` 하나라 **오타 한 자가 조용한 꺼짐**이고 · 키가
늘면 운영자의 운영 env 편집이 반입의 선행 걸음이 되며 · 그 키는 **그것을 모르는 이전 release 로의
되돌림을 preflight 에서 막는다**(키 집합 등식).

**긴급 스위치가 필요 없는 사유 — 하나다.** shadow 는 판정·알림·화면에 들어가지 않는다(16C D-16C-1).
그래서 급히 꺼야 하는 **판정** 거동이 없다. 서빙이 죽어 있어도 평가 run 은 `--no-deps` 로 선다.

**서비스를 내리면 멈추는 것은 예측 호출이다 — 기록은 멈추지 않는다.** 가격 경로는 **표본 조회를 먼저**
하고, 예측이 미가용이어도 그 결말(`PredictionUnavailable`)이 **행으로 적힌다**. 그래서
`stop ml-serving` 뒤에도 후보마다 **표본 조회 한 번과 행 쓰기 한 건**이 평가 run 에 남는다(회로가 열린
뒤에는 호출만 사라진다 · 후보 상한은 `BIDVECTOR_APP_CANDIDATE_CAP`).

**그래서 남는 긴급 시나리오가 하나 있다 — 판정이 아니라 run 비용이다.** 평가 run 이 느려지거나 DB
부하·기록 표 증가가 문제가 되면, **서비스를 내리는 것으로는 그 몫이 멈추지 않는다.** 그 몫까지 멈추는
길은 **PR + 새 release** 다(배선을 끄거나 되돌린다). **host 에서 compose 를 고쳐 `up -d` 하는 길은
없다** — §3 의 반입 preflight 가 「HEAD == manifest `git_sha` · 추적 파일 변경 0」을 요구하므로 더티
트리는 주기 러너 전부를 전제 실패(3)로 세운다. 그 run 하나만 끄는 코드 처방 후보는
`OPEN-16E-SHADOW-KILL-SWITCH` 다(평가 래퍼가 Spring 인자로 덮는 한 줄 — 아직 없다).

**ml-serving 을 내려야 할 때**(메모리 압박 등 — 위 문단대로 **기록은 남는다**). compose 파일 셋을 손으로
적지 않는다 — 호출의 단일 출처를 source 해서 쓴다(§12 의 운영 계정 블록과 같은 꼴).

```bash
cd <저장소>
(
  set -euo pipefail
  . tools/prod-env.sh
  ENVF=/etc/bidvector-v2/prod.env S=/var/lib/bidvector-v2
  rel="$(cat "$S/current" 2>/dev/null || true)"; _prod_valid_tag "$rel" || { echo "반입 기록이 손상됐다"; exit 3; }
  export BIDVECTOR_RELEASE_TAG="$rel"
  "${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF" stop ml-serving
)
```

평가 커밋 run 은 `run --rm --no-deps` 라 **그래도 선다**(그 run 의 shadow 계수가 전량 미가용으로
찍히고 **행은 그대로 쌓인다** — 위 문단). `tools/prod-health.sh` 는 그때 **「보고:」 줄**로 말하고
**종료 코드를 붉히지 않는다**(수정 r1 — 기록 축은 막는 집합이 아니다). 반입도 같은 갈림을 지나므로 이
상태에서 반입이 멈추지 않는다.

**내려 둔 것은 다음 반입이 다시 띄운다**(§3 의 기록 축 줄 — `up -d ml-serving` 은 기다리지도 않고
**성공하면 아무 말도 하지 않는다**). `restart: unless-stopped` 라 재부팅·데몬 재시작은 넘기지만 반입은
넘기지 못한다. 반입을 넘겨 내려 두어야 하면 **그 release 의 PR 에서 결정한다**(compose 에서 그 서비스를
빼거나 shadow 를 끈다). 수동으로 다시 띄우는 것은 같은 블록의 `stop` 을 `up -d` 로 바꾼 것이다.

**읽는 법.** 16B 의 읽기 전용 질의가 정본이다. 「낙찰 확률」을 화면에 쓰지 않는다는 결정(D-ML-4)은
그대로이고, 이 표를 읽는 것은 16B·16F 뿐이다.

**ml-serving 의 code version 칸은 `6c-local` 이다**(알려진 제한). `ML_ENGINE_CODE_VERSION` 이
`docker/compose.yaml` 의 리터럴이고 운영 덧쓰기가 그것을 덮지 않는다. 오늘 그 값이 닿는 자리는 응답의
`ModelRelease.code_version` 하나이고, release 대조는 `release_id`·`artifact_checksum` 만 보며
`ml_shadow_prediction` 에는 그 칸이 **없다** — 거동·기록 영향이 0 이라 16E 가 값을 고치지 않았다.
운영 단계로 바뀔 때 함께 정한다.

## 18. 표본 충족 계기판 — unit · timer · 읽는 법 (M16/16B)

「지금 표본이 관문까지 얼마나 남았는가」를 매일 같은 수로 낸다. 관문을 넘는 날을 사람이 세지 않게 하는
것이 이 갈래의 목적이고, 16F(채점)는 이 수가 통과를 알릴 때 열린다.

**이 갈래는 읽기만 한다.** 쓰기 0 · 마이그레이션 0 · 조달청 호출 0(서비스 키 env 를 요구하지 않는다) ·
실행 상태 디렉터리 0. **읽기 전용 트랜잭션은 키 스캔 연결 하나**에 걸린다 — 행마다 하는 복원은 풀의
별도 연결에서 돌고, 그 쪽의 쓰기 0 은 **쓰기 멤버가 없는 읽기 port 둘**과 「배선이 저장소 타입을 짓지
않는다」가 진다(트랜잭션이 아니라 타입이 닫는다).
그래서 끊긴 run 이 되돌릴 것을 남기지 않고, 다음 run 이 처음부터 다시 센다.

**관문 문턱은 사본이 아니다.** 러너는 483·3 을 갖지 않는다 — 래퍼가 **반입 트리**의 백테스트 정책
파일을 일회 컨테이너에 읽기 전용으로 걸고 경로만 넘기고, 러너가 그 파일에서 `verdict.min_window_rows` ·
`verdict.min_window_count` 를 읽는다. 그 파일 이름도 래퍼가 짓지 않는다: 엔진이 출하하는 판
(`SHIPPED_STRATEGY_BACKTEST_POLICY_VERSION`)에서 유도한다. 읽지 못하면 **재지 않는다**(fail-closed,
`exit 1`) — 기본값으로 물러서면 계기판이 자기가 만든 문턱에 대고 「통과」를 낼 수 있다.

### 18.1 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다. 깐 뒤에는 `systemctl start` 로 돈다(§15.2 와 같은 사유).

```bash
cd <저장소>
./tools/prod-sample-gauge.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2
echo "exit=$?"
```

인자는 셋뿐이고 둘은 필수다(`--project` 는 §14.2 와 같은 선택 인자). 창·문턱·커서 크기는 **인자가
아니다** — 창은 데이터가 정하고, 문턱은 정책 파일이 정하고, 커서 크기는 래퍼의 상수다.

### 18.2 unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-sample-gauge.service
[Unit]
Description=bidvector 표본 충족 계기판 (일회 러너 · 읽기 전용)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
ExecStart=<저장소>/tools/prod-sample-gauge.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2
# 소요는 **승격된 행 수**가 정한다 — 행마다 공고·개찰을 복원해 표본 자격 규칙을 부른다(N+1 조회 ·
# `OPEN-4B7-QUERY-INDEX` 와 같은 축). 20m 는 아침 사슬(07:10)과 겹치지 않는 안전판이고, 상한에 닿아
# 끊긴 run 은 **쓰기 0 이라 되돌릴 것이 없다**(다음 run 이 처음부터 다시 센다).
TimeoutStartSec=20m
TimeoutStopSec=1m
# 조건의 사유는 §9.2·§14.3·§15.3 의 같은 줄에 있다. 성공·`3`(전제 실패)·`4`(미룸)에서만 아무것도 하지
# 않는다 — 그 셋은 일회 컨테이너를 띄우기 **전에** 끝난 결말이다.
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-sample-gauge >/dev/null 2>&1 || true'
```

```ini
# /etc/systemd/system/bidvector-sample-gauge.timer
[Unit]
Description=bidvector 표본 계기판 — 승격 뒤 · 아침 사슬 앞

[Timer]
OnCalendar=*-*-* 06:10 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

```ini
# /etc/systemd/system/bidvector-sample-gauge.service.d/10-defer.conf
[Service]
# **미룸(4)은 실패가 아니다** — 잠금 경합이고, 승격이 아직 도는 06:10 이 그 꼴이다(승격의 상한은 1h).
# 계기판은 하루 늦어도 잃는 것이 없으므로(수는 다음 날 같은 자리에서 다시 난다) 그 결말을 울리면
# 경보가 매일 아침 온다. **`1`·`3`·`7` 은 빼지 않는다** — 문턱을 읽지 못한 run · 전제 실패 · 모르는
# 종료는 사람이 봐야 한다. `2` 는 뺄 것이 없다(러너가 그 값을 내지 않는다 — §18.3).
SuccessExitStatus=4
```

```ini
# /etc/systemd/system/bidvector-sample-gauge.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

**왜 06:10 인가.** 승격(05:30)이 그날의 행을 canonical 에 올린 **뒤**여야 계기판이 그날의 수를 센다.
승격의 상한은 1h 이므로 06:10 에 뜬 run 은 승격이 아직 도는 동안 프로젝트 잠금에서 **`exit 4`(미룸)**
로 조용히 비켜난다 — 계기판은 하루 늦어도 해가 없는 갈래이고(수는 다음 날 같은 자리에서 다시 난다)
그 비켜남이 승격·아침 사슬을 밀지 않는다. 아침 사슬(07:10)과는 한 시간 떨어진다.
**정기 백업(06:40)과도 겹치지 않는다** — 잠금을 늦게 쥐어도 상한 `20m` 이 `06:30` 에 run 을 끊으므로
06:40 에는 이미 놓았다. 그 unit 의 `SuccessExitStatus=` 는 비어 있어 미룸(`4`)이 **경보로 울고**,
그래서 이 갈래의 상한은 시각과 함께 고정이다(§16 의 아침 창 표). 오후 갈래(낙찰 수집 14:30 ·
재승격 15:30)와는 반대쪽 창이라 만나지 않는다.

### 18.3 종료 코드 — 래퍼의 것과 러너의 것

러너가 내는 것은 **둘뿐**이다(잠글 상태가 없어 `ALREADY_RUNNING`·`UNLOCKABLE` 이 서지 않고, 멈출
예산이 없어 `INCOMPLETE` 도 서지 않는다). 그 둘과 래퍼의 번역은 겹치지 않는다 —
`tools/prod-guards-check.sh` 가 그 집합 등식을 잰다.

| exit | 뜻 | 경보 | 처방 |
|---|---|---|---|
| `0` | **쟀다.** 관문 미달도 0 이다 — 통과 여부는 결말 줄의 `gateEstimatedPass` 칸이다 | 아니다 | 없다 |
| `1` | 러너 실패 — `GATE_POLICY_*`(문턱을 읽지 못했다) 또는 저장소 예외. **쓰기 0** | 운다 | 결말 줄의 사유 토큰을 본다(§18.5) |
| `3` | 래퍼의 전제 실패(트리·manifest·잔존·여력·인자) | 운다 | 문면이 가리키는 자리를 고친다 |
| `4` | **미뤘다**(잠금 경합 — 승격·수집·반입이 도는 동안). 설계된 정상 | 아니다 | 없다 — 다음 run 이 센다 |
| `7` | 모르는 코드(`docker run` 자신의 실패 · 신호 · cgroup OOM 137). **쓰기 0** | 운다 | journal 의 그 줄을 본다 |

`0` 과 `4` 만 `SuccessExitStatus` 에 든다(§9.2 의 관례와 같다).

### 18.4 읽는 법 — 사람이 읽는 표와 기계가 읽는 한 줄

journal 에 두 가지가 나온다. 먼저 **표**(문턱 한 줄 · 개찰 주마다 한 줄 · 업무 대분류마다 한 줄),
그다음 **마지막 한 줄**이 전체 계수다. 계정도 공고 식별자도 원문도 싣지 않는다 — 수와 닫힌 열거값뿐이다.

```bash
journalctl -u bidvector-sample-gauge --since today --no-pager | grep -E 'sample-gauge |collection failed '
```

**실패 줄의 접두는 `collection failed` 다** — 형제 러너 셋과 같은 한 자리를 쓴다(그래서 위 grep 이
둘을 함께 본다). `sample-gauge ` 만 보면 `exit 1` 로 끝난 run 의 사유 줄이 보이지 않는다.

마지막 줄의 칸은 **닫힌 집합**이고 test 가 등식으로 잠근다(17K 가 그 줄을 읽는다). 읽을 때의 뜻:

- `promotedRows` = 승격된 개찰 행 수. **`noticeAbsent` + `openingVanished` + `judged` 와 같다**(항등식).
- `noticeAbsent` = 승격은 됐으나 공고 상세가 없는 행. 16A0 이 실측한 「승격 수 ≠ 상세가 찬 공고 수」의
  그 축이고, 자격을 재지 못한 행이므로 통과율의 분모에 들지 않는다.
- `eligible` · `eligibleRate` · `excluded*` = 표본 자격 통과 수 · 통과율 · **탈락 사유별 수**. 통과율은
  분모가 0 이면 `unmeasurable` 이다(0 으로 적으면 「표본 없음」과 「전부 탈락」이 같은 값이 된다).
- `divisionNotices*` · `divisionCoded*` = 업무 대분류별 공고 수와 **업종 코드가 찬** 수. 공사 쪽
  `divisionCodedConstruction` 이 0 에 머무르는 것이 `OPEN-6F9-ML-CATEGORY-CODE-SPACE` 의 영향이다.
- `openingWeeks` · `openingWeekCandidates` · `openingWeekLargest` · `openingWeekQualifying` =
  개찰 주의 수 · **관문 후보**인 창의 수 · 가장 큰 창의 크기 · 문턱을 넘은 **후보** 창의 수.
  **후보가 전체보다 적다**: 관문은 창마다 「그 주 시작 − embargo 보다 이른 개찰 행」을 요구하고 없으면
  그 창을 뺀다(`NO_HISTORY`). 그래서 캠페인의 **가장 이른 주들은 아무리 커도 후보가 아니다** — 지금
  정책(`window.days 7` · `window.embargo_days 7`)에서는 둘이고, 계기판은 그 수를 박지 않고 정책의 두
  값에서 유도한다. `openingWeeks` 와 `openingWeekCandidates` 의 차가 그 수다.
- `gateRemaining` = 관문까지 **남은 표본 수**. 가장 큰 **후보** 창 `gateMinWindowCount` 개의 부족분 합이고,
  창이 모자라면 없는 창은 0 에서 시작한다. `0` 이면 `gateEstimatedPass=true` 다.

**`gateEstimatedPass` 는 추정이다 — 판정이 아니다.** 이력 요구까지 넣었지만 계기판의 창은 여전히
관문의 창과 **같지 않다**: 백테스트는 7일 블록을 **가장 이른 개찰일에 정박**시키고(계기판은 ISO 주
경계로 자른다) 자기 제외(시행일 경계 · 하한율 밴드 밖 · 낙찰방법)를 **먼저** 걸고 센다. 그래서 이
칸이 참이 된 뒤에 여는 것은 16F 의 **실제 백테스트**이고, 판정문은 그 실행이 낸다.

**그 어긋남은 낙관 쪽으로만 간다 — 크기는 많아야 창 하나다.** 계기판의 후보 경계는 「가장 이른 개찰일
+ embargo 보다 늦은 첫 월요일」이고 관문의 경계는 「가장 이른 개찰일 + window + embargo」다. 그래서
계기판의 후보 구간이 **0~6 일 일찍** 시작한다(가장 이른 개찰일이 월요일이면 0 · 일요일이면 6). 뜻은
**계기판이 「통과」라 할 때 관문이 아직 아닐 수 있고, 그 반대는 이 축에서 생기지 않는다**는 것이다.
그러니 이 칸이 처음 참이 된 날은 **그 자리에서 16F 를 여는 날**이고, 백테스트가 `selected` 를 한 창
모자라게 내면 그 한 주를 더 기다린다(지금 문턱에서 창 하나는 483 행이다).

**계기판은 정책 파일의 네 칸만 읽고 그 파일의 유효성은 판정하지 않는다.** 엔진 로더는 미지 키를
거부하지만(`PolicyRejected`) 계기판은 그 검증을 하지 않는다 — 그 파일에 키가 하나 늘면 **관문은 돌지
못하는데 계기판은 수를 낸다**. 통과 칸이 참인 날 16F 를 열 때 그 실행의 로더 결과를 함께 본다.

### 18.5 어긋날 때

- **`exit 1` · 결말 줄이 `GATE_POLICY_FILE_UNREADABLE`** — 일회 컨테이너에 정책 파일이 걸리지 않았다.
  반입 트리에 `ml-engine/policy/` 가 온전한지 본다(§3 의 반입은 트리 전체를 옮긴다).
- **`exit 1` · `GATE_POLICY_KEY_MISSING` 또는 `GATE_POLICY_NOT_A_POSITIVE_INTEGER`** — 정책 파일의 판이
  바뀌었다. 그 두 키의 꼴을 보고, 판이 올라갔으면 `ml-engine` 쪽 출하 판과 함께 본다(래퍼는 그 판을
  유도하므로 따로 고칠 자리가 없다).
- **`exit 1` · `GATE_POLICY_WINDOW_DAYS_NOT_A_WEEK`** — 정책의 `window.days` 가 `7` 이 아니다. 계기판의
  창 축은 **ISO 주**라서 그 값이 바뀌면 계수가 관문과 조용히 갈린다 — 그래서 읽기를 **거절한다**(수를
  내지 않는 쪽이다). 처방은 둘 중 하나다: 그 판이 의도된 개정이면 **계기판의 창 축을 함께 고치는
  slice** 가 먼저다(이 갈래의 `OpeningWeek` 는 7일 고정이다), 아니면 정책 쪽 개정을 되돌린다.
- **`exit 1` · `GATE_POLICY_NOT_A_MAPPING`** — 그 파일이 YAML 매핑이 아니다(빈 파일 · 목록 · 반입 중에
  잘린 파일이 이 꼴이다). 반입 트리의 그 파일을 `head` 로 보고, 잘렸으면 §3 의 반입을 다시 한다.
- **`exit 3` · 「출하 백테스트 정책 판을 … 읽지 못했다」** — 엔진의 그 상수 꼴이 바뀌었다. 사본을 적는
  대신 래퍼의 유도를 고친다(사본을 두면 그 자리가 낡는다).
- **`exit 4` 가 며칠 이어진다** — 승격이 그 시각까지 잠금을 쥐고 있다. 승격의 소요(§15.9)를 먼저 본다.
  계기판의 timer 를 뒤로 미루는 것은 그다음이다.
- **`promotedRows` 가 늘지 않는다** — 계기판의 문제가 아니다. 개찰 수집·승격(§15)이 그 주를 올리고
  있는지 본다 — 16B 의 수는 그 갈래의 **증인**이다.
- **`exit 7` · `137`** — cgroup OOM 이다. 계기판은 행을 흘려 세지만 복원 경로가 공고마다 객체를
  만든다 — 그 run 의 `MemAvailable` 과 app 서비스의 한도를 함께 본다(쓰기 0 이므로 되돌릴 것은 없다).

### 18.6 끄는 법

```bash
sudo systemctl disable --now bidvector-sample-gauge.timer
```

러너 쪽을 끄는 법은 **설정 한 줄**이다 — `bidvector.sample-gauge.mode=once` 가 없으면 배선 전체가
올라오지 않는다(러너도, 읽기 어댑터도, 키 스캔도 서지 않는다). 그 줄은 래퍼가 일회 run 에만 주므로
상시 떠 있는 app 서비스에는 애초에 없다.

## 19. 운영 면허 요건 수집 — unit · timer · 활성화 (M17/17I)

업종제한이 걸린 공고의 **면허 요건 표**(`getBidPblancListInfoLicenseLimit02`)를 공고마다 한 번 받아
적재하는 일회 러너를 주기로 돌린다. 그 표가 채워지면 자격 판정이 「요건을 몰라서 `Uncertain`」 대신
사업자 면허와 요건을 맞대고 답할 수 있다.

**판정을 바꾸지는 않는다 — 이 갈래는 요건을 채운다.** 평가 경로와 제안 목록은 M17/17I 출하 배선에서
**기록 전용**(`LicenseEnforcement.RecordOnly`)이라, 요건이 들어와도 사용자에게 보이는 출력은 요건이
없을 때와 **바이트 단위로 같다**. 갈린 판정은 로그 한 줄(`license-shadow diverged …`)로만 남는다.
켜는 것은 그 설정 한 곳이고, 그 전환은 **이 slice 밖**이다(후속 slice 가 그 수를 읽고 결정한다).

**새 표가 없다 — 다만 마이그레이션은 0 이 아니다.** 요건은 V13 이 만든 표에 적히고, M19/19A 의 **V36** 이
그 표의 행 키를 자리 번호로 바꿨다. 이 갈래가 쓰는 자리는 그 표와 실행 상태 디렉터리뿐이지만, 되돌림의
대가는 그 마이그레이션이 정한다(§19.7 ⓑ).

**조회를 생략하는 공고가 있다.** 업종제한 플래그(`indstrytyLmtYn`)가 `N` 인 공고는 요건이 없으므로
서브콜 자체가 쿼터 낭비다. 다만 **이미 저장된 공고의 투영에는 그 칸이 없다**(이 slice 가 그 키를
필드 계약에 처음 등재했다) — 그래서 지금 이 갈래는 후보 전부를 조회 쪽으로 보내고, 그 칸을 읽어
쿼터를 아끼는 일은 `OPEN-17I-RESTRICTION-FLAG-READ` 가 받는다.

**후보는 마감 창 안의, 입찰할 수 있는 유효 차수이고 계정 전수의 전략으로 좁힌
집합이다**(M19/19B · 19E — 좁히기는 2026-12-26 의 반입부터다). 19B 의 성질 넷은 그대로다: 입찰할 수 있는 상태 · **그 공고번호로 수집된
가장 높은 차수** · 마감이 지금보다 뒤(끝을 포함하지 않는다) · 마감이 창 안(끝을 포함한다). 앞의 셋은
**평가 후보와 같은 술어**이고(문면이 한 자리다 — `JdbcOpenCandidateWindowTest` 가 출하 평가 포트와의
집합 등식으로 잰다) 넷째가 이 갈래만의 창 상한이다. 그래서 하루 몫은 **마감이 가까운 쪽부터** 쓰이고,
낡은 차수와 취소·종료된 공고에는 서브콜이 나가지 않는다.

**19E 가 다섯째 성질을 더한다 — 2026-12-26 에 반입됐다(`rel-c06c2b0d6c78`).** 닫히지 않은 계정 전수의 전략에서 유도한 사전
거르기 가운데 **하나라도 통과**해야 후보다(OR). 거르기는 평가가 쓰는 그 유도와 평가 후보 질의가 쓰는
그 SQL 자리의 것이고, 요건 수집용으로 다시 적지 않았다. 사전 거르기는 **넉넉한 쪽으로만 틀리므로**
판정이 읽는 공고 가운데 창 안의 것을 빠뜨리지 않는다 — 그래서 하루 몫이 **읽히는 공고**에 쓰인다.

**걸러진 공고가 뭉쳐 와도 걷기는 창 끝까지 간다** — 두 거르기가 **둘 다 질의에 있어** 쪽이 빽빽하게
오기 때문이다(`RequirementCandidateNarrowingE2ETest` 가 그 판을 든다: 살아 있는 후보 둘 사이에 걸러질
공고를 쪽 크기보다 많이 심되 **절반은 모집단 술어가 · 절반은 계정의 전략이** 떨구게 두고, 마지막
후보까지 호출이 가는 것을 호출 목록으로 단언한다).

**run 마다 꼴 줄 하나가 선다 — 그리고 좁힐 수 없으면 돌지 않는다**(19E). 시작 줄 뒤 · **첫 쪽을 청하기
전에** `requirement-collection narrowing accounts=… narrowed=… fullScan=… admitsNothing=…` 한 줄이 선다.
읽은 계정 수와 갈래 셋(좁히는 · 전건 · 아무것도 통과시키지 않는)의 수뿐이고 계정 키도 전략의 낱말도
싣지 않는다. 계정 전수나 어느 계정의 전략을 읽지 못하면 그 run 은 **한 호출도 내지 않고** 실패 줄
(`requirement-collection failed cause=…`)로 끝나고 **꼴 줄은 서지 않는다** — 계정을 잃은 run 이 「끝까지
걸었고 후보가 0」과 같은 줄로 끝나지 않게 한 것이다. 마침 줄의 계수와 종료 코드의 판독은 §19.6 그대로다.

**알려진 제한 셋.** ① 닫히지 않은 계정이 없거나 전부 전략 행이 없으면 후보가 0 이다 — 실패가 아니라
값이고 그 run 은 정상 종료한다(꼴 줄의 `accounts` 와 `admitsNothing` 이 그 상태를 가른다). ② 사전
거르기는 제외 축 둘(제외 지역·제외 낱말)과 예산 한계 둘을 **내리지 않는다** — 그 축으로 떨어질 공고도
후보에 남는다(넉넉한 쪽이라 요건을 빠뜨리지는 않는다). ③ 전략은 **run 마다 계정마다 한 번** 읽힌다 —
걷는 도중 전략이 바뀌어도 그 run 의 후보 집합은 움직이지 않는다(다음 run 이 받는다).

**이 갈래의 모집단은 2026-12-21 에 처음 셌다**(아래의 조사 질의 · 첫 손 실행 직전 · 창 30 일 · 전략으로 좁히기 전). 19B 앞의
조건(마감 구간 하나)으로 센 후보가 8,138 이고 19B 의 조건까지로 센 후보가 **7,037** 이다(19E 의 전략 축은 그 수에 없다) — 빠진
1,101 은 낡은 차수 739 와 입찰할 수 없는 상태 362 로 갈리고(둘에 함께 걸린 행 0 · 하한의 한 점 0)
잔차는 0 이다. 그 가운데 요건이 이미 적힌 것은 0 이었다. **그 시각의 읽기다** — 창이 날마다 움직이고,
그 실행의 출력은 저장소에 없다(운영 읽기다). 그 앞에 가졌던 수들은 **17B census
의 것**이고 조건이 다르다(상태 `Open`·`Renoticed` 와 마감 **하한**으로 셌고 차수 축과 창 상한이 없다):
열린 공고 ≈5,346 · 전략 사전 필터 통과 568 · 일 신규 ≈1,422(17F census 외삽), 전부 2026-12-02 의
**다른 질의**다 — 조건도 다르고 그 사이 19 일치 수집이 더해졌다. 참고치로만 읽는다(두 수를 맞대지 않는다).

하루 몫 300 은 **전략으로 좁히기 전의** 그 모집단을 한 run 에 담지 못하고(그래서 좁히기 전의 코드에서는 **마감 우선의 부분 적재**였다),
일 신규가 하루 몫보다 많으면 창 전체가 채워지는 상태는 오지 않는다. **좁힌 뒤의 적체는 다른 수다** —
2026-12-25 에 한 번 쟀고(조사 질의 · 한 단면 · 연말의 이레) 창 안의 통과 집합 323 가운데 적히지 않은
것이 312, 그 이레에서 하루 유입이 가장 많은 날이 109 였다. 같은 식으로 이틀 ~ 사흘이다. **반입하는
날(2026-12-26)에 다시 쟀다** — 323 가운데 적히지 않은 것이 283, 그 이레에서 가장 많은 날이 77 이었고 같은 식으로
이틀째다(두 단면 다 연말의 이레다 — 수는 `reports/evidence/m19/19e/commands.md` 의 「운영 읽기」 절 둘에 있고, 반입 뒤에
무엇을 기다리는가는 `milestone-19.md` 의 19E 절 완료 조건 4 가 든다). **반입 뒤 첫 정기 run(2026-12-27 08:10)이 후보를 끝까지 걸었다** — 후보 323 ·
요건이 이미 있는 것 40 · 조회 283 · 적은 것 283 · `unavailable=0` · `budgetExhausted=false` · `halted=NONE` 이고 꼴 줄은
`accounts=2 narrowed=1 fullScan=0 admitsNothing=1` 이었다(한 run 의 수다 — 그 뒤의 유입과 다음 run 들은 이 문장이 말하지 않는다). **좁히기 전의 모집단이 며칠에 차는가는 재지 않은 채
끝났다** — 7,037 ÷ 300 은 유입을 빼고 센 수라 그 답이 아니다. 하루 사건은 통과 집합 조사 질의
(`tools/census/requirement-pass-set-census.sql`)가 이레치를 날별로 낸다(2026-12-25 와 12-26 에 돌렸다) — 좁히지 않은 수의
새로 수집 · 창으로 미끄러져 듦 · 마감과 통과 집합의 유입 · 마감이다(같은 evidence 절). 아래의 조사 질의는 그 앞의 것이다 — **날을 두고 다시
돌리면** 19B 의 조건까지의 남은 수
(`D.after_remaining`)와 적힌 수(`D.after_stored`)가 함께 나오고 그 조건까지의 진도는 그 둘로 선다(전략으로 좁힌 이 갈래의
진도는 아니다 — 그쪽은 통과 집합 조사 질의의 E 절이다). **일 신규를
떼어내려면 축이 하나 더 든다** — 두 날의 차는 유입에서 이탈(마감이 지나 창을 나간 몫)을 뺀 수다. 마침
줄은 그 수를 내지 않는다: `candidates` 는 그 run 이 **질의한 쪽들의 후보 수 합**이라 상한에서 멈춘 run 에서는 모집단이
아니고(§19.6), `alreadyStored` 는 마감이 지나 창을 나간 행만큼 줄기도 한다. 마침 줄에서 읽을 수 있는
것은 **끝까지 걸었다는 표지**다 — `budgetExhausted=false` 이면서 `halted=NONE` 인 run 이 그 날 창을
끝까지 걸었다. 전략 통과 집합과의 **겹침은 마침 줄로는 재지 못한다** — 좁히기 전의 run 에서는 `candidates`·`fetched` 두 계수에 전략 통과 여부가 없어 둘이
같아도 교집합은 0 부터 전건까지 가능했다. 좁힌 뒤의 run 에서는(꼴 줄의 `fullScan=0`) 두 계수가 사전 거르기를 지난 공고의 수이지만, 판정이 그 요건을
읽었는가는 여전히 계수에 없다. 조사 질의로 잰 단면은 셋이고 전부 좁히기 전의 코드가 적은 것이다: 2026-12-24
16:44 에는 평가 모집단 ∩ 저장된 요건이 0 이었고(`reports/evidence/chore/census-eval-overlap-20261224/commands.md`),
12-25 에는 창 안의 통과 집합 323 가운데 요건이 적힌 것이 11, 12-26 의 반입 앞 단면에는 평가 모집단 5,607 가운데 요건
헤더가 있는 것이 600 이고 그 가운데 통과 집합(근사)에 드는 것이 40 이었다(`reports/evidence/m19/19e/commands.md` 의 「운영
읽기」 절 둘 — 뒤의 두 단면은 휴일을 낀 날의 것이다). 반입 뒤의 단면은 아직 없다.

**세는 법은 한 줄이다**(§14.5 ④-b 와 **같은 통로** — 조사 전용 읽기 역할이고 보내는 바이트는 커밋된
blob 이다). 첫 실 run 전에 한 번 셌고(위의 수) 타이머를 켠 뒤 다시 셀 때도 같은 줄이다 — 반입된 트리에서:

```bash
bash tools/census/run-readonly.sh tools/census/requirement-candidate-census.sql
```

**판독은 네 절이다.** `A.window_days` 가 운영 래퍼에 넘기는 창 일수이고, `B.before` 가 **19B 앞의 조건**
(마감 구간 하나뿐)의 수, `B.after` 가 **19B 의 조건까지 좁힌** 수다(전략 축은 이 질의에 없다 — 아래 문단). `C.*` 가 그 차를 사유로 나누고 `C.residual` 은
**0 이어야 한다** — 0 이 아니면 분해가 틀렸고 그 실행의 수를 쓰지 않는다. `D.after_remaining` 이 **그 조건까지의** 후보 가운데 아직
받지 않은 수다(하루 몫으로 나눈 값은 유입을 뺀 수라 「며칠」의 답이 아니다 — 위 · 전략으로 좁힌 집합의 남은 수는 통과 집합
조사 질의의 E 절이다).
**그 줄들이 나오지 않으면 측정 실패다**(0 으로 읽지 않는다) — 통로가 `4`
로 서면 **자세를 재지 못했다**는 뜻이고(조사 전용 역할이 없거나 접속이 거절된다 · 조사 질의 접속
0 회), 그 처분은 §20.4 의 종료 코드 표가 든다.

**뒤 수는 평가 후보 수가 아니다** — 평가 쪽에는 마감 상한이 없고(창 30일이 이 갈래에만 있다) 전략
사전 거르기가 이 질의에는 없다. 두 수를 맞대지 않는다. **2026-12-26 의 반입부터는 이 갈래의 후보 수도 아니다** — 이 갈래가
걷는 후보는 그 뒤 수를 계정 전수의 전략으로 다시 좁힌 집합이고(위의 다섯째 성질), 그 집합의 남은 수는 통과 집합 조사
질의(`tools/census/requirement-pass-set-census.sql`)의 E 절이 근사로 낸다. 예외는 꼴 줄의 `fullScan` 이 0 이 아닌 run 이다 —
감시 조건을 두지 않은 계정이 하나라도 있으면 좁히는 식이 언제나 참이라 그 run 의 후보는 뒤 수의 조건 그대로다(어느 쪽인지는
그 run 의 꼴 줄이 말한다).

후보를 전략 통과 집합으로 좁히는 일 — 그래야 하루 몫이 **읽히는 공고**에 쓰인다 — 은 M19/19E 가
받았다(**2026-12-26 에 반입됐다**: 위의 다섯째 성질과 꼴 줄은 그 뒤의 run 부터 운영에 선다 — 첫 정기 run 은 12-27 08:10
이었고 그 run 에서 「후보를 끝까지 걸었다」는 표지가 섰다 — 위 머리말). 남은 것은 겹침의 뒤 단면이고, `OPEN-17I-CANDIDATE-NARROWING` 의 행이 그것을 든다.

### 19.1 선행 — 실행 상태 자리 · 서비스 키 (한 번)

**새로 만들 것이 없다.** §14.1 이 세운 **같은 root** 를 쓰고, 래퍼가 그 아래
`requirement-fill/<YYYY-MM>` 를 만들어 그 한 자리만 붙인다 — 공고 갈래의 `notice-list/<YYYY-MM>` 와
**같은 꼴**이다(달 축이고, 주 축이 아니다). 갈래 이름은 래퍼 안의 **상수**이고 인자가 아니다.

**서비스 키 env 도 §14.1 의 그 파일이다**(키는 하나다 — `bidvector.koneps.service-key`). 다만 조달청
활용 신청이 **입찰공고정보서비스의 면허제한 목록 오퍼레이션**에 승인돼 있어야 한다 — 승인되지 않은
키로 돌면 원천이 차단으로 답하고 그 run 의 계수가 `unavailable` 로 선다(§19.6).

```bash
# §14.1 이 이미 만들었다 — 확인만 한다.
stat -c '%U %g %a' /var/lib/bidvector-v2-run-state # deploy 10001 2700
```

**`requirement-fill/<달>` 은 래퍼가 만든다 — 손으로 만들지 않는다.** 모드는 §14.1 과 같은 수다
(갈래 `2700` · 달 `2770`).

### 19.2 첫 실 run 전 — 응답 필드 사전 확인 (한 번, 운영자)

**이 절차를 건너뛰고 상한을 크게 주지 않는다.** 저장소에는 이 오퍼레이션의 **실 응답 표본이 0** 이고
(개발·테스트가 전부 합성 응답이다) 2026-11-03 개편 뒤 응답 필드가 그대로인지는 **실 호출 없이는
모른다**(`OPEN-M9-PORTAL-02-SPLIT-OPERATIONS`). 바뀐 응답을 상한만큼 받으면 그 호출이 전부
`unparsableRows` 로 적힌다.

절차와 판독 기준은 `docs/runbook/m6-6g-real-collection.md` §「오퍼레이션 사전 확인」과 **같다** —
여기서 더하는 것은 **축 하나**다.

1. 그 절의 호스트 점검과 「수집 실행이 돌지 않는 창」 확인을 먼저 한다.
2. **`getBidPblancListInfoLicenseLimit02` 를 `numOfRows=20` 으로 1 회**(원장 밖 `curl`, 키는 환경에만
   두고 공고 식별자는 적지 않는다). **호출은 한 번이고 쿼터 산수는 그대로다** — 바뀌는 것은 그 한
   응답이 싣는 **항목 수**다. 한 공고의 제한은 제한그룹·순번 축으로 **여러 항목**에 오므로(그래서 이
   갈래의 쪽 크기가 999 다) 항목 하나짜리 표본으로는 아래 판독을 **가를 수 없다**.
3. **판독 — 단위를 먼저 가른다.** 단위가 셋이다: **공통 축 셋은 항목마다**(아래) · 요건 축
   「적어도 하나」는 **응답 단위**(한 항목이 두 칸을 다 실을 이유가 없다 — 수정 라운드 2 · cr r2 N-1
   에서 둘을 한 항목에 함께 요구해 `numOfRows=1` 표본이 **영구 no-go** 였다) · 중복 금지는
   **항목 쌍**이다.
   - 봉투: `response.header.resultCode` == `00`.
   - **공통 축 키**(**항목마다** · 셋이 다 있고 **비어 있지 않다**): `bidNtceNo` · `bidNtceOrd` ·
     `lmtSno`. **합집합으로 읽지 않는다**(수정 라운드 4 · Codex r3 medium): 거동은 항목 단위이고,
     일부 항목만 그 셋을 싣는 **섞인 응답**은 합집합으로는 통과하면서 **빠뜨린 항목이 수집 경계에서
     떨어지고**(COL-01) 잃은 행이 있는 배치라 그 공고가 `CollectionFailed` 로 적힌다 — 그 뒤는
     아래와 같다(적힌 실패 헤더 때문에 다음 run 의 후보에서도 빠진다). **키 존재만으로도 모자라다**:
     값이 빈 문자열이거나 공백뿐인 것도 COL-01 의 「없음」이다(소스에서 확인했다). 그래서 적는 수는
     존재 여부가 아니라 **그 셋 중 하나라도 비거나 없는 항목의 수**이고, 그 수가 **0 이어야** go 다.
     음성 대조로 읽는다 — **한 항목만 셋을 싣고 나머지는 빠뜨린 표본은 no-go** 이며, 합집합으로
     읽으면 그 표본이 go 로 보인다.
     **셋**인 사유는 거동이다(수정 라운드 3 · cr r3 R3-1 · Codex r2 high — 소스에서 확인했다) —
     `bidNtceNo` 가 없으면 요청↔응답 대조가 깨져 그 공고가 불일치로 서고, **`bidNtceOrd` 가 없으면
     그 행이 수집 경계에서 떨어져**(공고번호·차수 둘 중 하나라도 비면 COL-01 로 탈락) 잃은 행이 있는
     배치가 되어 그 공고가 **`CollectionFailed`** 로 적히며, `lmtSno` 가 없으면 그 행을 가리킬 이름이
     없어 같은 결말이다. 세 칸 가운데 하나라도 빠진 응답은 **적을 것이 없고**, 적힌 실패 헤더 때문에
     그 공고는 다음 run 의 후보에서도 빠진다. 없어진 키 수와 새로 생긴 키 수를 **계수로** 적는다
     (원문·공고 식별자 없이).
   - **`lmtGrpNo` · `rgstDt` 는 유무를 계수로 적는다**(어긋남이 아니다). 조달청 문서가 필수로 적는
     것은 `bidNtceNo` 하나이고 두 칸의 실제 유무는 미측정이다. 거동은 둘 다 부재를 **받는다**:
     `lmtGrpNo` 는 필드 계약이 `OPTIONAL` 이고 부재가 그대로 적히며(결측 행은 하나의 그룹으로 접힌다 —
     **부재는 받지만 문자열이 아닌 값은 받지 않는다**: 아래 네 칸 계수가 그 축이다),
     `rgstDt` 는 **계약 행이 없다** — 읽지도 저장하지도 않는다. 그 둘을 no-go 로 두면 **정직하게 뺀
     응답이 갈래를 영구히 막는다**(걸음 4 의 같은 논거). 이 계수가 그 전제들의 첫 표본이다.
   - **요건 축 두 칸**(응답 단위 · **적어도 하나**): `lcnsLmtNm` 또는 `permsnIndstrytyList` 가운데
     한 칸이 어느 항목에든 보인다. 한 공고의 제한이 면허명으로만 올 수도 허용업종으로만 올 수도
     있으므로 **둘 다 요구하지 않는다**. 둘 다 안 보이면 **어긋남이 아니라 미측정**이다 — 표본을
     늘려(`numOfRows` 를 키우거나 다른 공고로) 한 칸이라도 보이는 표본을 얻은 뒤 판단한다.
   - **요건 다섯 칸의 값은 문자열(또는 부재)이다**(수정 라운드 5 · Codex r4 medium · M19/19A 가
     주력분야를 더했다). 변환은 `lcnsLmtNm`·`permsnIndstrytyList`·`lmtGrpNo`·`lmtSno`·
     `indstrytyMfrcFldList` 에 문자열이 아닌 JSON 값(`false`·`{}`·`[]`·숫자)이 오면 **그 항목을
     떨군다** — 공통 축 셋이 다 있어도 결말은 위와 같다(잃은 행이 있는
     배치라 그 공고가 `CollectionFailed` 로 적히고, 적힌 실패 헤더 때문에 다음 run 의 후보에서도
     빠진다). 적는 수는 **그 다섯 가운데 하나라도 문자열이 아닌 항목의 수**이고 **0 이어야** go 다.
     음성 대조 — `"lcnsLmtNm": false` 를 실은 항목이 하나라도 있는 표본은 **no-go** 이고, 키 유무만
     보면 그 표본이 go 로 보인다. **그 수가 0 이 아닐 때 읽는 법**(cr r6 R6-5): 내용 칸
     (`lcnsLmtNm`·`permsnIndstrytyList`)의 비문자열은 분명한 위반이지만, 식별자 칸
     (`lmtGrpNo`·`lmtSno`)의 **JSON 숫자**(`"lmtSno": 1`)는 원천의 정직한 직렬화 선택일 수 있다 —
     그때는 「계약 위반」이 아니라 **「식별자 축의 수용 꼴」 결정**(숫자를 문자열로 받을 것인가)으로
     올린다. **주력분야(`indstrytyMfrcFldList`)의 비문자열은 셋째 갈래다**(M19/19A 가 이 칸을 더했다):
     판정은 그 값을 **볼 길이 없는데도** 그 항목이 떨어지고 그 공고가 수집 실패로 적히며, 적힌 실패
     헤더 때문에 그 공고는 다음 run 의 후보에서도 빠진다. 그래서 그 수가 0 이 아니면 **no-go 이고,
     올리는 것은 「계약 위반」이 아니라 「판정 밖 칸의 꼴을 받는 slice 를 연다」**이다
     (`OPEN-19A-MAIN-FIELD-NON-STRING`). 어느 쪽이든 **go 는 아니다**(지금 거동은 그 항목을 떨군다) —
     가르는 것은 다음 행동이다. **빈 문자열은 다른 자리다**: 요건 내용이 비었거나 공백뿐인 항목은
     떨어지지 않고 `unparsableRows` 로 적힌다(그 공고는 적히되 요건이 **하나도** 서지 않는다) —
     그것이 표본의 보통 꼴이면 어긋남이 아니라 **미측정**이고, 표본을 늘려 다시 판단한다.
   - **같은 공고·차수 안에서 (`lmtGrpNo`, `lmtSno`) 짝이 겹치지 않는다**(M19/19A 로 **좁혀진** 축).
     변환의 중복 판정은 이제 원문 항목의 **그 짝**이고, 서로 다른 그룹에 같은 순번이 온 두 항목은
     **받는 꼴**이다(저장 키가 자리 번호라 그 짝을 담을 자리가 있다 — V36). 남는 no-go 는 **같은
     그룹에 같은 순번**이 둘 이상인 꼴이다: 한 이름에 두 사실이라 어느 쪽을 적어도 틀리고, **원천의
     중복 회계나 변환 가운데 하나가** 그 배치를 받지 않아 그 공고가 `CollectionFailed` 로 적힌다
     (그룹 칸이 **있는** 중복은 행 식별자가 (`lmtGrpNo`, `lmtSno`) 라 변환에 닿기 전에 원천이
     `duplicate` 로 접는다 — 결말은 같다). 그룹 칸이 없는 항목들은 (없음, 순번)으로
     서로 견준다. 적는 수는 **(`bidNtceNo`·`bidNtceOrd`) 묶음마다 중복된 짝의 수**이고 **0 이어야**
     go 다. 음성 대조 — 같은 그룹에 순번이 같은 두 항목을 실은 표본은 **no-go** 이며, 항목별 검사만
     하면 그 표본의 모든 항목이 통과로 보인다.
4. **go/no-go.** 봉투 · 공통 축 셋을 **빠뜨린 항목 수 0** · **요건 다섯 칸이 문자열이 아닌 항목 수 0**
   · **같은 (`lmtGrpNo`, `lmtSno`) 짝의 중복 수 0** 가운데 한
   축이라도 어긋나면 **반영하지 않고 보고한다**(이 갈래를 켜지 않는다). **계수로 적는 칸은 no-go 가
   아니다** — 요건 축 두 칸이 둘 다 안 보인 경우도, `lmtGrpNo`·`rgstDt` 가 없는 경우도 미측정이고,
   표본을 늘려 다시 판단한다. 그 구별이 없으면 정직한 표본 하나가 갈래를 영구히 막는다.

**2026-12-18 의 실측 — 축 둘이 여기서 걷혔다.** 운영자의 위임으로 팀장이 이 사전 확인을 돌렸다:
출하 호출과 같은 꼴(공고번호 · 차수 지목)로 **실 호출 11 회**(공사 공고 7 건 · 용역 공고 4 건 ·
항목 16 · 원장 밖 · DB 쓰기 0). 첫 1 회가 아래 두 축에서 no-go 로 나왔고, 운영자가 「빈도 표본 포함」
으로 승인한 10 회가 뒤를 이었다. 봉투 · 공통 축 셋 · 값의 꼴 · 요청↔응답 일치는 **11 건 전부 어긋남이
없었다**. 어긋난 것은 둘이고 **둘 다 지금은 받는 꼴**이다(M19/19A): 한 항목이 면허제한명과
허용업종목록을 함께 실은 공고 **3 건**(항목 3/10 · 용역 0/6)과, 그룹이 둘인 공고 1 건에서 순번
중복 **1**. 주력분야(`indstrytyMfrcFldList`)가 찬 항목은 **2** 이고 그 키는 이제 계약에 있다(P-19).
면허제한명 **16 은 전부 「이름/숫자 넷」 꼴**로 읽혔다. 계약 밖 키는 셋이었다. **이 수는 빈도의 추정이
아니다** — 11 건은 무작위 표본이 아니라 유효 차수의 열린 공고를 기초금액 큰 순으로 늘어놓고 고른
것이다. **그 꼴들의 빈도를 재려면 표본을 다시 받아야 한다** — 러너의 마침 줄에는 그 축을 세는 칸이 없다.

**2026-12-21 의 실측 — go.** 19A 가 반입된 뒤(V36) 운영자의 위임으로 팀장이 다시 돌렸다 — 실 호출
**1 회**(공고 1 건 · 항목 2 · 원장 밖 · DB 쓰기 0). 응답은 정상 봉투였고 축 셋이 전부 0 이다: 공통 축 셋을
빠뜨린 항목 0 · 요건 다섯 칸이 문자열이 아닌 항목 0 · 같은 (`lmtGrpNo`, `lmtSno`) 짝의 중복 0. 계수로
적는 칸 — `lmtGrpNo` 가 찬 항목 2(그룹 하나) · `rgstDt` 가 찬 항목 2 · 계약 키 가운데 없는 것 0 · 계약 밖 키
둘(`bsnsDivNm` · `rgstDt` — 12-18 의 셋 가운데 `indstrytyMfrcFldList` 가 P-19 로 등재돼 빠졌다. 응답이 키를
잃은 것이 아니다). 받는 꼴로 선 것은 따로 적는다 — 두 칸을 함께 실은 항목 1 · 주력분야가 찬 항목 0. 그 실행의 출력은
저장소에 없다(운영 호출이다). 이어서 §19.3 의 첫 손 실행이 돌았다.

**업종제한 플래그는 공고 목록 축이다.** `indstrytyLmtYn` 은 이 오퍼레이션이 아니라 공고 목록 응답에
있고(그 축의 사전 확인은 그 절이 이미 든다), 이 갈래는 그 칸을 아직 읽지 않는다(위 머리말).

### 19.3 거는 법 — 손 실행

unit 을 깔기 **전**의 확인용이다. 깐 뒤에는 `systemctl start` 로 돈다(§14.2 와 같은 사유).

```bash
cd <저장소>
./tools/prod-requirement-collection.sh --calls-per-day 10 --calls-total 300 --deadline-window-days 30 --run-state-root /var/lib/bidvector-v2-run-state --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2
echo "exit=$?"
```

**첫 손 실행은 하루 상한을 작게 준다**(위의 `10`). 그 run 이 보이는 것은 **마침 줄의 계수**다 —
`parsedRows` 와 `unparsableRows` 의 비가 이 갈래의 **대응률 측정**이고, 비가 높으면 다음 run 을 걸지
않고 멈춘다(§19.6).

**2026-12-21 의 첫 손 실행**(위 명령 그대로 · 상한 10): 마침 줄이
`requirement-collection finished candidates=100 pages=1 alreadyStored=0 skipped=0 fetched=10 unavailable=0 collected=10 parsedRows=11 unparsableRows=0 unrepresentable=0 mismatched=0 halted=NONE budgetExhausted=true exit=2`
였다. 읽지 못한 행이 0 이라 대응률에 걸릴 것이 없었다 — 다만 표본은 공고 10 건이고, 대응률의 추정은
정기 run 들의 두 행 계수가 이어서 잰다. `candidates=100` 은 **첫 쪽 하나**이고 창의 모집단(머리말의
7,037)이 아니다 — 상한 10 이 그 쪽 안에서 멈췄다. 요건 행이 선 공고의 수는 이 줄에 없다(`collected` 는
**답한** 공고 수이고 행이 0 인 응답도 센다). **이 run 의** `2` 는 하루 몫을 다 쓴 쪽이다
(`budgetExhausted=true` · `unavailable` · `unrepresentable` · `mismatched` 가 전부 0) — `2` 자체는 여러
사유의 합집합이라 계수로 가른다(§19.6).

```bash
stat -c '%a %g' /var/lib/bidvector-v2-run-state/requirement-fill          # 2700 10001
stat -c '%a %g' /var/lib/bidvector-v2-run-state/requirement-fill/$(TZ=Asia/Seoul date +%Y-%m) # 2770 10001
```

**상한 셋에 기본값이 없다** — 셋 중 하나라도 빠지면 래퍼가 사용법으로 끝낸다(`exit 3`). `0` 도
받지 않는다: 끄는 법은 timer 와 설정 한 줄이고(§19.7), 상한 `0` 은 **조용히 아무것도 받지 않는**
run 을 매일 돌리는 꼴이다.

### 19.4 unit · timer · drop-in

```ini
# /etc/systemd/system/bidvector-requirement-collection.service
[Unit]
Description=bidvector 면허 요건 수집 (일회 러너 · 공고마다 한 번)

[Service]
Type=oneshot
User=deploy
WorkingDirectory=<저장소>
# **값의 근거**: 후보는 마감 창 안의 **입찰할 수 있는 유효 차수** 가운데 계정 전수의 전략 사전 거르기를
# 하나라도 통과한 것이다(§19 머리말 — 좁히기는 2026-12-26 의 반입부터다). 하루 300 은 포털 한도
# 1,000/일의 30% 이고, 그 몫은 **마감이 가까운 쪽부터** 쓰인다 — 좁히기 전에는 창 전체를 채우는 수가
# 아니었다(그 조건으로 센 후보는 2026-12-21 에 7,037 이었다). 좁힌 뒤의 적체는 2026-12-26 에 283
# 이었다(§19 머리말). 300 을 고른 이유는 둘이다: ⓐ 대응률을 **작은 표본으로** 이어서 재고(첫 표본은
# §19.3 의 손 실행 10 이다 — 읽은 행 11 · 읽지 못한 행 0) ⓑ 한 run 이 쥐는 잠금 시간을 한 시간 안에 둔다. 제한이 없는
# 공고만큼 실제 호출은 줄어든다(상계다 — 플래그를 아직 읽지 않는다). 누적 9300 = 300 × 31 은
# **그 달의** 몫이고 달이 바뀌면 자리가 바뀌어 회계가 새로 선다(§19.1) — 영구 상한이 아니다.
# **하루 몫은 달이 바뀌어도 새로 서지 않는다**(§14.6 — 호출 원장은 seed 된 그 날의 것이고 자정을
# 넘긴 run 은 멈춘다). 그래서 달 경계의 하루에 상한의 두 배가 나가는 길이 없다.
ExecStart=<저장소>/tools/prod-requirement-collection.sh --calls-per-day 300 --calls-total 9300 --deadline-window-days 30 --run-state-root /var/lib/bidvector-v2-run-state --env-file /etc/bidvector-v2/prod.env --koneps-env-file /etc/bidvector-v2/koneps.env --state-dir /var/lib/bidvector-v2
# **상한을 반드시 둔다** — 러너는 도는 내내 프로젝트·상태 잠금을 쥔다. **값의 근거**(앞 판의 산수가
# 틀렸다 — verifier r1 F-4): 최소 호출 간격 1 초 + 응답 1 초면 하루 몫 300 은 **약 10 분**이고, 전
# 호출이 요청 시한(10 초)에 닿는 날은 **300 × 10 초 = 50 분**이며 재시도·백오프는 그 위다. 60m 은
# 기대치의 여섯 배이고, 상한에 닿는 날의 결말(SIGTERM → 경보)은 **의도된 쪽**이다 — 그 날은 응답이
# 전부 느렸다는 뜻이라 그 run 은 측정이 아니다(행 단위 저장이라 받은 것은 남는다). 08:10 에 시작해
# 최악 09:10 에 끝나고, 다음으로 잠금을 쥘 수 있는 unit 은 오후 사슬의 머리(수집 13:10)다.
TimeoutStartSec=60m
TimeoutStopSec=1m
# 조건의 사유는 §9.2·§14.3 의 같은 줄에 있다(성공·`exit 3`·`exit 4` 에서만 아무것도 하지 않는다).
ExecStopPost=-/bin/sh -c '[ "$$SERVICE_RESULT" = success ] || [ "$$EXIT_STATUS" = 3 ] || [ "$$EXIT_STATUS" = 4 ] || /usr/bin/docker rm -f bidvector-v2-prod-app-run-requirement-collection >/dev/null 2>&1 || true'
```

**설치된 unit 의 주석은 이 펜스와 다를 수 있다 — 2026-12-26 에 맞댔을 때 달랐다.** 주석이 아닌 줄 열은 이 펜스와 같았고,
주석은 2026-12-22 에 설치한 때의 문면이었다(후보를 「마감 창 안의 공고 전부」로 적는다 — 이 펜스의 주석은 그 뒤에
고쳤다). 주석뿐이라 거동은 같다. 맞추려면 unit 파일을 이 펜스로 다시 쓰고 §19.5 의 `daemon-reload` 를 돈다(운영자
걸음이다 — 거동이 같으므로 서두를 까닭은 없다).

```ini
# /etc/systemd/system/bidvector-requirement-collection.timer
[Unit]
Description=bidvector 면허 요건 수집 — 하루 한 번(아침 사슬 뒤)

[Timer]
OnCalendar=*-*-* 08:10 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
```

**왜 08:10 인가.** 아침 사슬의 최악 종료는 relay 07:40 + `TimeoutStartSec=15m` = **07:55** 이고,
08:10 은 그 뒤다 — 이 갈래가 사슬의 어느 unit 에게서도 잠금을 빼앗지 않는다(09:00 의 인증서 검사는
운영 잠금을 쥐지 않는다). **사슬 안에 넣지 않은 이유**는 이 갈래가 그 주기의 평가에 입력을 주지
않기 때문이다: 평가 경로가 `RecordOnly` 라 요건이 들어와도 출력이 같다(머리말). 켜는 날 이 시각을
사슬 앞으로 옮길지는 그 slice 가 정한다.

**순서 간선은 걸지 않는다.** 밀린 run 이 겹칠 수 있는 창(`Persistent=true` + 부팅)에서는 잠금 둘이
직렬화하고, 그 경합의 결말이 `4`(미룸)다 — 다음 주기가 남은 공고를 집으므로 잃는 것이 없다.

```ini
# /etc/systemd/system/bidvector-requirement-collection.service.d/10-defer.conf
[Service]
# **미룸(4)도 「덜 받았다」(2)도 실패가 아니다.** `4` 는 잠금 경합(설계된 정상)이고, `2` 는 예산이
# 떨어졌거나 답하지 못한 호출이 있다는 뜻으로 **다음 run 이 남은 공고를 집는다**(저장된 요건이 있는
# 공고는 후보가 아니다 — 이어 돌기가 그 술어 하나에서 온다). 밀린 몫을 두 날에 나누는 동안 `2` 는
# **매일의 정상 결말**이다. `5`·`6`·`7` 은 빼지 않는다(§14.3 의 같은 판단). **`1` 도 빼지 않는다** —
# 한 run 의 `mismatched` 가 세 건 이상인 run 이 그 코드로 오고(§19.6) 그것은 기다려서 풀리지 않는다.
SuccessExitStatus=2 4
```

```ini
# /etc/systemd/system/bidvector-requirement-collection.service.d/20-alert.conf
[Unit]
OnFailure=bidvector-alert@%n.service
```

### 19.5 활성화

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now bidvector-requirement-collection.timer
systemctl list-timers bidvector-requirement-collection.timer --all
```

**타이머를 켜기 전에 §19.2 의 사전 확인과 §19.3 의 손 실행을 한 번 거친다** — 그 둘이 끝나지 않은
채로 켜면 바뀐 응답을 하루 몫만큼 받는다. 둘은 2026-12-21 에 끝났다(그 두 절의 실측 문단). **다시 거치는
자리는 둘이다** — 그 뒤로 변환이나 필드 계약이 바뀐 release 를 반입했을 때, 그리고 **상류가 바뀌었을 수
있을 때**(개편 공지 · `unparsableRows` 나 `unrepresentable` 이 갑자기 선 run · 오래 쉰 뒤 다시 켤 때 —
`OPEN-M9-PORTAL-02-SPLIT-OPERATIONS`).

**켜기 전까지 미실행 감시가 이 갈래를 `UNKNOWN` 으로 말한다 — 그것이 설계다.** 이 갈래의 unit 이름은
감시 등재본(`config/quality/run-watch-units.txt`)에 있고, 감시는 「등재됐는데 깔리지 않은」 갈래를
`UNKNOWN`(「깔리지 않았다」)으로 센다(§9.6 — 백업 타이머가 그 사각의 선례다). 그래서 이 release 를
반입한 뒤 **타이머를 켤 때까지** 감시가 그 갈래를 하나 울린다. 침묵이 아니라 울림이 맞는 쪽이다 —
켜지 않은 갈래는 영영 돌지 않고, 그 사실을 아무도 모르는 쪽이 더 비싸다. 위 활성화를 마치면
다음 감시 run 에서 `OK` 로 바뀐다(문턱은 이 타이머의 `OnCalendar` 와 `TimeoutStartSec` 에서 유도되고
손으로 적는 수가 없다).

### 19.6 판독 — 마침 줄의 계수 · 종료 코드

러너의 마침 줄을 **래퍼가 다시 낸다**(`requirement-collection: 계수 — …`). 그 줄의 계수가 이 갈래의
전부다.

**단위를 먼저 읽는다.** `parsedRows`·`unparsableRows` 만 **행** 단위이고 나머지는 전부 **공고** 단위다
(`candidates`·`fetched`·`collected`·`unrepresentable`·`mismatched`·`unavailable`). 단위를 섞어 읽으면
멀쩡한 run 이 회계 이상으로 보인다.

| 계수 | 단위 | 뜻 | 읽는 법 |
|---|---|---|---|
| `candidates` · `pages` | 공고 · 쪽 | 그 run 이 **질의한 쪽들의 후보 수 합**과 걸은 쪽 수. 후보는 마감 창 안의, 입찰할 수 있는 유효 차수이고 계정 전수의 전략 사전 거르기 가운데 **하나라도 통과**하는 공고다(M19/19B · 19E — 좁히기는 2026-12-26 의 반입부터다 · 낡은 차수와 취소·종료는 질의가 이미 걸렀다). **상한에서 멈춘 run 은 창을 끝까지 걷지 않으므로 이 수는 창의 모집단이 아니다**(2026-12-21 의 손 실행은 100 · 그 직전의 조사 질의가 센 창 안은 7,037) — 19B 의 조건까지의 모집단은 머리말의 조사 질의(`B.after`)가 들고, 전략으로 좁힌 집합의 수는 통과 집합 조사 질의의 E 절이 근사로 낸다(머리말) | 0 이면 창 안에 **그 성질을 갖는** 공고가 없다는 뜻이다 — 「공고가 없다」가 아니다. 가르는 자리가 **둘**이다: 머리말의 조사 질의가 모집단 축(`B.before`·`B.after`)을 가르고, **그 run 의 꼴 줄**이 전략 축(통과 집합이 비었다 · 감시 조건을 둔 계정이 없다)을 가른다 — 조사 질의에는 전략 축이 없다(머리말). 꼴 줄의 판독은 머리말의 그 절이 든다. `pages` 는 쪽 질의 수이고 끝을 알리는 빈 쪽도 그 수에 든다 |
| `alreadyStored` | 공고 | 요건이 이미 있는 공고 | 밀린 몫이 빠질수록 는다 |
| `skipped` | 공고 | 업종제한이 **없다고 선언된** 공고 | 지금은 0 이다(위 머리말 — 플래그를 아직 읽지 않는다) |
| `fetched` · `unavailable` | 공고 | 조회한 공고 수 · 답하지 못한 호출 수 | `unavailable` > 0 이면 쿼터·차단·짧은 읽기다. `candidates` > 0 · `unavailable=0` · `budgetExhausted=false` · `halted=NONE` 이 **후보를 끝까지 걸었다**는 표지이고(M19/19E 완료 조건 4) 반입 뒤 그 run 을 그 넷으로 센다. **계정 전수나 전략을 읽지 못한 run 은 이 계수로 오지 않는다** — 그 run 에는 마침 줄 자체가 없고 실패 줄 하나로 끝난다(머리말) |
| `collected` | 공고 | 응답을 받아 **적은** 공고 수 — 요건 행이 0 인 응답도 센다(그 공고는 헤더만 적힌다) | 아래 판독식 |
| `unrepresentable` | 공고 | **응답은 받았으나 저장할 수 없던** 공고 수 | 0 이 아니면 보고한다(재실행이 같은 응답을 받으므로 풀리지 않는다) |
| `mismatched` | 공고 | 응답이 **다른 공고·차수**의 행을 실어 온 공고 수 | 그 공고만 건너뛴다(적지 않는다) — 0 이 아니면 그 공고를 §19.2 의 판독 기준으로 본다. **한 run 에서 세 건 이상**이면 순회는 끝까지 걷고 종료 코드가 `1` 이라 경보가 운다(아래) |
| `parsedRows` · `unparsableRows` | 행 | **대응률 측정** | 아래 |
| `budgetExhausted` | — | 그 run 이 상한에서 멈췄는가 | 밀린 몫을 빼는 동안은 `true` 가 정상이다. **run 이 KST 자정을 넘긴 경우도 여기로 온다**(호출 원장은 seed 된 그 날의 것이다 — §14.6) |
| `halted` | — | run 이 **멈춘 사유**(`BUDGET` · `SOURCE_REJECTED_<사유>` · 없으면 `NONE`) | `NONE` 이 아니면 아래 「멈춤」. 불일치는 **이 칸에 오지 않는다** — 멈추지 않기 때문이다 |

**판독식**: `fetched = unavailable + collected + unrepresentable + mismatched` (전부 공고 단위).
`parsedRows`·`unparsableRows` 는 이 식에 **들어가지 않는다** — 행 단위다.

판독 예 둘.
- 두 요건 칸이 한 행에 함께 온 공고 하나뿐인 run: `fetched=1 unavailable=0 collected=1
  unrepresentable=0 mismatched=0 parsedRows=2 unparsableRows=0 exit=0` — **한 항목이 요건 행 둘**이다
  (제한 면허 한 행 · 허용업종 한 행, M19/19A D-1). 앞 판은 같은 응답을 `collected=0
  unrepresentable=1 … exit=2` 로 적었고 그 공고는 **비어 남았다** — 그것이 공사 공고의 보통 꼴이라
  (12-18 실측 3/7 건) 갈래가 아무것도 채우지 못했다.
- 같은 그룹에 같은 순번이 두 번 온 공고 하나뿐인 run: `fetched=1 unavailable=0 collected=0
  unrepresentable=1 mismatched=0 parsedRows=0 unparsableRows=0 exit=2` — 파싱 행이 0 인 것이 고장이
  아니다(한 이름에 두 사실이라 어느 쪽을 적어도 틀린다, D-3). **2 인 이유**는 그 공고가 비어
  남았다는 것이고, 재실행이 같은 응답을 받으므로 **다음 run 이 집지 않는다** — 그 비가 높으면 아래
  §19.7 로 간다.
- 쿼터가 첫 호출에서 바닥난 run: `fetched=1 unavailable=1 collected=0 unrepresentable=0
  halted=SOURCE_REJECTED_QUOTA_EXHAUSTED exit=2` — 남은 후보는 **부르지 않았다**(그 날의 몫을 태우지
  않는다).

**멈춤(`halted`)은 운영자 행동을 가른다.** `BUDGET` 은 상한 조정(또는 다음 날)이고, 원천 거절은
**사유를 토큰에 싣는다**(수정 라운드 3 · Codex r2 — 앞 판은 셋이 같은 값이라 운영자가 「기다린다」와
「자격을 고친다」를 가를 수 없었다). 어휘는 수집 원장의 그 어휘다(`truncationCodeOf`).

| 토큰 | 뜻 | 다음 행동 |
|---|---|---|
| `SOURCE_REJECTED_QUOTA_EXHAUSTED` | 일 트래픽 한도(`resultCode 22`) | 기다린다(다음 날 자리에서 재개) |
| `SOURCE_REJECTED_ACCESS_BLOCKED` | HTTP `401`·`403` | 활용 신청의 자격·IP 를 고친다 |
| `SOURCE_REJECTED_NOT_RETRYABLE` | 활용 미승인 `20` · 미등록 키 `30` · 만료 키 `31` · 미등록 IP `32` · 오퍼레이션 부재 `12` | 포털의 그 신청·키를 고친다. **기다려도 풀리지 않는다** |

마지막 줄이 **이 갈래에서만 멈춤**이다(수정 라운드 3 · Codex r2 high). 형제 갈래의 공유 표는 그
사유를 「계속」으로 두는데, 이 run 은 후보마다 **같은 오퍼레이션을 같은 키로** 부르므로 그 거절은 그
공고의 사실이 아니다 — 앞 판은 후보마다 거절 하나를 내며 하루 상한을 전부 태우고도 멈춤 없이
끝났다(경보도 울지 않았다). 공유 표를 고치지 않은 사유는 `OPEN-17I-NOT-RETRYABLE-SHARED-TABLE` 에
있다.

**불일치는 멈춤이 아니다 — 한 건이든 여럿이든**(수정 라운드 2 · vr r2 R2-1, 수정 라운드 3 ·
vr r3 R3-1). 공고 하나의 응답이 어긋나면 그 공고만 건너뛰고 순회는 **끝까지** 간다. 앞 판 둘은 각각
「불일치 하나」와 「잇따른 불일치 셋」에서 run 을 세웠고, 둘 다 같은 사고를 냈다: 정정 중인 공고가
마감 창(≤30일) 동안 **매 run 을 같은 자리에서 세워** 뒤 후보가 영원히 0 이 됐다(건너뜀이 연속 계수를
지우지 않으므로 서로 **무관한** 공고 셋이 호출 순서에서 인접하기만 해도 그랬다).

지금 읽는 것은 **한 run 의 누계**다. `mismatched` 가 **세 건 이상**인 run 은 순회를 끝낸 뒤 종료
코드가 `1` 이라 **경보가 운다** — 그 수가 그 run 에 쌓이는 것은 오퍼레이션이 요청 키를 무시한다는
뜻이고 사람이 와야 풀린다(§19.2). 그때 `halted` 는 **`NONE` 일 수 있다**(멈추지 않았으니까).
세 건은 **처방 값**이고 실측에서 나온 수가 아니다.

문턱 **아래**(한두 건)는 `2` 로 끝난다. 건너뛴 공고는 적히지 않았으므로 다음 run 의 후보로 남아
**매 run 호출 하나를 태운다** — 그 값이 `mismatched` 이고, 그 수가 줄지 않으면 그 공고를 §19.2 로
본다. 호출 낭비를 묶는 것은 멈춤이 아니라 **하루 상한**이다.

**`unparsableRows` 의 비를 읽는다.** 비가 높으면(사람이 정한다 — 코드가 자동으로 멈추지 않는다. 첫
표본은 읽지 못한 행이 0 이라 문턱을 정할 입력이 아직 없다 — §19.3. 정기 run 들의 두 행 계수가 쌓이면 그때
정한다) **다음 run 을 걸지 않고 멈춘다**: timer 를 끄고(§19.7) 그 응답의 꼴을 §19.2 의 판독
기준으로 다시 본다. 대응 실패는 요건을 **비어 있는 채로** 두는 것이 아니라 「행이 있는데 못 읽었다」로
적히므로, 그 행들은 다음 run 이 다시 받지 않는다(그 공고는 `alreadyStored` 다) — 그래서 멈추는 쪽이
싸다.

| 코드 | 뜻 | 경보 |
|---|---|---|
| `0` | `COMPLETE` — 후보를 끝까지 걸었고 **모든 호출이 답했고 받은 것을 전부 적었다** | — |
| `1` | `FAILED` — 러너 예외 · 기동 거부(설정 미설정 · 상한 값 · 쪽 크기 · 실행 상태 디렉터리 부재) · **한 run 의 `mismatched` 가 세 건 이상**(이때만 마침 줄이 있다 — 그 줄의 `halted` 는 `NONE` 일 수 있다) | 운다 |
| `2` | `INCOMPLETE` — **이 run 이 후보 전부를 끝내지 못했다**: 예산 소진 · 답하지 못한 호출 · 저장할 수 없던 응답 · 건너뛴 불일치 공고(문턱 아래) · 예산·원천 거절 멈춤 가운데 하나 이상. **어느 쪽인지는 계수가 말한다**(위 표) — 「다음 run 이 집는다」가 참인 것은 `unavailable`·`budgetExhausted` 쪽이고 `unrepresentable` 은 재실행으로 풀리지 않는다 | 울지 않는다(`10-defer.conf`) — 그래서 **계수를 읽는다** |
| `3` | 래퍼의 전제 실패 | 운다 |
| `4` | **미뤘다**(잠금 경합 — 설계된 정상) | 울지 않는다 |
| `5` | 러너 `ALREADY_RUNNING` — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다 | 운다 |
| `6` | 러너 `UNLOCKABLE` — 자물쇠를 걸 수 없다 | 운다 |
| `7` | **모르는 코드** — 러너의 다섯 밖(`docker run` 자신의 실패 · 상한에 걸려 죽은 128+n) | 운다 |

**마침 줄이 없는데 `0`·`2` 로 끝나면** 래퍼가 그 사실을 말한다(「마침 줄을 찾지 못했다」) — 러너가
기동 전에 죽었거나 줄의 꼴이 바뀌었다. 그 run 은 **측정이 아니다**.

### 19.7 끄는 법

```bash
sudo systemctl disable --now bidvector-requirement-collection.timer
```

러너 쪽을 끄는 법은 **설정 한 줄**이다 — `bidvector.requirement-collection.mode=once` 가 없으면 이
갈래의 배선 전체가 올라오지 않는다(러너도, 전송도, 요건 저장소도 서지 않는다). 그 줄은 래퍼가 일회
run 에만 주므로 상시 떠 있는 app 서비스에는 애초에 없다.

**끄는 것으로 끝나는 것은 「이 build 를 그대로 두고 멈출 때」뿐이다.** 적힌 요건이 사용자에게 보이는
출력을 바꾸지 않는 이유는 **이 build 의 배선이 `RecordOnly` 이기 때문**이고, 그 배선은 17I 가 들여온
것이다. 그래서 되돌림의 갈래가 둘이다 — 이 구별을 건너뛰면 적재 뒤의 이미지 되돌림이 **승인 없이
거르기를 켜는 것과 같은 결과**를 낸다(요건 행은 남고, 17I 앞 배선은 요건 저장소를 그대로 읽는다).

**ⓐ 이 slice 를 담은 build(또는 그 뒤) 로 남는다 — 권장.** timer 를 끄고 설정 한 줄을 주지 않으면
그만이다. 적힌 요건은 남아도 판정 입력에 들어가지 않는다(`RecordOnly`).

**ⓑ 17I 앞 이미지로 되돌린다 — 가드를 지날 길을 먼저 고르고, 요건 행 처분은 그 뒤다.**

> **19A(V36) 를 반입한 뒤로는 마이그레이션 차이가 0 이 아니다**(앞 판은 0 이라 적었고 그것이 이
> 갈래의 전제였다). 그래서 **이미지 되돌림 자체가 막힌다** — §7.3 의 가드(`_prod_migrations_lost`)가
> 되돌림 스크립트와 반입 스크립트 **둘 다**에서 exit 3 으로 세우므로 우회 경로가 없다. ⓑ 는 그
> 가드를 어떻게 지날지가 정해진 뒤에만 성립한다: **forward-fix**(고친 새 release 로 앞으로 간다)
> 또는 **백업 복원**(§7.3) 가운데 하나다.
>
> **요건 행 처분은 그 선택이 정해진 뒤에 한다.** 지우는 걸음은 파괴적이고 되돌릴 수 없는데, 먼저
> 지우고 나면 그다음 이미지 되돌림이 설명 없는 exit 3 에 막힌다 — 파괴적 걸음이 막히는 걸음보다
> **앞에** 오는 꼴이다. 어느 길이든 **먼저 손대는 것은 타이머를 끄는 일**이다(길을 고른 뒤 아래 1).

**절차는 스크립트 하나다**(수정 라운드 4 · Codex r3 high ②③). 앞 판은 이 자리에 붙여넣는 토막
여섯이었고 그 꼴에 구멍이 둘이었다.

- **대상 식별** — 토막은 해석을 **호출자 셸에서** 돌렸다. 그 셸에 `COMPOSE_PROJECT_NAME`(compose
  파일의 `name:` 을 이긴다)이나 다른 docker context 가 살아 있으면 해석은 **성공하면서** 다른
  프로젝트·다른 데몬의 DB 를 가리키고, 그 DB 에도 같은 이름의 표가 있을 수 있다. 릴리즈 태그가
  비어 있을 때의 실패는 그보다 낫다(아무것도 지우지 않는다).
- **재기동 차단** — 토막의 `flock -n … true` 는 확인한 **그 순간**만 잠그고 바로 놓는다. 확인과
  삭제 사이에 run 이 시작되면 지우는 사이에 다시 적힌다.

스크립트는 `tools/prod-env.sh` 가 비운 환경에서 돌고(그 조각이 `COMPOSE_*`·`GIT_*` 를 비우고 docker
context 와 프로젝트 이름을 못박는다), 잠금 둘을 **끝까지 쥔 채** 반입 기록의 태그·manifest 이미지·
반입 트리의 커밋·해석된 프로젝트 == 잠금을 잡은 이름·일회 컨테이너 잔존·**app 이 붙는 DB == 지울
DB**·**해석된 postgres 컨테이너의 존재**를 모두 대조한 뒤에야 질의한다(뒤의 둘은 라운드 5 가 더했고,
질의와 삭제는 그 컨테이너 **ID** 로 간다 — 작명 관례로 짐작하지 않는다). 어느 하나라도 서지 않으면 **질의 전에** 끝난다. 수집 래퍼 넷이 쓰는 그 술어들이다.

```bash
# 0) 가드를 지날 길을 고른다(forward-fix 또는 백업 복원 — 위 머리말).
#    정해지기 전에는 2 로 가지 않는다 — 2 는 되돌릴 수 없고 3 은 exit 3 으로 막힌다.
# 1) 이 갈래의 타이머를 끈다(스크립트의 잠금은 도는 run 을 막고, 표식은 다음 run 을 막는다 —
#    타이머를 끄는 것은 그 둘과 별개로 「되돌린 뒤에도 켜지지 않는다」를 위한 걸음이다).
sudo systemctl disable --now bidvector-requirement-collection.timer

# 2) 요건 행을 처분한다 — 지우기 전의 수 둘, 삭제 결과, 지운 뒤의 0 둘을 스스로 내고, **두 표가
#    모두 0 일 때만** 0 으로 끝난다. 0 이 아니거나 수를 읽지 못하면 5 로 멈추고 되돌리지 말라고 한다.
./tools/prod-requirement-disposal.sh --confirm-delete-requirements \
  --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2
```

종료 코드: **0** 두 표가 0(다음으로 간다) · **3** 전제 실패(대상 식별 실패 · 확인 플래그 없음 ·
**app 이 붙는 DB 가 지울 대상과 다르다** · **postgres 컨테이너를 찾지 못했다** · 수를 읽지 못했다 —
**아무것도 지우지 않았다**) · **4** 도는 run 이 있어 미뤘다(끝나고 다시) · **5** 지웠는데 0 이 아니다
**또는 지운 뒤의 응답이 두 표의 꼴이 아니다**(**되돌리지 않는다** — 그 수를 §19.2 로 확인한다).

**3 가운데 둘은 표식을 남긴 뒤의 거절이다**(수를 읽지 못한 두 갈래). 그 거절 문면이 표식을 남겼다고
말하므로, 아무것도 지우지 않았어도 아래 마지막 걸음으로 그 표식을 걷어야 수집이 다시 돈다. 질의
**전**에 끝난 거절은 표식을 남기지 않는다.

**`app 이 붙는 DB 가 다르다` 는 운영 env 가 반입 뒤 갈린 신호다**(라운드 5). 스크립트는 app 의
`BIDVECTOR_PERSISTENCE_JDBCURL` 과 지울 DB 를 **URL 전체**로 대조하고 어긋나면 질의 0 회로 선다 —
그 세계에서 지우면 **다른 DB** 의 요건이 지워지고 이 DB 의 요건은 그대로 남는다. 자격이 실릴 수 있는
두 자리(질의 매개변수 · `//사용자:암호@호스트`)는 문면에서 가려진다.

지우는 것은 이 갈래가 적는 두 표뿐이다(V13 의 헤더와 그 행 — 행은 `ON DELETE CASCADE` 로 함께
지워진다). **필요한 권한**은 그 두 표의 `DELETE` 뿐이고 소유자 권한이 필요한 일은 없다. 다만 **이
절차가 붙는 계정은 해석된 `POSTGRES_USER`**(그 DB 의 소유자 계정)다(vr r5 L-r5-3 — 앞 판은 이 자리에
app 의 계정 이름을 적어, 운영자가 명령 출력에서 보는 계정과 어긋났다). 스크립트는 그 이름을 박지 않고
해석된 compose 에서 읽으므로, 운영 env 의 `POSTGRES_USER` 를 바꾸면 이 걸음도 그 계정으로 돈다.

**유지보수 표식** — 처분 스크립트는 질의보다 **먼저**
`/var/lib/bidvector-v2/requirement-collection.halt` 를 남긴다. 잠금은 스크립트가 도는 동안만
덮으므로 처분과 이미지 전환 사이의 구간을 그 표식이 덮는다: 표식이 있는 동안 수집 래퍼는 타이머
run 이든 손 실행이든 `3` 으로 선다. **래퍼는 그 표식을 잠금을 쥔 채 읽는다**(라운드 5) — 그래서
사전 검사 도중에 처분이 끝나는 순서에서도 그 run 이 서고, 처분 직후에 행이 다시 적히지 않는다. 중간에 죽어도(헤더는 지워졌고 이미지는 아직 17I 판인 **가장
위험한 상태**) 그대로 선다. **19A(V36) 뒤로 그 구간은 잠깐 지나는 중간이 아니다** — 이미지 전환이
가드에 막히므로, ⓑ 머리말의 선택(forward-fix 또는 백업 복원)이 정해질 때까지 그대로 **이어진다**.
걸음 0 을 먼저 하라는 이유가 그것이다.

```bash
# 3) §7 의 이미지 되돌림. 표식이 있는 동안 수집은 서 있다.
# 4) 되돌림이 끝나면 표식을 걷는다 — **이것이 마지막 걸음이다.**
rm /var/lib/bidvector-v2/requirement-collection.halt
```

**걷지 않으면 어떤 증상인가**(표식은 **새 거동**이다 — 이 release 부터 수집 래퍼가 그것을 본다).
타이머 run 과 손 실행이 **매번 `3` 으로** 끝나고 그 문면이 표식의 **절대 경로와 이 절**을 가리킨다
(`유지보수 표식이 있다(/var/lib/bidvector-v2/requirement-collection.halt) … runbook §19.7 ⓑ`).
호출은 0 이고 원장·DB 는 건드려지지 않으므로 **잃는 것은 그 사이의 수집뿐**이다. 타이머가 켜져 있으면
`systemctl status bidvector-requirement-collection.service` 의 마지막 run 이 그 줄을 싣는다 — 「상한을
다 썼다」나 「전제가 깨졌다」로 읽지 말고 **먼저 그 자리에 파일이 있는지** 본다(`ls -l` 한 줄).
운영자 외에 그 파일을 만드는 것은 처분 스크립트뿐이다.

**이 걸음들은 버릴 환경에서 가짜 docker 로 실행해 적었다**(운영 DB 접촉 0). 찬 fixture(헤더 2 ·
행 4)에서 걸음 2 가 `header|2 · row|4` → `DELETE 2` → `header|0 · row|0` 을 내고 0 으로 끝났으며,
삭제가 실물로 돌지 않은 음성 대조에서는 `5` 로 멈추고 표식을 남겼다. 수를 읽지 못하는 세계에서는
삭제 **앞에서** `3` 으로 섰다(읽기 실패를 0 으로 접지 않는다). 해석된 프로젝트가 잠금과 다를 때 ·
반입 기록이 빌 때 · 반입 트리가 다른 커밋일 때 · 확인 플래그가 없을 때는 모두 `psql` **호출 0** 이고,
프로젝트 잠금이 잡혀 있으면 `4` 로 미뤘다. 표식이 있는 동안 수집 래퍼는 `3` 으로 서고 표식을 걷으면
같은 인자로 다시 돌았다. 라운드 5 가 더한 세계 넷도 같은 환경에서 쟀다 — **app 이 다른 DB 에 붙은**
해석에서 `3` 에 `psql` 호출 0 · **postgres 컨테이너를 찾지 못한** 세계도 `3` 에 호출 0 · 지운 뒤
응답이 **한 줄**인 세계는 `5` 로 멈추고 표식을 남겼으며 · 수집 래퍼의 **사전 검사 도중에 처분이
끝나는** 순서(표식이 그 창에서 생긴다)에서 래퍼가 `3` 으로 서고 `compose run` 이 **0 회**였다(그
검사가 잠금 **앞**이던 앞 판에서는 같은 순서가 `0` 으로 끝나며 run 이 한 번 돌았다).

그 뒤에 §7 의 이미지 되돌림을 한다 — **19A(V36) 뒤로는 그 걸음이 §7.3 의 마이그레이션 가드에
exit 3 으로 막히므로, 위 ⓑ 의 머리말이 정한 길**(forward-fix 또는 백업 복원)**을 먼저 고른다.**

**17I 가 구조로 막지 못한 이유**를 함께 적는다(기록 — 그 판단은 그때의 것이다): 요건은 V13 의
**공유 표**에 적히고 상태 어휘도 공유라, 앞 build 가 모르는 값으로 적어 두는 길이 없었다(모르는 상태
문자열은 앞 build 의 읽기를 **예외로** 깨뜨린다 — 더 나쁘다). 새 표로 가르는 길은 마이그레이션이고
그것은 17I 의 계약(D-7 · 마이그레이션 0)이 닫았다. 그래서 그때의 차단은 **ⓐ 를 권장 경로로 두고 ⓑ 에
선행 걸음을 박는 것**이었다. **19A 가 V36 을 들이면서 그 자리가 바뀌었다** — 이제 되돌림은 선행
걸음이 아니라 **가드**가 막는다. 위 걸음들은 그대로 둔다: 가드를 지나는 길이 정해진 뒤에도
타이머·표식·처분의 순서는 같다.

## 20. 조사 전용 읽기 역할 — 세우기 · 다시 치기 · 통로 (M17/17F-role)

조사 질의(`tools/census/*.sql`)가 운영 DB 에 닿는 길은 `tools/census/run-readonly.sh` 하나이고, 그
통로는 **쓰기 권한이 없는 로그인 역할** `bidvector_readonly` 로만 접속한다. 역할이 없거나 느슨해지면
통로는 **질의를 보내지 않고 선다** — 옛 소유자 경로로 물러서지 않는다.

그 역할이 할 수 없는 일: 자료·스키마 쓰기 · 서버에서 프로그램·파일에 닿기 · 서버 설정 남기기 ·
자격 재료 열 읽기(계정의 비밀 문구 해시 · 세션 표의 digest 둘). 할 수 있는 일은 그 밖의 public
**표**를 읽는 것뿐이다 — **뷰는 범위 밖이다**(뷰는 뷰 소유자의 권한으로 돌아 통짜 부여가 보류 열을
다시 연다. 지금 스키마에 뷰는 0 건이고, 뷰를 읽게 하는 일은 그 뷰의 열 분류와 함께 오는 후속이다).

막지 **않는** 것도 적는다: 통로 스크립트나 역할 SQL 을 고쳐 커밋하는 저자(리뷰가 본다) · `docker exec`
를 직접 부를 수 있는 사람(이 스크립트를 거치지 않는다) · 무거운 읽기가 주는 부하(동시 접속 상한만
둔다) · 읽히는 표에 담긴 개인정보 · **세션 범위의 쓰기**(임시 표 · `pg_temp` 함수 · advisory lock ·
`NOTIFY` · WAL 메시지 — 위 「자료 쓰기」는 **영속 자료**를 말한다. 세션이 끝나면 사라지므로 경계가
아니라 가용성 축이고 `OPEN-17FROLE-SESSION-SCOPED-WRITES` 가 그 자리를 든다).

### 20.1 세우기 (한 번, 운영자)

**선행**: `<저장소>` 가 현재 release 커밋이고 추적 파일 변경이 0 이어야 한다(§3 의 반입 뒤 걸음) —
보내는 바이트는 worktree 가 아니라 **커밋된 blob** 이라, 트리가 다른 커밋이면 다른 문면이 간다.

```bash
cd <저장소>
bash tools/census/apply-readonly-role.sh            # 쓰지 않는다 — 지금 자세만 본다
bash tools/census/apply-readonly-role.sh --apply    # 친다
```

플래그 없는 실행은 **아무것도 쓰지 않는다**. 처음에는 「자세를 재지 못했다 — 역할이 아직 없거나 접속이
거절된다」가 나오는 것이 정상이다.

`--apply` 뒤 확인할 두 줄:

- `적용 뒤 자세(역할 bidvector_readonly)` 아래가 **`posture|ok|<읽히지 않는 표 수>|bidvector_readonly`
  한 줄**이어야 한다. `posture|bad|…` 가 나오면 그 아래 항목 줄이 어긋난 자리를 댄다(스크립트도 `7` 로
  끝난다).
- `접속 규칙 — hba|<비밀번호를 묻지 않는 항목 수>|<읽지 못한 줄 수>`. **둘 다 0 이어야 하고, 0 이
  아니면 스크립트가 `8` 로 끝난다.** 세는 것은 「무인증(`trust`)」 열거가 아니라 **loopback 밖에서
  오고 비밀번호를 묻지 않으며 거절도 아닌** 줄이다 — `VALID UNTIL` 은 비밀번호 계열 인증에서만
  검사되므로 `ident`·`cert`·`gss` 같은 줄은 `trust` 가 아니면서도 기한을 보지 않는다. loopback
  판정은 주소와 **넷마스크를 함께** 본다(`127.0.0.1/0` 은 전 주소 범위라 loopback 이 아니다). IP
  꼴이 아닌 주소(`all`·`samehost`·`samenet`·호스트 이름)는 **센다** — 보수적으로 틀린다. 이
  스크립트는 접속 규칙을 고치지 않는다 — 그 수를 보고 운영자가 판단한다.

### 20.2 다시 치기 — 반입이 새 표를 들인 뒤

새 표는 **그 SQL 을 다시 칠 때까지 읽히지 않는다**(기본 권한을 쓰지 않는 선택이다 — 자격 재료를 든 새
표가 조용히 읽히는 쪽보다 조사 질의가 크게 서는 쪽을 골랐다). 통로가 접속할 때마다 그 수를 말한다:

```
run-readonly: 자세 ok — 세션 주체 bidvector_readonly · 읽히지 않는 표 3
run-readonly: public 에 읽히지 않는 표가 3 개 있다 … 처방: 운영자가 'bash tools/census/apply-readonly-role.sh --apply' 로 다시 친다
```

처방은 그 한 줄이고, 몇 번을 쳐도 같은 상태에 닿는다(수렴형).

**수렴의 뜻은 목록이 아니라 등식이다.** 「역할이 스스로 바꿀 수 있는 것」을 세어 보는 판은 네 번 깨졌다 —
비밀번호 · 역할 설정 · **DB 를 지정한** 역할 설정 · **자기 기본 권한**(`ALTER DEFAULT PRIVILEGES` 는
자기 앞으로는 누구나 친다). 그래서 지금 서 있는 보증은 이것이다: **다시 친 직후의 「역할의 발자국」은,
그 사이에 그 역할이 무엇을 했든 처음 친 직후의 것과 같다.** 발자국은 그 역할을 가리키는 카탈로그 행
전부(속성 · 비밀번호 유무 · 범위를 가리지 않는 설정 · 멤버십 · 모든 의존 행)이고, 그 등식을 매 PR 의
하네스와 `ReadonlyRoleTest` 가 잰다.

**다시 치기가 걷는 범위와 걷지 않는 범위**가 있다. 걷는 것은 **지금 DB 와 공유 객체 위에서 그 역할
앞으로 난 것 전부**다 — 스키마를 가리지 않는 부여(카탈로그 포함) · 시퀀스·함수 부여 · 스키마/DB/
테이블스페이스/서버 설정 매개변수 부여 · **그 역할의 기본 권한** · 그 역할이 소유한 객체. 걷지
**않는** 것은 둘이다: **다른 DB** 의 부여(이 파일은 그 DB 에 닿지 않고 통로도 닿지 않는다) · **모든
역할 앞으로 난 부여**(`… TO PUBLIC` — 앱 역할의 것이기도 해서 걷으면 출하 경로가 깨진다).

**걷기 앞에 가드가 하나 선다.** 그 걷기가 지우는 것은 **소유 객체만이 아니다** — 그 역할을 겨냥한
**행 보안 정책**도 함께 건드린다(그 역할만 겨냥했으면 정책을 지우고, 다른 역할과 함께면 그 역할만
뺀다). 그래서 가드는 「소유」를 열거하지 않고 **걷기 밖의 것**을 여집합으로 센다: 부여 항목과 그 역할
자신의 기본 권한 행이 **아닌** 것이 하나라도 있으면 **아무것도 걷지 않고 `9` 로 선다** — 그 판은
소유권이나 정책을 누가 두었는지 사람이 보고, 되돌린 뒤에 다시 친다. 거절 문면이 그 꼴과 카탈로그를
짝으로 낸다(`r/pg_policy`·`o/pg_class` 따위).

**그래도 조용하지는 않다 — 자세 점검이 두 축으로 본다.**

- **누가 이 역할 앞으로 부여를 냈는가**(`pg_shdepend`). 어떤 객체의 ACL 이 이 역할을 들면 종류와 DB 를
  가리지 않고 그 행이 선다. 허용은 하나뿐이다: **지금 DB 의 부여 대상 표**. 그 밖이면
  `acl-beyond-tables`, 허용된 표 위에서 권한 종류가 SELECT 를 넘으면 `acl-beyond-select` 다.
- **그 역할이 결국 무엇을 할 수 있는가**(`effective-privileges`). 앞 축은 **모든 역할 앞으로 난
  부여**(`… TO PUBLIC`)와 **그 역할이 소유한 객체**를 싣지 않는다 — 그 길로 들어온 쓰기 권한 아홉
  가지에서 앞 축만 두었을 때 자세가 맞다고 나왔다(실측). 이 축은 관계의 쓰기 권한 · 시퀀스 사용 ·
  **직접 부여 없이 읽히는 열** · 스키마/DB 생성 · 정의자 권한 함수 실행 · 소유한 객체 · 모든 역할
  앞의 서버 설정 매개변수를 잰다. 문면이 어느 축이 울었는지 댄다.

**처방은 어느 축이 울었느냐가 아니라 그 부여가 걷는 범위 안인가로 갈린다.** 위 「걷는 것」(지금 DB 와
공유 객체 위에서 **이 역할 앞으로** 난 것)이면 **다시 치기가 지운다**. 그 밖(다른 DB · 모든 역할 앞의
부여)이면 다시 쳐도 남으므로 적용이 `7` 로 끝난다 — 그때는 **누가 그 부여를 냈는지**를 먼저 보고
소유자 접속으로 걷는다.

**두 축도 모든 것을 보지는 못한다.** 모든 역할 앞으로 난 부여 가운데 위 일곱 축 밖의 것
(테이블스페이스 · large object · 타입 · 언어 등)과 **시스템 스키마 안의 관계에 난 부여**는 자세가 보지
못한다 — 유효 권한 축의 모집단이 시스템 스키마를 빼기 때문이고(카탈로그는 모든 역할 읽기가 기본값이라
넣으면 자세가 영구히 어긋난다), 그 가운데 경계에 바로 닿는 **자격 재료 표 둘**(`pg_authid`·`pg_shadow`)
만 직접 재고 있다. 임시 표도 자세 밖이다. 그런 부여를 낼 수 있는 것은 소유자뿐이다.

**임시 객체와 `owned-object` 의 관계** — 임시 표·시퀀스·뷰에는 소유 의존 행이 서지 않으므로(실측) 그
역할의 다른 세션이 임시 표를 쥐고 있어도 자세는 조용하다. 다만 임시 객체가 소유 행을 세우는 판이 생기면
그 항목이 울 수 있다는 것만 알아 둔다.

### 20.3 통로 — 조사 질의 보내기

```bash
cd <저장소>
bash tools/census/run-readonly.sh tools/census/server-encoding.sql
```

인자는 **저장소 루트 상대 경로 하나**이고 그 경로가 `HEAD` 에 커밋돼 있어야 한다. 접속 주체는 이
스크립트의 상수라 인자·환경으로 바꿀 수 없다. 접속할 때마다 자세를 재고, 어긋나면 질의를 보내지 않는다.

### 20.4 어긋날 때 — 종료 코드

| 코드 | 뜻 | 할 일 |
| --- | --- | --- |
| `2` | 보내기 전 거절(인자가 하나가 아니다 · 경로가 커밋돼 있지 않다 · 크기 상한) — **접속 0 회** | 문면이 사유를 댄다 |
| `3` | 환경을 읽지 못했다(프로젝트 이름 · 컨테이너가 돌고 있지 않다) | §3·§0 으로 컨테이너부터 본다 |
| `4` | **자세를 재지 못했다** — 역할이 없거나 접속이 거절된다. **조사 질의 접속 0 회** | §20.1 로 역할을 세운다 |
| `5` | **자세가 어긋났다** — 점검 접속은 섰고 **질의를 보내지 않았다**. 어긋난 항목이 문면에 뜬다 | §20.2 로 다시 친다. 항목이 `session-subject`·`memberships`·`privilege-attributes` 면 **누군가 그 역할을 손댔다는 뜻**이니 다시 치기 전에 그 사실을 적는다. `acl-beyond-tables`·`acl-beyond-select`·`effective-privileges` 면 §20.2 의 「걷는 범위 안인가」를 먼저 본다(문면이 그 ACL 자리의 카탈로그 이름 또는 어긋난 축의 이름을 댄다) |
| `128` 등 | **git 쪽 실패**(커밋된 blob 을 흘리지 못했다) — `pipefail` 아래에서 그 코드가 올라온다 | `<저장소>` 가 성한 git 트리인지 본다. 질의는 나가지 않았다 |
| 그 밖 | psql 의 코드 | 질의 문면을 본다 |

**적용 스크립트(`apply-readonly-role.sh`)의 코드는 따로다.** `0` 전부 섰다 · `2` 보내기 전 거절(인자
·blob — 접속 0 회) · `3` 환경을 읽지 못했다 · `4` 적용 뒤 **자세를 재지 못했다** · `6` **적용이
실패했다**(한 트랜잭션이라 아무것도 남지 않았다) · `7` 적용은 섰는데 **자세가 어긋난다** · `8` 적용은
섰는데 **접속 규칙의 전제가 서지 않는다** · `9` **역할이 걷기 밖의 것을 가리키고 있어 아무것도 치지
않았다**(소유 객체 · 행 보안 정책 등 — §20.2 끝). 플래그 없는 보고 모드는 **언제나 `0`** 이고 「재지 못했다」와
「어긋났다」를 문면으로 가른다.

역할 SQL 자체(`tools/census/readonly-role.sql`)를 통로로 보내면 DB 가 거절한다 — 그 파일은 소유자가
`--apply` 로 치는 것이고, 통로의 역할 접속으로는 서지 않는다.

### 20.5 이 절의 걸음은 어디서 쟀는가

전부 **버릴 컨테이너**에서 쟀다(운영 DB 접촉 0). 매 PR 의 `container` job 이 같은 측정을 다시 돈다
(`tools/census/readonly-role-check.sh`, S-27f) — 역할 없음 · 자세 항목마다 하나씩 바꿔치운 역할 ·
맞는 역할 · 사용자 이름을 바꾸려는 인자·환경. 실 마이그레이션 스키마 위의 읽기 범위 등식은 Kotlin
쪽(`ReadonlyRoleTest`)이 잰다.

## 21. 주 캠페인 스냅숏 추출 — 손 실행 · 모집단 · 읽는 법 (M16/16F-2)

채점(16F)은 두 걸음이다 — 스냅숏 추출(Kotlin 러너)과 백테스트(Python). 이 절이 **앞의 걸음을 운영에서
거는 법**을 적는다. 뒤의 걸음은 이 절이 적지 않는다: 채점 호출의 꼴은
`docs/runbook/m6-6g-real-collection.md` §2-4(백테스트 — Python, 저장소 밖 입력·출력)가 정본이고,
스냅숏 여럿을 받는 인자의 꼴은 `16F-1` 이 정한다.

호출은 저장소의 **`tools/prod-snapshot-extract.sh`** 가 지고, 모양은 §15 의 승격 래퍼와 같다(같은
compose 파일 셋 · 같은 프로젝트 이름 · 같은 env 파일 · release 태그는 `<state>/current` ·
`--pull never` · 잠금 둘 · manifest 이미지 ID · 반입 트리 == 그 release 의 커밋 · 설정 통로 · 일회
컨테이너 잔존과 이름 충돌 · 신호 trap · 메모리 덮기 · 실행 상태 두 층). 실행 상태 술어는 §14·§15 와
**같은 한 벌**이다(`tools/prod-env.sh`).

**§15 와 다른 것이 넷이다.**

**① 뿌리가 둘이다.** `--run-state-root` 는 수집·승격이 쓰는 그 자리이고(읽고 잠근다),
`--output-root` 는 스냅숏 세 바이트가 쌓이는 **새 자리**다. 둘 다 운영자가 한 번 만들고 래퍼는
**만들지 않는다**(`-d` 가 아니면 거절 — 경로를 잘못 대면 모집단의 진도가 0 에서 다시 선다). 둘을
같은 자리로 대면 거절한다. 그 아래 갈래(`opening`)와 주 디렉터리는 래퍼가 §14.1 과 **같은 술어**로
만든다 — 갈래 `2700` · 잎 `2770` · gid 는 뿌리의 것 · 심링크 거절.

**② 어느 주를 뽑는지는 래퍼가 정한다.** 주 · 디렉터리 · 스냅숏 id 를 받는 인자가 **없다**. 첫 주부터
오늘(KST)이 든 주까지 걸으며 주마다 상태를 하나로 정해 줄로 찍고, 「수집 완결 ∧ 그 주의 틀을 전수로
확정 ∧ 아직 안 뽑음」인 **가장 이른 주 하나**를 뽑는다. 한 번의 실행은 **주 하나**다 — 모집단의 주를
다 뽑으려면 「뽑을 주가 없다」가 나올 때까지 다시 건다.

**③ 「전수로 확정했다」는 파일이 말한다.** 그 주의 표본 범위 기록(`sample-scope.json`)에서 층이 하나
이상이고 **모든 층에서 `available == taken`** 이어야 모집단이다(계약 F-1 ⑵). 요청한 표본 크기
(`requested`)는 전수 여부를 말하지 않는다 — 운영 여섯 주는 전부 12,000 을 요청했고 확정은 3,167 ~
5,672 였다. 일곱째 주 `2026-W47` 도 전수로 확정돼 뽑혔고 확정은 6,315 였다(2026-12-24 · §21.2). 표집으로
돌아간 주는 `excluded-sampled` 로 줄이 나고 빠진다. 그 기록을 **판정할 수 없으면 건너뛰지 않고 멈춘다**(아래
§21.5).

**④ unit 과 timer 를 만들지 않는다.** 손 실행뿐이다(§21.6) — 뽑는 일은 캠페인마다 한 번이고, 실행
상태 디렉터리에 쓰므로 수집·승격이 쉬는 창에서 운영자가 건다.

### 21.1 선행 — 출력 자리 (한 번)

실행 상태 뿌리는 §14.1 이 이미 만들었다. 출력 뿌리만 **형제 자리**로 한 번 만든다.

```bash
sudo install -d -m 2700 -o "$USER" -g 10001 /var/lib/bidvector-v2-snapshots
```

`-g 10001` 은 app 이미지의 gid 다(§14.1 과 같은 값 · 같은 사유). 그 아래 `opening/<주>` 두 층은
래퍼가 만들고, 잎만 `2770` 이라 일회 컨테이너가 `--user` 없이 그 자리에 쓴다.

### 21.2 거는 법 — 손 실행

**수집·승격이 쉬는 창에서** 건다(§21.6). 한 번에 주 하나이므로 「뽑을 주가 없다」가 날 때까지 다시 건다.

```bash
cd <저장소>
./tools/prod-snapshot-extract.sh --env-file /etc/bidvector-v2/prod.env --state-dir /var/lib/bidvector-v2 --run-state-root /var/lib/bidvector-v2-run-state --output-root /var/lib/bidvector-v2-snapshots --first-week 2026-W41 --extract-mem 14g --heap 12g
echo "exit=$?"
```

**메모리 두 값은 테스트 단계의 값이고, 운영 실측이 한 번 섰다(2026-12-24 · `16F-3`).** `14g`/`12g` 는
6G 예행이 쓴 짝이고(`tools/sample-import-6g.sh` 의 기본값) 그 실행이 이 짝 그대로 돌았다 — 그래서
위 줄은 바뀌지 않았다. 추출은 행을 흘려 세지 **않는다** — 표본 밖 공고의 키까지 전부 메모리에 모으고
원문 표를 창 없이 전건 읽는다. 그날의 수: 주 일곱(확정 표본 3,167 ~ 6,315 · 표본 밖 키 115,738 ~
118,886)에서 주마다 125 ~ 149 초가 들었고, 일회 컨테이너의 메모리는 최대 1.82 ~ 2.44 GiB 였다
(`docker stats` 를 약 6 초 간격으로 읽은 표본의 최대다 — 표본 사이의 봉우리는 보지 못한다). 관측한 최대는 한도의
6 분의 1 남짓이지만 **낮춘 짝은 돌려 보지 않았다** — 짝을 낮춰도 되는지는 이 실행이 말하지 않고, 여력 문턱에 걸려
한도를 낮춰 거는 날(§21.5)에는 그 실행이 그 짝의 첫 실측이다. 승격의
실측(표본 4,191 → 1,310 MB)은 **다른 러너의 수라 쓸 수 없다**. 한도는 힙보다 커야 한다(아니면 거절 —
cgroup SIGKILL 137).

`--first-week` 는 캠페인의 첫 주다. 하한은 `2026-10-05`(6G 창과 겹치지 않는 첫 월요일)이고 그보다
이른 주는 거절한다 — 6G 는 **다른 캠페인의 표집 표본**이고 한 모집단으로 읽지 않는다(계약 F-1).

### 21.3 종료 코드 — 래퍼의 것과 러너의 것

러너의 열거는 수집·승격과 **같은 것**(`CollectionExitCode`)이고, 래퍼는 그 다섯을 전부 이름으로 받아
자기 번역(`5`·`6`·`7`)과 겹치지 않게 낸다 — `tools/prod-guards-check.sh` 가 그 집합 등식을 잰다.

| exit | 뜻 | 처방 |
|---|---|---|
| `0` | **뽑았다**(추출 표식이 섰다). **뽑을 주가 없는 run 도 0 이다** — 결말 줄이 둘을 가른다 | 없다. 다시 걸어 다음 주로 간다 |
| `1` | 러너 실패 — 예외 · 기동 거부 · **확정 표본 부재** · cgroup 밖 OOM | 결말 줄의 사유 토큰을 본다 |
| `2` | `INCOMPLETE` — 추출 경로에는 내는 자리가 **없다**. 러너에 멈출 예산이 생겼다는 뜻이다 | 그 줄을 보고 이 표를 함께 고친다 |
| `3` | 래퍼의 전제 실패(인자 · 뿌리 · 모집단 판정 · `jq` · 트리 · **release** manifest · 잔존 · 여력 — 래퍼 머리말의 표와 같은 열거다. 여기의 manifest 는 **반입 기록**이지 스냅숏의 `manifest.json` 이 아니다). **추출 표식 세우기 실패도 여기 온다** — 그 run 의 산출물 셋은 **섰고** 표식만 못 세웠다(다음 run 이 그 주를 다시 뽑아 덮어쓴다 — 멱등이라 해는 없다) | 문면이 가리키는 자리를 고친다(§21.5) |
| `4` | **미뤘다**(잠금 경합 — 수집·승격·반입이 도는 동안) | 쉬는 창에서 다시 건다 |
| `5` | 러너 `ALREADY_RUNNING`(옛 `3`) — 래퍼를 거치지 않은 실행이 그 디렉터리를 쥐었다 | 그 프로세스를 찾는다 |
| `6` | 러너 `UNLOCKABLE`(옛 `4`) — 자물쇠를 **걸 수 없다** | 실행 상태 주 디렉터리의 경로·권한을 고친다 |
| `7` | 모르는 코드(`docker run` 자신의 실패 · 신호 · cgroup OOM `137`) | 아래 §21.5 |

### 21.4 읽는 법 — 모집단 표와 마침 줄

실행마다 **모집단 표**가 먼저 나온다. 주마다 한 줄이고, 상태는 다섯 가운데 하나다.

```
prod-snapshot-extract: population week=2026-W41 state=extracted
prod-snapshot-extract: population week=2026-W42 state=selected
prod-snapshot-extract: population week=2026-W43 state=pending
prod-snapshot-extract: population week=2026-W44 state=not-complete
prod-snapshot-extract: 모집단 — 걸은 주 4 · 뽑음 1 · 뺌 0 · 남음 2 · 미완결 1 · 판정 불가 0
```

- `not-complete` — 수집 완결 표식이 없다(아직 모집단이 아니다).
- `excluded-sampled` — 완결은 됐는데 **표집**으로 돌아간 주다(모집단에서 뺀다).
- `extracted` — 뽑았다(표식 **과** 산출물 셋이 함께 있다).
- `selected` — 이 run 이 뽑는 주다. **단, 표에 `undecidable` 이 하나라도 있으면 그 run 은 끊기므로 이
  줄은 실현되지 않는다** — 어긋남을 고친 뒤의 run 은 **더 이른** 주를 고를 수 있어 그 줄이 두 번 틀린다.
- `pending` — 같은 조건인데 더 늦다. 다음 run 이 간다.
- `undecidable` — **판정할 수 없다**(범위 기록이 깨졌거나 · 표식과 산출물이 어긋났다). 이 상태가 하나라도
  있으면 그 run 은 표를 끝까지 찍은 **뒤** `exit 3` 으로 끊고 **아무것도 뽑지 않는다**(§21.5).

**이 줄들이 모집단의 증인이다** — 판정 보고(`16F-3`)가 옮기는 것은 **끊기지 않은**(exit 0) 마지막 실행의
표다. `exit 3` 으로 끊긴 run 의 표는 고칠 자리를 가리키는 진단이지 증인이 아니다. 요약 줄은 **그 표
안에서 닫힌다**: `뽑음 + 뺌 + 남음 + 미완결 + 판정 불가 = 걸은 주` 다(위 보기는 1+0+2+1+0 = 4). 오늘이
든 주 **뒤**의 주는 걷지 않으므로 줄이 나지 않는다.

그다음 요약 줄(`release … · 주 … · 스냅숏 … · 실행 상태 … · 출력 …`)이 나오고, 러너의 **마침 줄**이
그 뒤에 온다.

```
snapshot-extract finished rows=N sampleSize=N sampledWithoutDetail=N skippedWithoutNotice=N incompleteAxis=N unusableRawRows=N blankNoticeNumber=N malformedRound=N unknownEndpoint=N fractionalAmounts=N incompleteAValues=N outsideSample=N bytes=N
```

그 줄의 계수가 **유일한 공시 자리**다(manifest 어휘를 늘리지 않는다). 끝으로 래퍼가 표식을 세웠다는
줄이 난다. 산출물은 `<출력 뿌리>/opening/<주>/` 의 셋이다 — `rows.jsonl` · `manifest.json` ·
`sample-list.tsv`(확정 표본 목록의 바이트 그대로 — 판독이 manifest 해시를 그 파일로 대조한다).

### 21.5 어긋날 때

- **`exit 3` · 「표본 범위 기록을 전수인지 판정할 수 없다」** — 완결 표식이 선 주의 `sample-scope.json`
  이 없거나 · JSON 이 아니거나 · `strata` 가 없거나 비었거나 · 층의 `available`·`taken` 이 수가 아니다.
  **건너뛰지 않는 것이 설계다**: 조용히 빼면 모집단이 말없이 줄고 그 결손은 판정 보고의 어느 수에도
  드러나지 않는다. 그 주의 수집이 어디서 멈췄는지 §15.9 로 보고, 기록이 성하면 그 파일을 본다.
- **`exit 3` · 「추출 표식은 있는데 산출물 셋이 다 서 있지 않다」** — 표식과 산출물이 어긋났다. 문면이
  **없는 것**을 이름으로 든다. 러너가 죽어 **반쯤 쓴 주 디렉터리**가 남았는데 표식만 서 있거나(래퍼는
  그렇게 세우지 않는다 — 손으로 세웠다는 뜻이다), 주 디렉터리를 지우고 표식을 안 걷었다. 러너는
  `rows.jsonl` → `manifest.json` → `sample-list.tsv` 를 **그 순서로** 쓰므로 마지막 하나만 빠진 꼴이
  가장 흔하고, 그 파일은 **판독이 manifest 해시를 대조하는 바로 그 바이트**라 채점이 거기서 선다.
  그 주의 출력 디렉터리와 표식을 **함께** 치운 뒤 다시 건다:
  `rm -rf <출력 뿌리>/opening/<주> <출력 뿌리>/opening/<주>.extracted`.
- **`exit 3` · 「available 메모리가 …」 / 「swap 여유가 …」** — host 여력이다. 문턱은 상수가 아니라
  **`--extract-mem` 의 함수**다: available ≥ 한도 + 2GB · swap free ≥ 2GB(§21.2 의 `14g` 면
  available 16,384MB 다). 이 host 는 earlyoom 이 java 를 먼저 죽인 기록이 있다 — 한가한 시각에 다시
  걸거나 한도를 낮춘다(힙보다는 커야 한다). `free -m` 으로 그 둘을 먼저 본다.
- **`exit 3` · 「jq 가 필요하다」 / 「jq 가 가장 단순한 JSON 도 읽지 못한다」** — **도구**다. 전수 판정이
  `jq` 를 지나므로 그 문턱이 모집단 걷기보다 **앞**에 선다(모집단 표가 한 줄도 나오지 않는다). 그 주의
  `sample-scope.json` 은 멀쩡하다 — `jq` 를 고친 뒤 다시 건다.
- **`exit 3` · 「--first-week 보다 이른 완결 주가 있다」** — 그 인자는 걷기의 시작점일 뿐 **모집단을
  고르는 인자가 아니다**. 문면이 빠질 뻔한 주를 전부 들므로, `--first-week` 를 캠페인의 첫 주
  (§21.2 의 `2026-W41`)로 되돌려 다시 건다. 하한(6G 창)보다 이른 주는 애초에 모집단 밖이라 들지 않는다.
- **`exit 3` · 표의 `undecidable` 이 둘 이상** — 어긋난 주를 **모아서** 한 번에 끊는다(표는 끝까지
  찍는다). 문면의 둘째 줄부터가 나머지 어긋남이다 — **전부** 고친 뒤 다시 건다(한 라운드에 하나씩
  고치지 않아도 된다).
- **반쯤 쓴 주 디렉터리** — 러너는 출력 파일 셋을 차례로 쓴다. **표식이 없는 주 디렉터리는 믿지
  않는다**(다음 run 이 그 주를 다시 뽑아 같은 이름의 파일을 덮어쓴다 — 지우지 않아도 된다).
- **`exit 7` · `137`** — cgroup OOM 이다. `--extract-mem` 를 올린다(힙보다 커야 한다). 추출은 표본 밖
  공고 키를 **전부** 모으고 원문 표를 전건 읽으므로 이 축이 운영 크기에서 가장 크다
  (`OPEN-16B-GAUGE-SCAN-COST` 와 같은 계열). **canonical 쓰기는 0 이고 추출 표식도 서지 않는다** —
  되돌릴 것은 출력 주 디렉터리의 반쯤 쓴 파일뿐이고 다음 run 이 덮어쓴다.
- **`exit 3` · 「실행 상태의 주 디렉터리가 없다」** — 그 주의 수집이 아직 안 돌았거나 자리를 옮겼다.
  **만들지 않는다**(빈 자리를 만들면 러너가 표본 부재로 끝나고 그 결말이 「수집이 아직 안 돌았다」와
  구별되지 않는다). §15.2 로 그 주의 수집을 먼저 본다.
- **`exit 3` · 「… root 가 없거나 디렉터리가 아니다」** — 뿌리를 잘못 댔다. 래퍼는 뿌리를 만들지 않는다
  (§21.1 이 그 자리를 만든다).
- **`exit 4` 가 이어진다** — 수집(00:30) 또는 승격(05:30 · 재승격 15:30)이 잠금을 쥐고 있다.
  아래 쉬는 창에서 다시 건다.
- **전수가 아닌 주가 나왔다**(`excluded-sampled`) — 그 주는 모집단 밖이고 추출도 채점도 하지 않는다.
  그 사실과 주 표기를 판정 보고에 적는다(계약 F-1 — 「⑵ 에 걸린 주는 넣지 않고 그 사실을 보고한다」).

### 21.6 쉬는 창 · unit 을 만들지 않는 사유

추출은 **실행 상태 디렉터리에 쓴다**(자물쇠 · 장부 재동기). 겹침은 잠금 둘이 지고 겹치면 `exit 4`
(미룸)지만, 미루면 그날 아무것도 뽑지 못한다. unit 시각 표(§16 의 아침 창 · §18.2 · §19.4)에서 아무
unit 도 없는 창은 **11:00 ~ 13:00 KST** 하나다 — 그 창에서 건다.

unit 과 timer 를 만들지 않는다. 뽑는 일은 캠페인마다 한 번이고(모집단의 주를 다 뽑으면 끝난다) 실행
승인이 운영자의 걸음이다(`milestone-16.md` 「운영자 걸음」). 그래서 unit 등재본
(`config/quality/run-watch-units.txt` · 경보 drop-in · 타이머 시각 · `TimeoutStartSec` ·
`SuccessExitStatus` 다섯 집합)은 이 절로 **늘지 않는다**.
