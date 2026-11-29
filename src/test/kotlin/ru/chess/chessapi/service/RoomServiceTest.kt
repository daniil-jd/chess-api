package ru.chess.chessapi.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.*
import io.mockk.impl.annotations.InjectMockKs
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.*
import ru.chess.chessapi.TestData.Models.Entity.roomEntity
import ru.chess.chessapi.TestData.Rooms.ROOM_ID
import ru.chess.chessapi.TestData.Rooms.ROOM_ID_2
import ru.chess.chessapi.TestData.Rooms.CURRENT_INSTANT
import ru.chess.chessapi.TestData.Rooms.DEADLINE_AT
import ru.chess.chessapi.TestData.Rooms.HISTORY
import ru.chess.chessapi.TestData.Users.USER_ID_1
import ru.chess.chessapi.TestData.Users.USER_ID_2
import ru.chess.chessapi.TestData.Users.USERNAME_1
import ru.chess.chessapi.TestData.Users.USERNAME_2
import ru.chess.chessapi.exception.ActiveRoomAlreadyExistException
import ru.chess.chessapi.entity.RoomEntity
import ru.chess.chessapi.repository.RoomRepository
import ru.chess.chessapi.web.websocket.message.enums.*
import java.util.Optional

@ExtendWith(MockKExtension::class)
class RoomServiceTest {
    @InjectMockKs
    private lateinit var service: RoomService
    @MockK(relaxUnitFun = true)
    private lateinit var roomRepository: RoomRepository
    @MockK(relaxUnitFun = true)
    private lateinit var gameHistoryService: GameHistoryService
    @MockK(relaxUnitFun = true)
    private lateinit var timeService: TimeService

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `expireIfDue records a win a replay and both histories in the same transaction`(noMoves: Boolean) {
        val room = roomEntity(id = ROOM_ID, lastMoveSide = if (noMoves) null else SideType.WHITE,
            history = if (noMoves) null else "e4", deadlineAt = CURRENT_INSTANT)
        every { timeService.getNowInstant() } returns CURRENT_INSTANT
        every { roomRepository.findByIdForUpdate(ROOM_ID) } returns room
        every { roomRepository.save(room) } returns room
        every { gameHistoryService.saveGameHistoryByRoom(room.user1, room, GameType.ONLINE) } returns emptyList()

        service.expireIfDue(ROOM_ID) shouldBe room

        room.winnerSide shouldBe if (noMoves) SideType.BLACK else SideType.WHITE
        room.history shouldBe if (noMoves) "0-1" else "1.e4  1-0"
        room.winType shouldBe FinishType.TIMEOUT
        room.roomStatus shouldBe RoomStatus.EXPIRED
        room.updatedAt shouldBe CURRENT_INSTANT
        verify(exactly = 1) { gameHistoryService.saveGameHistoryByRoom(room.user1, room, GameType.ONLINE) }
    }

    @Test
    fun `unreadable old history is retained without blocking the timeout and player histories`() {
        val room = roomEntity(id = ROOM_ID, history = "unreadable", deadlineAt = CURRENT_INSTANT)
        every { timeService.getNowInstant() } returns CURRENT_INSTANT
        every { roomRepository.findByIdForUpdate(ROOM_ID) } returns room
        every { roomRepository.save(room) } returns room
        every { gameHistoryService.saveGameHistoryByRoom(any(), room, GameType.ONLINE) } returns emptyList()

        service.expireIfDue(ROOM_ID) shouldBe room

        room.history shouldBe "unreadable"
        room.winType shouldBe FinishType.TIMEOUT
        verify { gameHistoryService.saveGameHistoryByRoom(room.user1, room, GameType.ONLINE) }
    }

    @Test
    fun `expireIfDue rechecks candidate deadline under lock`() {
        every { timeService.getNowInstant() } returns CURRENT_INSTANT
        every { roomRepository.findExpiredRoomIds(CURRENT_INSTANT) } returns listOf(ROOM_ID)
        every { roomRepository.findByIdForUpdate(ROOM_ID) } returns roomEntity(id = ROOM_ID, deadlineAt = DEADLINE_AT)

        service.expiredRoomIds() shouldBe listOf(ROOM_ID)
        service.expireIfDue(ROOM_ID) shouldBe null

        verify { gameHistoryService wasNot Called }
    }

