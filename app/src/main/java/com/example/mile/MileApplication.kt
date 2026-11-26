package com.example.mile

import android.app.Application
import com.example.mile.data.AndroidEntryRepository
import com.example.mile.data.SupabaseCatalogRepository

class MileApplication : Application() {
    val repository by lazy { AndroidEntryRepository(applicationContext) }
    val catalogRepository by lazy { SupabaseCatalogRepository(applicationContext, repository) }
}
