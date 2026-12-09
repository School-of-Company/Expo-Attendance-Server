package team.startup.expo.perf

import org.hibernate.resource.jdbc.spi.StatementInspector
import java.util.Collections

/** Hibernate가 준비하는 SQL을 그대로 모은다. 측정 테스트의 속성으로만 등록한다. */
class SqlRecorder : StatementInspector {
    override fun inspect(sql: String): String {
        statements += sql.replace(Regex("\\s+"), " ").trim()
        return sql
    }

    companion object {
        val statements: MutableList<String> = Collections.synchronizedList(mutableListOf())
    }
}
