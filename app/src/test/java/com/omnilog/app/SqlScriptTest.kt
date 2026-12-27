package com.omnilog.app

import com.omnilog.app.data.db.MigrationException
import com.omnilog.app.data.db.SqlMigration
import com.omnilog.app.data.db.SqlMigrator
import com.omnilog.app.data.db.splitSql
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SqlScriptTest {
    @Test fun `splits statements and drops comments`() {
        val sql = "-- first; not a statement\nCREATE TABLE a (x TEXT); /* skip; this */ INSERT INTO a VALUES ('it''s; fine -- really');"
        assertEquals(listOf("CREATE TABLE a (x TEXT)", "INSERT INTO a VALUES ('it''s; fine -- really')"), splitSql(sql))
    }

    @Test fun `keeps trigger bodies together`() {
        val trigger = "CREATE TRIGGER t AFTER INSERT ON a BEGIN UPDATE a SET x = 1; DELETE FROM b; END"
        assertEquals(listOf(trigger, "SELECT 1"), splitSql("$trigger;\nSELECT 1"))
    }

    @Test fun `file names carry version and description`() {
        val m = SqlMigration.parse("V12__add_water_log.sql", "")
        assertEquals(12, m.version)
        assertEquals("add water log", m.description)
        assertThrows(MigrationException::class.java) { SqlMigration.parse("12-water.sql", "") }
    }

    @Test fun `checksum ignores line endings`() =
        assertEquals(SqlMigration.parse("V1__a.sql", "a\r\nb").checksum, SqlMigration.parse("V1__a.sql", "a\nb").checksum)

    @Test fun `gaps in the version numbers are rejected`() {
        assertThrows(MigrationException::class.java) {
            SqlMigrator(listOf(SqlMigration.parse("V1__a.sql", ""), SqlMigration.parse("V3__b.sql", "")))
        }
    }
}
