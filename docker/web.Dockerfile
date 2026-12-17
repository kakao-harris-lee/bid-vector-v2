# M7/7F-local — web 정적 이미지(scope.md 산출물 1). 번들을 **이미지 안에서** 만든다
# (`docker/ml-serving.Dockerfile` 과 같은 형태이고 `docker/app.Dockerfile` 과는 다르다 —
# 그쪽이 밖에서 만든 `bootJar` 를 받는 이유는 Gradle 이 무겁고 CI 가 이미 `setup-gradle` 을
# 갖췄기 때문이다. npm 빌드는 그 축에 들지 않으므로 `docker build` 한 번으로 이미지가
# 나오게 둔다 — 로컬 스모크가 web 빌드를 따로 요구하지 않는다).
#
#     docker compose -f docker/compose.yaml -f docker/compose.local-tls.yaml build web
#
# 베이스 셋 다 다이제스트로 고정한다(멀티플랫폼 index 의 다이제스트 — node 는 2026-10-16 실측,
# alpine 은 2026-10-29 · golang 은 2026-11-20 실측). `:latest`·미고정 태그는 쓰지 않는다(6C 위생 기준 (2)).
FROM node:24.12.0-slim@sha256:7326fb2dbdce998edd72140946851be64ef4a643e8715e138ca467e8e9d92c99 AS builder

# `@playwright/test` 의 설치 훅이 브라우저(수백 MB)를 내려받는다 — 이 stage 는 번들만 만들고
# e2e 는 `web` job 이 자기 자리에서 돌리므로 받지 않는다.
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1

WORKDIR /src/web

# 잠금 파일 먼저 — 소스가 바뀌어도 설치 layer 는 캐시된다.
COPY web/package.json web/package-lock.json web/.npmrc web/.nvmrc ./

# **Node 버전의 정본은 `web/.nvmrc` 하나다**(ADR 0011 D-1). 위 `FROM` 은 그 정본을 따라야 하는
# 둘째 자리이므로, 어긋나면 **이 자리에서 빌드를 멈춘다** — 주석으로 「맞춰 두라」고 적는
# 대신 구조로 잠근다. `.npmrc` 의 `engine-strict` 도 같은 방향이지만 그것이 보는 것은
# `package.json` 의 범위(>=24 <25)이고, 이 검사가 보는 것은 **정본 파일과의 등식**이다.
RUN set -eu; \
    want="$(head -n1 .nvmrc | tr -cd '0-9.' | cut -d. -f1)"; \
    have="$(node -v | tr -cd '0-9.' | cut -d. -f1)"; \
    [ -n "$want" ] || { echo "web/.nvmrc 에서 major 를 읽지 못했다" >&2; exit 1; }; \
    [ "$want" = "$have" ] || { \
        echo "베이스 Node major($have)가 web/.nvmrc($want)와 다르다 — 이 Dockerfile 의 FROM 을 정본에 맞춘다" >&2; \
        exit 1; \
    }

# 잠금 파일 밖 해석을 하지 않는다 — 잠금 파일과 `package.json` 이 어긋나면 설치가 실패한다
# (ci.yml `web` job 의 W-1 과 같은 명령).
RUN npm ci

# `npm run build`(= `vite build`)가 읽는 것만 넣는다. `eslint.config.js`·`playwright.config.ts`·
# `e2e/`·`config/gate-tests.txt` 는 게이트 레인의 입력이고 번들에 들어가지 않는다.
COPY web/index.html web/vite.config.ts web/tsconfig.json ./
COPY web/scripts ./scripts
COPY web/src ./src

RUN npm run build

