package com.example.mile

import android.app.Application
import com.example.mile.data.AndroidEntryRepository
import com.example.mile.data.SupabaseCatalogRepository
import com.example.mile.data.SupabaseDataClient
import com.example.mile.data.SupabaseRentalRepository

class MileApplication : Application() {
    val repository by lazy { AndroidEntryRepository(applicationContext) }
    private val dataClient by lazy { SupabaseDataClient(repository) }
    val catalogRepository by lazy { SupabaseCatalogRepository(applicationContext, dataClient) }
    val rentalRepository by lazy { SupabaseRentalRepository(dataClient) }
}
