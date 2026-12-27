package com.omnilog.app.data.repo

import com.omnilog.app.data.db.BodyWeightEntity
import com.omnilog.app.data.db.ProfileDao
import com.omnilog.app.data.db.ProfileEntity
import com.omnilog.app.data.db.WeightDao
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileRepository @Inject constructor(private val profiles: ProfileDao, private val weights: WeightDao) {
    val profile = profiles.observe()
    suspend fun save(profile: ProfileEntity) = profiles.save(profile)

    fun latestWeight(upTo: LocalDate) = weights.latestUpTo(upTo.toEpochDay())
    fun weightPerDay(from: LocalDate, to: LocalDate) = weights.perDay(from.toEpochDay(), to.toEpochDay())
    suspend fun saveWeight(day: LocalDate, kg: Double) =
        weights.save(BodyWeightEntity(day.toEpochDay(), kg, System.currentTimeMillis()))
    suspend fun deleteWeight(day: LocalDate) = weights.delete(day.toEpochDay())
}
