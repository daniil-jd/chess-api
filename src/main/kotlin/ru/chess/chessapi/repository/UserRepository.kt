package ru.chess.chessapi.repository

import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import ru.chess.chessapi.entity.UserEntity
import java.util.UUID

interface UserRepository : JpaRepository<UserEntity, UUID> {
    @Query(nativeQuery = true, value = "select id from chess_users_2 where id in (:ids) order by id for no key update")
    fun lockHistoryPlayers(ids: Collection<UUID>): List<UUID>

    @Modifying
    @Query("update UserEntity u set u.totalPoints = u.totalPoints + :points where u.id = :userId")
    fun addMatchPoints(userId: UUID, points: Int): Int

    fun findByUsername(username: String): UserEntity?

    fun findBySignature(signature: String): UserEntity?

    @Query(nativeQuery = true, value = """
        INSERT INTO chess_users_2 (id, crazygames_id, username, total_points)
        VALUES (gen_random_uuid(), :crazyGamesId, COALESCE(:username, 'CrazyGames player'), 0)
        ON CONFLICT (crazygames_id) DO UPDATE
        SET username = COALESCE(:username, chess_users_2.username)
        RETURNING *
    """)
    fun upsertCrazyGamesUser(crazyGamesId: String, username: String?): UserEntity

    fun findByAuthCode(authCode: String): UserEntity?

    @Query(
        """
            from UserEntity ue where ue.isBot = :isBot
        """
    )
    fun findAllByBot(isBot: Boolean): List<UserEntity>
}
