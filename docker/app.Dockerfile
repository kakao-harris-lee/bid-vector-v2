# M6/6A-2a — Kotlin 앱 이미지(scope.md D-6A2a-2·3). **밖에서 만든 `bootJar` 를 넣는다** —
# 이미지 안에서 Gradle 을 돌리지 않는다(호스트 규칙상 무거운 빌드는 하나뿐이고, CI `container`
# job 은 이미 `setup-gradle` 을 갖췄다). 대가는 `docker build` 만으로는 이미지가 안 나오는 것이다:
#
#     ./gradlew --no-daemon :app:bootJar
#     docker build -f docker/app.Dockerfile -t bidvector/app:local .
#
# `app/build/libs/app.jar` 가 없으면 아래 `COPY` 가 **그 경로를 이름으로 대며** 실패한다.
# 잘못된 아카이브(평범한 `app-plain.jar` 등)를 넣으면 `extract` 가 실패하고 그 자리에서
# 무엇을 해야 하는지 말한다 — 두 실패 모두 이미지가 나오지 않는다(fail-closed).
#
# 베이스는 **JRE 21**(JDK 아님)이고 다이제스트로 고정한다(2026-10-09 실측 `docker buildx imagetools
# inspect eclipse-temurin:21-jre-noble` — 멀티플랫폼 index 의 다이제스트). M6/6E-2c D-6E2C-2 —
# **같은 태그의 새 index** 로 올렸다(ubuntu 24.04 그대로, openssl 수정판이 들어온다). chore 2026-10-29 —
# 같은 태그의 새 index 로 다시 올렸다(`libbrotli1` 1.1.0-2ubuntu0.1, CVE-2026-111497 · JDK 21.0.12.1 · 패키지 136 그대로).
# `:latest`·미고정 태그는 쓰지 않는다 —
# 위생 게이트가 이미지 참조의 태그와 실제 layer 체인을 둘 다 본다.
FROM eclipse-temurin:21-jre-noble@sha256:cd35bb33859641c5374415826a5951845104093eaa401cbe9d3d9023444f1c13 AS builder

WORKDIR /builder

# 빌드 인자·환경 슬롯에 **값이 없다** — 자격증명이 레이어에 박히는 경로(우회 4)를 만들지
# 않는다. 이 `ARG` 는 jar 의 위치(공개 경로)뿐이고 기본값이 정본이다.
ARG JAR_FILE=app/build/libs/app.jar
COPY ${JAR_FILE} application.jar

# Boot 4.1 표준 형태 — 의존 layer 와 앱 layer 를 갈라 Docker 캐시가 산다. 추가 도구가 없다
# (`jarmode=tools` 는 Boot 가 배포물 안에 이미 넣어 둔다).
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted \
    || { \
        echo "application.jar 을 layered bootJar 로 풀 수 없다 — './gradlew --no-daemon :app:bootJar' 로 app/build/libs/app.jar 를 먼저 만든다(D-6A2a-2). app-plain.jar 는 배포물이 아니다." >&2; \
        exit 1; \
    }

# ---- runtime ----
FROM eclipse-temurin:21-jre-noble@sha256:cd35bb33859641c5374415826a5951845104093eaa401cbe9d3d9023444f1c13 AS runtime

# D-6C-9 와 같은 규율 — 이 라벨은 **보조 정보**다. Dockerfile 이 손으로 적는 자유 텍스트라
# 실제 `FROM` 과 아무 것도 묶지 않는다. 구속력 있는 베이스 고정 판정은
# `tools/image-hygiene-check.sh` 가 이 이미지의 `RootFS.Layers` 앞부분을 정책 다이제스트에서
# 파생한 실제 layer 체인과 대조하는 것이다.
LABEL org.bidvector.baseimage="eclipse-temurin:21-jre-noble@sha256:cd35bb33859641c5374415826a5951845104093eaa401cbe9d3d9023444f1c13"

