# M6/6C — ml-serving 이미지(scope.md ①, D-6C-7). multi-stage: builder 가 wheel 을 만들고
# runtime 은 그 wheel + `serving` extra 만 설치한다(5A D-5A-0 (b) — 학습·DB 의존 부재는
# `tools/image-hygiene-check.sh` 가 만든 이미지에서 실측한다, 텍스트가 아니라 구조로).
#
# 베이스는 다이제스트로 고정한다(2026-10-27 실측 `docker buildx imagetools inspect
# python:3.12.16-slim-bookworm` — 멀티플랫폼 index 의 다이제스트). chore(2026-10-27) — 3.12.15
# 에서 올렸다: `CVE-2026-84782`(openssl·libssl3 HIGH)의 수정판 `3.0.22-1~deb12u2` 가 이 상향으로
# 들어온다(같은 태그의 재배포판 `sha256:6a0e06f5…` 은 아직 `…deb12u1` 이라 닫히지 않았다 — 실측).
# python 마이너는 3.12 그대로다(`requires-python >=3.12,<3.13` · `.python-version` 3.12 · cp312
# 동일 — uv.lock 재생성 없음). debian point release 는 12.15 로 그대로다(`scan.os.name.ml-serving`
# 무편집, runbook §8.3.1 의 4). `:latest`·미고정 태그는 쓰지 않는다(위생 게이트 (2)).
FROM python:3.12.16-slim-bookworm@sha256:6dd8b6dab6b3adc7812bab69eca5dbdc1a5cc690ad28306d234ffb4ef8ac9753 AS builder

# uv 바이너리만 뜯어 쓴다(설치 스크립트·curl 파이프 없음) — CI(`astral-sh/setup-uv@v7`)와 같은
# 버전(0.9.22)으로 맞춰 두 축(이미지·CI)이 어긋나지 않게 한다.
#
# **두 축의 고정 강도가 다르다**(PR #68 /code-review): 이 이미지 쪽은 아래처럼 **다이제스트**까지 박지만
# CI 쪽은 `astral-sh/setup-uv@v7` 의 `version: "0.9.22"` — **태그**다. 같은 문자열이라고 같은 바이트가
# 아니다. 둘을 함께 올릴 때 이미지 쪽은 다이제스트를 다시 떠야 하고, CI 쪽은 태그만 고치면 된다.
#
# M6/6E-2b B-7 — **다이제스트까지 고정한다.** 태그만 적으면 `0.9.22` 가 가리키는 바이트가 뒤에
# 바뀌어도 빌드가 조용히 따라간다(위 두 `FROM` 이 다이제스트를 적는 것과 같은 사유). 값은
# 멀티플랫폼 index 의 다이제스트라 빌드 플랫폼 선택은 그대로 둔다(`docker buildx imagetools
# inspect ghcr.io/astral-sh/uv:0.9.22`, 2026-10-08 실측). 이 stage 의 산출물은 wheel 뿐이고
# uv 자체는 runtime 이미지에 들어가지 않으므로 취약점 게이트의 판정 대상은 아니다 — 여기서
# 닫는 것은 **빌드 입력의 가변성**이다.
COPY --from=ghcr.io/astral-sh/uv:0.9.22@sha256:2320e6c239737dc73cccce393a8bb89eba2383d17018ee91a59773df802c20e6 /uv /usr/local/bin/uv

# `ml-engine/tools/generate_contracts.py` 의 `PROTO_ROOT`(parents[2]/contracts/proto)가
# `contracts/proto` 를 `ml-engine/` 의 형제 디렉터리로 기대한다(setup.py 의 wheel 빌드 훅이
# 이 경로를 통해 `.proto` 를 생성한다, D-5E-8) — 컨텍스트(repo root)의 상대 구조를 그대로
# 옮긴다.
WORKDIR /src
COPY contracts/proto ./contracts/proto
COPY ml-engine/pyproject.toml ml-engine/setup.py ml-engine/.python-version ml-engine/uv.lock ./ml-engine/
COPY ml-engine/tools ./ml-engine/tools
COPY ml-engine/src ./ml-engine/src

