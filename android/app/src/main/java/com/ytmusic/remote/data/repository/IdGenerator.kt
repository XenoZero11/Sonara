package com.ytmusic.remote.data.repository

/** Supplies IDs for new entities (track/playlist rows and storage paths). */
fun interface IdGenerator {
    fun newId(): String
}
