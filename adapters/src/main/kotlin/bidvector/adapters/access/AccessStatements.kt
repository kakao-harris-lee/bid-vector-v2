package bidvector.adapters.access

import java.sql.Connection
import java.sql.PreparedStatement

/**
 * 조건부 UPDATE 를 **한 번 쏘고 성립했는지만** 낸다(M17/17E — CPD 가 사본 셋을 잡았다).
 *
 * 이 모듈의 자격 경로에는 같은 모양의 문장이 셋 있다: 로그인 확정의 계정 잠금, 자기 관리의 자격
 * 교체, 자기 관리의 닫기. 셋의 `WHERE` 가 **같은 네 조건**이고(`id` · `passphrase_hash` ·
 * `closed_at IS NULL` · 잠금) 끝이 `RETURNING id` 다. **행이 돌아왔는가**가 곧 「조건이
 * 성립했다」다.
 *
 * 그 「같다」는 M17/17E 수정 라운드 1 에 **사실이 됐다** — 앞 판은 로그인 확정에만 닫힘 조건이
 * 없었고, 이 문단이 그것을 셋 모두의 성질인 양 적고 있었다.
 *
 * 사본을 두지 않는 이유는 길이가 아니라 **뜻**이다 — 「`RETURNING` 을 질의로 돌리고 첫 행 유무로
 * 판정한다」가 세 자리에 흩어지면, 그 가운데 하나가 `executeUpdate()` 로 바뀌는 날 그 자리만
 * 조용히 **언제나 성립**이 된다(갱신 행 수를 보지 않으므로). 한 자리면 그 변이가 셋을 함께 깬다.
 */
internal fun Connection.claimedBy(
    sql: String,
    bind: (PreparedStatement) -> Unit,
): Boolean =
    prepareStatement(sql).use { statement ->
        bind(statement)
        statement.executeQuery().use { rows -> rows.next() }
    }
