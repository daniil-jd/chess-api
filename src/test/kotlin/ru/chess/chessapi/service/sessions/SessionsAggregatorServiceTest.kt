package ru.chess.chessapi.service.sessions

import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketSession
import ru.chess.chessapi.TestData.Sessions.OLD_SESSION_ID
import ru.chess.chessapi.TestData.Sessions.SESSION_ID
import ru.chess.chessapi.TestData.Users.USER_ID_1

class SessionsAggregatorServiceTest {
    private val users = UserSessionStateService()
    private val sessions = SessionStateService()
    private val service = SessionsAggregatorService(users, sessions)

    private fun openSession(id: String): WebSocketSession = mockk(relaxUnitFun = true) {
        every { this@mockk.id } returns id
        every { isOpen } returns true
    }

    @Test
    fun `delayed close of old socket preserves replacement and retry on the same socket`() {
        val old = openSession(OLD_SESSION_ID)
        val current = openSession(SESSION_ID)
        sessions.add(old)
        sessions.add(current)
        users.add(USER_ID_1, old)

        service.replaceForRetry(USER_ID_1, current)
        service.replaceForRetry(USER_ID_1, current)
        service.removeSessionFromMaps(old, CloseStatus.NORMAL)

        users.getByUserId(USER_ID_1) shouldBe current
        sessions.get(SESSION_ID) shouldBe current
        sessions.get(OLD_SESSION_ID) shouldBe null
        verify(exactly = 0) { current.close(any()) }
    }

    @Test
    fun `close removes current mappings and closes open transport`() {
        val current = openSession(SESSION_ID)
        users.add(USER_ID_1, current)
        sessions.add(current)
        service.removeSessionFromMaps(current, CloseStatus.SERVER_ERROR)
        users.getByUserId(USER_ID_1) shouldBe null
        sessions.get(SESSION_ID) shouldBe null
        verify(exactly = 1) { current.close(CloseStatus.SERVER_ERROR) }
    }
}