WORKDIR /src/ml-engine
# M15/15T(D-15T-1) — **이 이미지가 받는 Python 배포물의 바이트를 `uv.lock` 에 묶는다.** 앞 판은
# lock 을 이 stage 에 들이지 않았고, 그래서 두 자리가 해시 없이 풀렸다 — ① 격리 빌드 환경의
# `setuptools>=68`·`grpcio-tools`(와 그 전이. 그 도구들이 출하 wheel 안의 **생성 stub** 을 만든다)
# ② runtime stage 의 의존 전체. 같은 저장소의 `uv.lock` 은 그 닫힘을 sha256 으로 갖고 있고 CI
# `ml-engine` job 은 그것으로 설치한다. 즉 **검사한 집합과 출하하는 집합이 다른 경로로 풀렸다.**
#
# 해시 목록은 **커밋하지 않는다** — 저장소에 두면 「lock ↔ 생성물」 등식 게이트가 하나 더 필요해진다.
# 원천을 하나(`uv.lock`)로 두고 이 stage 가 그때그때 만든다. 목록은 runtime 에 남기지 않는다
# (아래 설치 RUN 이 지운다) — 남는 것은 설치 **보고서**이고 그것이 결과 등식 게이트의 입력이다.
#
# **`--locked` 다(`--frozen` 이 아니다).** uv 0.9.22 실측(2026-11-27):
#   · 정상 lock 에서 `--network none` 으로 exit 0 — 재해석이 없어 빌드에 네트워크 의존을 더하지 않는다.
#   · `pyproject.toml` 의 판만 올린 사본에서 exit 2 로 끊긴다. 같은 사본에서 `--frozen` 은 exit 0 이고
#     `uv sync --frozen --all-extras --dry-run` 도 exit 0 이다 — 즉 **`ml-engine` job 의 어느 step 도
#     pyproject↔lock 어긋남을 받지 않는다.** 이 줄이 그것을 처음 끊는 자리다.
#   · `--no-dev` 는 이 프로젝트에서 **거동 0** 이다(`dev` 는 dependency group 이 아니라 extra 라
#     `--extra serving` 이 이미 그것을 뺀다 — 산출이 바이트까지 같음을 실측). CI `ml-engine` job 의
#     관용구를 그대로 둔다(새 축약을 만들지 않는다).
#
# 빌드 제약은 **lock 닫힘 전체**(`--all-extras`)다. 격리 빌드 환경이 요구하는 것
# (`[build-system].requires` 와 그 전이)은 `dev` extra 를 타고 lock 에 들어 있고, 제약은 요청된
# 패키지에만 걸리므로 넓은 집합이 좁히는 일은 없다 — 어느 extra 가 빌드 도구를 싣는지에 기대지 않는다.
#
# 비공허를 여기서 잰다: 목록에 해시가 0 건이면 `--require-hashes` 는 「요구할 것이 없다」로 조용히
# 통과한다. 그 초록은 방어의 증거가 아니다.
#
# **`--extra serving` 의 이름은 게이트가 lock 의 선언과 대조한다**(cr F-2). 앞 판은 extras 닫힘을
# wheel 메타데이터에서 받았고(`pip install "<wheel>[serving]"`) 목록 설치로 바꾸면서 그 보증이
# 사라졌다 — 이 인자를 떨어뜨리거나 이름을 바꾸면 목록과 이미지가 **함께** 좁아져 결과 등식 둘이
# 모두 초록이 된다. `tools/image-pip-lock-check.sh` 의 (다)가 「보고서 이름 ⊇ lock 이 이 extra 에
# 선언한 직접 의존」을 단언하고, CI step 이 그 이름을 같은 문자열로 넘긴다.
RUN set -eu; \
    mkdir -p /pip-input; \
    uv export --format requirements.txt --locked --no-emit-project --no-annotate --no-header \
        --all-extras > /pip-input/build-constraints.txt; \
    uv export --format requirements.txt --locked --no-emit-project --no-annotate --no-header \
        --extra serving --no-dev > /pip-input/serving-requirements.txt; \
    for list in /pip-input/build-constraints.txt /pip-input/serving-requirements.txt; do \
        hashes="$(awk 'index($0, "--hash=sha256:") > 0 { n++ } END { print n+0 }' "$list")"; \
        pins="$(awk 'index($0, "==") > 0 { n++ } END { print n+0 }' "$list")"; \
        [ "$hashes" -ge 1 ] && [ "$pins" -ge 1 ] \
            || { echo "$list 의 해시 ${hashes}건·고정 ${pins}건 — uv export 가 해시를 싣지 않았다" >&2; exit 1; }; \
        echo "$list: 고정 ${pins}건 해시 ${hashes}건"; \
    done

# M15/15T(D-15T-3) — 격리 빌드 환경에도 해시를 강제한다. `--require-hashes` 는 빌드 의존마다
# 일치하는 해시를 요구하고, 그 해시는 위 제약 파일(= lock)에서만 온다. `setuptools>=68` 이 lock 의
# 판으로 좁혀지는 것이 의도된 부수 효과다. 음성 대조(일회 실측, commands.md): 제약 파일에서
# `setuptools` 의 **해시 전부**를 다른 값으로 바꿔치우면 이 줄이 exit 2(`Hash mismatch for
# setuptools==…`) 로 끊긴다. **하나만** 바꿔치우면 통과한다 — 그 패키지의 다른 해시(sdist/wheel)가
# 아직 맞기 때문이다. 변이를 넣는 사람은 그 패키지의 집합 전체를 갈아야 한다.
RUN uv build --wheel -o /wheels -b /pip-input/build-constraints.txt --require-hashes

