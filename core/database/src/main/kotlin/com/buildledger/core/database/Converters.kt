package com.buildledger.core.database

import androidx.room.TypeConverter
import java.math.BigDecimal

/** Stores BigDecimal as exact text so quantities like 26.5 or 0.5 never pick up binary rounding. */
class Converters {
    @TypeConverter fun fromDecimal(value: BigDecimal?): String? = value?.toPlainString()
    @TypeConverter fun toDecimal(value: String?): BigDecimal? = value?.let(::BigDecimal)
}
