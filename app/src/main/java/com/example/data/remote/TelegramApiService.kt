package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

interface TelegramApiService {

    @GET
    suspend fun getMe(
        @Url url: String
    ): Response<TelegramResponse<TelegramBotUser>>

    @POST
    suspend fun sendMessage(
        @Url url: String,
        @Body request: SendMessageRequest
    ): Response<TelegramResponse<TelegramMessage>>

    @POST
    suspend fun sendPoll(
        @Url url: String,
        @Body request: SendPollRequest
    ): Response<TelegramResponse<TelegramMessage>>

    @POST
    suspend fun pinChatMessage(
        @Url url: String,
        @Body request: PinChatMessageRequest
    ): Response<TelegramResponse<Boolean>>

    @POST
    suspend fun deleteMessage(
        @Url url: String,
        @Body request: DeleteMessageRequest
    ): Response<TelegramResponse<Boolean>>

    @POST
    suspend fun answerCallbackQuery(
        @Url url: String,
        @Body request: AnswerCallbackQueryRequest
    ): Response<TelegramResponse<Boolean>>

    @GET
    suspend fun getUpdates(
        @Url url: String,
        @Query("offset") offset: Long? = null,
        @Query("limit") limit: Int = 50
    ): Response<TelegramResponse<List<TelegramUpdate>>>

    companion object {
        private const val TELEGRAM_API_BASE_URL = "https://api.telegram.org/"

        fun buildEndpointUrl(cleanToken: String, method: String): String =
            "https://api.telegram.org/bot$cleanToken/$method"

        fun createMoshi(): Moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()

        fun create(moshi: Moshi = createMoshi()): TelegramApiService {
            val client = OkHttpClient.Builder()
                .connectionSpecs(listOf(okhttp3.ConnectionSpec.MODERN_TLS))
                .followRedirects(false)
                .followSslRedirects(false)
                .cache(null)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()

            return Retrofit.Builder()
                .baseUrl(TELEGRAM_API_BASE_URL)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(TelegramApiService::class.java)
        }
    }
}
