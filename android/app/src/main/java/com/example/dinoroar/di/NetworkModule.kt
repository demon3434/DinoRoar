package com.example.dinoroar.di

import com.example.dinoroar.network.AuthInterceptor
import com.example.dinoroar.network.CompanionApiService
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.network.LanBypassProxySelector
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideLoggingInterceptor(): HttpLoggingInterceptor {
        return HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.NONE
        }
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(
        authInterceptor: AuthInterceptor,
        loggingInterceptor: HttpLoggingInterceptor
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .proxySelector(LanBypassProxySelector)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .addInterceptor(loggingInterceptor)
            .build()
    }

    @Provides
    @Singleton
    fun provideDinoApiService(
        okHttpClient: OkHttpClient
    ): DinoApiService {
        // The base URL "http://localhost/" is a placeholder because the DynamicUrlInterceptor 
        // will dynamically swap the host/port with the resolved server IP/port.
        return Retrofit.Builder()
            .baseUrl("http://localhost/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(DinoApiService::class.java)
    }

    @Provides
    @Singleton
    fun provideCompanionApiService(
        okHttpClient: OkHttpClient
    ): CompanionApiService {
        // 作文命题精排耗时可能较长，单独放宽读取超时至 90 秒，其余拦截器与直连策略全部复用
        val companionClient = okHttpClient.newBuilder()
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .baseUrl("http://localhost/")
            .client(companionClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(CompanionApiService::class.java)
    }
}
