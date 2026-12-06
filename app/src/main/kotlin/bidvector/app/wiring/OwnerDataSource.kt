package bidvector.app.wiring

import org.postgresql.ds.PGSimpleDataSource
import javax.sql.DataSource

/**
 * **소유자 연결을 만드는 유일한 자리**(M17/17E — CPD 가 사본을 잡았다).
 *
 * 네 배선이 같은 여섯 줄을 들고 있었다(migration · 보존 · 계정 명령 · 탈퇴 파기). 다른 것은
 * `pg_stat_activity` 에 실리는 **이름표 하나**뿐이다.
 *
 * **여전히 빈이 아니다.** 이 함수는 호출될 때마다 새 객체를 내고 어디에도 보관하지 않는다 —
 * 부르는 자리가 `@Bean` 함수 **안**이므로 컨텍스트에 소유자 연결이 빈으로 남지 않는다는 각 배선의
 * 규율은 그대로다. `PGSimpleDataSource` 는 연결을 보관하지 않으므로, 그 함수가 돌아간 뒤 같은
 * 세션을 다시 얻을 경로도 없다.
 *
 * **경계는 두 자리로 나뉘어 측정된다**(`RetentionWiringTest`): ⓐ 이 타입을 이름 부르는
 * production class 는 **이 파일 하나**이고 ⓑ 이 함수를 **부르는** class 집합이 그 네 배선과 같다.
 * 사본이던 때는 ⓐ 와 ⓑ 가 한 집합이었고, 나뉜 지금이 더 좁다 — 다섯째가 생기면 ⓑ 가 붉는다.
 *
 * 이름표를 **인자로 받는** 것이 요점이다. 기본값을 두면 그 값이 어느 배선의 것인지 모호해지고,
 * 운영자가 `pg_stat_activity` 에서 세션을 가르지 못한다.
 *
 * **반환 타입이 [DataSource] 다**(구현 타입이 아니다 — (2b) 값 획득 축). 부르는 넷이 전부 그
 * 상위 타입만 요구하므로, 좁혀 두면 호출자가 `PGSimpleDataSource` 의 설정 표면(URL·자격·속성을
 * **다시 쓰는** 자리)에 닿지 못한다. 넓게 두면 배선 하나가 받은 연결의 대상을 바꿔 다른 DB 를
 * 가리키게 할 수 있고, 그 변경은 이 파일의 어느 단언도 지나지 않는다.
 */
internal fun ownerDataSource(
    properties: PersistenceProperties,
    applicationName: String,
): DataSource =
    PGSimpleDataSource().apply {
        setUrl(properties.jdbcUrl)
        user = properties.username
        password = properties.credential
        this.applicationName = applicationName
    }
