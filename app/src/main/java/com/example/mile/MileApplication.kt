package com.example.mile

import android.app.Application
import com.example.mile.data.AndroidEntryRepository

class MileApplication : Application() {
    val repository by lazy { AndroidEntryRepository(applicationContext) }
}
