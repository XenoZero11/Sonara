package com.ytmusic.remote.di

import com.squareup.moshi.Moshi
import com.ytmusic.remote.data.api.YTMusicApi
import com.ytmusic.remote.data.api.interceptors.AuthInterceptor
import com.ytmusic.remote.data.api.interceptors.ErrorInterceptor
import com.ytmusic.remote.data.api.interceptors.ServerUrlInterceptor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * No base URL is known before pairing, so Retrofit is built against a
     * placeholder and [ServerUrlInterceptor] rewrites each request onto the
     * stored server URL. A literal host here would silently pin the app to
     * whatever machine the APK was built on.
     */
    private const val PLACEHOLDER_BASE_URL = "http://localhost:8766/"

    /**
     * Moshi without `KotlinJsonAdapterFactory`: every DTO is `@JsonClass`
     * codegen, which reflects nothing at runtime and keeps ProGuard simple.
     */
    @Provides
    @Singleton
    fun provideMoshi(): Moshi = Moshi.Builder().build()

    /**
     * Order matters: the origin is fixed first, the cookie is added for that
     * origin, and errors are translated last so the failure carries the final
     * URL. The same client instance backs the control WebSocket.
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(
        serverUrlInterceptor: ServerUrlInterceptor,
        authInterceptor: AuthInterceptor,
        errorInterceptor: ErrorInterceptor,
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(serverUrlInterceptor)
        .addInterceptor(authInterceptor)
        // Application interceptor, not a network one: redirects and retries are
        // resolved beneath it, so it only ever sees the response the caller
        // would have received. A network interceptor would also let OkHttp
        // retry a 401 it has already converted into an ApiException.
        .addInterceptor(errorInterceptor)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient, moshi: Moshi): Retrofit = Retrofit.Builder()
        .baseUrl(PLACEHOLDER_BASE_URL)
        .client(client)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    @Provides
    @Singleton
    fun provideYTMusicApi(retrofit: Retrofit): YTMusicApi = retrofit.create(YTMusicApi::class.java)
}
