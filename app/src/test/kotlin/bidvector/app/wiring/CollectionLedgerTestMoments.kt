package bidvector.app.wiring

import bidvector.procurement.AttemptKind
import bidvector.procurement.AttemptOutcome
import bidvector.procurement.COLLECTION_BUDGET_ZONE
import bidvector.procurement.CollectionAttempt
import bidvector.procurement.SourceEndpoint
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * 원장의 날 경계를 재는 test 들이 함께 쓰는 **시각과 성공 줄** 두 벌. 같은 두 helper 를 파일마다
 * 적으면 CPD 가 짝으로 잡고(수정 라운드 4), 한도를 올리는 대신 짝의 **양쪽**을 여기로 옮긴다.
 *
 * 갈래마다 다른 것은 축과 종류뿐이라 **인자로 받는다** — 그 둘을 기본값으로 숨기면 어느 축의
 * 줄을 쟀는지가 호출부에서 사라진다.
 */
internal fun ledgerMoment(
    day: LocalDate,
    time: LocalTime,
): Instant = ZonedDateTime.of(day, time, COLLECTION_BUDGET_ZONE).toInstant()

internal fun succeededAttemptAt(
    moment: Instant,
    axis: SourceEndpoint,
    kind: AttemptKind,
) = CollectionAttempt(
    noticeKey = null,
    axis = axis,
    outcome = AttemptOutcome.Succeeded,
    at = moment,
    kind = kind,
    // HTTP·PENDING 줄은 걷기를 갖지 않는다(AXIS 줄만 갖는다 — 원장의 양방향 `require`).
    walk = null,
)
