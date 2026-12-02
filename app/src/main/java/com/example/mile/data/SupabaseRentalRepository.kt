package com.example.mile.data

import com.example.mile.domain.Booking
import com.example.mile.domain.BookingDetails
import com.example.mile.domain.Car
import com.example.mile.domain.RentalDriver
import com.example.mile.domain.RentalException
import com.example.mile.domain.RentalFailure
import com.example.mile.domain.RentalOffer
import com.example.mile.domain.RentalPeriod
import com.example.mile.domain.RentalPrice
import com.example.mile.domain.RentalRepository
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate

class SupabaseRentalRepository(private val remote: SupabaseDataClient) : RentalRepository {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun offer(carId: Long): RentalOffer {
        val row = read<CarRow>("cars") {
            parameter("id", "eq.$carId")
            parameter("select", "$CAR_FIELDS,description,daily_insurance,deposit")
        }.singleOrNull() ?: throw RentalException(RentalFailure.UNAVAILABLE)
        return RentalOffer(row.toCar(), checkNotNull(row.dailyInsurance), checkNotNull(row.deposit), row.description)
    }

    override suspend fun isFavorite(carId: Long): Boolean =
        read<FavoriteId>("car_favorites") {
            parameter("car_id", "eq.$carId")
            parameter("select", "car_id")
            parameter("limit", 1)
        }.isNotEmpty()

    override suspend fun favorites(): List<Car> {
        val cars = mutableListOf<Car>()
        var cursor = 0L
        while (true) {
            val page = read<FavoriteRow>("car_favorites") {
                parameter("select", "car:cars!inner($CAR_FIELDS)")
                parameter("car_id", "gt.$cursor")
                parameter("order", "car_id.asc")
                parameter("limit", PAGE_SIZE)
            }
            if (page.isEmpty()) return cars
            cars.addAll(page.map { it.car.toCar() })
            cursor = page.last().car.id
        }
    }

    override suspend fun setFavorite(carId: Long, favorite: Boolean) {
        if (favorite) {
            remote.request("rest/v1/car_favorites") {
                method = HttpMethod.Post
                header("Prefer", "resolution=ignore-duplicates,return=minimal")
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("car_id", carId) }.toString())
            }.requireSuccess()
        } else {
            remote.request("rest/v1/car_favorites") {
                method = HttpMethod.Delete
                parameter("car_id", "eq.$carId")
            }.requireSuccess()
        }
    }

    override suspend fun hasDriverProfile(): Boolean = read<ProfileId>("profiles") {
        parameter("select", "id")
        parameter("limit", 1)
    }.isNotEmpty()

    override suspend fun book(offer: RentalOffer, period: RentalPeriod, requestId: String, driver: RentalDriver?) {
        rpc("create_rental_booking") {
            put("requested_car_id", offer.car.id)
            put("start_date", period.start.toString())
            put("end_date", period.end.toString())
            put("booking_request_id", requestId)
            put("expected_daily_rate", offer.car.dailyRate)
            put("expected_daily_insurance", offer.dailyInsurance)
            put("expected_deposit", offer.deposit)
            if (driver != null) {
                put("supplied_driver_name", driver.name.trim())
                put("supplied_license_number", driver.license.trim())
            }
        }
    }

    override suspend fun bookings(): List<Booking> {
        val bookings = mutableListOf<Booking>()
        var cursor: Long? = null
        while (true) {
            val page = read<BookingRow>("rental_bookings") {
                parameter("select", BOOKING_FIELDS)
                cursor?.let { parameter("id", "lt.$it") }
                parameter("order", "id.desc")
                parameter("limit", PAGE_SIZE)
            }
            if (page.isEmpty()) return bookings
            bookings.addAll(page.map(BookingRow::toBooking))
            cursor = page.last().id
        }
    }

    override suspend fun booking(id: Long): BookingDetails {
        val row = read<BookingDetailRow>("rental_bookings") {
            parameter("select", "$BOOKING_FIELDS,pickup_address,daily_rate,daily_insurance,driver_name,license_number")
            parameter("id", "eq.$id")
        }.single()
        val period = period(row.startsOn, row.endsOn)
        return BookingDetails(
            Booking(row.id, row.make, row.model, period, row.cancelledAt != null),
            row.address,
            RentalPrice(row.dailyRate, row.dailyInsurance, period.days),
            RentalDriver(row.driverName, row.licenseNumber),
        )
    }

    override suspend fun cancelBooking(id: Long) {
        rpc("cancel_rental_booking") { put("booking_id", id) }
    }

    private suspend inline fun <reified T> read(table: String, noinline configure: HttpRequestBuilder.() -> Unit): List<T> =
        withContext(Dispatchers.IO) {
            val response = remote.request("rest/v1/$table", configure)
            response.requireSuccess()
            json.decodeFromString<List<T>>(response.bodyAsText())
        }

    private suspend fun rpc(name: String, parameters: JsonObjectBuilder.() -> Unit) {
        remote.request("rest/v1/rpc/$name") {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject(parameters).toString())
        }.requireSuccess()
    }

    private suspend fun HttpResponse.requireSuccess() {
        if (status.isSuccess()) return
        val body = bodyAsText()
        val error = runCatching { json.decodeFromString<ServerError>(body) }.getOrNull()
        val reason = when (error?.message) {
            "car_unavailable" -> RentalFailure.UNAVAILABLE
            "invalid_rental_dates" -> RentalFailure.DATES
            "rental_price_changed" -> RentalFailure.PRICE_CHANGED
            "invalid_rental_driver" -> RentalFailure.DRIVER
            "booking_not_active" -> RentalFailure.INACTIVE
            else -> if (error?.code == "23P01") RentalFailure.OVERLAP else null
        }
        if (reason != null) throw RentalException(reason)
        error("Rental request failed with HTTP ${status.value}")
    }

    @Serializable
    private data class FavoriteId(@SerialName("car_id") val carId: Long)

    @Serializable
    private data class FavoriteRow(val car: CarRow)

    @Serializable
    private data class ProfileId(val id: String)

    @Serializable
    private data class BookingRow(
        val id: Long,
        val make: String,
        val model: String,
        @SerialName("starts_on") val startsOn: String,
        @SerialName("ends_on") val endsOn: String,
        @SerialName("cancelled_at") val cancelledAt: String?,
    ) {
        fun toBooking() = Booking(id, make, model, period(startsOn, endsOn), cancelledAt != null)
    }

    @Serializable
    private data class BookingDetailRow(
        val id: Long,
        val make: String,
        val model: String,
        @SerialName("starts_on") val startsOn: String,
        @SerialName("ends_on") val endsOn: String,
        @SerialName("cancelled_at") val cancelledAt: String?,
        @SerialName("pickup_address") val address: String,
        @SerialName("daily_rate") val dailyRate: Int,
        @SerialName("daily_insurance") val dailyInsurance: Int,
        @SerialName("driver_name") val driverName: String,
        @SerialName("license_number") val licenseNumber: String,
    )

    @Serializable
    private data class ServerError(val code: String, val message: String)

    private companion object {
        const val CAR_FIELDS = "id,make,model,daily_rate,transmission,fuel,seats,pickup_address"
        const val BOOKING_FIELDS = "id,make,model,starts_on,ends_on,cancelled_at"
        const val PAGE_SIZE = 100

        fun period(start: String, end: String) = RentalPeriod(LocalDate.parse(start), LocalDate.parse(end))
    }
}
