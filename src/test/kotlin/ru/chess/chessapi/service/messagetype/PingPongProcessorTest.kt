package ru.chess.chessapi.service.messagetype

import io.mockk.confirmVerified
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.web.socket.WebSocketSession
import ru.chess.chessapi.TestData.Models.Entity.roomEntity
import ru.chess.chessapi.TestData.Models.Entity.userEntity
import ru.chess.chessapi.TestData.Users.USER_ID_3
import ru.chess.chessapi.TestData.Rooms.ROOM_ID
import ru.chess.chessapi.TestData.Users.USER_ID_1
import ru.chess.chessapi.TestData.Users.USER_ID_2
import ru.chess.chessapi.service.RoomService
import ru.chess.chessapi.service.TimeService
import ru.chess.chessapi.TestData.Rooms.CURRENT_INSTANT
import ru.chess.chessapi.service.WsSender
import ru.chess.chessapi.service.sessions.UserSessionStateService
import ru.chess.chessapi.web.websocket.message.MatchFinishedMessageDto
import ru.chess.chessapi.web.websocket.message.Ping
import ru.chess.chessapi.web.websocket.message.Pong
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.MessageType
import ru.chess.chessapi.web.websocket.message.enums.PingPongStatus
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.enums.SideType

class PingPongProcessorTest {
    private val rooms = mockk<RoomService>()
    private val clock = mockk<TimeService> { every { getNowInstant() } returns CURRENT_INSTANT }
    private val sessions = UserSessionStateService()
    private val sender = mockk<WsSender>(relaxUnitFun = true)
    private val processor = PingPongProcessor(rooms, clock, sessions, sender)
    private val session = mockk<WebSocketSession> { every { id } returns "current" }
    private val ping = Ping(MessageType.PING, USER_ID_1, ROOM_ID)

    @ParameterizedTest
    @CsvSource("WHITE, true, ONLINE, ONLINE", "WHITE, false, ONLINE, OFFLINE",
        "BLACK, true, ONLINE, ONLINE", "BLACK, false, OFFLINE, ONLINE")
    fun `returns statuses based on live connections`(side: SideType, opponentConnected: Boolean,
                                                   white: PingPongStatus, black: PingPongStatus) {
        val room = roomEntity(id = ROOM_ID, user1Side = side,
            user2Side = if (side == SideType.WHITE) SideType.BLACK else SideType.WHITE)
        sessions.add(USER_ID_1, session)
        if (opponentConnected) sessions.add(USER_ID_2, mockk { every { id } returns "opponent" })
        every { rooms.findRoomById(ROOM_ID) } returns room

        processor.process(ping, session)

        verify(exactly = 1) { sender.sendMessage(USER_ID_1, Pong(MessageType.PONG, USER_ID_1, ROOM_ID, white, black), session) }
    }

    @Test
    fun `elapsed deadline before scheduler still replies to heartbeat`() {
        sessions.add(USER_ID_1, session)
        every { rooms.findRoomById(ROOM_ID) } returns roomEntity(id = ROOM_ID, deadlineAt = CURRENT_INSTANT)

        processor.process(ping, session)

        verify(exactly = 1) { sender.sendMessage(USER_ID_1, Pong(MessageType.PONG, USER_ID_1, null, null, null), session) }
    }

    @Test
    fun `heartbeat recovers missed timeout only for the room participant`() {
        sessions.add(USER_ID_1, session)
        every { rooms.findRoomById(ROOM_ID) } returns roomEntity(id = ROOM_ID, roomStatus = RoomStatus.EXPIRED,
            winnerSide = SideType.BLACK, winType = FinishType.TIMEOUT)

        processor.process(ping, session)

        verifyOrder {
            sender.sendMessage(USER_ID_1, Pong(MessageType.PONG, USER_ID_1, null, null, null), session)
            sender.sendMessage(USER_ID_1, MatchFinishedMessageDto(MessageType.MATCH_FINISHED_WS, ROOM_ID,
                SideType.BLACK, FinishType.TIMEOUT), session)
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `unknown or unrelated room returns empty pong without revealing a result`(known: Boolean) {
        sessions.add(USER_ID_1, session)
        val outsiderRoom = roomEntity(id = ROOM_ID, user1 = userEntity(id = USER_ID_3), roomStatus = RoomStatus.EXPIRED,
            winnerSide = SideType.BLACK, winType = FinishType.TIMEOUT)
        every { rooms.findRoomById(ROOM_ID) } returns outsiderRoom.takeIf { known }

        processor.process(ping, session)

        verify(exactly = 1) { sender.sendMessage(USER_ID_1, Pong(MessageType.PONG, USER_ID_1, null, null, null), session) }
        confirmVerified(sender)
    }

    @Test
    fun `ignores ping with a different registered user`() {
        sessions.add(USER_ID_2, session)
        processor.process(ping, session)
        verify { listOf(sender, rooms) wasNot Called }
    }
}
