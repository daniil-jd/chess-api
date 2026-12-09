package ru.chess.chessapi.migration

import liquibase.change.custom.CustomTaskChange
import liquibase.database.Database
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.ValidationErrors
import liquibase.resource.ResourceAccessor
import mu.KotlinLogging
import ru.chess.chessapi.utils.PgnHistory
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.SideType

class RepairTimeoutNotation : CustomTaskChange {
    private val log = KotlinLogging.logger {}

    override fun execute(database: Database) {
        val connection = (database.connection as JdbcConnection).underlyingConnection
        val select = """
            SELECT id, history, winner_side FROM chess_rooms_2
            WHERE game_type = 'ONLINE' AND win_type = 'TIMEOUT'
              AND (room_status = 'EXPIRED' OR (room_status = 'FINISHED' AND updated_at >= deadline_at))
              AND winner_side IN ('WHITE', 'BLACK') AND user_1 <> user_2
            ORDER BY id FOR UPDATE
        """.trimIndent()
        connection.prepareStatement("INSERT INTO repaired_timeouts (id, history) VALUES (?, ?)").use { insert ->
            connection.prepareStatement(select).use { query ->
                query.fetchSize = 256
                query.executeQuery().use { rows ->
                    while (rows.next()) {
                        val id = rows.getObject("id")
                        val original = rows.getString("history")
                        val history = try {
                            PgnHistory.finish(original, SideType.valueOf(rows.getString("winner_side")), FinishType.TIMEOUT)
                        } catch (e: IllegalArgumentException) {
                            log.warn { "Cannot reconstruct timeout notation in room $id; preserving its original record" }
                            original
                        }
                        insert.setObject(1, id)
                        insert.setString(2, history)
                        insert.executeUpdate()
                    }
                }
            }
        }
    }

    override fun getConfirmationMessage() = "Checked existing online timeout notation"
    override fun validate(database: Database) = ValidationErrors()
    override fun setUp() = Unit
    override fun setFileOpener(resourceAccessor: ResourceAccessor) = Unit
}
