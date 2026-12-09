package bidvector.adapters.persistence

import bidvector.procurement.Agency
import bidvector.procurement.BusinessCategory
import bidvector.procurement.BusinessDivision
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsFieldContractRegistry
import bidvector.procurement.MainConstructionType
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.ResolvedEstimatedAmount
import bidvector.procurement.ServiceDivision
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.AccountId
import bidvector.sharedkernel.AllocatedBudget
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.BeforeEach
import org.postgresql.ds.PGSimpleDataSource
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.time.Instant
import java.time.LocalDate
import javax.sql.DataSource

/** test 전역 고정 배포 식별자 — 실제 출처는 M6 6C 소관, 여기서는 비어 있지 않은 값만 필요하다. */
internal const val TEST_RELEASE_SHA = "test-release"

/** M9/OPS-10 — 저장소 넷이 받는 릴리스 식별자의 test 값. 값은 한 자리에만 둔다. */
internal val TEST_RELEASE = ReleaseIdentifier(TEST_RELEASE_SHA)

/**
 * S-2~S-5 공유 하네스 — Testcontainers `PostgreSQLContainer` 하나를 재사용한다(3D 설계
 * 검토 「구현 지침」). 컨테이너 이미지 태그는 여기 상수 하나가 정본이다(정책 데이터가
 * 아니라 test 상수 — evidence에 출처를 남긴다: PostgreSQL 16 계열, ADR 0004는 버전을
 * 고정하지 않았고 그 고정은 `milestone-6.md` 6C 소관이다).
 *
 * **Docker 부재는 SKIP이 아니라 실패다** — `assumeTrue`를 쓰지 않는다. `PostgreSQLContainer
 * .start()`가 Docker에 닿지 못하면 예외를 던지고, JUnit이 그것을 test 실패로 기록한다
 * (`@Testcontainers`도 `disabledWithoutDocker`를 기본값 false로 둔 채 쓴다).
 */
@Testcontainers(disabledWithoutDocker = false)
abstract class PersistenceTestSupport {
    protected fun dataSource(): DataSource = adminDataSource

    /**
     * **풀 위에서 재는 자리**(M6/6E-2a P-3) — production 의 `DataSource` 는 HikariCP 풀이고,
     * 세션 advisory lock 은 「연결을 쥔다」는 성질에 기댄다. 비풀링 `DataSource` 위에서만 재면
     * 반납·재사용·재생성이 그 성질에 하는 일을 아무도 보지 못한다.
     *
     * **역할 전환(`connectionInitSql`)은 걸지 않는다** — 이 하네스의 시나리오는
     * `pg_terminate_backend` 로 홀더 백엔드를 끊고 그것은 관리자 권한이다. 여기서 재는 축은
     * 「풀 위에서 임대가 성립하는가」이고, 역할 축은 출하 조립을 띄우는 `ProductionPoolRoleTest`
     * (app)가 진다.
     */
    protected fun pooledDataSource(): DataSource = pooledSource

    /** 크기를 지정한 일회용 풀 — 하한 실측([bidvector.adapters.event.PooledLeaseFloorTest])이 쓴다. 호출자가 닫는다. */
    protected fun newPool(
        maximumPoolSize: Int,
        connectionTimeoutMs: Long,
    ): HikariDataSource = buildPool(maximumPoolSize, connectionTimeoutMs)

    /** 애플리케이션 역할로 전환한 커넥션 — `bidvector_app`은 LOGIN이 없어 `SET ROLE`로만 얻는다. */
    protected fun appConnection(): Connection =
        adminDataSource.connection.apply {
            autoCommit = false
            createStatement().use { it.execute("SET ROLE bidvector_app") }
        }

