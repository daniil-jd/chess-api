package ru.chess.chessapi.service

import mu.KotlinLogging
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.chess.chessapi.exception.RoomDoesNotExistException
import ru.chess.chessapi.exception.UserNotInRoomException
import ru.chess.chessapi.service.sessions.RoomAcceptedMessagesStateService
import ru.chess.chessapi.utils.findUserBySide
import ru.chess.chessapi.utils.findAnotherUser
import ru.chess.chessapi.utils.findSide
import ru.chess.chessapi.web.websocket.message.finishedMessage
import ru.chess.chessapi.web.dto.request.RoomHistorySaveRequest
import ru.chess.chessapi.web.dto.response.RoomHistorySaveResponse
import ru.chess.chessapi.web.websocket.message.enums.GameType
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.SideType

@Service
class RoomHistorySaveService(
    private val roomService: RoomService,
    private val timeService: TimeService,
    private val wsSender: WsSender,
    private val userService: UserService,
    private val gameHistoryService: GameHistoryService,
    private val roomAcceptedMessagesStateService: RoomAcceptedMessagesStateService
) {

    private val log = KotlinLogging.logger {}

    @Transactional
    fun saveHistory(request: RoomHistorySaveRequest): RoomHistorySaveResponse {
        log.info { "request for save history: $request" }
        with(request) {
            val winnerSideFixed = if (!winnerSide.isNullOrBlank()) SideType.valueOf(winnerSide) else null
            log.info {
                "save history, roomId: ${request.room}, detected winnerSide: $winnerSideFixed, " +
                    "winnerSide from request: $winnerSide"
            }

            return if (room != null) {
                // room is not null -> room & user SHOULD exist already
                val roomEntity = roomService.findRoomByIdForUpdate(room) ?: throw RoomDoesNotExistException(room)
                val response = RoomHistorySaveResponse(backendUserId = backendUserId!!, roomId = room)
                val online = roomEntity.gameType == GameType.ONLINE
                if (online && roomEntity.findSide(backendUserId) != userSide)
                    throw UserNotInRoomException(backendUserId, room)
                if (online && (roomEntity.roomStatus == RoomStatus.EXPIRED || roomEntity.winType == FinishType.TIMEOUT))
                    return response

                val finishedByThisRequest = online && roomEntity.roomStatus == RoomStatus.ACTIVE
                if (finishedByThisRequest) {
                    val now = timeService.getNowInstant()
                    if (finishType == FinishType.TIMEOUT || roomEntity.deadlineAt?.let { it <= now } == true)
                        return response
                    require(finishType == FinishType.DRAW || winnerSideFixed != null) { "A decisive result requires a winner" }
                    roomEntity.roomStatus = RoomStatus.FINISHED
                    roomEntity.updatedAt = now
                }
                val userEntity = roomEntity.findUserBySide(userSide)
                roomEntity.history = history
                // if ws socket is broken - need to save winner
                if (roomEntity.winType == null || (roomEntity.winnerSide == null && roomEntity.winType != FinishType.DRAW)) {
                    log.info {
                        "save history, set winType ($finishType) & winnerSide ($winnerSideFixed) for roomId: $room"
                    }
                    roomEntity.winType = finishType
                    roomEntity.winnerSide = winnerSideFixed
                }
                roomService.save(roomEntity)
                gameHistoryService.saveGameHistoryByRoom(userEntity, roomEntity, opponentType)

                roomAcceptedMessagesStateService.clearAfterCommit(roomEntity.id!!)
                if (finishedByThisRequest) {
                    val opponent = roomEntity.findAnotherUser(userEntity)
                    wsSender.sendAfterCommit(opponent.id!!, requireNotNull(roomEntity.finishedMessage()))
                }

                response
            } else {
                // room is null -> room doesn't exist, this is user vs bot
                saveHistoryForUserAndBot(this, winnerSideFixed)
            }
        }
    }

    private fun saveHistoryForUserAndBot(
        request: RoomHistorySaveRequest,
        winnerSideFixed: SideType?
    ): RoomHistorySaveResponse {
        with(request) {
            val user = userService.searchOrCreateUserBySignatureAndId(
                signature = signature, backendUserId = backendUserId, username = username
            )
            return if (userSide == SideType.WHITE) {
                val blackBot = userService.findBotByColor(isWhite = false)

                val savedRoom = roomService.createRoomWithHistory(
                    user1 = user,
                    user1SideType = SideType.WHITE,
                    user1Name = username,
                    user2 = blackBot,
                    user2SideType = SideType.BLACK,
                    user2Name = opponentName,
                    gameType = opponentType,
                    history = history,
                    winnerSide = winnerSideFixed,
                    winType = finishType
                )
                gameHistoryService.saveGameHistoryByRoom(user, savedRoom, opponentType)
                RoomHistorySaveResponse(backendUserId = user.id!!, roomId = savedRoom.id!!)
            } else {
                val whiteBot = userService.findBotByColor(isWhite = true)

                val savedRoom = roomService.createRoomWithHistory(
                    user1 = whiteBot,
                    user1SideType = SideType.WHITE,
                    user1Name = opponentName,
                    user2 = user,
                    user2SideType = SideType.BLACK,
                    user2Name = username,
                    gameType = opponentType,
                    history = history,
                    winnerSide = winnerSideFixed,
                    winType = finishType
                )
                gameHistoryService.saveGameHistoryByRoom(user, savedRoom, opponentType)
                RoomHistorySaveResponse(backendUserId = user.id!!, roomId = savedRoom.id!!)
            }
        }
    }

}
