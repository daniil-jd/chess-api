package ru.chess.chessapi.service

import mu.KotlinLogging
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.chess.chessapi.entity.UserEntity
import ru.chess.chessapi.repository.UserRepository
import java.util.*

@Service
@Transactional
class UserService(
    private val userRepository: UserRepository
) {

    private val logger = KotlinLogging.logger {}

    private companion object {
        const val WHITE_BOT_NAME = "white_bot"
        const val BLACK_BOT_NAME = "black_bot"
    }

    fun searchOrCreateUserBySignatureAndId(
        signature: String?,
        backendUserId: UUID?,
        username: String,
        crazyGamesId: String? = null,
    ): UserEntity {
        val filteredSignature = signature?.let { it.ifBlank { null } }
        val filteredCrazyGamesId = crazyGamesId?.let { it.ifBlank { null } }
        return when {
            // authorized in crazyGames
            filteredCrazyGamesId != null -> {
                (backendUserId?.let(::findById) ?: findByCrazygamesId(filteredCrazyGamesId))
                    ?: createUser(username = username, signature = filteredSignature, crazygamesId = filteredCrazyGamesId)
            }
            // not authorized in yandex, first time
            filteredSignature == null && backendUserId == null -> {
                // create
                createUser(username = username, signature = null)
            }

            // not authorized in yandex, not first time
            filteredSignature == null && backendUserId != null -> {
                // search or else create
                findById(backendUserId) ?: createUser(username = username, signature = null)
            }

            // authorized in yandex, first time
            filteredSignature != null && backendUserId == null -> {
                // create with signature
                findBySignature(filteredSignature)
                    ?: createUser(username = username, signature = filteredSignature)
            }

            // authorized in yandex, not first time
            // signature != null && backendUserId != null
            else -> {
                // search or else create
                findById(backendUserId!!) ?: findBySignature(filteredSignature!!)
                ?: createUser(username = username, signature = filteredSignature)
            }
        }
    }

    fun save(userEntity: UserEntity): UserEntity = userRepository.save(userEntity)

    fun findUserByName(name: String): UserEntity? = userRepository.findByUsername(name)

    fun findById(userId: UUID): UserEntity? {
        return userRepository.findById(userId).orElse(null).also {
            logger.info { "Search user by userId: $userId, result: $it" }
        }
    }

    fun findByAuthCode(authCode: String): UserEntity? {
        return userRepository.findByAuthCode(authCode)
    }

    fun createUser(username: String, signature: String?, crazygamesId: String? = null): UserEntity {
        return userRepository.save(
            UserEntity(
                username = username,
                signature = signature,
                crazygamesId = crazygamesId,
                totalPoints = 0L
            )
        ).also { logger.info { "User successfully created: $it" } }
    }

    fun findBySignature(signature: String): UserEntity? {
        return userRepository.findBySignature(signature).also {
            logger.info { "Search user by signature: $signature, result: $it" }
        }
    }

    fun findByCrazygamesId(crazygamesId: String): UserEntity? = userRepository.findByCrazygamesId(crazygamesId)

    fun findBotByColor(isWhite: Boolean): UserEntity {
        val bots = userRepository.findAllByBot(isBot = true)
        if (bots.isEmpty() || bots.size != 2) {
            throw Exception("Exception during search bots, there is no white and black bots: $bots")
        }

        if (isWhite) {
            return when {
                bots.first().username == WHITE_BOT_NAME -> bots.first()
                bots.last().username == WHITE_BOT_NAME -> bots.last()
                else -> {
                    throw Exception("Exception during search bots, there is no white bot: $bots")
                }
            }
        } else {
            return when {
                bots.first().username == BLACK_BOT_NAME -> bots.first()
                bots.last().username == BLACK_BOT_NAME -> bots.last()
                else -> {
                    throw Exception("Exception during search bots, there is no black bot: $bots")
                }
            }
        }
    }
}
