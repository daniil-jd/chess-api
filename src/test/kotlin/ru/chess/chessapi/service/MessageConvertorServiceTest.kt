package ru.chess.chessapi.service

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.impl.annotations.InjectMockKs
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.web.socket.TextMessage
import ru.chess.chessapi.TestData.Models.Message.SERIALIZED_MESSAGE
import ru.chess.chessapi.TestData.Models.Message.moveMessage
import ru.chess.chessapi.TestData.Models.Message.matchFinishedMessage
import ru.chess.chessapi.TestData.Models.Message.requestForRoomMessage
import ru.chess.chessapi.TestData.Models.Message.requestForWsRetryMessage
import ru.chess.chessapi.TestData.Rooms.ROOM_ID
import ru.chess.chessapi.TestData.Rooms.CURRENT_INSTANT
import ru.chess.chessapi.TestData.Sessions.SESSION_ID
import ru.chess.chessapi.TestData.Users.USER_ID_1
import ru.chess.chessapi.TestData.Users.USERNAME_2
import ru.chess.chessapi.web.websocket.message.*
import ru.chess.chessapi.web.websocket.message.enums.*

@ExtendWith(MockKExtension::class)
class MessageConvertorServiceTest {
    @InjectMockKs
    private lateinit var service: MessageConvertorService
    @MockK(relaxUnitFun = true)
    private lateinit var mapper: ObjectMapper

    @Test
    fun `room found - serializes match start as numeric epoch milliseconds`() {
        val realMapper = jacksonObjectMapper().registerModule(JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        val message = roomFoundMessage()
        val json = realMapper.writeValueAsString(message)
        val timestamp = realMapper.readTree(json).get("matchServerTimeMs")

        timestamp.isIntegralNumber shouldBe true
        timestamp.longValue() shouldBe CURRENT_INSTANT.toEpochMilli()
        MessageConvertorService(realMapper).convertMessageDtoFromTextMessage(TextMessage(json)) shouldBe message
    }

    @Test
    fun `draw with null winner is parsed by the real mapper`() {
        val realMapper = jacksonObjectMapper()
        val json = """{"messageType":"MATCH_FINISHED","room":"$ROOM_ID","winnerSide":null,"finishType":"DRAW"}"""

        MessageConvertorService(realMapper).convertMessageDtoFromTextMessage(TextMessage(json)) shouldBe
            matchFinishedMessage(winnerSide = null, finishType = FinishType.DRAW)
        realMapper.readTree(realMapper.writeValueAsString(matchFinishedMessage(null, FinishType.DRAW)))
            .path("winnerSide").isNull shouldBe true
    }

    @Test
    fun `retry accepts the Unity roomId and legacy requests without it`() {
        val converter = MessageConvertorService(jacksonObjectMapper())
        val request = requestForWsRetryMessage().copy(sessionId = null)
        val unity = """{"messageType":"WS_RETRY","backendUserId":"$USER_ID_1","roomId":"$ROOM_ID"}"""
        val legacy = """{"messageType":"WS_RETRY","backendUserId":"$USER_ID_1"}"""
        converter.convertMessageDtoFromTextMessage(TextMessage(unity)) shouldBe request.copy(roomId = ROOM_ID)
        converter.convertMessageDtoFromTextMessage(TextMessage(legacy)) shouldBe request
    }

    @Test
    fun `server timeout event is not a client command`() {
        val realMapper = jacksonObjectMapper()
        val event = matchFinishedMessage(finishType = FinishType.TIMEOUT).copy(messageType = MessageType.MATCH_FINISHED_WS)

        MessageConvertorService(realMapper).convertMessageDtoFromTextMessage(
            TextMessage(realMapper.writeValueAsString(event))
        ) shouldBe null
    }

    @ParameterizedTest
    @MethodSource("messages")
    fun `convertMessageDtoFromTextMessage - finds supported type after failed conversions`(expected: MessageDto) {
        every { mapper.readValue<Any>(SERIALIZED_MESSAGE, any<TypeReference<Any>>()) } answers {
            if (secondArg<TypeReference<Any>>().type == expected.javaClass) expected
            else throw IllegalArgumentException("Different message shape")
        }

        service.convertMessageDtoFromTextMessage(TextMessage(SERIALIZED_MESSAGE)) shouldBe expected

        val attempts = supportedMessages().indexOfFirst { it.javaClass == expected.javaClass } + 1
        verify(exactly = attempts) { mapper.readValue<Any>(SERIALIZED_MESSAGE, any<TypeReference<Any>>()) }
    }

    @Test
    fun `convertMessageDtoFromTextMessage - returns null when every conversion fails`() {
        every { mapper.readValue<Any>(SERIALIZED_MESSAGE, any<TypeReference<Any>>()) } throws IllegalArgumentException("Invalid JSON")

        service.convertMessageDtoFromTextMessage(TextMessage(SERIALIZED_MESSAGE)) shouldBe null

        verify(exactly = 7) { mapper.readValue<Any>(SERIALIZED_MESSAGE, any<TypeReference<Any>>()) }
    }

    @Test
    fun `convertMessageDtoFromTextMessage - rejects DTOs with mismatched message types`() {
        val mismatches = listOf(
            requestForRoomMessage().copy(messageType = MessageType.PONG),
            roomFoundMessage().copy(messageType = MessageType.PONG),
            moveMessage().copy(messageType = MessageType.PONG),
            matchFinishedMessage().copy(messageType = MessageType.PONG),
            RequestForRoomCancelDto(MessageType.PONG),
            requestForWsRetryMessage().copy(messageType = MessageType.PONG),
            Ping(MessageType.PONG, USER_ID_1, ROOM_ID)
        ).associateBy { it.javaClass }
        every { mapper.readValue<Any>(SERIALIZED_MESSAGE, any<TypeReference<Any>>()) } answers {
            mismatches[secondArg<TypeReference<Any>>().type]!!
        }

        service.convertMessageDtoFromTextMessage(TextMessage(SERIALIZED_MESSAGE)) shouldBe null

        verify(exactly = 7) { mapper.readValue<Any>(SERIALIZED_MESSAGE, any<TypeReference<Any>>()) }
    }

    companion object {
        private fun roomFoundMessage() = RoomFoundMessageDto(
            backendUserId = USER_ID_1, room = ROOM_ID, opponentName = USERNAME_2,
            playerSide = SideType.WHITE, sessionId = SESSION_ID, matchServerTimeMs = CURRENT_INSTANT.toEpochMilli()
        )

        private fun supportedMessages(): List<MessageDto> = listOf(
            requestForRoomMessage(), roomFoundMessage(), moveMessage(), matchFinishedMessage(),
            RequestForRoomCancelDto(MessageType.REQUEST_FOR_ROOM_CANCEL), requestForWsRetryMessage(),
            Ping(MessageType.PING, USER_ID_1, ROOM_ID)
        )

        @JvmStatic
        fun messages() = supportedMessages().stream()
    }
}
