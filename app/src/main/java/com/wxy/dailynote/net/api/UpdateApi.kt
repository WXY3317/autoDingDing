package com.wxy.dailynote.net.api

import com.wxy.dailynote.base.ApiResponse
import com.wxy.dailynote.bean.Version
import retrofit2.http.GET

interface UpdateApi {
    @GET("api/version.json")
    suspend fun getVersion(): ApiResponse<Version>
}