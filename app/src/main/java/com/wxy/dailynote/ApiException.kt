package com.wxy.dailynote

class ApiException(val errorMessage: String, val errorCode: Int) :
    Throwable()