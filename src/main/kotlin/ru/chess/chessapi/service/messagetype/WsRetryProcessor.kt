package ru.chess.chessapi.service.messagetype

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.socket.WebSocketSession
import ru.chess.chessapi.service.DistributorService
import ru.chess.chessapi.service.RoomService
import ru.chess.chessapi.service.WsSender
import ru.chess.chessapi.service.sessions.RoomAcceptedMessagesStateService
import ru.chess.chessapi.service.sessions.SessionsAggregatorService
import ru.chess.chessapi.service.sessions.UserSessionStateService
import ru.chess.chessapi.utils.findSide
import ru.chess.chessapi.web.websocket.message.RequestForWsRetryDto
import ru.chess.chessapi.web.websocket.message.enums.GameType
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.finishedMessage

@Service
class WsRetryProcessor(
    private val distributorService: DistributorService,
    private val roomService: RoomService,
    private val wsSender: WsSender,
    private val userSessionStateService: UserSessionStateService,
    private val roomAcceptedMessagesStateService: RoomAcceptedMessagesStateService,
    private val sessionsAggregatorService: SessionsAggregatorService
) : MessageProcessor<RequestForWsRetryDto> {

    @Transactional
    override fun process(message: RequestForWsRetryDto, session: WebSocketSession) {
        val userId = message.backendUserId ?: return
        val connectedUser = userSessionStateService.getUserIdBySession(session.id)
        if (connectedUser != null && connectedUser != userId) return

        val room = if (message.roomId != null) {
            roomService.findRoomByIdForUpdate(message.roomId)
        } else {
            // Older clients only identify the player when resuming an active match.
            distributorService.findActiveRoomByUserId(userId)
        } ?: return
        if (room.gameType != GameType.ONLINE || room.findSide(userId) == null) return

        if (room.roomStatus != RoomStatus.ACTIVE) {
            // A retry for an old game must not displace the player's current game socket.
            room.finishedMessage()?.let { wsSender.sendMessage(userId, it, session) }
            return
        }

        // Hold the room lock through registration so the deadline scheduler sees this socket.
        sessionsAggregatorService.replaceForRetry(userId, session)
        wsSender.saveSessionAndSendNewSessionMessage(
            userId, roomAcceptedMessagesStateService.getMessagesByRoomId(room.id!!),
            room.createdAt, room.id, session
        )
    }
}
