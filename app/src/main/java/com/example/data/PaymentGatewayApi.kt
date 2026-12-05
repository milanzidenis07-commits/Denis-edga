package com.example.data

import com.example.BuildConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class CreateControlNumberRequestBody(
    val userId: String,
    val userName: String,
    val amountTzs: Long = PaymentConstants.CONTRIBUTION_TZS,
    val merchantName: String = PaymentConstants.MERCHANT_NAME
)

@JsonClass(generateAdapter = true)
data class CreateControlNumberResponseBody(
    val controlNumber: String = "",
    val expiresInMinutes: Int = 60,
    val message: String = ""
)

@JsonClass(generateAdapter = true)
data class ControlNumberStatusResponseBody(
    val paid: Boolean = false,
    val joinCode: String = "",
    val transactionRef: String = "",
    val message: String = ""
)

@JsonClass(generateAdapter = true)
data class VerifyPaymentRequestBody(
    val userId: String,
    val phoneNumber: String,
    val channel: String,
    val controlNumber: String,
    val merchantName: String,
    val transactionRef: String,
    val amountTzs: Long
)

@JsonClass(generateAdapter = true)
data class VerifyPaymentResponseBody(
    val verified: Boolean = false,
    val status: String = "pending",
    val joinCode: String = "",
    val message: String = ""
)

interface PaymentGatewayService {
    @POST("v1/payments/create-control-number")
    suspend fun createControlNumber(
        @Header("Authorization") authHeader: String,
        @Body body: CreateControlNumberRequestBody
    ): CreateControlNumberResponseBody

    @GET("v1/payments/status/{controlNumber}")
    suspend fun checkControlNumberStatus(
        @Header("Authorization") authHeader: String,
        @Path("controlNumber") controlNumber: String
    ): ControlNumberStatusResponseBody

    @POST("v1/payments/verify-control-number")
    suspend fun verifyPayment(
        @Header("Authorization") authHeader: String,
        @Body body: VerifyPaymentRequestBody
    ): VerifyPaymentResponseBody
}

object PaymentGatewayClient {
    fun isConfigured(): Boolean {
        val baseUrl = BuildConfig.PAYMENT_API_BASE_URL.trim()
        return baseUrl.isNotEmpty() &&
            baseUrl != "UNCONFIGURED" &&
            (baseUrl.startsWith("https://") || baseUrl.startsWith("http://"))
    }

    fun createIfConfigured(): PaymentGatewayService? {
        if (!isConfigured()) return null
        val baseUrl = BuildConfig.PAYMENT_API_BASE_URL.trim()
        val normalizedUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
        return Retrofit.Builder()
            .baseUrl(normalizedUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(PaymentGatewayService::class.java)
    }
}
