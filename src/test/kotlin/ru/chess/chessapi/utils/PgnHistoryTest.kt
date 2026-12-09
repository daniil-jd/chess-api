package ru.chess.chessapi.utils

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import ru.chess.chessapi.TestData.Models.Message.moveMessage
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.PromotionType
import ru.chess.chessapi.web.websocket.message.enums.SideType

class PgnHistoryTest {
    @Test
    fun `modern moves keep SAN and ignore the promotion default on ordinary moves`() {
        var history: String? = null
        for ((i, san) in listOf("1.e4", "e5", "Nf3").withIndex()) {
            history = PgnHistory.append(history, moveMessage(PromotionType.QUEEN).copy(ply = i + 1, moveForHistory = san))
        }
        history shouldBe "1.e4 e5 2.Nf3"
        PgnHistory.finish(history, SideType.WHITE, FinishType.TIMEOUT) shouldBe "1.e4 e5 2.Nf3  1-0"
    }

    @Test
    fun `recovers server history with spurious promotions and terminal markers`() {
        PgnHistory.finish("g4 a6Q Nf3Q TIMEOUT", SideType.BLACK, FinishType.TIMEOUT) shouldBe "1.g4 a6 2.Nf3  0-1"
        PgnHistory.finish("g4", SideType.BLACK, FinishType.TIMEOUT) shouldBe "1.g4  0-1"
        PgnHistory.finish(null, SideType.BLACK, FinishType.TIMEOUT) shouldBe "0-1"
        PgnHistory.finish("1.d4 d5  1/2-1/2", null, FinishType.DRAW) shouldBe "1.d4 d5  1/2-1/2"
        shouldThrow<IllegalArgumentException> { PgnHistory.finish("g4 broken", SideType.WHITE, FinishType.TIMEOUT) }
        PgnHistory.append("g4 a6Q", moveMessage().copy(ply = 3, move = "g1f3", moveForHistory = "Nf3")) shouldBe "1.g4 a6 2.Nf3"
    }

    @Test
    fun `coordinate clients get SAN for en passant castling disambiguation and mate`() {
        PgnHistory.finish("e2e4 a7a6Q e4e5Q d7d5Q e5d6Q", SideType.WHITE, FinishType.SURRENDER) shouldBe
            "1.e4 a6 2.e5 d5 3.exd6  1-0"
        PgnHistory.finish("e4 e5 Nf3 Nc6 Bc4 Nf6 O-OQ", SideType.BLACK, FinishType.TIMEOUT) shouldBe
            "1.e4 e5 2.Nf3 Nc6 3.Bc4 Nf6 4.O-O  0-1"
        PgnHistory.append("1.d4 d5 2.Nf3 Nf6", moveMessage(PromotionType.QUEEN).copy(
            ply = 5, move = "b1d2", moveForHistory = null
        )) shouldBe "1.d4 d5 2.Nf3 Nf6 3.Nbd2"
        PgnHistory.finish("f3 e5 g4 d8h4Q", SideType.BLACK, FinishType.CHECKMATE) shouldBe
            "1.f3 e5 2.g4 Qh4#  0-1"
    }

    @Test
    fun `keeps actual underpromotion and removes only the redundant suffix`() {
        val history = "1.a4 h5 2.a5 h4 3.a6 h3 4.axb7 hxg2"
        val move = moveMessage(PromotionType.KNIGHT).copy(ply = 9, move = "b7a8", moveForHistory = null)
        PgnHistory.append(history, move) shouldBe "$history 5.bxa8=N"
        PgnHistory.finish("$history 5.bxa8=NN", SideType.WHITE, FinishType.TIMEOUT) shouldBe
            "$history 5.bxa8=N  1-0"
    }
}
