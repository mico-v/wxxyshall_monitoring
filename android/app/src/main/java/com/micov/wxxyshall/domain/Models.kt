package com.micov.wxxyshall.domain

import kotlinx.serialization.Serializable

const val DEFAULT_BASE_URL = "https://wxxyshall.usts.edu.cn"
const val DEFAULT_FEE_ITEM_ID = 409
const val DEFAULT_APP_ID = 34
const val DEFAULT_RATE_LIMIT_PER_MINUTE = 30
const val MIN_POLL_INTERVAL_MINUTES = 15
const val DEFAULT_POLL_INTERVAL_MINUTES = 60
const val DEFAULT_LOW_BALANCE_THRESHOLD = 10.0
const val DEFAULT_DAILY_NOTIFY_TIME = "08:00"
const val MIN_RECHARGE_AMOUNT = 1.0
const val MAX_RECHARGE_AMOUNT = 500.0
const val DEFAULT_RECENT_READING_LIMIT = 20
val RECENT_READING_LIMIT_OPTIONS = listOf(10, 20, 50, 100)
const val DEFAULT_DAILY_USAGE_DAYS = 14
val DAILY_USAGE_DAYS_OPTIONS = listOf(7, 14, 30, 60)

enum class ThemeMode(val wireValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromWire(value: String?): ThemeMode =
            entries.firstOrNull { it.wireValue == value } ?: SYSTEM
    }
}

enum class ThemePalette(val wireValue: String, val label: String, val seedRgb: Long) {
    EMERALD("emerald", "翠绿", 0xFF0B6B4F),
    WALLPAPER("wallpaper", "壁纸动态", 0xFF315E8A),
    MIST("mist", "雾蓝", 0xFF477582),
    IRIS("iris", "鸢尾", 0xFF786695),
    ROSE("rose", "蔷薇", 0xFF9A6579),
    SAND("sand", "麦芽", 0xFF8B7349),
    CUSTOM("custom", "自选颜色", 0xFF0B6B4F);

    companion object {
        fun fromWire(value: String?): ThemePalette =
            entries.firstOrNull { it.wireValue == value } ?: EMERALD
    }
}

const val DEFAULT_CUSTOM_THEME_HEX = "0B6B4F"

fun normalizeHexColor(raw: String?): String? {
    val cleaned = raw?.trim()?.removePrefix("#")?.uppercase() ?: return null
    return cleaned.takeIf { it.length == 6 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } }
}

data class ThemeAppearance(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: ThemePalette = ThemePalette.EMERALD,
    val customHex: String = DEFAULT_CUSTOM_THEME_HEX,
    val pureBlackDark: Boolean = false,
)

data class SchoolSession(
    val accessToken: String,
    val refreshToken: String = "",
    val expiresIn: Int,
    val loginTime: Long,
    val sno: String,
) {
    fun expiresAtSeconds(): Long = loginTime + expiresIn

    fun secondsLeft(nowSeconds: Long = System.currentTimeMillis() / 1000): Long =
        (expiresAtSeconds() - nowSeconds).coerceAtLeast(0)

    fun isExpired(
        bufferSeconds: Long = 600,
        nowSeconds: Long = System.currentTimeMillis() / 1000,
    ): Boolean = expiresIn > 0 && expiresAtSeconds() - bufferSeconds <= nowSeconds
}

@Serializable data class Option(val value: String, val name: String)

data class Reading(
    val surplusCharge: Double?,
    val show: Map<String, String>,
    val raw: Map<String, String>,
    val epoch: Long = System.currentTimeMillis() / 1000,
    val id: Long = 0,
    val storedTotalUsage: Double? = null,
) {
    val totalUsage: Double?
        get() = storedTotalUsage ?: show["电表总用电量"]?.trim()?.toDoubleOrNull()
}

enum class ReadingSort {
    NEWEST,
    OLDEST,
}

data class ReadingTableSummary(
    val sampleCount: Int,
    val firstEpoch: Long?,
    val lastEpoch: Long?,
    val minSurplus: Double?,
    val maxSurplus: Double?,
)

@Serializable
data class RechargeOrder(
    val orderId: String,
    val tranAmount: Double,
    val actualAmount: Double?,
    val status: Int,
    val commitDate: String,
    val successDate: String,
    val payExpireDate: String,
    val payId: Int?,
    val abstracts: String,
    val feeItemId: Int?,
    val room: OrderRoom?,
)

@Serializable
data class OrderRoom(
    val campus: String,
    val building: String,
    val room: String,
    val campusId: String = "",
    val buildingId: String = "",
    val roomId: String = "",
)

data class PaymentMethod(
    val payId: Int,
    val name: String,
    val code: String,
    val noPassword: Int,
    val chooseAccount: Boolean,
)

data class PasswordMap(val uuid: String, val keys: List<Int>)

data class RoomSnapshot(
    val reading: Reading,
    val rawMap: String,
    val campusName: String,
    val buildingName: String,
    val roomName: String,
)

enum class PaymentStage {
    CREATED,
    PREPARED,
    SUBMITTING,
    SUBMITTED,
    UNKNOWN,
}

data class PendingPayment(
    val orderId: String,
    val targetKey: String,
    val roomLabel: String,
    val amount: Double,
    val method: PaymentMethod,
    val stage: PaymentStage,
    val expiresAt: Long,
    val passwordMap: PasswordMap? = null,
    val campusName: String = "",
    val buildingName: String = "",
    val roomName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val ownerAccount: String = "",
    val campus: String = "",
    val building: String = "",
    val room: String = "",
    val feeItemId: Int = DEFAULT_FEE_ITEM_ID,
)

enum class NotificationMode(val wireValue: String) {
    NONE("none"),
    ALERT("alert"),
    DAILY("daily");

    companion object {
        fun fromWire(value: String?): NotificationMode =
            entries.firstOrNull { it.wireValue == value } ?: ALERT
    }
}

data class Target(
    val key: String,
    val feeItemId: Int = DEFAULT_FEE_ITEM_ID,
    val appId: Int = DEFAULT_APP_ID,
    val campus: String,
    val building: String,
    val room: String,
    val label: String,
    val pollIntervalMinutes: Int = DEFAULT_POLL_INTERVAL_MINUTES,
    val notifyMode: NotificationMode = NotificationMode.ALERT,
    val notifyTime: String = DEFAULT_DAILY_NOTIFY_TIME,
    val lowBalanceThreshold: Double = DEFAULT_LOW_BALANCE_THRESHOLD,
    val nextDueAt: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val colorHex: String = "",
) {
    companion object {
        fun key(campus: String, building: String, room: String): String = "$campus|$building|$room"
    }
}

data class TargetDraft(
    val campus: String,
    val building: String,
    val room: String,
    val label: String,
    val pollIntervalMinutes: Int = DEFAULT_POLL_INTERVAL_MINUTES,
    val notifyMode: NotificationMode = NotificationMode.ALERT,
    val notifyTime: String = DEFAULT_DAILY_NOTIFY_TIME,
    val lowBalanceThreshold: Double = DEFAULT_LOW_BALANCE_THRESHOLD,
    val colorHex: String = "",
)

enum class SchoolErrorKind {
    CREDENTIALS,
    CHALLENGE,
    AUTH,
    UNAVAILABLE,
    BAD_RESPONSE,
    PAYMENT_UNKNOWN,
}

class SchoolException(
    val kind: SchoolErrorKind,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