# ---- caddy 바이너리 ----
# chore(2026-10-29, 운영자 지시 「면제를 늘리지 말고 Caddy 를 올려 해소」) — caddy 바이너리를 **우리가 빌드한다.**
# 2026-10-29 실측: 상류 최신 릴리스는 여전히 v2.11.7 이고 `caddy:2.11.7` 의 최신 재배포판도 같은 바이너리
# (go1.26.8 · go-jose v4.1.5 · x/net v0.59.0)를 싣는다 — 베이스 상향으로는 닫히지 않는다.
#
# 무엇을 빌드하는가는 `docker/caddy/` 세 파일이 정한다: `main.go` 는 caddy v2.11.7 의 `cmd/caddy/main.go`
# 그대로(표준 모듈만, 플러그인 0), `go.mod` 는 caddy v2.11.7 의 의존 그래프에서 **go-jose/v4 → v4.1.6 ·
# golang.org/x/net → v0.64.0 · klauspost/compress → v1.20.2 셋을 지목해** 올린 것이다. 지목한 상향이
# 다른 모듈의 최소 판을 함께 끌어올리기도 한다 — 그 수는 회차마다 다르다(11-07 은 다섯, 12-11 은 0).
# **공식 바이너리와의 차이가 몇인지는 여기에 적지 않는다**: 회차마다 바뀌는 값이라 적는 순간 낡는다
# (앞 판이 실제로 그랬다 — 12-11 회차가 지목 목록을 늘렸는데 그 수와 「둘」이 그대로 남았다).
# 각 회차의 실측은 아래 chore 주석이 가리키는 팩에 있다.
# `go.sum` 이 모듈 체크섬을 고정한다(`-mod=readonly` 라 어긋나면 빌드가 멈춘다). 빌드 방식·플래그는 caddy v2.11.7 의 `.goreleaser.yml` 과 같다(`go mod init caddy` 한
# 모듈에 `cmd/caddy/main.go`, `-trimpath`·`-ldflags='-s -w'`·CGO 끔·`-tags=nobadger,nomysql,nopgx`). `GOTOOLCHAIN=local` — go.mod 의 `go 1.26.12` 보다 낮은 toolchain 이면
# 다른 toolchain 을 내려받지 않고 실패한다.
#
# chore(2026-11-07) — x/net 을 v0.60.0 → **v0.62.0** 으로 올렸다(CVE-2026-78661 HIGH, 취약점 게이트의 차단
# 후보였다 — 등재가 아니라 상향으로 닫는다). 그 한 줄이 x/net 의 최소 판 요구로 **x/crypto v0.58.0 ·
# x/sync v0.24.0 · x/sys v0.49.0 · x/term v0.47.0 · x/text v0.43.0** 다섯을 함께 올린다. 모듈 **집합**은
# 그대로다 — 바이너리의 dep 은 147 로 같고 판만 움직인다. 절차는 runbook §8.3 의 셋째 갈래 그대로
# (위 빌더 이미지 안에서 `go get golang.org/x/net@v0.62.0 && go mod tidy`, caddy 판은 그대로 v2.11.7).
# 실측은 `reports/evidence/chore/cve-xnet-78661/`.
#
# chore(2026-11-20) — Go toolchain 을 **1.26.10 → 1.26.11** 로 올렸다(CVE-2026-97054 HIGH, 취약점 게이트의
# 차단 후보였다 — 등재가 아니라 상향으로 닫는다). 결함은 HTTP/1 서버의 `MaxBytesReader` 다: 한도를 넘을
# 때 자동으로 붙는 `Connection: close` 가 핸들러가 명시로 쓰는 헤더와 경합해(CWE-362) 그 서버가 런타임
# 패닉으로 죽을 수 있다. 움직인 것은 **둘** — 위 빌더 다이제스트와 `go.mod` 의 `go` 줄이고, runbook §8.3
# 셋째 갈래 중 `stdlib` 쪽이다(모듈 쪽이 아니다). 모듈은 **집합도 판도 그대로**다: 새 빌더 안에서
# `go mod tidy` 를 돌렸고 `go.sum` 은 바이트가 같다. caddy 판도 v2.11.7 그대로다.
# 실측은 `reports/evidence/chore/cve-go-stdlib-97054/`.
#
# chore(2026-12-11) — `github.com/klauspost/compress` 를 v1.20.1 → **v1.20.2** 로 올렸다
# (CVE-2026-116591 HIGH, 취약점 게이트의 차단 후보였다 — 등재가 아니라 상향으로 닫는다). 그 모듈은
# 이 바이너리의 응답 압축이 쓰는 자리다(web 의 Caddyfile 이 `encode zstd gzip` 을 건다). **이번에는
# 따라 올라온 것이 0 이다** — 11-07 회차가 x/net 하나로 다섯을 끌어올린 것과 다르고, 그 차이는
# 짐작이 아니라 측정된다: v1.20.2 의 go.mod 에는 `require` 블록이 **아예 없어**(의존 0) 남의 최소 판을
# 밀어 올릴 수단이 없다. 같은 사실이 go.sum 에도 나온다 — `/go.mod` 해시가 v1.20.1 과 **같은 값**으로
# 남고 바뀌는 것은 그 모듈의 `h1:` 줄이다(`/go.mod` 줄은 그대로다 — 그 모듈의 go.mod 가 바뀌지
# 않았다는 뜻이다. go.sum 의 diff 자체는 판 이름이 든 두 줄이다). 모듈 집합도, 그 밖의
# 판도, go.sum 의 줄 수도 그대로다. 절차는 runbook §8.3 의 셋째 갈래 그대로(위 빌더 이미지 안에서
# `go get github.com/klauspost/compress@v1.20.2 && go mod tidy`, caddy 판은 그대로 v2.11.7).
# 실측은 `reports/evidence/chore/cve-klauspost-compress-20261211/`.
#
# chore(2026-12-16) — Go toolchain 을 **1.26.11 → 1.26.12** 로 올렸다(`stdlib` 의 HIGH 다섯 —
# CVE-2026-97044 · -97047 · -97048 · -97049 · -97053 — 이 취약점 게이트의 차단 후보였다. 등재가 아니라
# 상향으로 닫는다). runbook §8.3 셋째 갈래 중 `stdlib` 쪽이고, 11-20 회차와 같은 꼴로 **빌더 다이제스트와
# `go.mod` 의 `go` 줄** 둘이 움직인다. 게이트가 읽는 것은 Dockerfile 의 글자가 아니라 **바이너리의 빌드
# 정보**이므로 산출 이미지에서 `go version -m` 으로 확인한다.
#
# **이 회차는 alpine 접미가 함께 움직인다** — `1.26.12-alpine3.23` 은 상류에 **없다**(실측: 그 태그는
# 404 이고, 1.26.12 의 alpine 갈래는 `-alpine3.24` 와 `-alpine`[= 3.25] 뿐이다). 그래서 `-alpine3.24` 로
# 간다. 고른 이유는 둘이다 — ⓐ alpine 의 minor 를 **명시**하는 지금의 꼴을 지킨다(`-alpine` 은 alpine
# minor 를 따라 움직이는 별칭이라 핀의 뜻이 약해진다) ⓑ 이 stage 의 alpine 은 **출하 이미지에 들어가지
# 않는다**: CGO 를 끄고 정적으로 굽고 아래 runtime stage 로 넘기는 것은 `/out/caddy` 한 파일뿐이며,
# 그 stage 의 베이스는 따로 핀한 `alpine:3.23.7` 이다. 즉 이 접미는 **빌드 도구의 OS** 이고 스캔 대상이
# 아니다(위생 게이트가 재는 base-layer 사슬도 runtime stage 의 것이다).
#
# **이 회차부터 빌더와 런타임의 alpine minor 가 다르다**(빌더 `-alpine3.24` · 런타임 `alpine:3.23.7`).
# **맞추려고 런타임을 따라 올리지 않는다** — 런타임 베이스 상향은 위생 정책의 base-layer 다이제스트와
# 취약점 정책의 하한 선언이 함께 걸린 **별도의 일**이다. 다음 회차가 이 갈림을 「둘을 맞춘다」로 읽지
# 않게 여기 적는다(그 갈림의 결과는 게이트가 잡지만, 그때는 이미 베이스가 움직인 뒤다).
#
# `1.27` 갈래로는 가지 않는다 — Go minor 를 넘기면 caddy 판과의 궁합을 새로 재야 하고, 이 회차가 닫으려는
# 것은 같은 minor 의 patch 로 이미 닫힌다(게이트의 고친 판 칸도 `1.26.12` 를 먼저 든다).
# 실측은 `reports/evidence/chore/cve-go-stdlib-xnet-shadow-20261216/`.
#
# chore(2026-12-16, 같은 회차의 둘째 축) — `golang.org/x/net` 을 v0.62.0 → **v0.64.0** 으로 올렸다
# (CVE-2026-97044 · -97047 HIGH). 이 둘은 위 stdlib 다섯 가운데 둘과 **같은 식별자**인데, 게이트의
# 판정 단위가 `[식별자 + 꾸러미]` 라 `stdlib` 행과 `golang.org/x/net` 행이 **따로** 선다 — 그래서 한
# 축만 닫으면 나머지 축의 행이 그대로 남는다(이 회차의 차단 후보 일곱 = stdlib 다섯 + x/net 둘).
# 11-07 회차와 **같은 다섯**이 최소 판 요구로 따라 올라간다 — x/crypto v0.60.0 · x/sync v0.25.0 ·
# x/sys v0.50.0 · x/term v0.48.0 · x/text v0.44.0. 모듈 **집합**은 그대로이고(require 수 유지) go.sum 의
# 줄 수도 그대로다 — 판만 움직인다. 절차는 runbook §8.3 셋째 갈래의 모듈 쪽 그대로(위 빌더 이미지
# 안에서 `go get golang.org/x/net@v0.64.0 && go mod tidy`, caddy 판은 그대로 v2.11.7).
#
# **이 stage 는 `docker/web.Dockerfile` 과 `docker/proxy.Dockerfile` 에 같은 글자로 있다.** 두 이미지의
# 바이너리가 같은지는 글자가 아니라 산출물로 잠근다 — `tools/local-tls-build.sh` 가 두 이미지의
# `/usr/bin/caddy` sha256 이 다르면 실패한다.
FROM golang:1.26.12-alpine3.24@sha256:331a6c8bb44067c328e5bf9b1dece056b1583432ece8f14fd160166c12fc98ef AS caddy-build
ENV CGO_ENABLED=0 GOTOOLCHAIN=local GOFLAGS=-mod=readonly
WORKDIR /src/caddy
COPY docker/caddy/go.mod docker/caddy/go.sum docker/caddy/main.go ./
RUN go build -trimpath -ldflags='-s -w' -tags=nobadger,nomysql,nopgx -o /out/caddy . && /out/caddy version

