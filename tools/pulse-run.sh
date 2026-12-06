#!/usr/bin/env bash
# M17/17M — 밖의 감시가 **한 걸음에** 하는 일(verifier r2 H2r2).
#
#     BIDVECTOR_PUBLIC_ORIGIN=https://<호스트> ./tools/pulse-run.sh
#
# **왜 워크플로의 `run:` 본문이 아니라 스크립트인가.** 앞 판은 이 논리를 YAML 의 `run:` 스칼라에
# 두었고, 구조 판정은 그 안을 **정규식으로** 읽었다. YAML 파서에게 그 안은 그냥 문자열이라, 감시를
# 조용히 끄는 편집 다섯이 초록이었다(실측): 전파 줄 앞의 `exit 0` · 캡처 뒤 `rc_*=0` 재대입 ·
# 호출되지 않는 함수 안의 전파 · 항진 조건 · step 의 `shell:` 교체. 셸 의미를 정규식으로 쫓는 한
# 그 부류는 끝나지 않는다.
#
# 그래서 **층을 옮긴다**: 워크플로는 이 스크립트를 부르는 **한 줄**이 되고(그 꼴은 step 목록 등식이
# 잠근다 — `tools/pulse-workflow-contract.py`), 본문 논리는 여기로 와서 **fixture 로 측정된다**
# (`tools/pulse-check-guard.sh` 의 「한 걸음」 절). 바꿔 말해 이 파일이 바뀌면 가드가 붉는다.
#
# **축 둘을 한 걸음에 재는 사유**(Codex r1 ④): 신선도가 붉다고 인증서를 건너뛰면, 수집이 오래 멈춘
# 동안 만료가 **한 번도 측정되지 않는다**. 그래서 둘을 늘 재고 코드를 합친다 — 신선도 코드가 처방을
# 가르므로(runbook §9.7 의 표) 그쪽이 먼저이고, 두 코드는 그 앞 줄에 **둘 다** 찍힌다.
set -euo pipefail

TOOLS="$(cd "$(dirname "$0")" && pwd)"
ORIGIN="${BIDVECTOR_PUBLIC_ORIGIN:-}"

rc_freshness=0
"$TOOLS/pulse-check.sh" --origin "$ORIGIN" || rc_freshness=$?

# 호스트 꼴을 **검사한다**(code review r1 LOW-6). D-7 은 값이 스킴 + 호스트라고 적지만 적는 것은
# 검사가 아니다 — 포트가 붙으면 `--connect "host:8443:443"` 과 `-servername host:8443` 이 되어
# **인증서 축만 조용히 깨진다**(신선도 축은 그대로 돌아 이 걸음이 반쯤 눈먼다).
origin="${ORIGIN#https://}"
domain="${origin%%/*}"
case "$domain" in
  "" | *:* | *[!a-zA-Z0-9.-]*)
    echo "pulse-run: BIDVECTOR_PUBLIC_ORIGIN 에서 호스트를 읽지 못했다 — 값은 https://<호스트> 다(포트·경로·사용자 정보를 붙이지 않는다)" >&2
    exit 3
    ;;
esac

# `--min-days 30` — **운영의 값과 같아야 한다**(Codex r1 ③). 기본값 21 은 certbot 시대의 수이고,
# 지금 서빙 중인 것은 구매 인증서라 runbook §4.7-4 가 30 을 쓴다. 두 자리의 수는
# `tools/pulse-workflow-check.sh` 가 **집합 등식**으로 묶는다.
rc_cert=0
"$TOOLS/prod-cert-check.sh" "$domain" --connect "${domain}:443" --min-days 30 || rc_cert=$?

echo "pulse-run: 신선도 종료 코드 ${rc_freshness} · 인증서 종료 코드 ${rc_cert}"
[ "$rc_freshness" -eq 0 ] || exit "$rc_freshness"
exit "$rc_cert"
