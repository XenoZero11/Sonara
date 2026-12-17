package com.ytmusic.remote.data.ws

/** The wait between reconnect attempts; an interface so tests need no clock. */
fun interface BackoffSleeper {
    suspend fun sleep(millis: Long)
}
