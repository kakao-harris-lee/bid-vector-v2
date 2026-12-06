package bidvector.adapters.persistence

import java.sql.Connection
import java.time.Duration

/**
 * 이 **트랜잭션 안에서만** 사는 잠금 대기 상한(M17/17E 수정 라운드 1 — 자리가 둘이 되어 뽑았다).
 *
 * 쓰는 자리는 둘이고 사유가 같다: 로그인 scope 는 **빌린 커넥션마다** 씌우고, 탈퇴 파기는 계정
 * 하나의 트랜잭션 **첫 문장**으로 쓴다. 상한이 없으면 그 행을 쥔 트랜잭션 하나가 기다리는 쪽을
 * 무한정 세우고, 기다리는 쪽은 커넥션(로그인) 또는 운영 잠금 둘(파기)을 **쥔 채** 서 있다.
 *
 * 꼴이 둘이다.
 *  · 셋째 인자 `true` 가 `LOCAL` 이다 — 평문 `SET lock_timeout` 이었다면 풀로 돌아간 커넥션에
 *    값이 눌어붙어 다음 차용자 전부에게 조용히 적용된다.
 *  · `SET` 이 아니라 `set_config(...)` 인 것은 **바인딩** 때문이다. 유틸리티 문장인 `SET` 은
 *    매개변수를 받지 않아 값을 문자열로 이어 붙여야 하고, 그러면 정책 값이 SQL 문면에 섞인다.
 */
internal fun Connection.applyLockWait(wait: Duration) {
    prepareStatement(SET_LOCAL_LOCK_WAIT).use { statement ->
        statement.setString(1, "${wait.toMillis()}ms")
        statement.executeQuery().use { rows -> rows.next() }
    }
}

/** PostgreSQL 이 `lock_timeout` 초과에 내는 SQLState — 「지금은 못 잡는다」의 표준 신호다. */
internal const val LOCK_NOT_AVAILABLE = "55P03"

private const val SET_LOCAL_LOCK_WAIT = "SELECT set_config('lock_timeout', ?, true)"
