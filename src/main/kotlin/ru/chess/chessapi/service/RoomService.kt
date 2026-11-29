package ru.chess.chessapi.service

import mu.KotlinLogging
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.chess.chessapi.entity.RoomEntity
import ru.chess.chessapi.entity.UserEntity
import ru.chess.chessapi.exception.ActiveRoomAlreadyExistException
import ru.chess.chessapi.repository.RoomRepository
import ru.chess.chessapi.utils.PgnHistory
import ru.chess.chessapi.utils.winnerSideForExpiredRoom
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.GameType
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.enums.SideType
import java.util.*

@Service
class RoomService(
    private val roomRepository: RoomRepository,
    private val timeService: TimeService,
    private val gameHistoryService: GameHistoryService
) {

    private val logger = KotlinLogging.logger {}

    @Transactional
    fun createRoomForOnlineMatch(
        user1: UserEntity,
        user1SideType: SideType,
        user1Name: String,
        user2: UserEntity,
        user2SideType: SideType,
        user2Name: String
    ): RoomEntity {
        val rooms = roomRepository.findAllByUser1AndUser2ForUpdate(user1.id!!, user2.id!!)
        if (rooms.isNotEmpty()) {
            throw ActiveRoomAlreadyExistException(user1.id!!, user2.id!!, rooms[0].id!!)
        }
        val createdAt = timeService.getNowInstant()

        return roomRepository.saveAndFlush(
            RoomEntity(
                user1 = user1,
                user1Side = user1SideType,
                user1Name = user1Name,
                user2 = user2,
                user2Side = user2SideType,
                user2Name = user2Name,
                gameType = GameType.ONLINE,
                history = null,
                winnerSide = null,
                winType = null,
                roomStatus = RoomStatus.ACTIVE,
                lastMoveSide = null,
                deadlineAt = timeService.getRoomDeadLineInstant(),
                createdAt = createdAt,
                updatedAt = createdAt
            )
        )
    }

    @Transactional
    fun createRoomWithHistory(
        user1: UserEntity,
        user1SideType: SideType,
        user1Name: String,
        user2: UserEntity,
        user2SideType: SideType,
        user2Name: String,
        gameType: GameType,
        history: String,
        winnerSide: SideType?,
        winType: FinishType
    ): RoomEntity {
        val rooms = roomRepository.findAllByUser1AndUser2ForUpdate(user1.id!!, user2.id!!)
        if (rooms.isNotEmpty()) {
            throw ActiveRoomAlreadyExistException(user1.id!!, user2.id!!, rooms[0].id!!)
        }
        val createdAt = timeService.getNowInstant()

        return roomRepository.save(
            RoomEntity(
                user1 = user1,
                user1Side = user1SideType,
                user1Name = user1Name,
                user2 = user2,
                user2Side = user2SideType,
                user2Name = user2Name,
                gameType = gameType,
                history = history,
                winnerSide = winnerSide,
                winType = winType,
                roomStatus = RoomStatus.FINISHED,
                lastMoveSide = winnerSide,
                deadlineAt = timeService.getRoomDeadLineInstant(),
                createdAt = createdAt,
                updatedAt = createdAt
            )
        )
    }

    fun expiredRoomIds(): List<UUID> = roomRepository.findExpiredRoomIds(timeService.getNowInstant())

    @Transactional
    fun expireIfDue(roomId: UUID): RoomEntity? {
        val room = findRoomByIdForUpdate(roomId) ?: return null
        val now = timeService.getNowInstant()
        val deadline = room.deadlineAt ?: return null
        if (room.roomStatus != RoomStatus.ACTIVE || deadline > now) return null

        room.winnerSide = room.winnerSideForExpiredRoom()
        room.winType = FinishType.TIMEOUT
        room.roomStatus = RoomStatus.EXPIRED
        room.updatedAt = now
        recordResultHistory(room, room.winnerSide, FinishType.TIMEOUT)
        gameHistoryService.saveGameHistoryByRoom(room.user1, room, room.gameType)
        return roomRepository.save(room)
    }

    fun recordResultHistory(room: RoomEntity, winner: SideType?, finishType: FinishType) {
        try {
            room.history = PgnHistory.finish(room.history, winner, finishType)
        } catch (_: IllegalArgumentException) {
            logger.warn { "Could not convert stored history for room ${room.id}; preserving the original moves" }
        }
    }

    fun findRoomByIdForUpdate(roomId: UUID): RoomEntity? {
        return roomRepository.findByIdForUpdate(roomId)
    }

    fun findRoomById(roomId: UUID): RoomEntity? {
        return roomRepository.findByIdOrNull(roomId)
    }

    fun findActiveRoomByUserForUpdate(userId: UUID): RoomEntity? {
        return roomRepository.findActiveByUserForUpdate(userId, timeService.getNowInstant())
    }

    fun findActiveRoomForUpdate(userId: UUID): RoomEntity? {
        return roomRepository.findActiveForUpdate(userId, timeService.getNowInstant())
    }

    @Transactional
    fun save(room: RoomEntity): RoomEntity {
        return roomRepository.save(room)
    }
}
