package ru.chess.chessapi.service.sessions

import org.springframework.stereotype.Service
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketSession
import java.util.UUID

@Service
class SessionsAggregatorService(
    private val userSessionStateService: UserSessionStateService,
    private val sessionStateService: SessionStateService
) {

    fun replaceForRetry(userId: UUID, session: WebSocketSession) {
        val old = userSessionStateService.replace(userId, session)
        if (old != null && old.id != session.id) sessionStateService.remove(old.id)
    }

    fun removeSessionFromMaps(session: WebSocketSession, closeStatus: CloseStatus) {
        val userId = userSessionStateService.getUserIdBySession(session.id)
        sessionStateService.remove(session.id)
        if (userId != null) {
            userSessionStateService.removeIfCurrent(userId, session)
            if (session.isOpen) session.close(closeStatus)
        }
    }

}