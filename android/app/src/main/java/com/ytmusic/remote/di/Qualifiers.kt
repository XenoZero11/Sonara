package com.ytmusic.remote.di

import javax.inject.Qualifier

/** Opt-in on the [androidx.media3] pipeline: markers for the app's coroutine plumbing. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/**
 * Opt-in on the base URL, because the server address is only known after
 * pairing. Nothing depends on it yet: the API layer rewrites each request onto
 * the stored URL, so a bound String would be a lie the first time a user pairs.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ServerUrl
