package ru.chess.chessapi.service.scheduler

import io.mockk.Called
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.impl.annotations.InjectMockKs
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.mockkStatic
import io.mockk.verify
import net.javacrumbs.shedlock.core.LockAssert
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import ru.chess.chessapi.TestData.Models.Entity.roomEntity
import ru.chess.chessapi.TestData.Models.Message.matchFinishedMessage
import ru.chess.chessapi.TestData.Rooms.ROOM_ID
import ru.chess.chessapi.TestData.Rooms.ROOM_ID_2
import ru.chess.chessapi.TestData.Users.USER_ID_1
import ru.chess.chessapi.TestData.Users.USER_ID_2
import ru.chess.chessapi.service.RoomService
import ru.chess.chessapi.service.WsSender
import ru.chess.chessapi.service.sessions.RoomAcceptedMessagesStateService
import ru.chess.chessapi.web.websocket.message.enums.MessageType
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.enums.SideType

@ExtendWith(MockKExtension::class)
class RoomDeadlineSchedulerTest {
    @InjectMockKs
    private lateinit var scheduler: RoomDeadlineScheduler
    @MockK
    private lateinit var roomService: RoomService
    @MockK(relaxUnitFun = true)
    private lateinit var wsSender: WsSender
    @MockK(relaxUnitFun = true)
    private lateinit var roomAcceptedMessagesStateService: RoomAcceptedMessagesStateService

    @Test
    fun `start - one failed room does not block committed timeouts for other players`() {
        val room = roomEntity(id = ROOM_ID, winnerSide = SideType.BLACK,
            winType = FinishType.TIMEOUT, roomStatus = RoomStatus.EXPIRED)
        val expected = matchFinishedMessage(winnerSide = SideType.BLACK, finishType = FinishType.TIMEOUT)
            .copy(messageType = MessageType.MATCH_FINISHED_WS)
        every { roomService.expiredRoomIds() } returns listOf(ROOM_ID_2, ROOM_ID)
        every { roomService.expireIfDue(ROOM_ID_2) } throws IllegalStateException("DB write failed")
        every { roomService.expireIfDue(ROOM_ID) } returns room
        every { wsSender.sendMessageIfSessionExist(USER_ID_1, expected) } throws IllegalStateException("Closed")

        startWithLock()

        verify(exactly = 1) { wsSender.sendMessageIfSessionExist(USER_ID_1, expected) }
        verify(exactly = 1) { wsSender.sendMessageIfSessionExist(USER_ID_2, expected) }
        verify(exactly = 1) { roomAcceptedMessagesStateService.clearByRoomId(ROOM_ID) }
        confirmVerified(wsSender, roomAcceptedMessagesStateService)
    }

    @Test
    fun `start - no expired rooms means no notifications or cleanup`() {
        every { roomService.expiredRoomIds() } returns listOf(ROOM_ID)
        every { roomService.expireIfDue(ROOM_ID) } returns null

        startWithLock()

        verify { listOf(wsSender, roomAcceptedMessagesStateService) wasNot Called }
    }

    private fun startWithLock() = mockkStatic(LockAssert::class) {
        every { LockAssert.assertLocked() } returns Unit
        scheduler.start()
        verify(exactly = 1) { LockAssert.assertLocked() }
    }
}
