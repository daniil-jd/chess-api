package ru.chess.chessapi.service.crazygames

class CrazyGamesKeysUnavailableException(cause: Throwable) :
    RuntimeException("CrazyGames signing keys unavailable", cause)
