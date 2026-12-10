package studio.touchline.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf

@Serializable
sealed interface MatchMessage {
    @Serializable data class Hello(val version: Int, val token: String) : MatchMessage
    @Serializable data class Input(
        val matchId: String,
        val value: Controls,
        val away: Boolean = false,
        val clientTick: Int = 0,
    ) : MatchMessage
    @Serializable data class Snapshot(val frame: Frame) : MatchMessage
    @Serializable data class Ready(val matchId: String) : MatchMessage
    @Serializable data class Presence(val away: Boolean) : MatchMessage
    @Serializable data class Ping(val nonce: Long) : MatchMessage
    @Serializable data class Pong(val nonce: Long) : MatchMessage
    @Serializable data object Leave : MatchMessage
}

@OptIn(ExperimentalSerializationApi::class)
object MatchProtocol {
    const val VERSION = 3
    private const val MAX_BYTES = 4096
    private val json = Json { classDiscriminator = "kind" }

    fun encode(message: MatchMessage): ByteArray = when (message) {
        // Keep the old handshake readable so older builds can show the version error.
        is MatchMessage.Hello -> json.encodeToString<MatchMessage>(message).encodeToByteArray()
        is MatchMessage.Input -> binary(1, MatchMessage.Input.serializer(), message)
        is MatchMessage.Snapshot -> binary(2, Frame.serializer(), message.frame)
        is MatchMessage.Ready -> binary(3, MatchMessage.Ready.serializer(), message)
        is MatchMessage.Presence -> binary(4, MatchMessage.Presence.serializer(), message)
        MatchMessage.Leave -> byteArrayOf(5)
        is MatchMessage.Ping -> binary(6, MatchMessage.Ping.serializer(), message)
        is MatchMessage.Pong -> binary(7, MatchMessage.Pong.serializer(), message)
    }

    private fun <T> binary(tag: Byte, serializer: KSerializer<T>, data: T): ByteArray =
        byteArrayOf(tag) + ProtoBuf.encodeToByteArray(serializer, data)

    fun decode(bytes: ByteArray): MatchMessage? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val message = try {
            if (bytes[0] == '{'.code.toByte()) {
                json.decodeFromString<MatchMessage>(bytes.decodeToString(throwOnInvalidSequence = true))
                    as? MatchMessage.Hello ?: return null
            } else {
                val body = bytes.copyOfRange(1, bytes.size)
                when (bytes[0].toInt()) {
                    1 -> ProtoBuf.decodeFromByteArray(MatchMessage.Input.serializer(), body)
                    2 -> MatchMessage.Snapshot(ProtoBuf.decodeFromByteArray(Frame.serializer(), body))
                    3 -> ProtoBuf.decodeFromByteArray(MatchMessage.Ready.serializer(), body)
                    4 -> ProtoBuf.decodeFromByteArray(MatchMessage.Presence.serializer(), body)
                    5 -> if (body.isEmpty()) MatchMessage.Leave else return null
                    6 -> ProtoBuf.decodeFromByteArray(MatchMessage.Ping.serializer(), body)
                    7 -> ProtoBuf.decodeFromByteArray(MatchMessage.Pong.serializer(), body)
                    else -> return null
                }
            }
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: IndexOutOfBoundsException) {
            return null
        } catch (_: java.nio.charset.CharacterCodingException) {
            return null
        }
        val valid = when (message) {
            is MatchMessage.Hello -> validId(message.token)
            is MatchMessage.Input -> validId(message.matchId) && message.value.valid() && message.clientTick in 0..1_000_000
            is MatchMessage.Snapshot -> validFrame(message.frame)
            is MatchMessage.Ready -> validId(message.matchId)
            is MatchMessage.Ping -> message.nonce > 0
            is MatchMessage.Pong -> message.nonce > 0
            is MatchMessage.Presence, MatchMessage.Leave -> true
        }
        return message.takeIf { valid }
    }

    private fun validId(id: String) = id.length in 1..64 && id.all { it.isLetterOrDigit() || it == '-' }

    private fun validBody(body: Body) = body.x in 0f..Pitch.WIDTH && body.y in 0f..Pitch.HEIGHT &&
        body.vx in -2000f..2000f && body.vy in -2000f..2000f &&
        body.facingX in -1f..1f && body.facingY in -1f..1f

    private fun validFrame(frame: Frame) = validId(frame.matchId) && frame.tick >= 0 &&
        MatchLength.valid(frame.duration) && frame.seconds in 0f..frame.duration.toFloat() &&
        frame.phaseTime in 0f..2.5f && frame.guestTick in 0..1_000_000 && frame.guestKick in 0..1_000_000 &&
        frame.scores.size == 2 && frame.scores.all { it in 0..3 } &&
        frame.players.size == 2 && frame.players.all(::validBody) && validBody(frame.ball) &&
        frame.ballResetIn in 0..EdgeStallCountdown.RESET_SECONDS && frame.ballResetCount in 0..frame.tick &&
        (frame.ballResetIn == 0 || frame.phase == Phase.PLAY) &&
        frame.winner in -1..1 && frame.lastScorer in -1..1 && frame.rematch.size == 2 &&
        frame.events.size <= 8 && frame.events.all {
            it.id > 0 && it.intensity in 0f..1f && it.player in -1..1 && it.kick in 0..1_000_000 &&
                it.x in 0f..Pitch.WIDTH && it.y in 0f..Pitch.HEIGHT
        }
}
