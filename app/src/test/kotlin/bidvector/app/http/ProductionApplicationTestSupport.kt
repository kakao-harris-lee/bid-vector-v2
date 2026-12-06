package bidvector.app.http

import bidvector.app.productionApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

internal class ProductionApplicationTestSupport(
    databaseName: String,
    private val credentialValue: String,
    private val releaseLabel: String,
    private val candidateCap: String = "1000",
) {
    val postgres: PostgreSQLContainer =
        PostgreSQLContainer(DockerImageName.parse(POSTGRES_IMAGE))
            .withDatabaseName(databaseName)
            .withUsername("bidvector_admin")
            .withPassword("bidvector_test_only")
            .also { it.start() }

    lateinit var context: ConfigurableApplicationContext
        private set

    val port: Int get() = portOf(context)

    fun portOf(target: ConfigurableApplicationContext): Int =
        (target as ServletWebServerApplicationContext).webServer?.port
            ?: error("web server가 뜨지 않았다")

    fun boot(
        builder: SpringApplicationBuilder = productionApplication(),
        additionalProperties: Map<String, Any> = emptyMap(),
    ): ConfigurableApplicationContext {
        context = builder.properties(properties(additionalProperties)).run()
        return context
    }

    /**
     * **같은 조립을 속성만 달리해 하나 더 띄운다**(M17/17M · Codex r1 ①) — [context] 를 건드리지
     * 않으므로 class 수준 context 가 살아 있는 채로 「설정이 다른 출하 조립」을 한 test 안에서
     * 잴 수 있다. 컨테이너는 공유하고(기동 비용은 Spring context 하나), **부르는 쪽이 닫는다**.
     *
     * 이 자리가 필요한 이유: 어떤 사실은 조립이 **그 속성을 실제로 읽는가**이고, test 전용 조립
     * (`HttpTestApplication`)은 필터 등록을 따로 들기 때문에 그 질문에 답하지 못한다.
     */
    fun bootIsolated(additionalProperties: Map<String, Any> = emptyMap()): ConfigurableApplicationContext =
        productionApplication().properties(properties(additionalProperties)).run()

    private fun properties(additionalProperties: Map<String, Any>): Map<String, Any> =
        mapOf(
            "server.port" to "0",
            "bidvector.persistence.jdbc-url" to postgres.jdbcUrl,
            "bidvector.release.sha" to releaseLabel,
            "bidvector.persistence.username" to postgres.username,
            "bidvector.persistence.credential" to postgres.password,
            "operator.credential.value" to credentialValue,
            "bidvector.evaluation.candidate-cap" to candidateCap,
        ) + additionalProperties

    fun shutdown() {
        context.close()
        postgres.stop()
    }

    companion object {
        private const val POSTGRES_IMAGE = "postgres:16.4"
    }
}
