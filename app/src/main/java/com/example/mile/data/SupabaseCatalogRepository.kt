package com.example.mile.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.core.content.edit
import androidx.core.net.toUri
import com.example.mile.domain.Car
import com.example.mile.domain.CatalogRepository
import com.example.mile.domain.MemberProfile
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class SupabaseCatalogRepository(
    private val context: Context,
    private val remote: SupabaseDataClient,
) : CatalogRepository {
    private val preferences = context.getSharedPreferences("mile_catalog", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    override suspend fun cars(query: String): List<Car> = withContext(Dispatchers.IO) {
        val cars = mutableListOf<Car>()
        var cursor = 0L
        while (true) {
            val response = remote.request("rest/v1/rpc/search_available_cars") {
                method = HttpMethod.Post
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("search_query", query)
                    put("after_id", cursor)
                }.toString())
            }
            check(response.status.isSuccess())
            val page = json.decodeFromString<List<CarRow>>(response.bodyAsText())
            if (page.isEmpty()) break
            cars.addAll(page.map(CarRow::toCar))
            check(page.last().id > cursor)
            cursor = page.last().id
        }
        cars
    }

    override suspend fun savedQuery(): String = withContext(Dispatchers.IO) {
        preferences.getString(queryKey(), "").orEmpty()
    }

    override suspend fun saveQuery(query: String) = withContext(Dispatchers.IO) {
        val key = queryKey()
        preferences.edit {
            if (query.isBlank()) remove(key) else putString(key, query)
        }
    }

    override suspend fun profile(): MemberProfile = withContext(Dispatchers.IO) {
        val user = checkNotNull(remote.auth().currentUserOrNull())
        val response = remote.request("rest/v1/profiles") {
            parameter("id", "eq.${user.id}")
            parameter("select", "first_name,surname,gender")
            parameter("limit", 1)
        }
        check(response.status.isSuccess())
        val row = json.decodeFromString<List<ProfileRow>>(response.bodyAsText()).firstOrNull()
        val name = row?.let { "${it.firstName} ${it.surname}".trim() }
            ?: user.userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull
            ?: user.userMetadata?.get("name")?.jsonPrimitive?.contentOrNull
        val avatar = remote.request("storage/v1/object/authenticated/mile-documents/${user.id}/avatar")

        MemberProfile(name, user.email, row?.gender, when {
            avatar.status.isSuccess() -> {
                val bytes = avatar.body<ByteArray>()
                runCatching { avatarJpeg(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) }.getOrNull()
            }
            avatar.isMissingObject() -> null
            else -> error("Avatar request failed")
        })
    }

    override suspend fun uploadAvatar(uri: String): ByteArray = withContext(Dispatchers.IO) {
        val user = checkNotNull(remote.auth().currentUserOrNull())
        val source = ImageDecoder.createSource(context.contentResolver, uri.toUri())
        val photo = avatarJpeg(source)
        val response = remote.request("storage/v1/object/mile-documents/${user.id}/avatar") {
            method = HttpMethod.Post
            header("x-upsert", "true")
            header(HttpHeaders.CacheControl, "max-age=0")
            contentType(ContentType.Image.JPEG)
            setBody(photo)
        }
        check(response.status.isSuccess())
        photo
    }

    private suspend fun HttpResponse.isMissingObject(): Boolean {
        if (status == HttpStatusCode.NotFound) return true
        if (status != HttpStatusCode.BadRequest) return false
        // Older Storage deployments wrap a missing object in an HTTP 400 response.
        val body = bodyAsText()
        return runCatching {
            json.parseToJsonElement(body).jsonObject["statusCode"]?.jsonPrimitive?.contentOrNull == "404"
        }.getOrDefault(false)
    }

    private fun avatarJpeg(source: ImageDecoder.Source): ByteArray {
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val largestSide = maxOf(info.size.width, info.size.height)
            if (largestSide > AVATAR_SIZE) {
                decoder.setTargetSize(
                    (info.size.width.toLong() * AVATAR_SIZE / largestSide).toInt().coerceAtLeast(1),
                    (info.size.height.toLong() * AVATAR_SIZE / largestSide).toInt().coerceAtLeast(1),
                )
            }
        }
        try {
            return ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun queryKey() = "query_${checkNotNull(remote.auth().currentUserOrNull()).id}"

    @Serializable
    private data class ProfileRow(
        @SerialName("first_name") val firstName: String,
        val surname: String,
        val gender: String,
    )

    private companion object {
        const val AVATAR_SIZE = 512
    }
}
