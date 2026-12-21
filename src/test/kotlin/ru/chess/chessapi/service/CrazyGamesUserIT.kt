package ru.chess.chessapi.service

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.chess.chessapi.BaseSpringTestFull
import ru.chess.chessapi.TestData.Users.USERNAME_1
import ru.chess.chessapi.TestData.Users.USERNAME_2
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS

class CrazyGamesUserIT @Autowired constructor(private val users: UserService) : BaseSpringTestFull() {
    private val gameUser = "cg-player"

    @Test
    fun `two CG accounts with the same username have distinct profiles`() {
        val first = users.searchOrCreateCrazyGamesUser(gameUser, USERNAME_1)
        val second = users.searchOrCreateCrazyGamesUser("another-cg-player", USERNAME_1)

        first.id shouldNotBe second.id
        userRepository.count() shouldBe 2L
    }

    @Test
    fun `identical Yandex and CG identifiers resolve to distinct profiles`() {
        val yandex = users.searchOrCreateUserBySignatureAndId(gameUser, null, USERNAME_1)
        val cg = users.searchOrCreateCrazyGamesUser(gameUser, USERNAME_1)

        cg.id shouldNotBe yandex.id
        users.searchOrCreateUserBySignatureAndId(gameUser, null, USERNAME_1).id shouldBe yandex.id
        users.searchOrCreateCrazyGamesUser(gameUser, USERNAME_2).id shouldBe cg.id
        userRepository.count() shouldBe 2L
    }

    @Test
    fun `concurrent first logins resolve to one profile`() {
        val executor = Executors.newFixedThreadPool(2)
        val start = CyclicBarrier(2)
        try {
            val logins = List(2) {
                executor.submit<java.util.UUID> {
                    start.await(5, SECONDS)
                    users.searchOrCreateCrazyGamesUser(gameUser, USERNAME_1).id!!
                }
            }
            val ids = logins.map { it.get(15, SECONDS) }
            ids.distinct() shouldBe listOf(userRepository.findAll().single().id)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `CG name takes priority and missing name preserves profile and points`() {
        val original = users.searchOrCreateCrazyGamesUser(gameUser, null)
        original.username shouldBe "CrazyGames player"
        original.username = USERNAME_1
        original.totalPoints = 50
        users.save(original)
        val renamed = users.searchOrCreateCrazyGamesUser(gameUser, USERNAME_2)
        renamed.id shouldBe original.id
        renamed.username shouldBe USERNAME_2
        val saved = users.searchOrCreateCrazyGamesUser(gameUser, " ")
        saved.username shouldBe USERNAME_2
        saved.totalPoints shouldBe 50L
        saved.signature shouldBe null
    }
}
