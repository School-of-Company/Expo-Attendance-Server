package team.startup.expo.perf

import jakarta.persistence.EntityManagerFactory
import org.hibernate.SessionFactory
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import team.startup.expo.domain.attendance.repository.StandardProgramAttendanceRepository
import team.startup.expo.domain.attendance.repository.TrainingProgramAttendanceRepository
import team.startup.expo.support.IntegrationTestSupport
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * POST /internal/program-attendances/summary 의 요청당 쿼리 수가 프로그램 수와 무관한지 잰다.
 * 결과는 Form-Server report/metric-schema.md(schemaVersion 1) 형식으로 쓴다. 판정은 하지 않는다.
 */
@TestPropertySource(
    properties = [
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=team.startup.expo.perf.SqlRecorder",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=warn",
    ],
)
class ProgramSummaryQueryCountPerf : IntegrationTestSupport() {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Autowired
    private lateinit var transactionManager: PlatformTransactionManager

    @Autowired
    private lateinit var entityManagerFactory: EntityManagerFactory

    @Autowired
    private lateinit var standardRepository: StandardProgramAttendanceRepository

    @Autowired
    private lateinit var trainingRepository: TrainingProgramAttendanceRepository

    private val statistics by lazy { entityManagerFactory.unwrap(SessionFactory::class.java).statistics }

    private class Measured(
        val queries: Long,
        val sql: List<String>,
    )

    @Test
    fun `프로그램 요약 요청당 쿼리 수를 잰다`() {
        seed(2 * N)
        val runs = List(2) { listOf(N, 2 * N).map { measure(it) } }
        val first = runs[0]
        val stable = runs.all { run -> run.map { it.queries } == first.map { it.queries } && run.map { it.sql } == first.map { it.sql } }

        val result =
            linkedMapOf(
                "schemaVersion" to 1,
                "metricSet" to METRIC_SET,
                "title" to "POST $PATH",
                "source" to
                    linkedMapOf(
                        "sha" to env("GITHUB_SHA"),
                        "baseSha" to env("PERF_BASE_SHA"),
                        "event" to env("GITHUB_EVENT_NAME"),
                        "runId" to (env("GITHUB_RUN_ID")?.toLong() ?: 0),
                        "runAttempt" to (env("GITHUB_RUN_ATTEMPT")?.toInt() ?: 0),
                    ),
                "env" to linkedMapOf("java" to System.getProperty("java.version"), "postgres" to POSTGRES_IMAGE),
                "params" to linkedMapOf("programs" to N, "programsDoubled" to 2 * N, "attendeesPerProgram" to ATTENDEES),
                "metrics" to
                    listOf(
                        linkedMapOf(
                            "id" to "queries.perRequest",
                            "label" to "요청당 쿼리 수",
                            "kind" to "invariant",
                            "unit" to "count",
                            "value" to first[0].queries,
                            "samples" to
                                listOf(
                                    linkedMapOf("label" to "programs=$N", "value" to first[0].queries),
                                    linkedMapOf("label" to "programs=${2 * N}", "value" to first[1].queries),
                                ),
                        ),
                    ),
                "details" to linkedMapOf("sql.programs=$N" to first[0].sql, "sql.programs=${2 * N}" to first[1].sql),
                "stable" to stable,
            )

        val dir = File(env("RUNNER_TEMP")?.let { "$it/perf-metrics" } ?: "build/perf-metrics").apply { mkdirs() }
        val file = File(dir, "$METRIC_SET.json")
        file.writeText(
            JsonMapper
                .builder()
                .build()
                .writerWithDefaultPrettyPrinter()
                .writeValueAsString(result),
        )
        println("perf-metrics: ${file.absolutePath}")
    }

    /** STANDARD와 TRAINING을 반씩 섞어 프로그램마다 출석 ATTENDEES명을 넣는다. */
    private fun seed(programs: Int) {
        jdbcTemplate.execute("TRUNCATE TABLE tb_standard_program_attendance, tb_training_program_attendance RESTART IDENTITY CASCADE")
        TransactionTemplate(transactionManager).execute {
            for (id in 1..programs / 2) {
                for (p in 1..ATTENDEES) {
                    standardRepository.insertEntryIfAbsent(id.toLong(), p.toLong(), DAY, LocalTime.of(9, p))
                    trainingRepository.insertEntryIfAbsent(id.toLong(), p.toLong(), DAY, LocalTime.of(10, p))
                }
            }
        }
    }

    private fun measure(programs: Int): Measured {
        val body =
            (1..programs / 2)
                .flatMap { id -> listOf("STANDARD", "TRAINING").map { """{"programType":"$it","programId":$id}""" } }
                .joinToString(",", """{"programs":[""", "]}")
        val request = {
            mockMvc.perform(post(PATH).header("X-Internal-Token", INTERNAL_TOKEN).contentType(MediaType.APPLICATION_JSON).content(body))
        }
        request().andExpect(status().isOk) // 데우기
        statistics.clear()
        SqlRecorder.statements.clear()
        request().andExpect(status().isOk)
        return Measured(statistics.prepareStatementCount, SqlRecorder.statements.toList())
    }

    private fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

    private companion object {
        const val PATH = "/internal/program-attendances/summary"
        const val METRIC_SET = "program-attendance-summary"
        const val POSTGRES_IMAGE = "postgres:17-alpine"
        const val N = 10
        const val ATTENDEES = 3
        val DAY: LocalDate = LocalDate.of(2026, 10, 20)
    }
}