# ---- runtime ----
# 런타임 베이스는 공식 caddy 이미지와 같은 alpine 판이고(공식 2.11.7 = alpine 3.23.7), 공식 이미지의 런타임
# 단계를 그대로 옮긴다 — 같은 패키지 넷(`ca-certificates curl libcap mailcap`), 같은 `XDG_*`·`WORKDIR`·
# `EXPOSE`, 같은 `setcap`. 다른 것은 바이너리의 출처(위 stage)와 아래 **하한 여덟**이다.
#
# 하한 여덟(`curl`·`libcurl` ≥ 8.23.0-r0, `brotli-libs` ≥ 1.2.1-r0, `libcrypto3`·`libssl3` ≥ 3.5.10-r0,
# `busybox`·`busybox-binsh`·`ssl_client` ≥ 1.37.0-r32) —
# compose healthcheck 가 쓰는 `curl` 과 그 의존이 취약점 게이트의 차단 후보였다(CVE-2026-92392 ·
# CVE-2026-111497). 패키지는 공식 이미지처럼 빌드 시점의 alpine v3.23 index 에서 온다(정확 판 고정이
# 아니다 — 정확 고정은 alpine 이 옛 판을 index 에서 빼는 날 모든 빌드를 붉힌다). 하한은 그 index 가
# 고친 판보다 낮은 것을 주면 빌드를 멈춘다. 하한을 건 패키지는 **제약형 한 번만** 적는다 — 무제약
# `curl` 을 함께 적으면 인자 순서에 따라 apk 가 하한을 조용히 무시한다(검토 실측: `'curl>=99' curl`
# 순서면 exit 0).
#
# chore(2026-12-02) — `CVE-2026-107494`·`CVE-2026-124709`(둘 다 HIGH, `libcrypto3`·`libssl3` 3.5.9-r0)가
# 이 변경과 무관한 vuln DB 갱신으로 잡혀 열린 PR 들의 `container` job 이 web·proxy 두 이미지에서 붉었다.
# **베이스 상향은 닫는 것이 0 이다**(실측) — 같은 태그의 최신 index 는 아래 핀과 **같은** 다이제스트이고,
# 새 point release `alpine:3.23.8` 도 둘이 3.5.9-r0 그대로다. 수정판 **3.5.10-r0** 은 이 핀이 보는
# `v3.23/main` index 에 있으므로 하한 둘만 더한다 — 베이스 핀을 건드리지 않아 위생 정책 다이제스트·
# 배포판 선언이 함께 움직이지 않고 allowlist 등재 0 을 유지한다. OS 패키지 건이다(위 stage 가 굽는
# Caddy 바이너리의 gobinary finding 과는 다른 축이다 — 그 바이너리는 최종 이미지에 실려 스캔되고, 스캔
# 대상 밖인 것은 builder stage 의 layer 다).
# 실측은 `reports/evidence/chore/cve-openssl-alpine-20261202/`.
#
# chore(2026-12-02, 같은 날 둘째 건) — `CVE-2026-140044`(HIGH)가 같은 꼴로 busybox 축에 잡혀 열린
# PR 들의 `container` job 이 web·proxy 두 이미지에서 다시 붉었다. 한 CVE × 패키지 셋(`busybox`·
# `busybox-binsh`·`ssl_client` — 셋 다 alpine 베이스에 이미 깔려 있다, 새로 깔리는 것이 0 이다) =
# 차단 후보 셋. 설치판 **1.37.0-r30** → 수정판 **1.37.0-r31**(이 핀이 보는 `v3.23/main`). 여기서도
# 베이스 상향이 닫는 것은 0 이다(실측) — 같은 태그의 최신 index 는 아래 핀과 **같은** 다이제스트이고
# `alpine:3.23.8` 도 셋이 r30 그대로다. 그래서 하한 셋만 더한다.
# 실측은 `reports/evidence/chore/cve-busybox-alpine-20261202/`.
#
# chore(2026-12-18) — `CVE-2026-38754`(HIGH)가 같은 busybox 축 셋에 잡혔다. 설치판 **1.37.0-r31** →
# 수정판 **1.37.0-r32** — 하한 셋을 그 판으로 올린다(하한의 수와 꾸러미 집합은 그대로다). 이번에 붉은
# 자리는 러너가 아니라 **운영 장비의 release 빌드**다: 러너는 캐시 없이 지어 아래 줄(그때는 `>=1.37.0-r31`)이
# 그 시점 index 의 판(r34)을 받았고(같은 커밋의 스캔이 초록), 그 장비는 2026-12-02 에 지은 layer(r31 — 옛
# 하한을 글자로는 채운다)를 캐시에서 꺼냈다. 하한의 글자가 바뀌어야 낡은 layer 가 더 맞지 않는다.
# 그 뒤 release 도 이미지를 캐시 없이 짓게 했다(`tools/prod-release.sh` — 같은 날의 후속) — 하한은 다시
# 하한의 일만 한다.
# 실측은 `reports/evidence/chore/cve-busybox-web-proxy-20261218/`.
#
# 라벨은 **보조 정보**다(D-6C-9) — 손으로 적는 자유 텍스트라 `FROM` 과 아무 것도 묶지 않는다. 구속력
# 있는 베이스 고정은 다이제스트 자신이다.
FROM alpine:3.23.7@sha256:ff7f0c727dd796aa36787bfcd9a64bf35a6ce72a73451b3359fde849b6703d63 AS runtime

