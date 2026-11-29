package ru.chess.chessapi.utils

import io.github.asdfjkl.jchesslib.Board
import io.github.asdfjkl.jchesslib.Move
import ru.chess.chessapi.web.websocket.message.MoveMessageDto
import ru.chess.chessapi.web.websocket.message.enums.FinishType
import ru.chess.chessapi.web.websocket.message.enums.SideType

object PgnHistory {
    private val san = Regex("""(?:O-O(?:-O)?|[KQRBN][a-h]?[1-8]?x?[a-h][1-8]|(?:[a-h]x)?[a-h][1-8](?:=[QRBN])?)(?:\+{1,2}|#)?""")
    private val coordinates = Regex("""[a-h][1-8][a-h][1-8][qrbn]?""", RegexOption.IGNORE_CASE)
    private val moveNumber = Regex("""^\d+\.""")
    private val whitespace = Regex("""\s+""")
    private val markers = setOf("1-0", "0-1", "1/2-1/2", "*") + FinishType.entries.map { it.name }

    fun append(history: String?, message: MoveMessageDto): String {
        val old = history.orEmpty()
        val supplied = message.moveForHistory.orEmpty().trim().replaceFirst(moveNumber, "").trim()
        if ((old.isEmpty() || old.startsWith("1.")) && san.matches(supplied)) {
            return appendSan(old, message.ply, supplied)
        }

        val board = Board(true)
        val normalized = replay(old, board)
        val move = coordinateMove(board, message.move, message.promotionType?.toHistoryPart())
        return appendSan(normalized, message.ply, board.san(move).replace("#+", "#"))
    }

    fun finish(history: String?, winner: SideType?, finishType: FinishType): String {
        val result = when {
            finishType == FinishType.DRAW -> "1/2-1/2"
            winner == SideType.WHITE -> "1-0"
            winner == SideType.BLACK -> "0-1"
            else -> throw IllegalArgumentException("A decisive result requires a winner")
        }
        val moves = replay(history.orEmpty(), Board(true))
        // The published Unity player splits the movetext from the result at two spaces.
        return if (moves.isEmpty()) result else "$moves  $result"
    }

    private fun appendSan(history: String, ply: Int, move: String): String {
        val numbered = if (ply % 2 == 1) "${ply / 2 + 1}.$move" else move
        return if (history.isEmpty()) numbered else "$history $numbered"
    }

    private fun replay(history: String, board: Board): String {
        val moves = history.trim().split(whitespace)
            .map { it.replaceFirst(moveNumber, "") }
            .filter { it.isNotEmpty() }
            .dropLastWhile { it in markers }
        return buildString {
            for ((i, token) in moves.withIndex()) {
                val move = if (coordinates.matches(token)) coordinateMove(board, token, null)
                    else historicalSanMove(board, token)
                if (i != 0) append(' ')
                if (i % 2 == 0) append(i / 2 + 1).append('.')
                append(board.san(move).replace("#+", "#"))
                board.apply(move)
            }
        }
    }

    private fun coordinateMove(board: Board, token: String, promotion: String?): Move {
        require(coordinates.matches(token)) { "Invalid coordinate move: $token" }
        val plain = Move(token.take(4))
        // Old clients send QUEEN with every move, even when no pawn is promoting.
        val move = if (board.isLegalAndPromotes(plain)) {
            Move(token.take(4) + (token.drop(4).ifEmpty { promotion ?: "Q" }))
        } else plain
        require(board.isLegal(move)) { "Illegal coordinate move: $token" }
        return move
    }

    private fun historicalSanMove(board: Board, token: String): Move {
        // Old servers appended promotionType after the full SAN, including its check suffix.
        val original = token.replace('0', 'O')
        val candidates = mutableSetOf(original.trimEnd('+', '#'))
        if (original.last() in "QRBN") {
            candidates += original.dropLast(1).trimEnd('+', '#')
        }
        val moves = board.legalMoves().filter { move ->
            val square = move.uci.substring(2, 4)
            if (candidates.none { square in it || it.startsWith("O-O") }) return@filter false
            val notation = board.san(move).trimEnd('+', '#')
            notation in candidates || ('=' in notation && notation.replace("=", "") in candidates)
        }
        return requireNotNull(moves.singleOrNull()) { "Unrecognized or ambiguous history move: $token" }
    }
}
