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

    val port: Int
        get() =
            (context as ServletWebServerApplicationContext).webServer?.port
                ?: error("web server가 뜨지 않았다")

    fun boot(
        builder: SpringApplicationBuilder = productionApplication(),
        additionalProperties: Map<String, Any> = emptyMap(),
    ): ConfigurableApplicationContext {
        val properties =
            mapOf(
                "server.port" to "0",
                "bidvector.persistence.jdbc-url" to postgres.jdbcUrl,
                "bidvector.release.sha" to releaseLabel,
                "bidvector.persistence.username" to postgres.username,
                "bidvector.persistence.credential" to postgres.password,
                "operator.credential.value" to credentialValue,
                "bidvector.evaluation.candidate-cap" to candidateCap,
            ) + additionalProperties
        context = builder.properties(properties).run()
        return context
    }

    fun shutdown() {
        context.close()
        postgres.stop()
    }

    companion object {
        private const val POSTGRES_IMAGE = "postgres:16.4"
    }
}