# ---- runtime ----
FROM python:3.12.16-slim-bookworm@sha256:6dd8b6dab6b3adc7812bab69eca5dbdc1a5cc690ad28306d234ffb4ef8ac9753 AS runtime

# D-6C-9(verifier r1 F-2) 이후 — 이 라벨은 **보조 정보**일 뿐이다. Dockerfile 이 손으로
# 적는 자유 텍스트라 실제 `FROM`과 아무 것도 묶지 않는다(라벨만 남기고 FROM 을 떠 있는
# 태그로 바꿔도 라벨은 그대로다, verifier r1 실측). 위생 게이트의 **구속력 있는** 베이스
# 고정 판정은 `tools/image-hygiene-check.sh`가 이 이미지의 `RootFS.Layers` 앞부분을
# `config/quality/image-hygiene-policy.properties`의 **`base.image.digest`**(게이트가 그것을
# `docker buildx imagetools inspect` 로 풀어 실제 layer 체인을 파생한다, D-6C-10 ②)와
# 대조하는 것이다. 위조 불가다 — 같은 바이트가 아니면 같은 다이제스트가 나올 수 없다.
# (앞 판 주석은 `base.image.layers` 를 가리켰는데 그 키는 D-6C-10 에서 없어졌다.)
LABEL org.bidvector.baseimage="python:3.12.16-slim-bookworm@sha256:6dd8b6dab6b3adc7812bab69eca5dbdc1a5cc690ad28306d234ffb4ef8ac9753"

