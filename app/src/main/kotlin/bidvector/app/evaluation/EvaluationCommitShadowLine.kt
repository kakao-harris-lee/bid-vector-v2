package bidvector.app.evaluation

import bidvector.adapters.ml.MlShadowCounts

/**
 * shadow 계수 줄(M16/16C D-16C-5) — **마침 줄 뒤에 따로 선다.**
 *
 * 기존 마침 줄의 칸을 늘리지 않는 이유 둘. ① 꺼짐이면 이 줄이 **없고** 마침 줄은 바이트로 같다
 * (완료 기준 1 — 조립도 줄도 지금과 같다). ② shadow 는 판정이 아니다 — 같은 줄에 섞으면 판정
 * 계수를 읽는 자리(runbook §3.4 의 종료 줄 정본)가 shadow 가 켜졌는지에 따라 달라진다.
 *
 * 왜 이 줄이 필요한가: shadow 는 판정을 막지 않으므로(D-16C-1) **기록이 전부 실패해도 run 은
 * 성공으로 끝난다**. 그때 그 사실을 말하는 것은 이 줄뿐이다. 그래서 결말별 계수와 **실패 둘**
 * (가격 경로가 던진 횟수 · 행을 쓰지 못한 횟수)을 함께 싣는다.
 */
internal fun evaluationCommitShadowLine(counts: MlShadowCounts): String =
    "evaluation-commit shadow attempted=${counts.attempted} predicted=${counts.predicted} " +
        "unmeasurable=${counts.unmeasurable} unavailable=${counts.unavailable} " +
        "samplesUnavailable=${counts.samplesUnavailable} baseAmountAbsent=${counts.baseAmountAbsent} " +
        "probeFailed=${counts.probeFailed} recordFailed=${counts.recordFailed} " +
        "elapsedMillis=${counts.elapsedMillisTotal}"
