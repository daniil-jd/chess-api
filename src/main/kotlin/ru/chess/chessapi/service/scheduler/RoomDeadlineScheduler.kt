package ru.chess.chessapi.service.scheduler

import mu.KotlinLogging
import net.javacrumbs.shedlock.core.LockAssert
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import ru.chess.chessapi.service.RoomService
import ru.chess.chessapi.service.WsSender
import ru.chess.chessapi.service.sessions.RoomAcceptedMessagesStateService
import ru.chess.chessapi.web.websocket.message.finishedMessage

@Service
@ConditionalOnProperty("scheduling.deadline.enabled", havingValue = "true")
class RoomDeadlineScheduler(
    private val roomService: RoomService,
    private val wsSender: WsSender,
    private val roomAcceptedMessagesStateService: RoomAcceptedMessagesStateService,
) {

    private val logger = KotlinLogging.logger {}

    @Scheduled(fixedDelayString = "\${scheduling.deadline.fixed-delay-ms}")
    @SchedulerLock(name = "deadline-scheduler")
    fun start() {
        LockAssert.assertLocked()
        for (roomId in roomService.expiredRoomIds()) {
            try {
                val room = roomService.expireIfDue(roomId) ?: continue
                val message = room.finishedMessage() ?: continue
                roomAcceptedMessagesStateService.clearByRoomId(roomId)
                for (player in listOf(room.user1, room.user2)) {
                    try {
                        wsSender.sendMessageIfSessionExist(player.id!!, message)
                    } catch (ex: Exception) {
                        logger.error { "Could not notify player of timeout for room $roomId (${ex.javaClass.simpleName})" }
                    }
                }
            } catch (ex: Exception) {
                logger.error { "Failed to process deadline for room $roomId (${ex.javaClass.simpleName})" }
            }
        }
    }
}