    /**
     * 운영 필드 계약 레지스트리 — `KONEPS_COLLECTION_POLICY`는 `EffectiveFrom.Initial` 한
     * entry뿐이라 기준일 값 자체는 관측에 영향이 없다(항상 적용된다).
     */
    protected fun testFieldContracts(): KonepsFieldContractRegistry {
        val resolution = KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 7))
        return (resolution as Resolution.Resolved).value.fieldContracts
    }

    /**
     * 실제 production 경로([JdbcRawObservationStore])로 raw를 append한다 — 손으로 짠 SQL
     * 사본을 두지 않는다(production 경로 대신 test 사본을 지나는 자리였다).
     */
    protected fun appendRawObservation(observation: RawNoticeObservation) =
        JdbcRawObservationStore(dataSource(), testFieldContracts(), TEST_RELEASE).append(observation)

    /**
     * 이 test 의 기본 계정(M15/15A) — V28 뒤 전략·프로필·편집 세션이 전부 계정을 요구한다.
     * **처음 부를 때 심는다**: 표 비우기와 같은 `@BeforeEach` 를 하나 더 두면 둘의 순서가
     * 정해지지 않아 비우기가 계정을 지우는 실행이 섞인다.
     */
    protected fun testAccount(): AccountId =
        cachedAccount ?: seedAccount(DEFAULT_TEST_LOGIN).also { cachedAccount = it }

    /**
     * 계정 한 행 — 격리 축 test 가 둘째 계정을 심는 자리이기도 하다. 소유자 자격으로 심는다
     * (앱 역할에는 `account` INSERT 권한이 없다, V20).
     */
    protected fun seedAccount(login: String): AccountId =
        adminDataSource.connection.use { connection ->
            connection
                .prepareStatement(
                    "INSERT INTO account (login_name, passphrase_hash, created_at, updated_at, failed_attempts) " +
                        "VALUES (?, 'fixture-hash', now(), now(), 0) RETURNING id",
                ).use { statement ->
                    statement.setString(1, login)
                    statement.executeQuery().use { rows ->
                        rows.next()
                        AccountId(rows.getLong("id"))
                    }
                }
        }

    /**
     * 심은 행의 **한 칸을 직접 SQL 로** 고친다 — 쓰기 경로가 정규화하는 축(상태·업무구분 코드 등)을
     * 「옛 행 꼴」로 재현하는 유일한 길이다.
     *
     * 신선도 가드(V2)가 축 변경에 **새 관측 키**를 요구하므로 매번 새 관측을 남긴다. 칸 이름은 호출부가
     * 주는 상수이고 값은 바인드로 간다.
     */
    protected fun updateNoticeColumn(
        id: NoticeId,
        column: String,
        value: String,
        observedAt: Instant,
    ) {
        val freshKey = appendRawObservation(noticeObservation(id, observedAt))
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "UPDATE notice SET $column = ?, observation_key = ? " +
                        "WHERE notice_number = ? AND notice_round = ?",
                ).use { statement ->
                    statement.setString(1, value)
                    statement.setString(2, freshKey.value)
                    statement.setString(3, id.number.value)
                    statement.setString(4, id.round.value)
                    check(statement.executeUpdate() == 1) { "갱신된 행이 하나가 아니다: $id.$column" }
                }
        }
    }

    /**
     * 공고 한 행 — **행 심는 법을 저장소에 한 벌로 둔다**(M17/17B 일괄 정리).
     *
     * 이 조립(`NoticeId` → `RawNoticeObservation` → `appendRawObservation` → `NoticeCollected` →
     * `persist`)이 adapters DB test 여럿에 축어로 복제돼 있었고, `tools/duplication-ratchet.py` 의
     * Kotlin test CPD 축이 그 사본을 **짝마다 하나씩** 세고 있었다. 하네스가 하나 늘 때마다 그 수가
     * 늘어나므로 **한 자리로 모은다** — 그러면 사본이 사라지고, 각 하네스가 애초에 기대던 「표본 심는
     * 법은 한 벌」 규율이 저장소 수준에서 선다.
     *
     * 칸을 주지 않으면 그 칸은 **NULL** 이다. 「공고 행이 없다」와 「행은 있고 칸이 비었다」를 가르는
     * test 들이 그 모양을 쓰므로 기본값을 지어내지 않는다.
     */
    @Suppress("LongParameterList")
    protected fun seedNotice(
        number: String,
        observedAt: Instant,
        round: String = "000",
        businessCategory: BusinessCategory? = null,
        baseAmount: ResolvedBaseAmount? = null,
        estimatedAmount: ResolvedEstimatedAmount? = null,
        allocatedBudget: AllocatedBudget? = null,
        floorRate: FloorRate? = null,
        deadlineAt: Instant? = null,
        openingScheduledAt: Instant? = null,
        title: NoticeTitle? = null,
        businessDivision: BusinessDivision? = null,
        serviceDivision: ServiceDivision? = null,
        mainConstructionType: MainConstructionType? = null,
        demandAgency: Agency? = null,
        noticeAgency: Agency? = null,
    ): NoticeId {
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of(round))
        val observation = noticeObservation(id, observedAt)
        val key = appendRawObservation(observation)
        val command =
            NoticeCollected(
                id = id,
                businessCategory = businessCategory,
                baseAmount = baseAmount,
                estimatedAmount = estimatedAmount,
                allocatedBudget = allocatedBudget,
                floorRate = floorRate,
                deadlineAt = deadlineAt,
                openingScheduledAt = openingScheduledAt,
                raw = observation,
                title = title,
                businessDivision = businessDivision,
                serviceDivision = serviceDivision,
                mainConstructionType = mainConstructionType,
                demandAgency = demandAgency,
                noticeAgency = noticeAgency,
            )
        check(
            JdbcNoticeRepository(dataSource(), TEST_NOTICE_URL_HOSTS).persist(command, key).write ==
                PersistOutcome.Inserted,
        ) {
            "공고 표본이 새로 심기지 않았다: $number"
        }
        return id
    }

    private var cachedAccount: AccountId? = null

    @BeforeEach
    fun truncateAllTables() {
        cachedAccount = null
        adminDataSource.connection.use { connection ->
            connection.createStatement().use { statement ->
                // outbox·inbox 도 매 test 전 비운다(설계 검토 (4)-⑥) — 빠뜨리면
                // claim/dedup 결과가 실행 순서에 의존하는 조용한 실패가 된다.
                // edit_session 도 같은 이유로 더한다(추가만, 기존 목록 무편집).
                // operator_strategy·operator_strategy_revision 도 매 test 전 비운다
                // (D-6F1-1, outbox·inbox에 쓴 것과 같은 이유 — 싱글턴 행이 test 간에
                // 새어 나가면 「전략 없음」 test가 다른 test의 잔여 행을 보게 된다).
                // operator_profile 도 같은 이유로 더한다(싱글턴, D-6F6-3).
                // notice_requirement도 같은 이유로 더한다(D-6F5-4, 추가만).
                // notice_requirement_row는 FK ON DELETE CASCADE라 헤더가 비워지면 함께 비워진다
                // (명시 나열 없이 CASCADE로 정합, 다른 자식 표와 다른 점 — 명시 대상은 아니다).
                // api_request_audit도 같은 이유로 더한다(D-6A1-7, 추가만) — 감사
                // 행이 test 간에 새어 나가면 「요청당 정확히 한 행」 대조가 실행 순서에 의존한다.
                // account·browser_session 도 같은 이유로 더한다(M7/7D, 추가만) — 계정·세션 행이
                // test 간에 새어 나가면 「계정 없음」·「세션 하나」 대조가 실행 순서에 의존한다.
                // 세션은 account 를 FK 로 참조하므로 CASCADE 가 함께 비운다(명시로도 적는다).
                // notification_inbox 도 같은 이유로 더한다(M7/7C③, 추가만) — 알림 항목이 test
                // 간에 새어 나가면 「행 하나」·안읽음 계수·묶음 계수 대조가 실행 순서에 의존한다.
                // 이 표도 account 를 FK 로 참조해 CASCADE 가 함께 비우지만 **명시로도 적는다**:
                // 공고 키에는 FK 가 없어서(V23 주석 ③) `notice` 를 비워도 이 표는 비지 않는다.
                statement.execute(
                    "TRUNCATE TABLE rejected_write, notice_audit, notice, opening_result, " +
                        "qualification_text, collection_run, raw_observation, outbox, inbox, " +
                        "edit_session, operator_strategy, operator_strategy_revision, " +
                        "operator_profile, notice_requirement, api_request_audit, " +
                        "notification_inbox, browser_session, account " +
                        "RESTART IDENTITY CASCADE",
                )
            }
        }
    }

    companion object {
        /**
         * 이미지 태그의 **유일한 자리**. `internal` 인 이유: V2 가 만드는 역할이 **클러스터 범위**라
         * 「V18 직전」 상태를 공유 클러스터 안에 만들 수 없고, 그래서 그 창을 재는 test 가 자기
         * 컨테이너를 띄운다(`MigrationLockTimeoutTest`) — 태그를 두 벌 두지 않기 위해 열어 둔다.
         * 같은 이유로 `ForeignKeyEdgeIdentityTest` 도 자기 컨테이너를 쓴다(스키마 정본 밖 표를 심는다).
         */
        internal const val POSTGRES_IMAGE = "postgres:16.4"

        /** 기본 계정의 로그인 이름 — 값 자체는 축이 아니고, 한 자리에만 둔다. */
        private const val DEFAULT_TEST_LOGIN = "fixture-owner"

        private val container: PostgreSQLContainer =
            PostgreSQLContainer(DockerImageName.parse(POSTGRES_IMAGE))
                .withDatabaseName("bidvector_test")
                .withUsername("bidvector_admin")
                .withPassword("bidvector_test_only")
                .also { it.start() }

        val adminDataSource: DataSource =
            PGSimpleDataSource().apply {
                setUrl(container.jdbcUrl)
                user = container.username
                password = container.password
            }

        /**
         * 공유 풀 — production 상수의 **사본이 아니다**. 이 수의 근거는 한 시나리오가 동시에 쥐는
         * 연결(임대 1 + 트랜잭션 1 + 종료자 1)보다 넉넉하다는 것뿐이다. 하한 그 자체는
         * [bidvector.adapters.event.PooledLeaseFloorTest] 가 자기 풀로 따로 잰다.
         */
        private const val POOLED_TEST_MAX_SIZE = 8
        private const val POOLED_TEST_TIMEOUT_MS = 10_000L

        private val pooledSource: HikariDataSource by lazy {
            buildPool(POOLED_TEST_MAX_SIZE, POOLED_TEST_TIMEOUT_MS)
        }

        private fun buildPool(
            maximumPoolSize: Int,
            connectionTimeoutMs: Long,
        ): HikariDataSource =
            HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = container.jdbcUrl
                    username = container.username
                    password = container.password
                    poolName = "persistence-test-pool-$maximumPoolSize"
                    this.maximumPoolSize = maximumPoolSize
                    connectionTimeout = connectionTimeoutMs
                },
            )

        init {
            Flyway
                .configure()
                .dataSource(adminDataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate()
        }
    }
}

/**
 * 공고 하나의 수집 관측 값 — **조립을 한 자리에 둔다**(M17/17B 일괄 정리).
 *
 * class 멤버가 아니라 top-level 인 것은 **영속하지 않는 조립 test** 때문이다 — 메모리에서
 * `Notice.collected(...)` 를 짓는 top-level 함수도 이 값만 필요하고, 그 자리는 하네스를 상속하지
 * 않는다. 사본을 그쪽에 남기면 중복 래칫의 Kotlin test CPD 축이 그것을 짝으로 센다.
 */
internal fun noticeObservation(
    id: NoticeId,
    observedAt: Instant,
): RawNoticeObservation =
    RawNoticeObservation.of(
        mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
        SourceEndpoint.NOTICE_LIST,
        observedAt,
    )
