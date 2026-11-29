package ru.chess.chessapi.service.messagetype

import org.springframework.stereotype.Service
import org.springframework.web.socket.WebSocketSession
import ru.chess.chessapi.service.RoomService
import ru.chess.chessapi.service.TimeService
import ru.chess.chessapi.service.WsSender
import ru.chess.chessapi.service.sessions.UserSessionStateService
import ru.chess.chessapi.utils.findSide
import ru.chess.chessapi.utils.preparePongMessage
import ru.chess.chessapi.web.websocket.message.Ping
import ru.chess.chessapi.web.websocket.message.enums.GameType
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.finishedMessage

@Service
class PingPongProcessor(
    private val roomService: RoomService,
    private val timeService: TimeService,
    private val userSessionStateService: UserSessionStateService,
    private val wsSender: WsSender
) : MessageProcessor<Ping> {
    override fun process(message: Ping, session: WebSocketSession) {
        val userId = message.backendUserId
        if (userSessionStateService.getByUserId(userId)?.id != session.id) return
        val room = roomService.findRoomById(message.roomId)?.takeIf {
            it.gameType == GameType.ONLINE && it.findSide(userId) != null
        }
        val active = room?.takeIf {
            it.roomStatus == RoomStatus.ACTIVE && it.deadlineAt?.isAfter(timeService.getNowInstant()) == true
        }
        val pong = preparePongMessage(
            room = active,
            userId = userId,
            isUser1Online = active != null && userSessionStateService.getByUserId(active.user1.id) != null,
            isUser2Online = active != null && userSessionStateService.getByUserId(active.user2.id) != null,
        )
        wsSender.sendMessage(userId, pong, session)
        room?.finishedMessage()?.let { wsSender.sendMessage(userId, it, session) }
    }
}