# chore(2026-11-05) — `CVE-2026-109518`(HIGH, `apt`·`libapt-pkg6.0t64` 2.8.3)이 이 베이스에 새로
# 잡혀 모든 PR 의 `container` job S-22e 가 붉다. **베이스 상향으로는 닫히지 않는다**: 같은 태그의
# 최신 index `sha256:0eda5830…`도 `apt` 2.8.3 이다(실측 — 오르는 것은 JDK 21.0.13 뿐이고 ubuntu
# 24.04 · 패키지 136 은 그대로다). 수정판 **2.8.4ubuntu0.1** 은 `noble-updates`·`noble-security` 에
# 있으므로 런타임 stage 에서 그 둘만 올린다. 패키지 이름이 ml-serving 쪽과 다르다 — noble 은
# time_t 전환판 `libapt-pkg6.0t64` 다. allowlist 등재는 하지 않는다(등재 0 유지 관례).
#
# 하한을 설치 인자가 아니라 `dpkg --compare-versions` 로 닫는 사유는 `docker/ml-serving.Dockerfile`
# 의 같은 자리에 적었다(정확 고정은 pocket 이 판을 갈아치우는 날 모든 빌드를 붉힌다).
#
# M9/cve-followups — `-o Acquire::Retries=3`(새 네트워크 의존의 재시도)과 `--no-remove`(`--only-upgrade`
# 는 제거를 막지 않는다)의 사유도 그 파일의 같은 자리다(`OPEN-CVE-APT-RETRY`). **이쪽 하한의 `~` 접미
# 실측**: `dpkg --compare-versions 2.8.4ubuntu0.1~24.04.1 ge 2.8.4ubuntu0.1` 은 거짓이다 — noble SRU 가
# 그 형태로 오면 CVE 가 닫혔는데도 이 RUN 이 멈춘다(fail-closed 방향이라 지금 고치지 않는다).
#
# chore(2026-12-10) — `CVE-2026-136270`(HIGH, glibc 세 패키지 `libc6`·`libc-bin`·`locales`
# 2.39-0ubuntu8.9)이 vuln DB 갱신으로 같은 자리를 다시 붉혔다. **베이스 상향으로는 닫히지
# 않는다** — 다만 이번에는 사유가 앞 회차와 다르다. 같은 태그의 최신 index 는 앞 회차가 쟀던
# `sha256:0eda5830…` 에서 **움직였다**(`sha256:d8c4be3c…`). 그런데도 닫지 못한다: 그 이미지의 세
# 패키지는 **2.39-0ubuntu8.12** 로 수정판에 한 칸 못 미친다(그 이미지에서 `dpkg-query` 실측 ·
# ubuntu 24.04 · 패키지 136 그대로 · 오르는 것은 JDK 21.0.13.1 뿐). 「index 가 안 움직였다」와
# 「움직였지만 모자라다」는 다른 실측이고, 다음 회차에 이 자리를 보는 사람은 둘을 갈라 재야 한다.
# 수정판 **2.39-0ubuntu8.13** 은 `noble-updates` 에 있다(고정 베이스에서 `apt-cache policy` 의
# Candidate 로 세 패키지 모두 실측). 그래서 런타임 stage 에서 그 셋을 올린다.
#
# **이 회차에 하한 목록의 성분이 셋으로 늘었다**(패키지·하한·취약점 ID). 한 목록이 두 CVE 를
# 닫는 순간 CVE 를 축어로 담은 실패 문면은 **둘 중 하나를 반드시 틀리게 말한다** — 어느 하한이
# 미달인지와 그것이 무엇을 닫는지는 같은 줄에서 와야 한다. `docker/ml-serving.Dockerfile` 이 같은
# 사유로 먼저 셋이 됐고, 이쪽은 그 꼴을 그대로 받는다(판정 형태가 같은 것을 두 벌로 만들지 않는다).
#
# `locales` 는 **이 베이스에 설치돼 있다**(실측) — 그래서 상향 목록과 하한 행 양쪽에 든다. 자매
# 이미지에는 설치돼 있지 않아 거기서는 양쪽에서 빠진다(그 파일의 같은 자리에 실측과 사유).
#
# chore(2026-12-17) — `CVE-2026-150246`(HIGH, shadow 계열 둘 `login`·`passwd`
# 1:4.13+dfsg1-4ubuntu3.2)이 **세 번째로** 같은 자리를 붉혔다. 처음 본 자리는 PR 이 아니라
# 스캔이 PR 의 필수 경로에서 제 워크플로로 옮겨 간 첫날(PR #274)의 **운영 release 걸음의
# 취약점 게이트**다. 같은 식별자는 하루 앞선 2026-12-16 회차가 ml-serving 에서 닫았다.
# **베이스 상향으로는 닫히지 않는다** — 같은 태그의 최신 index 는 `sha256:cd35bb33…`에서
# `sha256:db4cf613…`으로 움직였지만 그 이미지의 둘도 1:4.13+dfsg1-4ubuntu3.2 이다(실측).
# 수정판 **1:4.13+dfsg1-4ubuntu3.4** 은 `noble-updates`·`noble-security` 에 있고(고정 베이스에서
# `apt-cache policy` 의 Candidate 로 둘 다 실측), 둘 다 이 베이스에 이미 깔려 있다. ubuntu 쪽은
# upstream 성분 `4.13` 그대로 revision 만 오른다 — 자매 이미지의 `4.13` → `4.13.1` 과 다르다.
# 아래 `groupadd`·`useradd` 가 이 꾸러미의 계정 도구를 쓰며 상향 **뒤**에 돈다.
#
# **이 stage 에만 둔다** — builder stage 는 jar 를 푸는 자리이고 그 layer 는 출하 이미지에 없다.
RUN set -eu; \
    apt-get -o Acquire::Retries=3 update -qq; \
    apt-get -o Acquire::Retries=3 install --only-upgrade -y --no-remove --no-install-recommends apt libapt-pkg6.0t64 libc6 libc-bin locales login passwd; \
    for floor in 'apt 2.8.4ubuntu0.1 CVE-2026-109518' 'libapt-pkg6.0t64 2.8.4ubuntu0.1 CVE-2026-109518' \
                 'libc6 2.39-0ubuntu8.13 CVE-2026-136270' 'libc-bin 2.39-0ubuntu8.13 CVE-2026-136270' \
                 'locales 2.39-0ubuntu8.13 CVE-2026-136270' \
                 'login 1:4.13+dfsg1-4ubuntu3.4 CVE-2026-150246' 'passwd 1:4.13+dfsg1-4ubuntu3.4 CVE-2026-150246'; do \
        set -- $floor; \
        cur="$(dpkg-query -f '${Version}' -W "$1")"; \
        dpkg --compare-versions "$cur" ge "$2" \
            || { echo "$1 $cur 가 하한 $2 미만이다 — $3 이 닫히지 않는다" >&2; exit 1; }; \
    done; \
    rm -rf /var/lib/apt/lists/*

# non-root — 위생 게이트가 `Config.User` 와 **실 ENTRYPOINT 로 띄운 컨테이너의 모든 프로세스
# uid** 를 정책 하한과 대조한다(ml-serving 과 같은 고정 UID/GID·시스템 계정 범위).
#
# HOME 은 `/nonexistent`(Debian 이 시스템 계정에 쓰는 관례)다 — 아래 `--chown` 부재로 `/application`
# 은 root 소유·이 사용자에게 읽기 전용이 됐고, 그것을 HOME 으로 가리키면 「쓸 수 없는 HOME」이
# 된다(code-review r2 LOW-5). 지금 스택에서 `$HOME` 에 쓰는 것은 없지만(임시 파일은
# `java.io.tmpdir`), `java.util.prefs` 같은 축이 깨어나면 증상이 이 줄에서 멀다. WORKDIR 이
# 작업 자리를 따로 가리키므로 `/application` 을 HOME 으로 둘 이유가 없다.
RUN groupadd --system --gid 10001 bidvector \
    && useradd --system --uid 10001 --gid bidvector --home-dir /nonexistent --shell /usr/sbin/nologin bidvector

WORKDIR /application

# layer 넷을 각자 COPY 한다 — 변한 layer 만 다시 밀린다. 순서는 「덜 바뀌는 것부터」다.
#
# **`--chown` 을 쓰지 않는다**(code-review r1 LOW). 런타임 사용자에게 소유권을 주면 침해된 앱
# 프로세스가 `application.jar` 과 `lib/` 의 jar 를 **재기동 뒤에도 남는 형태로** 고칠 수 있다.
# 이 앱은 `/application` 에 쓸 이유가 없다(읽기만 한다 — 임시 파일은 `java.io.tmpdir` 로 간다).
# root 소유·전체 읽기가 기본 mode 이고, `USER bidvector` 는 그것으로 충분히 읽는다. Boot 공식
# Dockerfile 형태도 `--chown` 을 쓰지 않는다.
COPY --from=builder /builder/extracted/dependencies/ ./
COPY --from=builder /builder/extracted/spring-boot-loader/ ./
COPY --from=builder /builder/extracted/snapshot-dependencies/ ./
COPY --from=builder /builder/extracted/application/ ./

USER bidvector

# 설정은 **전부 환경변수이고 기본값이 없다**(관리 포트 하나만 조립 근이 기본값을 갖는다,
# D-6A2a-4). 여기서 `ENV` 로 값을 주지 않는다 — `docker/compose.yaml` 이 `${VAR:?}` 로 채운다.
# 값이 없으면 Spring 이 `BindException` 으로 기동을 거부한다(fail-fast, 6A-1·6F-8 의 기존 구조).
#
# HEALTHCHECK 을 이 이미지에 넣지 않는다. 도구는 있다(실측: 이 베이스에 `curl` 이 이미
# 들어 있다) — 막는 것은 **포트를 가리킬 방법**이다. 관리 포트는 환경 값이고 그 기본값의
# 정본은 조립 근(Kotlin)이다. Dockerfile 에 두 번째 기본값을 구우면 드리프트 표면이 하나
# 늘고(매직 넘버·중복 금지), 기본값 없이 `${MANAGEMENT_SERVER_PORT}` 만 쓰면 bare
# `docker run` 이 멀쩡한 앱을 unhealthy 로 신고한다. 그래서 healthcheck 는 그 변수를 이미
# 들고 있는 `docker/compose.yaml` 한 자리에만 둔다(ml-serving 도 같은 자리다).
#
# **`EXPOSE` 도 두지 않는다**(code-review r1 LOW). 바로 위 단락이 HEALTHCHECK 을 뺀 이유로
# 「Dockerfile 에 두 번째 기본값을 구우면 드리프트 표면이 하나 늘고(매직 넘버·중복 금지)」를
# 들었는데, `EXPOSE 8080 8081` 이 바로 그 두 번째 기본값이었다 — CI 는 18080/18081 을 쓰므로
# 그 메타데이터는 이미 틀렸다. 문서 전용이라 깨지는 것은 없고, 잃는 것도 없다: 포트 publish 는
# `docker/compose.yaml` 이 명시한다. 덧붙여 `EXPOSE` 는 `docker run -P` 가 관리 포트까지
# publish 하게 만들었다(`OPEN-6A2A-MGMT-PORT-EXPOSURE` 의 한 갈래) — 그 갈래도 함께 닫힌다.

ENTRYPOINT ["java", "-jar", "application.jar"]