LABEL org.bidvector.baseimage="alpine:3.23.7@sha256:ff7f0c727dd796aa36787bfcd9a64bf35a6ce72a73451b3359fde849b6703d63"
LABEL org.bidvector.caddy="v2.11.7 self-built (docker/caddy/go.mod)"

RUN apk add --no-cache ca-certificates libcap mailcap \
        'curl>=8.23.0-r0' 'libcurl>=8.23.0-r0' 'brotli-libs>=1.2.1-r0' \
        'libcrypto3>=3.5.10-r0' 'libssl3>=3.5.10-r0' \
        'busybox>=1.37.0-r32' 'busybox-binsh>=1.37.0-r32' 'ssl_client>=1.37.0-r32'

# 바이너리 복사와 `setcap` 을 **한 layer** 에서 한다 — `COPY` 뒤 별도 `RUN setcap` 은 xattr 하나 때문에
# 바이너리 전체를 새 layer 에 한 번 더 싣는다(실측 이미지 크기 2배).
RUN --mount=type=bind,from=caddy-build,source=/out/caddy,target=/tmp/caddy-build \
    set -eux; \
    install -m 0755 /tmp/caddy-build /usr/bin/caddy; \
    mkdir -p /config/caddy /data/caddy /etc/caddy; \
    chmod 1777 /config/caddy /data/caddy; \
    setcap cap_net_bind_service=+ep /usr/bin/caddy; \
    caddy version

