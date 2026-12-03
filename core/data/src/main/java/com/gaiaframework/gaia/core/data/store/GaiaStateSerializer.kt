package com.gaiaframework.gaia.core.data.store

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.google.protobuf.InvalidProtocolBufferException
import java.io.InputStream
import java.io.OutputStream

object GaiaStateSerializer : Serializer<GaiaState> {
    override val defaultValue: GaiaState = GaiaState.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): GaiaState =
        try {
            GaiaState.parseFrom(input)
        } catch (error: InvalidProtocolBufferException) {
            throw CorruptionException("Unable to read the GAIA state file.", error)
        }

    override suspend fun writeTo(t: GaiaState, output: OutputStream) = t.writeTo(output)
}

