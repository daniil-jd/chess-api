package ru.chess.chessapi.web.websocket.message

import ru.chess.chessapi.entity.RoomEntity
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.MessageType
import ru.chess.chessapi.web.websocket.message.enums.SideType
import java.util.UUID

data class MatchFinishedMessageDto(
    override val messageType: MessageType,
    val room: UUID,
    val winnerSide: SideType?,
    val finishType: FinishType
): MessageDto

fun RoomEntity.finishedMessage(): MatchFinishedMessageDto? {
    if (roomStatus == RoomStatus.ACTIVE) return null
    val finish = winType ?: return null
    val type = if (finish == FinishType.TIMEOUT) MessageType.MATCH_FINISHED_WS else MessageType.MATCH_FINISHED
    return MatchFinishedMessageDto(type, id!!, winnerSide, finish)
}
