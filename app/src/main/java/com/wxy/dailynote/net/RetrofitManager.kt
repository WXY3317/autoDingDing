package com.wxy.dailynote.net

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitManager {
    private const val API_DAY_URL = "http://timor.tech"
    private const val UPDATE_BASE_URL = "http://smallfurrypaw.top"

    val workdayClient: Retrofit
        get() {
            return Retrofit.Builder()
                .baseUrl(API_DAY_URL)
                .addConverterFactory(GsonConverterFactory.create())
                .client(generateWorkdayClient())
                .build()
        }

    val updateClient: Retrofit
        get() {
            return Retrofit.Builder()
                .baseUrl(UPDATE_BASE_URL)
                .addConverterFactory(GsonConverterFactory.create())
                .client(generateWorkdayClient())
                .build()
        }

    private fun generateWorkdayClient(): OkHttpClient {
        val httpLoggingInterceptor = HttpLoggingInterceptor()
        httpLoggingInterceptor.level = HttpLoggingInterceptor.Level.BODY

        return OkHttpClient.Builder()
            .connectTimeout(5_000L, TimeUnit.MILLISECONDS)
            .readTimeout(10_000, TimeUnit.MILLISECONDS)
            .writeTimeout(30_000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .addInterceptor(httpLoggingInterceptor)
            .build()
    }
}
