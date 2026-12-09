package ru.chess.chessapi.service

import mu.KotlinLogging
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.chess.chessapi.entity.GameHistory
import ru.chess.chessapi.entity.GameHistoryId
import ru.chess.chessapi.entity.RoomEntity
import ru.chess.chessapi.entity.UserEntity
import ru.chess.chessapi.exception.ChangeFavouriteMatchException
import ru.chess.chessapi.exception.RoomDoesNotExistException
import ru.chess.chessapi.exception.MatchIsNotOverException
import ru.chess.chessapi.exception.UserNotInRoomException
import ru.chess.chessapi.model.GameStatsProjection
import ru.chess.chessapi.repository.RoomRepository
import ru.chess.chessapi.repository.UserRepository
import ru.chess.chessapi.repository.GameHistoryRepository
import ru.chess.chessapi.utils.findAnotherUser
import ru.chess.chessapi.utils.isUserWinner
import ru.chess.chessapi.web.dto.request.FavouriteRequest
import ru.chess.chessapi.web.dto.response.FavouriteRoomResponse
import ru.chess.chessapi.web.websocket.message.enums.GameType
import ru.chess.chessapi.web.websocket.message.enums.UserGameStatus
import kotlin.jvm.optionals.getOrNull

@Service
class GameHistoryService(
    private val gameHistoryRepository: GameHistoryRepository,
    private val roomRepository: RoomRepository,
    private val userRepository: UserRepository
) {

    private val log = KotlinLogging.logger {}

    @Transactional
    fun saveGameHistoryByRoom(user: UserEntity, room: RoomEntity, gameType: GameType): List<GameHistory> {
        // Serialize match numbers across simultaneous games sharing either player.
        // NO KEY UPDATE also permits the foreign-key checks on newly created rooms.
        userRepository.lockHistoryPlayers(listOf(room.user1.id!!, room.user2.id!!))
        return listOf(user, room.findAnotherUser(user)).map { player ->
            val id = prepareGameHistoryId(player, room)
            gameHistoryRepository.findById(id).getOrNull() ?: run {
                val status = isUserWinner(player, room)
                val points = if (player.isBot) 0 else calculatePoints(status, gameType)
                val entry = prepareGameHistory(player, room, status, points)
                if (points != 0) userRepository.addMatchPoints(player.id!!, points)
                gameHistoryRepository.save(entry)
            }
        }
    }

    @Transactional
    fun markOrUnmarkFavourite(request: FavouriteRequest): FavouriteRoomResponse {
        with(request) {
            val roomEntity = roomRepository.findByIdForUpdate(room) ?: throw RoomDoesNotExistException(room)

            val userEntity = when (backendUserId) {
                roomEntity.user1.id!! -> {
                    roomEntity.user1
                }
                roomEntity.user2.id!! -> {
                    roomEntity.user2
                }
                else -> {
                    throw UserNotInRoomException(userId = backendUserId, roomId = room)
                }
            }

            val gameHistory = findOrCreateIfNotExists(userEntity, roomEntity)
            return when {
                gameHistory.favourite -> {
                    gameHistory.favourite = false
                    gameHistoryRepository.save(gameHistory)
                    FavouriteRoomResponse(
                        status = FavouriteRoomResponse.Status.DELETED
                    )
                }
                !gameHistory.favourite -> {
                    gameHistory.favourite = true
                    gameHistoryRepository.save(gameHistory)
                    FavouriteRoomResponse(
                        status = FavouriteRoomResponse.Status.CREATED
                    )
                }
                else -> {
                    throw ChangeFavouriteMatchException(userId = userEntity.id!!, roomId = roomEntity.id!!)
                }
            }
        }
    }

    @Transactional
    fun findOrCreateIfNotExists(userEntity: UserEntity, roomEntity: RoomEntity): GameHistory {
        val gameHistory = gameHistoryRepository.findByUserAndRoom(userEntity, roomEntity)
        if (gameHistory != null) return gameHistory
        if (roomEntity.winType == null) throw MatchIsNotOverException(roomEntity.id!!)

        val gamesHistory = saveGameHistoryByRoom(userEntity, roomEntity, roomEntity.gameType).associateBy { it.user.id!! }
        return gamesHistory[userEntity.id!!]!!
    }

    fun findLast30ByUserAndGameType(user: UserEntity, gameType: GameType): List<GameHistory> {
        return gameHistoryRepository.findLatest30RoomsByUserAndGameType(user.id!!, gameType.toString())
    }

    fun getGameStatsNative(user: UserEntity, gameType: GameType): GameStatsProjection? {
        return gameHistoryRepository.getGameStatsNative(user.id!!, gameType.toString())
    }

    fun findAllByUserAndFavourite(user: UserEntity, favourite: Boolean): List<GameHistory> {
        return gameHistoryRepository.findAllByUserAndFavourite(user, favourite)
    }

    fun save(gameHistory: GameHistory) {
        gameHistoryRepository.save(gameHistory)
    }

    @Transactional
    fun saveAll(gameHistoryList: List<GameHistory>): List<GameHistory> {
        return gameHistoryRepository.saveAllAndFlush(gameHistoryList)
    }

    fun calculateNextMatchNumber(user: UserEntity): Int {
        val currentMax = gameHistoryRepository.maxMatchNumberForUser(user.id!!)
        return currentMax + 1
    }

    private fun calculatePoints(userGameStatus: UserGameStatus, gameType: GameType): Int {
        val pointsMultiplier = when (gameType) {
            GameType.ONLINE, GameType.PSEUDO -> 2
            GameType.BOT -> 1
            else -> 0
        }
        val points = when (userGameStatus) {
            UserGameStatus.LOSE -> 10
            UserGameStatus.DRAW -> 20
            UserGameStatus.WIN -> 25
        }
        return points * pointsMultiplier
    }

    private fun prepareGameHistory(
        user: UserEntity,
        room: RoomEntity,
        userGameStatus: UserGameStatus,
        points: Int
    ): GameHistory {
        val gameType = room.gameType
        val matchNumber = calculateNextMatchNumber(user)

        return GameHistory(
            id = prepareGameHistoryId(user, room),
            user = user,
            room = room,
            matchNumber = matchNumber,
            gameType = gameType,
            userGameStatus = userGameStatus,
            favourite = false,
            points = points,
            createdAt = room.createdAt
        ).also {
            log.info { "game history to save: $it" }
        }
    }

    private fun prepareGameHistoryId(user: UserEntity, room: RoomEntity) = GameHistoryId(
        userId = user.id!!,
        roomId = room.id!!
    )
}