    @Test
    fun `createRoomForOnlineMatch - saves active room with requested players and times`() {
        val source = roomEntity()
        val expected = source.copy(createdAt = CURRENT_INSTANT, updatedAt = CURRENT_INSTANT, deadlineAt = DEADLINE_AT)
        val saved = expected.copy(id = ROOM_ID)
        every { roomRepository.findAllByUser1AndUser2ForUpdate(USER_ID_1, USER_ID_2) } returns emptyList()
        every { timeService.getNowInstant() } returns CURRENT_INSTANT
        every { timeService.getRoomDeadLineInstant() } returns DEADLINE_AT
        every { roomRepository.saveAndFlush(expected) } returns saved

        service.createRoomForOnlineMatch(source.user1, source.user1Side, source.user1Name, source.user2, source.user2Side, source.user2Name) shouldBe saved

        verify(exactly = 1) { roomRepository.saveAndFlush(expected) }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `creation - rejects existing active room before saving`(withHistory: Boolean) {
        val room = roomEntity(id = ROOM_ID)
        every { roomRepository.findAllByUser1AndUser2ForUpdate(USER_ID_1, USER_ID_2) } returns listOf(room)

        shouldThrow<ActiveRoomAlreadyExistException> {
            if (withHistory) service.createRoomWithHistory(
                room.user1, SideType.WHITE, USERNAME_1, room.user2, SideType.BLACK, USERNAME_2,
                GameType.BOT, HISTORY, SideType.WHITE, FinishType.CHECKMATE
            ) else service.createRoomForOnlineMatch(room.user1, SideType.WHITE, USERNAME_1, room.user2, SideType.BLACK, USERNAME_2)
        }

        verify(exactly = 0) { roomRepository.save(any()) }
        verify(exactly = 0) { roomRepository.saveAndFlush(any()) }
        verify { timeService wasNot Called }
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(SideType::class, names = ["WHITE", "BLACK"])
    fun `createRoomWithHistory - persists finished room including optional winner`(winner: SideType?) {
        val source = roomEntity()
        val expected = roomEntity(
            gameType = GameType.BOT, roomStatus = RoomStatus.FINISHED, createdAt = CURRENT_INSTANT,
            updatedAt = CURRENT_INSTANT, history = HISTORY, winnerSide = winner,
            winType = FinishType.DRAW, lastMoveSide = winner
        )
        every { roomRepository.findAllByUser1AndUser2ForUpdate(USER_ID_1, USER_ID_2) } returns emptyList()
        every { timeService.getNowInstant() } returns CURRENT_INSTANT
        every { timeService.getRoomDeadLineInstant() } returns DEADLINE_AT
        every { roomRepository.save(expected) } returns expected.copy(id = ROOM_ID)

        service.createRoomWithHistory(
            source.user1, SideType.WHITE, USERNAME_1, source.user2, SideType.BLACK, USERNAME_2,
            GameType.BOT, HISTORY, winner, FinishType.DRAW
        ) shouldBe expected.copy(id = ROOM_ID)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `lookups - returns matching room or null using current time`(found: Boolean) {
        val room = if (found) roomEntity(id = ROOM_ID) else null
        every { timeService.getNowInstant() } returns CURRENT_INSTANT
        every { roomRepository.findById(ROOM_ID) } returns Optional.ofNullable(room)
        every { roomRepository.findActiveByUserForUpdate(USER_ID_1, CURRENT_INSTANT) } returns room
        every { roomRepository.findActiveForUpdate(ROOM_ID, CURRENT_INSTANT) } returns room

        service.findRoomById(ROOM_ID) shouldBe room
        service.findActiveRoomByUserForUpdate(USER_ID_1) shouldBe room
        service.findActiveRoomForUpdate(ROOM_ID) shouldBe room
    }

    @Test
    fun `save - returns persisted room`() {
        val room = roomEntity()
        val saved = room.copy(id = ROOM_ID)
        every { roomRepository.save(room) } returns saved

        service.save(room) shouldBe saved
    }
}
