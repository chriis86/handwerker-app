package de.handwerker.app.data

import kotlinx.serialization.Serializable

/** Typ-Namen, wie sie auch der Server kennt */
object T {
    const val CUSTOMER = "customer"
    const val JOB = "job"
    const val TIME = "time"
    const val ITEM = "item"
    const val STOCK = "stock"
    const val PHOTO = "photo"
    const val MEASURE = "measure"
    const val APPOINTMENT = "appointment"
    const val MESSAGE = "message"
}

@Serializable
data class Customer(
    val id: String,
    val name: String = "",
    val company: String = "",
    val street: String = "",
    val zip: String = "",
    val city: String = "",
    val phone: String = "",
    val email: String = "",
    val contactPerson: String = "",
    val contactPhone: String = "",
    val notes: String = "",
) {
    val displayName: String get() = when {
        company.isNotBlank() && name.isNotBlank() -> "$company ($name)"
        company.isNotBlank() -> company
        else -> name.ifBlank { "(ohne Namen)" }
    }
    val address: String get() = listOf(street, listOf(zip, city).filter { it.isNotBlank() }.joinToString(" "))
        .filter { it.isNotBlank() }.joinToString(", ")
}

enum class JobStatus(val label: String) {
    ANFRAGE("Anfrage"),
    GEPLANT("Geplant"),
    IN_ARBEIT("In Arbeit"),
    ERLEDIGT("Erledigt"),
    ABGERECHNET("Abgerechnet"),
}

@Serializable
data class Job(
    val id: String,
    val number: String = "",
    val title: String = "",
    val customerId: String? = null,
    val address: String = "",
    val status: String = JobStatus.ANFRAGE.name,
    val description: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val createdBy: String = "",
) {
    val statusEnum: JobStatus get() = runCatching { JobStatus.valueOf(status) }.getOrDefault(JobStatus.ANFRAGE)
}

@Serializable
data class TimeEntry(
    val id: String,
    val jobId: String? = null,
    val userId: String = "",
    val userName: String = "",
    val date: String = "",
    val from: String = "",
    val to: String = "",
    val pauseMin: Int = 0,
    val minutes: Int = 0,
    val activity: String = "",
)

@Serializable
data class Item(
    val id: String,
    val name: String = "",
    val articleNo: String = "",
    val unit: String = "Stk",
    val minStock: Double = 0.0,
    val location: String = "",
    val notes: String = "",
    val supply: String = SupplyStatus.NICHT_BESORGT.name,
) {
    val supplyEnum: SupplyStatus get() = runCatching { SupplyStatus.valueOf(supply) }.getOrDefault(SupplyStatus.NICHT_BESORGT)
}

enum class SupplyStatus(val label: String) {
    BESORGT("Besorgt"),
    NICHT_BESORGT("Noch nicht besorgt"),
    BESTELLEN("Muss bestellt werden"),
}

/** Lagerbewegung: positiv = Zugang, negativ = Entnahme/Verbrauch */
@Serializable
data class StockMove(
    val id: String,
    val itemId: String? = null,
    val name: String = "",      // für freies Material ohne Lagerartikel
    val unit: String = "",
    val qty: Double = 0.0,
    val jobId: String? = null,
    val note: String = "",
    val date: String = "",
    val userName: String = "",
)

@Serializable
data class Photo(
    val id: String,
    val jobId: String? = null,
    val note: String = "",
    val date: String = "",
    val userName: String = "",
)

@Serializable
data class Measure(
    val id: String,
    val jobId: String? = null,
    val title: String = "",
    val a: Double? = null,   // Länge
    val b: Double? = null,   // Breite
    val c: Double? = null,   // Höhe
    val count: Double = 1.0,
    val unit: String = "m²",
    val note: String = "",
    val createdAt: Long = 0,
) {
    val result: Double get() {
        val dims = listOfNotNull(a, b, c).filter { it != 0.0 }
        val base = if (dims.isEmpty()) 1.0 else dims.reduce { x, y -> x * y }
        return base * count
    }
}

@Serializable
data class Appointment(
    val id: String,
    val title: String = "",
    val jobId: String? = null,
    val date: String = "",
    val start: String = "",
    val durationMin: Int = 60,
    val assignees: List<String> = emptyList(),
    val notes: String = "",
)

@Serializable
data class UserInfo(
    val id: String,
    val username: String,
    val displayName: String,
    val active: Boolean = true,
)

@Serializable
data class Message(
    val id: String,
    val text: String = "",
    val userId: String = "",
    val userName: String = "",
    val createdAt: Long = 0,
)
