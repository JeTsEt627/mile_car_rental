package com.example.mile.domain

data class Car(
    val id: Long,
    val make: String,
    val model: String,
    val dailyRate: Int,
    val transmission: String,
    val fuel: String,
    val seats: Int,
    val pickupAddress: String,
)

data class MemberProfile(
    val name: String?,
    val email: String?,
    val gender: String?,
    val avatar: ByteArray?,
)

interface CatalogRepository {
    suspend fun cars(query: String): List<Car>
    suspend fun savedQuery(): String
    suspend fun saveQuery(query: String)
    suspend fun profile(): MemberProfile
    suspend fun uploadAvatar(uri: String): ByteArray
}
