package ru.chess.chessapi.migration

import liquibase.Contexts
import liquibase.Liquibase
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import java.sql.DriverManager
import java.util.UUID

class TimeoutHistoryMigrationIT {
    @Test
    fun `repairs timeout replay and credits only missing history entries even on rerun`() {
        val url = "jdbc:tc:postgresql:15.19-bookworm:///timeout-history-repair"
        DriverManager.getConnection(url, "test", "test").use { connection ->
            val db = JdbcTemplate(SingleConnectionDataSource(connection, true))
            Liquibase("db/changelog/db.changelog-master.xml", ClassLoaderResourceAccessor(), JdbcConnection(connection)).use { changelog ->
                val contexts = Contexts()
                val earlier = changelog.listUnrunChangeSets(contexts).takeWhile { it.id != "repair-online-timeouts" }
                changelog.update(earlier.size, "")
                val white = UUID.randomUUID()
                val black = UUID.randomUUID()
                val room = UUID.randomUUID()
                val emptyRoom = UUID.randomUUID()
                db.update("INSERT INTO chess_users_2 (id, username, total_points) VALUES (?, 'w', 50), (?, 'b', 0)", white, black)
                val insertRoom = """
                    INSERT INTO chess_rooms_2 (id, user_1, user_1_side, user_1_name, user_2, user_2_side, user_2_name,
                                               game_type, room_status, win_type, history, winner_side, created_at)
                    VALUES (?, ?, 'WHITE', 'w', ?, 'BLACK', 'b', 'ONLINE', 'EXPIRED', 'TIMEOUT', ?, ?, ?::timestamp)
                """.trimIndent()
                db.update(insertRoom, room, white, black, "g4 a6Q Nf3Q", "WHITE", "2026-11-29 02:42:18")
                db.update(insertRoom, emptyRoom, white, black, null, "BLACK", "2026-11-29 02:50:00")
                // V1.11 changed pre-existing expired rooms to FINISHED, keeping their deadline and outcome.
                db.update("UPDATE chess_rooms_2 SET room_status='FINISHED', deadline_at=created_at, updated_at=created_at WHERE id=?", emptyRoom)
                db.update("""
                    INSERT INTO game_history (user_id, room_id, match_number, game_type, user_game_status, favourite, points, created_at)
                    VALUES (?, ?, 7, 'ONLINE', 'WIN', true, 50, now())
                    """, white, room)
                connection.commit()

                repeat(2) { run ->
                    if (run == 1) {
                        db.update("DELETE FROM databasechangelog WHERE id = 'repair-online-timeouts'")
                        connection.commit()
                    }
                    changelog.update(contexts)
                    assertEquals("1.g4 a6 2.Nf3  1-0", db.queryForObject("SELECT history FROM chess_rooms_2 WHERE id=?", String::class.java, room))
                    assertEquals("0-1", db.queryForObject("SELECT history FROM chess_rooms_2 WHERE id=?", String::class.java, emptyRoom))
                    assertEquals(4, db.queryForObject("SELECT count(*) FROM game_history", Int::class.java))
                    for (player in listOf(white, black)) {
                        assertEquals(70, db.queryForObject("SELECT total_points FROM chess_users_2 WHERE id=?", Int::class.java, player))
                    }
                    assertEquals(listOf(7, 8), db.queryForList("SELECT match_number FROM game_history WHERE user_id=? ORDER BY match_number", Int::class.java, white))
                    assertEquals(true, db.queryForObject("SELECT favourite FROM game_history WHERE user_id=? AND room_id=?", Boolean::class.java, white, room))
                }
            }
        }
    }
}
