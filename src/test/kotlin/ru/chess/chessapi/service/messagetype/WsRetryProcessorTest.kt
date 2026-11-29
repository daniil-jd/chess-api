package ru.chess.chessapi.service.messagetype

import io.mockk.Called
import io.mockk.every
import io.mockk.impl.annotations.InjectMockKs
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.web.socket.WebSocketSession
import ru.chess.chessapi.TestData.Models.Entity.roomEntity
import ru.chess.chessapi.TestData.Models.Message.moveAcceptedMessage
import ru.chess.chessapi.TestData.Models.Message.requestForWsRetryMessage
import ru.chess.chessapi.TestData.Rooms.ROOM_ID
import ru.chess.chessapi.TestData.Sessions.SESSION_ID
import ru.chess.chessapi.TestData.Users.USER_ID_1
import ru.chess.chessapi.TestData.Users.USER_ID_2
import ru.chess.chessapi.TestData.Users.USER_ID_3
import ru.chess.chessapi.service.DistributorService
import ru.chess.chessapi.service.RoomService
import ru.chess.chessapi.service.WsSender
import ru.chess.chessapi.service.sessions.RoomAcceptedMessagesStateService
import ru.chess.chessapi.service.sessions.SessionsAggregatorService
import ru.chess.chessapi.service.sessions.UserSessionStateService
import ru.chess.chessapi.web.websocket.message.MatchFinishedMessageDto
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.MessageType
import ru.chess.chessapi.web.websocket.message.enums.RoomStatus
import ru.chess.chessapi.web.websocket.message.enums.SideType

@ExtendWith(MockKExtension::class)
class WsRetryProcessorTest {
    @InjectMockKs private lateinit var processor: WsRetryProcessor
    @MockK private lateinit var distributorService: DistributorService
    @MockK private lateinit var roomService: RoomService
    @MockK(relaxUnitFun = true) private lateinit var wsSender: WsSender
    @MockK private lateinit var userSessionStateService: UserSessionStateService
    @MockK private lateinit var roomAcceptedMessagesStateService: RoomAcceptedMessagesStateService
    @MockK(relaxUnitFun = true) private lateinit var sessionsAggregatorService: SessionsAggregatorService
    @MockK private lateinit var session: WebSocketSession

    @BeforeEach
    fun givenSession() {
        every { session.id } returns SESSION_ID
        every { userSessionStateService.getUserIdBySession(SESSION_ID) } returns null
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `restores active room and accepted moves for both retry formats`(withRoomId: Boolean) {
        val room = roomEntity(id = ROOM_ID)
        val moves = listOf(moveAcceptedMessage())
        val request = requestForWsRetryMessage().copy(roomId = ROOM_ID.takeIf { withRoomId })
        if (withRoomId) every { roomService.findRoomByIdForUpdate(ROOM_ID) } returns room
        else every { distributorService.findActiveRoomByUserId(USER_ID_1) } returns room
        every { roomAcceptedMessagesStateService.getMessagesByRoomId(ROOM_ID) } returns moves

        processor.process(request, session)

        verifyOrder {
            sessionsAggregatorService.replaceForRetry(USER_ID_1, session)
            wsSender.saveSessionAndSendNewSessionMessage(USER_ID_1, moves, room.createdAt, ROOM_ID, session)
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `replays expired result and finished draw without replacing current socket`(draw: Boolean) {
        val winner = SideType.BLACK.takeUnless { draw }
        val finish = if (draw) FinishType.DRAW else FinishType.TIMEOUT
        val room = roomEntity(id = ROOM_ID, roomStatus = if (draw) RoomStatus.FINISHED else RoomStatus.EXPIRED,
            winType = finish, winnerSide = winner)
        every { roomService.findRoomByIdForUpdate(ROOM_ID) } returns room

        processor.process(requestForWsRetryMessage().copy(roomId = ROOM_ID), session)

        val type = if (draw) MessageType.MATCH_FINISHED else MessageType.MATCH_FINISHED_WS
        val expected = MatchFinishedMessageDto(type, ROOM_ID, winner, finish)
        verify(exactly = 1) { wsSender.sendMessage(USER_ID_1, expected, session) }
        verify { listOf(distributorService, roomAcceptedMessagesStateService, sessionsAggregatorService) wasNot Called }
    }

    @Test
    fun `ignores room for another user and does not evict or fall back`() {
        every { roomService.findRoomByIdForUpdate(ROOM_ID) } returns roomEntity(id = ROOM_ID)
        processor.process(requestForWsRetryMessage().copy(roomId = ROOM_ID, backendUserId = USER_ID_3), session)
        verify { listOf(distributorService, sessionsAggregatorService, wsSender) wasNot Called }
    }

    @Test
    fun `a bound socket cannot resume another player`() {
        every { userSessionStateService.getUserIdBySession(SESSION_ID) } returns USER_ID_2
        processor.process(requestForWsRetryMessage().copy(roomId = ROOM_ID), session)
        verify { listOf(roomService, distributorService, sessionsAggregatorService, wsSender) wasNot Called }
    }

    @Test
    fun `missing legacy active room does not evict session`() {
        every { distributorService.findActiveRoomByUserId(USER_ID_1) } returns null
        processor.process(requestForWsRetryMessage(), session)
        verify { listOf(sessionsAggregatorService, wsSender) wasNot Called }
    }
}
