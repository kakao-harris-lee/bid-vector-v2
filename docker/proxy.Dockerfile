# M7/7F-local — 리버스 프록시 이미지(scope.md 산출물 2). 설정은 **site 둘과 공유 본문 하나**
# (`docker/proxy.Caddyfile` · `docker/proxy.prod.Caddyfile` · `docker/proxy.site.caddy`, 7F 본편
# D-7F2-2)이고 셋 다 이미지에 굽는다 — bind mount 를 쓰지 않는다(뜬 컨테이너의 규칙과 저장소의
# 파일이 갈라질 자리를 만들지 않는다).
#
# 베이스·caddy 바이너리는 web 이미지의 runtime 과 **같다**(같은 alpine 다이제스트, 같은 caddy-build
# stage) — 고정해야 하는 베이스가 하나로 줄고, 두 이미지가 서로 다른 Caddy 판으로 갈라지지 않는다.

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
FROM alpine:3.23.7@sha256:ff7f0c727dd796aa36787bfcd9a64bf35a6ce72a73451b3359fde849b6703d63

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

# non-root — app·ml-serving·web 이미지와 같은 고정 UID/GID.
#
# web 이미지와 달리 **쓰기 가능한 디렉터리가 필요하다**: `tls internal` 이 실행 시 로컬 CA 와
# 인증서를 `$XDG_DATA_HOME/caddy`(= `/data/caddy`) 에 만든다. 위 단계가 만든 `/data`·`/config` 는
# root 소유라 그대로는 비-root 가 쓸 수 없다 — 소유권을 옮긴다. **볼륨을 붙이지 않으므로**
# 그 자리는 컨테이너 수명과 함께 사라진다(스모크의 「볼륨 잔여 0」과 「인증서는 실행 시
# 생성」이 같은 선택의 두 면이다).
RUN addgroup -S -g 10001 bidvector \
    && adduser -S -D -H -u 10001 -G bidvector -h /nonexistent -s /sbin/nologin bidvector \
    && mkdir -p /data/caddy /config/caddy \
    && chown -R 10001:10001 /data /config

# 설정 파일 셋 — 로컬 site(기본 ENTRYPOINT 가 읽는다) · 운영 site(`compose.prod.yaml` 의
# **`entrypoint:`** 가 고른다 — `command:` 로는 안 된다. 아래 ENTRYPOINT 가 이미 로컬 site 를 인자로
# 들고 있어서 `command:` 는 그 뒤에 덧붙을 뿐이고 로컬 site 가 뜬다) · 두 site 가 `import` 하는 공유 본문.
# 두 site 를 한 이미지에 구워 **게이트가 판정한 바이트가 두 프로필에서 같다**(운영용 이미지를 따로 만들지 않는다).
COPY docker/proxy.Caddyfile /etc/caddy/Caddyfile
COPY docker/proxy.prod.Caddyfile /etc/caddy/Caddyfile.prod
COPY docker/proxy.site.caddy /etc/caddy/proxy.site.caddy

USER bidvector

ENTRYPOINT ["caddy", "run", "--config", "/etc/caddy/Caddyfile", "--adapter", "caddyfile"]
CMD []