# M16/16E(D-16E-3) — `libgomp1`. **아래 CVE 하한 RUN 과 합치지 않고, 그 앞에 둔다.**
#   · 합치지 않는 사유: 저쪽은 `--only-upgrade` 로 하한을 올리는 자리이고(회차마다 행이 는다) 이쪽은
#     **없던 패키지를 새로 들이는** 자리다. 섞으면 다음 CVE 회차의 편집이 이 설치를 함께 건드린다.
#   · **앞에 두는 사유**(수정 r1, cr L-2): 뒤에 두면 장래에 이 패키지의 하한이 필요해질 때 그 블록이
#     쓰지 못한다 — ⓐ `--only-upgrade` 는 아직 깔리지 않은 패키지를 설치하지 않고 ⓑ 그 시점
#     `dpkg-query -W libgomp1` 이 `set -eu` 아래에서 빌드를 엉뚱한 사유로 끊는다. 앞에 두면 분리는
#     그대로이고 이 패키지도 **하한 축 안**에 든다.
#
# 왜 필요한가: `lightgbm` 의 native 라이브러리가 OpenMP 런타임(`libgomp.so.1`)을 적재하는데 그 파일은
# wheel 에 들어오지 않고 배포판 패키지로만 온다. 그래서 **import 가 서지 않는다** — 실측(16E 착수,
# 이 줄 없는 이미지): `OSError: libgomp.so.1: cannot open shared object file`. 서빙·readiness 는 그
# 라이브러리를 지나지 않아 **초록인 채로** 이 결함을 안고 있었다(학습 경로의 지연 import).
#
# `--no-remove` 는 아래 RUN 의 ② 와 같은 사유다 — 그 사유는 `--only-upgrade` 가 아니라 **`-y`** 에서
# 나온다(해결기가 비필수 패키지를 지우며 요청을 만족시키면 `-y` 가 그것을 조용히 승인한다. 이 이미지는
# app 쪽 `required.executables` 같은 대응 축이 없다). 판은 고정하지 않는다(정확 고정은 security pocket
# 이 갈아치우는 날 모든 빌드를 붉힌다) — 이 줄의 보증은 `tools/image-hygiene-check.sh` 의
# `required.imports` 가 **빌드된 이미지에서 실제 import** 를 돌리는 축 하나다.
RUN set -eu; \
    apt-get -o Acquire::Retries=3 update -qq; \
    apt-get -o Acquire::Retries=3 install -y --no-remove --no-install-recommends libgomp1; \
    rm -rf /var/lib/apt/lists/*

# chore(2026-11-05) — `CVE-2026-109518`(HIGH, `apt`·`libapt-pkg6.0` 2.6.1)이 이 베이스에 새로 잡혀
# 모든 PR 의 `container` job S-22d 가 붉다. **베이스 상향으로는 닫히지 않는다**: 같은 태그의 최신
# index `sha256:e697c818…`(2026-10-28)도 `apt` 2.6.1 이고 debian point release 도 12.15 그대로다
# (실측). 수정판 **2.6.2** 는 `bookworm-security` 에 있으므로 런타임 stage 에서 그 둘만 올린다.
# allowlist 에 등재하지 않는다 — 네 kind 모두 등재 0 을 유지하고 상향으로 해소하는 것이 이
# 저장소의 관례다(`config/quality/vuln-allowlist.properties` 머리 주석 · 선례 chore 2026-10-29).
#
# chore(2026-11-27) — `CVE-2025-6020`(HIGH, libpam 네 패키지 `libpam0g`·`libpam-modules`·
# `libpam-modules-bin`·`libpam-runtime` 1.5.2-6+deb12u2)이 같은 자리를 다시 붉혔다(vuln DB 갱신,
# 모든 PR 과 main 의 S-22d). **여기도 베이스 상향으로는 닫히지 않는다**: 같은 태그의 최신 index
# `sha256:44cf1793…`(2026-11-24)도 네 패키지가 deb12u2 이고 debian point release 도 12.15 그대로다
# (그 이미지에서 `dpkg-query`·`/etc/debian_version` 실측 — 그래서 `scan.os.name.ml-serving` 은 무편집).
# 수정판 **1.5.2-6+deb12u3** 은 `bookworm-security` 에 있다(고정 베이스에서 `apt-cache policy` 의
# Candidate 로 네 패키지 모두 실측). 그래서 선례와 같은 갈래다 — 런타임 stage 에서 그 넷을 올리고
# 하한을 아래 술어로 단언하고, 등재하지 않는다.
#
# 이 회차에 **하한 목록의 성분이 셋으로 늘었다**(패키지·하한·취약점 ID). 둘일 때는 실패 문면이
# CVE 를 축어로 담을 수 있었지만 한 목록이 두 CVE 를 닫는 지금은 그 문면이 둘 중 하나를 틀리게
# 말한다 — 어느 하한이 미달인지와 그것이 무엇을 닫는지는 같은 줄에서 와야 한다.
#
# chore(2026-11-28) — `CVE-2026-124851`(HIGH, `libzstd1` 1.5.4+dfsg2-5)이 **셋째로** 같은 자리를
# 붉혔다(vuln DB 갱신, 모든 PR 과 main 의 S-22d). 앞 둘과 같은 실측 결과다 — 같은 태그의 최신
# index `sha256:44cf1793…`(2026-11-24)도 `libzstd1` **1.5.4+dfsg2-5** 이고 `/etc/debian_version`
# 도 **12.15** 그대로라 베이스 상향이 닫는 것이 0 이고(그 이미지에서 실측, `scan.os.name.ml-serving`
# 무편집), 수정판 **1.5.4+dfsg2-5+deb12u1** 은 `bookworm-security` 에 있다(고정 베이스에서
# `apt-cache policy` 의 Candidate 로 실측). 그래서 올리는 패키지와 하한 행 하나만 늘린다.
#
# chore(2026-11-30) — `CVE-2026-85091`(HIGH, `zlib1g` 1:1.2.13.dfsg-1)이 **넷째로** 같은 자리를
# 붉혔다(vuln DB 갱신 2026-11-29T19:07Z, 운영 release 생성의 취약점 게이트 — app·web·proxy 는 OK).
# 앞 셋과 같은 실측 결과다 — 같은 태그의 최신 index `sha256:44cf1793…`(2026-11-24, 앞 회차와 **같은
# index**)도 `zlib1g` **1:1.2.13.dfsg-1** 이고 `/etc/debian_version` 도 **12.15** 그대로라 베이스
# 상향이 닫는 것이 0 이고(그 이미지에서 실측, `scan.os.name.ml-serving` 무편집), 수정판
# **1:1.2.13.dfsg-1+deb12u1** 은 `bookworm-security` 에 있다(고정 베이스에서 `apt-cache policy` 의
# Candidate 로 실측). 그래서 올리는 패키지와 하한 행 하나만 늘린다.
#
# 이 회차에 처음으로 **하한에 epoch(`1:`)이 들어온다**. `dpkg --compare-versions` 는 epoch 를 먼저
# 비교하므로 그대로 옳고, 목록의 성분 구분은 공백이라 콜론이 섞여도 `set -- $floor` 가 갈리지
# 않는다. 주의: epoch 를 빼고 `1.2.13.dfsg-1+deb12u1` 로 적으면 **거짓 초록**이다 — epoch 없는 쪽이
# 0 으로 취급돼 설치판 `1:…` 이 언제나 그 하한 이상이 된다(위 ③ 의 `~` 와 달리 이쪽은 fail-open
# 방향이다). 그래서 하한은 `dpkg-query` 가 내는 문자열 그대로 적는다.
#
# 네 회차가 같은 처방으로 끝났다는 것이 **이 자리의 성질**을 말한다 — 이 베이스는 point release
# 사이에 security pocket 으로만 고쳐지므로, 다음 회차도 이 RUN 에 행을 더하는 일이 된다(앞 회차
# 주석이 적은 이 예측이 그대로 맞았다). 그 반복이 비용이 되는 날의 선택지(베이스 태그 상향·
# `apt-get upgrade` 전체·주인 지정)는 이 chore 의 범위가 아니다 —
# `OPEN-CVE-APT-RUNBOOK-BRANCH` 가 그 주인 문제를 이미 들고 있다.
#
# chore(2026-12-10) — **다섯째·여섯째**가 한 회차에 같이 왔다. `CVE-2026-136270`(HIGH, glibc 둘
# `libc6`·`libc-bin` 2.36-9+deb12u14)과 `CVE-2026-53613`(HIGH, util-linux 계열 여덟
# `bsdutils`·`libblkid1`·`libmount1`·`libsmartcols1`·`libuuid1`·`mount`·`util-linux`·
# `util-linux-extra` 2.38.1-5+deb12u3)이다. 실측 결과는 앞 넷과 같다 — 같은 태그의 최신 index
# `sha256:44cf1793…` 은 **앞 두 회차가 쟀던 것과 여전히 같은 index** 이고 열 패키지 전부가 고정
# 베이스와 같은 판이라 베이스 상향이 닫는 것이 0 이다(`/etc/debian_version` 12.15 그대로 →
# `scan.os.name.ml-serving` 무편집). 수정판 **2.36-9+deb12u15**·**2.38.1-5+deb12u4** 는
# `bookworm-security` 에 있다(고정 베이스에서 `apt-cache policy` 의 Candidate 로 열 패키지 모두 실측).
#
# **epoch 함정이 이 회차에 방향을 바꿔 돌아왔다.** 위 ④ 는 「설치판에 epoch 가 있으니 하한에도
# 적는다」였다. 이번에는 **스캐너가 내는 수정판 문자열에 epoch 가 없다** — `bsdutils` 의 설치판은
# `1:2.38.1-5+deb12u3` 인데 게이트 출력의 수정판 칸은 `2.38.1-5+deb12u4` 다(판정에는 영향이 없다 —
# 스캐너는 자기 비교기를 쓴다). 그 문자열을 **그대로 옮겨 적으면 거짓 초록**이다: `dpkg
# --compare-versions 1:2.38.1-5+deb12u3 ge 2.38.1-5+deb12u4` 는 **참**이고(실측), 그러면 취약한
# 설치판이 하한을 통과한다. 그래서 하한은 스캐너의 칸이 아니라 **`dpkg-query -f '${Version}'` 이
# 내는 문자열**에서 가져온다(그 패키지만 `1:` 이 붙는다 — 나머지 일곱은 같은 소스인데도 붙지 않는다).
#
# `locales` 는 **이 베이스에 설치돼 있지 않다** — 그래서 상향 목록과 하한 행 양쪽에서 빠진다
# (자매 이미지 `docker/app.Dockerfile` 에는 설치돼 있어 거기서는 양쪽에 든다 — 같은 CVE 인데
# 패키지 집합이 갈린다). 두 자리의 거동을 각각 쟀다: 상향 목록에 적으면 apt 가
# 「Skipping …, it is not installed and only upgrades are requested」로 **조용히 넘긴다**(exit 0 —
# 해롭지 않다). 그러나 **하한 행에 적으면 빌드가 멈춘다**: `dpkg-query` 는 이 이름을 자기 DB 에서
# 알고 있어 exit 0 을 내는데 판 문자열이 **빈 것**이고, 빈 판은 어떤 하한보다도 앞서므로 비교가
# 거짓이 된다. 위 `libgomp1` 블록의 ⓑ 가 말한 「엉뚱한 사유로 끊긴다」는 **dpkg 가 이름조차 모르는**
# 패키지의 경우(exit 1)이고, 이쪽은 끊기는 자리가 다르다(둘 다 실측). 방향은 둘 다 fail-closed 다.
#
# chore(2026-12-16) — `CVE-2026-150246`(HIGH, shadow 계열 둘 `login`·`passwd` 1:4.13+dfsg1-1+deb12u2)이
# **일곱째로** 같은 자리를 붉혔다. 앞 회차들과 같은 처방이다 — 수정판 **1:4.13.1+dfsg1-0+deb12u1** 이
# `bookworm-security` 에 있으므로(고정 베이스에서 `apt-cache policy` 의 Candidate 로 둘 다 실측) 상향
# 목록과 하한 행을 각각 둘 늘린다. 둘 다 이 베이스에 **이미 깔려 있다**(실측) — `--only-upgrade` 가
# 새로 까는 것은 0 이다.
#
# 하한에 epoch `1:` 이 붙는다 — 설치판·수정판 **양쪽에** 붙어 있어서(위 ④ 의 `zlib1g` 와 같은 꼴이고,
# 12-10 의 `bsdutils` 처럼 스캐너 쪽만 빠진 경우와는 다르다) 그대로 옮겨 적으면 맞다. 그래도 하한의
# 출처는 스캐너의 칸이 아니라 `dpkg-query` 가 내는 문자열이라는 규율은 같다.
#
# 이 둘은 **upstream 판 성분이 바뀐다**(`4.13` → `4.13.1`). 앞 회차들은 **대부분** debian revision
# (`+debNuM`)만 올랐다 — 11-05 의 `apt` 2.6.1 → 2.6.2 는 upstream 성분이 움직인 앞선 예다(그 판에는
# debian revision 이 아예 없다). 그래서 이 회차도 「같은 upstream 에 보안 패치만」이 아니라 상류 점판이 들어온다 —
# 거동 축은 그래서 스모크에만 기대지 않고 이미지 안에서 그 둘의 판을 직접 뽑아 적는다.
# 실측은 `reports/evidence/chore/cve-go-stdlib-xnet-shadow-20261216/`.
#
# **하한은 설치 인자가 아니라 `dpkg --compare-versions` 로 닫는다.** `apt-get install` 에는 apk 의
# `'curl>=8.23.0-r0'` 같은 하한 문법이 없고 `pkg=<판>` 정확 고정뿐인데, 정확 고정은 security pocket
# 이 다음 판으로 갈아치우는 날 **모든 빌드를 붉힌다**(web·proxy 가 apk 하한을 고른 것과 같은 사유).
# 그래서 올리기는 무제약으로 하고 하한을 **별도 술어로** 단언한다 — 후보가 하한 아래면 그 자리에서
# 빌드가 비-0 이다(음성 대조 실측: 하한 99 → exit 1). 이 형태는 apk 하한이 「무제약 토큰을 함께
# 적으면 조용히 무시된다」던 함정(web.Dockerfile 주석)도 갖지 않는다 — 술어가 설치와 별개 줄이다.
#
# M9/cve-followups — PR #126 code-review 의 세 지적(`OPEN-CVE-APT-RETRY`)을 받았다.
#
# ① **`-o Acquire::Retries=3`** — 이 RUN 이 CI `container` job 의 **다섯째 네트워크 의존**(배포판
#    아카이브 `deb.debian.org`·`archive.ubuntu.com`)을 만든다. 그 job 은 「네트워크가 한 번 튀는
#    것으로 CI 가 붉어지지 않게 한다」를 앞선 리뷰로 이미 받아 trivy 설치 step 에 `curl --retry 3
#    --retry-all-errors` 를 쓴다. 같은 규율을 apt 쪽에도 둔다 — 없으면 미러가 한 번 흔들릴 때
#    **모든 PR** 의 이미지 빌드가 붉어지고, 그것은 이 RUN 이 애초에 고치려던 상태와 같은 모양이다.
#    두 호출에 각자 붙인다(이미지에 apt 설정 파일을 심지 않는다 — 설정은 이 RUN 안에서만 산다).
#    두 베이스 모두 이 키를 **선언하지 않는다**(`apt-config dump` 에 없다) — man 의 거동이
#    「비-0 일 때만 재시도」라 이 플래그 전까지 재시도가 0 이었다(실측). 주의: `-o` 는 **키 이름을
#    검사하지 않는다** — 오타 키(`Acquire::Retrie`)는 exit 0 으로 조용히 무시되고(실측) 재시도만
#    사라진다. 그래서 이 줄을 고칠 때 확인은 `apt-config -o … dump` 의 반영 여부로 한다.
# ② **`--no-remove`** — `--only-upgrade` 는 「명령줄에 없는 것을 새로 설치하지 않는다」일 뿐
#    **제거를 막지 않는다**. 장래 아카이브 상태에서 해결기가 비필수 패키지를 지우며 상향을
#    만족시키면 `-y` 가 그것을 조용히 승인한다(app 쪽은 `required.executables` 가 한 축을 잡지만
#    이 이미지에는 대응 축이 없다 — 금지 import 와 크기뿐이다). man: 「If any packages are to be
#    removed apt-get immediately aborts」(Configuration Item `APT::Get::Remove`). 오늘 거동은
#    바뀌지 않고(제거 대상 0) 경로 하나가 닫힌다 — **플래그만 바꿔치운 실측**: 제거가 필요한
#    요청에 이 플래그를 붙이면 exit 100 으로 끊기고, 빼면 같은 요청이 exit 0 이다.
# ③ **`~` 접미 수정판은 거짓 빨강 쪽으로 틀린다.** `dpkg --compare-versions 2.6.2~deb12u1 ge 2.6.2`
#    은 **거짓**이다(`~` 는 빈 것보다 앞선다 — `2.6.2+deb12u1` 은 참이다, 둘 다 실측). 상류가
#    수정판을 `~` 형태로 내면 CVE 가 닫혔는데도 이 RUN 이 「닫히지 않는다」는 문면으로 멈춘다.
#    거짓 초록이 아니라 fail-closed 방향이라 지금 고칠 것은 없다 — 물리면 하한을 그 `~` 판으로
#    내려 적거나 상류 버전 성분만 비교한다.
RUN set -eu; \
    apt-get -o Acquire::Retries=3 update -qq; \
    apt-get -o Acquire::Retries=3 install --only-upgrade -y --no-remove --no-install-recommends apt libapt-pkg6.0 libpam0g libpam-modules libpam-modules-bin libpam-runtime libzstd1 zlib1g libc6 libc-bin bsdutils libblkid1 libmount1 libsmartcols1 libuuid1 mount util-linux util-linux-extra login passwd; \
    for floor in 'apt 2.6.2 CVE-2026-109518' 'libapt-pkg6.0 2.6.2 CVE-2026-109518' \
                 'libpam0g 1.5.2-6+deb12u3 CVE-2025-6020' 'libpam-modules 1.5.2-6+deb12u3 CVE-2025-6020' \
                 'libpam-modules-bin 1.5.2-6+deb12u3 CVE-2025-6020' 'libpam-runtime 1.5.2-6+deb12u3 CVE-2025-6020' \
                 'libzstd1 1.5.4+dfsg2-5+deb12u1 CVE-2026-124851' \
                 'zlib1g 1:1.2.13.dfsg-1+deb12u1 CVE-2026-85091' \
                 'libc6 2.36-9+deb12u15 CVE-2026-136270' 'libc-bin 2.36-9+deb12u15 CVE-2026-136270' \
                 'bsdutils 1:2.38.1-5+deb12u4 CVE-2026-53613' 'libblkid1 2.38.1-5+deb12u4 CVE-2026-53613' \
                 'libmount1 2.38.1-5+deb12u4 CVE-2026-53613' 'libsmartcols1 2.38.1-5+deb12u4 CVE-2026-53613' \
                 'libuuid1 2.38.1-5+deb12u4 CVE-2026-53613' 'mount 2.38.1-5+deb12u4 CVE-2026-53613' \
                 'util-linux 2.38.1-5+deb12u4 CVE-2026-53613' 'util-linux-extra 2.38.1-5+deb12u4 CVE-2026-53613' \
                 'login 1:4.13.1+dfsg1-0+deb12u1 CVE-2026-150246' 'passwd 1:4.13.1+dfsg1-0+deb12u1 CVE-2026-150246'; do \
        set -- $floor; \
        cur="$(dpkg-query -f '${Version}' -W "$1")"; \
        dpkg --compare-versions "$cur" ge "$2" \
            || { echo "$1 $cur 가 하한 $2 미만이다 — $3 이 닫히지 않는다" >&2; exit 1; }; \
    done; \
    rm -rf /var/lib/apt/lists/*

# non-root — 위생 게이트 (1)이 `docker inspect` 의 `Config.User` 와 이미지 안 `id -u` 로
# 실측한다(고정 UID/GID, 시스템 계정 범위).
RUN groupadd --system --gid 10001 mlserving \
    && useradd --system --uid 10001 --gid mlserving --home-dir /app --shell /usr/sbin/nologin mlserving

WORKDIR /app

COPY --from=builder /wheels/*.whl /tmp/wheels/
COPY --from=builder /pip-input/serving-requirements.txt /tmp/pip-input/serving-requirements.txt

# M15/15T(D-15T-2) — **설치가 두 걸음이다.** 앞 판은 `pip install "${wheel_file}[serving]"` 한 줄로
# extras 닫힘을 pip 이 그 자리에서 해석하게 했다. `pyproject.toml` 이 직접 의존의 **판**은 `==` 로
# 고정하지만 ① 전이 의존(scipy·narwhals 등)은 판도 떠 있었고 ② 어느 것도 **바이트**가 고정돼
# 있지 않았다. 실측(2026-11-27): 출하 이미지의 `narwhals` 는 2.29.0 인데 `uv.lock` 은 2.26.0 이다 —
# 검사한 집합과 출하한 집합이 실제로 갈려 있었다. 이 두 걸음이 그것을 닫는다(그 한 판의 하향이
# 이 slice 의 **의도된 거동 변화**다 — lock 이 CI 가 test 하는 집합이다).
#
# ① 의존: `--require-hashes` 는 목록의 **모든** 항목에 해시를 요구하므로 해시 불일치는 설치
#    **전에** 실패한다. `--only-binary :all:` 로 sdist 로 떨어지는 경로를 닫아 설치 중 임의 빌드
#    코드가 돌지 않게 하고, `--no-deps` 로 목록 밖 유입을 닫는다(닫힘은 lock 이 이미 갖고 있다).
#    `--report` 가 내려받은 archive 의 **URL·판·sha256**(색인 링크가 선언한 값이고, pip 이 받은
#    바이트를 그 값과 대조한다 — pip 25.0.1 소스 확인, commands.md)을 남긴다 — 그것이
#    `tools/image-pip-lock-check.sh` 의 입력이고, 플래그와 **독립된** 결과 측정이다. 실측: pip 25.0.1
#    의 보고서는 스키마 판 "1" 이고 항목마다 `download_info.archive_info.hashes.sha256` 을 싣는다
#    (캐시 적중 회차에도 그대로 싣는다 — 해시 없는 항목은 게이트가 통과가 아니라 정지로 받는다).
#    **보고서는 이 RUN 한 걸음의 기록이다** — 최종 파일시스템의 측정이 아니므로, 뒤에 같은 (이름, 판)을
#    강제 재설치하는 걸음을 더하면 두 등식 밖이다(알려진 제한, scope.md).
# ② 프로젝트 wheel: 같은 빌드가 방금 만든 파일이라 해시를 적지 않는다. `--no-index` 로 이 걸음이
#    무엇도 새로 받지 못하게 한다(양성 대조 실측: `--no-index` 아래서 색인에만 있는 판을 요구하면
#    exit 1 `from versions: none`).
# ③ `pip check` — wheel 의 메타데이터가 요구하는 것이 ①의 집합으로 충족되는지. 닫힘이 모자라면
#    여기서 비-0 이다.
#
# 보고서는 `/opt/bidvector/` 에 **root 소유로** 남긴다 — `/app` 은 실행 사용자 소유이고 그 아래
# `artifacts` 는 named volume 의 자리다. 내용은 공개 색인 정보(URL·해시·판)뿐이고 비밀값이 없다.
RUN set -eu; \
    mkdir -p /opt/bidvector; \
    pip install --no-cache-dir --no-compile --require-hashes --only-binary :all: --no-deps \
        --report /opt/bidvector/pip-install-report.json \
        -r /tmp/pip-input/serving-requirements.txt; \
    wheel_file="$(ls /tmp/wheels/*.whl)"; \
    pip install --no-cache-dir --no-compile --no-deps --no-index "$wheel_file"; \
    pip check; \
    chmod 0644 /opt/bidvector/pip-install-report.json; \
    rm -rf /tmp/wheels /tmp/pip-input /root/.cache/pip

# 정책 파일은 저장소 사본을 이미지에 복사한다(D-6C-7) — 정본은 저장소이고 런타임 경로는
# env 로만 지정한다(기본값 없음, `ml_engine.app.server.ServerConfig.from_env`가 빈 env 를
# 거부한다). 이미지 빌드 시점 checksum 은 image-hygiene-check.sh/commands.md 가 기록한다.
COPY ml-engine/policy /app/policy

# liveness/readiness 프로브(scope.md ③, D-6C-3) — 설치된 `ml_engine`·`bidvector`
# stub 위에서 도는 순수 gRPC client 스크립트라 별도 의존이 없다(위 pip install 로 이미
# 충분). `docker/compose.yaml` 의 healthcheck 가 이 둘을 부른다.
COPY docker/probe/liveness.py docker/probe/readiness.py /app/probe/

# `/app/artifacts` 는 job 산출물 루트이자 **job 저널**(`_journal/jobs.json`)의 자리다
# (M6/6B-4 D-6B4-2). 디렉터리와 소유자가 **이미지에** 있어야 하는 이유 둘 — ① 서버가
# 기동 시점에 이 자리에 저널을 쓰고, 쓸 수 없으면 부팅을 거부한다(조용한 비영속 금지)
# ② `docker/compose.yaml` 이 이 경로에 named volume 을 걸 때 Docker 가 **이미지 경로의
# 소유자**로 볼륨을 초기화한다. `chown -R /app` 이 이미 이 디렉터리를 덮는다.
RUN mkdir -p /app/artifacts && chown -R mlserving:mlserving /app

USER mlserving

# 서버는 환경 7개가 전부 있어야 뜬다(ConfigError 로 부팅 거부) — 기본값을 여기서 주지
# 않는다. `docker/compose.yaml` 이 env 를 채운다.
EXPOSE 50051

ENTRYPOINT ["python", "-m", "ml_engine.app.server"]
