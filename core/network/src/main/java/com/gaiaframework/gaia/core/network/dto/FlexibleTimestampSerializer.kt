package com.gaiaframework.gaia.core.network.dto

import java.time.DateTimeException
import java.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal object FlexibleTimestampSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("GaiaTimestamp", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        val primitive = jsonDecoder.decodeJsonElement() as? JsonPrimitive
            ?: throw SerializationException("Expected a GAIA timestamp primitive")
        if (primitive.isString) return primitive.content

        val epoch = primitive.longOrNull
            ?: throw SerializationException("Expected an ISO timestamp or integral epoch")
        val epochMillis =
            if (epoch in EPOCH_SECONDS_RANGE) {
                try {
                    Math.multiplyExact(epoch, MILLIS_PER_SECOND)
                } catch (error: ArithmeticException) {
                    throw SerializationException("GAIA epoch timestamp is out of range", error)
                }
            } else {
                epoch
            }
        return try {
            Instant.ofEpochMilli(epochMillis).toString()
        } catch (error: DateTimeException) {
            throw SerializationException("GAIA epoch timestamp is out of range", error)
        }
    }

    private const val MILLIS_PER_SECOND = 1_000L
    private val EPOCH_SECONDS_RANGE = -99_999_999_999L..99_999_999_999L
}