ENV CADDY_VERSION=v2.11.7 XDG_CONFIG_HOME=/config XDG_DATA_HOME=/data
EXPOSE 80 443 443/udp 2019
WORKDIR /srv

# non-root — 고정 UID/GID, 시스템 계정 범위(app·ml-serving 이미지와 같은 10001). 베이스가
# alpine 이라 busybox `addgroup`/`adduser` 다.
RUN addgroup -S -g 10001 bidvector \
    && adduser -S -D -H -u 10001 -G bidvector -h /nonexistent -s /sbin/nologin bidvector

COPY docker/web.Caddyfile /etc/caddy/Caddyfile
# `--chown` 을 쓰지 않는다(app.Dockerfile 과 같은 사유) — 런타임 사용자에게 소유권을 주면
# 침해된 프로세스가 **재기동 뒤에도 남는 형태로** 번들을 고칠 수 있다. 이 서비스는 `/srv` 를
# 읽기만 한다(설정 자동 저장도 꺼 두었다 — `web.Caddyfile` 의 `persist_config off`).
COPY --from=builder /src/web/dist /srv

# 서드파티 고지는 **번들이 함께 낸다**(M18/18R-2 — 계약 D-12′). 앞 판은 서체 원문을 이 자리에서
# `/usr/share/licenses/` 로 복사했는데 그 자리는 **서브되는 트리 밖**이라, 번들을 받는 쪽에는 고지가
# 없었다. 실행 코드가 브라우저로 나가므로 고지도 함께 나가야 한다 — 그래서 빌드가 번들에 실린
# 패키지 전수의 원문을 모아 `dist/third-party-notices.txt` 로 내고, 바로 위 `COPY` 가 그것을 `/srv`
# 로 함께 옮긴다(서체도 그 파일의 한 절이다). 그 복사 한 줄은 그래서 **걷혔다**.
#
# 번들 꼴 게이트가 그 파일을 **이름 하나**로 받고, 번들 경계 플러그인이 패키지 집합을 다시 유도해
# 「절이 있고 비어 있지 않은가」를 검사한다. 읽는 사람 쪽 안내는 `web/THIRD_PARTY_NOTICES.md` 다.

USER bidvector

# 베이스(alpine)의 `CMD` 는 `/bin/sh` 다 — 이 이미지가 무엇을 실행하는지는 ENTRYPOINT 로 **명시하고**,
# `CMD` 를 비워 베이스의 `/bin/sh` 가 ENTRYPOINT 뒤에 인자로 붙지 않게 한다(`caddy run … /bin/sh` 가 된다).
ENTRYPOINT ["caddy", "run", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"]
CMD []
