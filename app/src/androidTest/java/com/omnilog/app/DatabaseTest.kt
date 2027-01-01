package com.omnilog.app

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.omnilog.app.data.db.FoodEntryEntity
import com.omnilog.app.data.db.MigrationException
import com.omnilog.app.data.db.OmnilogDatabase
import com.omnilog.app.data.db.SqlMigration
import com.omnilog.app.data.db.SqlMigrator
import com.omnilog.app.data.db.StepSensorStateEntity
import com.omnilog.app.data.db.WorkoutSetEntity
import com.omnilog.app.data.settings.SecretCipher
import com.omnilog.app.di.AppModule
import com.omnilog.app.domain.EntrySource
import com.omnilog.app.domain.FoodSource
import com.omnilog.app.domain.Meal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val DB = "test.db"

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: OmnilogDatabase

    @Before fun open() { context.deleteDatabase(DB); db = AppModule.openDatabase(context, DB) }
    @After fun close() { db.close(); context.deleteDatabase(DB) }

    /** The first query makes Room compare every entity with the tables the SQL files created. */
    @Test fun sqlSchemaMatchesEntitiesAndSurvivesReopening() = runTest {
        db.weightDao().save(com.omnilog.app.data.db.BodyWeightEntity(1, 80.5, 0))
        db.close()
        db = AppModule.openDatabase(context, DB)
        assertEquals(80.5, db.weightDao().latestUpTo(5).first()!!.weightKg, 0.0)
        assertNull(db.weightDao().latestUpTo(0).first())
    }

    @Test fun updatingFromTheFirstVersionKeepsTheCalorieGoalForBothKindsOfDays() = runTest {
        db.close()
        context.deleteDatabase(DB)
        BundledSQLiteDriver().open(context.getDatabasePath(DB).path).use { old ->
            SqlMigrator(SqlMigration.fromAssets(context.assets).filter { it.version == 1 }).migrate(old)
            old.execSQL("INSERT INTO profile VALUES (1, 180, 1996, 'MALE', 'LIGHT', 'MAINTAIN', 2100, 150, 220, 65, 9000)")
            old.execSQL("INSERT INTO workout (day, plan_name, created_at) VALUES (5, 'Push', 0)")
        }
        db = AppModule.openDatabase(context, DB)
        val profile = db.profileDao().observe().first()!!
        assertEquals(listOf(2100, 2100, 9000), listOf(profile.kcalGoal, profile.trainingKcalGoal, profile.stepGoal))
        val workout = db.trainingDao().workouts(5).first().single()
        assertEquals(listOf("Push", "", null), listOf(workout.planName, workout.note, workout.burnedKcal))
        db.profileDao().save(profile.copy(trainingKcalGoal = 2500))
        assertEquals(2500, db.profileDao().observe().first()!!.kcalGoal(trainingDay = true))
    }

    @Test fun updatingAddsEarlierAiFoodToTheHistory() = runTest {
        db.close()
        context.deleteDatabase(DB)
        BundledSQLiteDriver().open(context.getDatabasePath(DB).path).use { old ->
            SqlMigrator(SqlMigration.fromAssets(context.assets).filter { it.version <= 2 }).migrate(old)
            fun entry(source: String, name: String, amount: Int?, kcal: Int, at: Int) = old.execSQL(
                "INSERT INTO food_entry (day, meal, source, name, amount_g, kcal, protein_g, carbs_g, fat_g, created_at) " +
                    "VALUES (1, 'LUNCH', '$source', '$name', $amount, $kcal, 10, 20, 5, $at)",
            )
            entry("AI", "Döner", 400, 800, 1)
            entry("AI", "DÖNER ", 200, 500, 3)
            entry("AI", "Döner", 100, 100, 2)
            entry("AI", "Soup", null, 90, 4)
            entry("MANUAL", "Cake", 100, 350, 5)
        }
        db = AppModule.openDatabase(context, DB)
        val food = db.foodDao().recent("").first().single()
        assertEquals(listOf("DÖNER", "döner", FoodSource.AI), listOf(food.name, food.externalId, food.source))
        assertEquals(listOf(250.0, 5.0, 10.0, 2.5, 200.0), listOf(food.kcal, food.protein, food.carbs, food.fat, food.lastAmountG))
        assertEquals(listOf(food.id, food.id, food.id, null, null), db.foodDao().entries(1).first().sortedBy { it.id }.map { it.foodId })
    }

    @Test fun newTrainingStartsWithThePreviousSets() = runTest {
        val dao = db.trainingDao()
        val push = dao.savePlan(null, "Push", listOf("Bench press", "Dips"), 0)
        val first = dao.startWorkout(push, 10, 1)
        assertTrue(dao.setsOfWorkout(first).first().isEmpty())
        val bench = dao.exerciseByName("bench PRESS")!!.id
        dao.insertSets(listOf(8 to 80.0, 6 to 82.5).mapIndexed { i, (r, w) -> WorkoutSetEntity(workoutId = first, exerciseId = bench, position = i, reps = r, weightKg = w) })

        val second = dao.startWorkout(push, 12, 2)
        assertEquals(listOf(8 to 80.0, 6 to 82.5), dao.setsOfWorkout(second).first().map { it.reps to it.weightKg })

        // Changing the copy leaves the original alone, and the next training copies the latest one.
        dao.updateSet(dao.setsOfWorkout(second).first()[0].id, 9, 80.0)
        assertEquals(8, dao.setsOfWorkout(first).first()[0].reps)
        assertEquals(9, dao.setsOfWorkout(dao.startWorkout(push, 14, 3)).first()[0].reps)

        // Volume overall, per plan and per exercise.
        assertEquals(8 * 80.0 + 6 * 82.5, dao.volumePerDay(10, 10, null, null).first().single().value, 0.001)
        assertEquals(3, dao.volumePerDay(0, 99, push, bench).first().size)
        assertTrue(dao.volumePerDay(0, 99, push + 1, null).first().isEmpty())
    }

    @Test fun notesAndBurnedCaloriesAreKeptPerTrainingAndSummedPerDay() = runTest {
        val dao = db.trainingDao()
        val plan = dao.savePlan(null, "Legs", listOf("Squat"), 0)
        val first = dao.startWorkout(plan, 1, 0)
        val second = dao.startWorkout(plan, 1, 1)
        dao.startWorkout(plan, 2, 2)
        assertEquals(mapOf(1L to null, 2L to null), dao.trainingDays(0, 9).first().associate { it.day to it.burned })

        dao.updateNote(first, "20 min cycling")
        dao.updateBurned(first, 300, "Assumed 60 minutes.")
        dao.updateBurned(second, 50, "")
        assertEquals(mapOf(1L to 350, 2L to null), dao.trainingDays(0, 9).first().associate { it.day to it.burned })
        val saved = dao.workout(first).first()!!
        assertEquals(listOf("20 min cycling", 300, "Assumed 60 minutes."), listOf(saved.note, saved.burnedKcal, saved.burnedNote))

        dao.updateBurned(first, null, "")
        dao.updateBurned(second, null, "")
        assertNull(dao.trainingDays(1, 1).first().single().burned)
        assertEquals("20 min cycling", dao.workout(first).first()!!.note)
        // The next training starts without them.
        assertEquals("", dao.workout(dao.startWorkout(plan, 3, 3)).first()!!.note)
    }

    @Test fun aCopiedTrainingHasTheSameSetsAndNotesButNoEstimate() = runTest {
        val dao = db.trainingDao()
        assertNull(dao.latestTrainingDay(5).first())
        val plan = dao.savePlan(null, "Push", listOf("Bench press", "Dips"), 0)
        val old = dao.startWorkout(plan, 3, 0)
        val (bench, dips) = dao.exercisesOf(plan).map { it.exerciseId }
        dao.insertSets(
            listOf(Triple(dips, 12, 0.0), Triple(bench, 8, 61.25), Triple(bench, 6, 65.0))
                .mapIndexed { i, (e, r, w) -> WorkoutSetEntity(workoutId = old, exerciseId = e, position = i, reps = r, weightKg = w) },
        )
        dao.updateNote(old, "Short breaks")
        dao.updateBurned(old, 300, "x")
        // A newer training of the same plan must not get in the way.
        val newer = dao.startWorkout(plan, 8, 1)
        dao.setsOfWorkout(newer).first().forEach { dao.updateSet(it.id, 1, 1.0) }

        val copy = dao.copyWorkout(old, 10, 2)
        fun rows(sets: List<com.omnilog.app.data.db.SetRow>) = sets.map { listOf(it.exerciseId, it.position, it.reps, it.weightKg) }
        assertEquals(rows(dao.setsOfWorkout(old).first()), rows(dao.setsOfWorkout(copy).first()))
        val saved = dao.workout(copy).first()!!
        assertEquals(listOf(10L, plan, "Push", "Short breaks", null, ""), listOf(saved.day, saved.planId, saved.planName, saved.note, saved.burnedKcal, saved.burnedNote))

        // Changing the copy leaves the original alone.
        dao.updateSet(dao.setsOfWorkout(copy).first()[0].id, 99, 5.0)
        assertEquals(12, dao.setsOfWorkout(old).first()[0].reps)
        assertEquals(300, dao.workout(old).first()!!.burnedKcal)
        assertEquals(listOf(8L, 3L, 10L), listOf(9L, 7L, 1L).map { dao.latestTrainingDay(it).first() })
    }

    @Test fun deletingAPlanKeepsItsTrainings() = runTest {
        val dao = db.trainingDao()
        val plan = dao.savePlan(null, "Legs", listOf("Squat"), 0)
        val workout = dao.startWorkout(plan, 1, 0)
        dao.deletePlan(plan)
        val kept = dao.workout(workout).first()!!
        assertEquals("Legs", kept.planName)
        assertNull(kept.planId)
    }

    @Test fun stepsAccumulateAndMacrosAreSummedPerDay() = runTest {
        db.stepsDao().record(mapOf(5L to 100L), StepSensorStateEntity(counter = 100, bootCount = 1, readAt = 1))
        db.stepsDao().record(mapOf(5L to 50L, 6L to 7L), StepSensorStateEntity(counter = 157, bootCount = 1, readAt = 2))
        assertEquals(listOf(150.0, 7.0), db.stepsDao().perDay(0, 9).first().map { it.value })
        assertEquals(157L, db.stepsDao().state()!!.counter)

        fun entry(kcal: Double) = FoodEntryEntity(day = 5, meal = Meal.LUNCH, foodId = null, source = EntrySource.MANUAL, name = "x", amountG = null, kcal = kcal, protein = 1.0, carbs = 2.0, fat = 3.0, createdAt = 0)
        db.foodDao().insertEntries(listOf(entry(100.0), entry(250.0)))
        assertEquals(350.0, db.foodDao().macrosPerDay(5, 5).first().single().kcal, 0.0)
    }

    @Test fun secretsAreEncryptedAndReadable() {
        val cipher = SecretCipher()
        val encrypted = cipher.encrypt("a secret")
        assertFalse(encrypted.contains("secret"))
        assertEquals("a secret", cipher.decrypt(encrypted))
        assertNull(cipher.decrypt("broken"))
    }
}

@RunWith(AndroidJUnit4::class)
class SqlMigratorTest {
    private val db: SQLiteConnection = BundledSQLiteDriver().open(":memory:")
    private val v1 = SqlMigration.parse("V1__init.sql", "CREATE TABLE a (x INTEGER); INSERT INTO a VALUES (1);")
    private val v2 = SqlMigration.parse("V2__more.sql", "ALTER TABLE a ADD COLUMN y TEXT; UPDATE a SET y = 'k;eep';")
    @After fun close() = db.close()

    private fun long(sql: String) = db.prepare(sql).use { it.step(); it.getLong(0) }

    @Test fun appliesOnlyNewScriptsAndKeepsData() {
        SqlMigrator(listOf(v1)).migrate(db)
        db.execSQL("CREATE TABLE room_master_table (id INTEGER)")
        SqlMigrator(listOf(v2, v1)).migrate(db)
        SqlMigrator(listOf(v1, v2)).migrate(db)
        assertEquals(1, long("SELECT COUNT(*) FROM a WHERE y = 'k;eep'"))
        assertEquals(2, long("SELECT COUNT(*) FROM schema_history"))
        assertEquals(2, long("PRAGMA user_version"))
        assertEquals(0, long("SELECT COUNT(*) FROM sqlite_master WHERE name = 'room_master_table'"))
    }

    @Test fun rejectsChangedScriptsAndNewerDatabases() {
        SqlMigrator(listOf(v1, v2)).migrate(db)
        assertThrows(MigrationException::class.java) { SqlMigrator(listOf(v1.copy(sql = "SELECT 1"), v2)).migrate(db) }
        assertThrows(MigrationException::class.java) { SqlMigrator(listOf(v1)).migrate(db) }
    }

    @Test fun rollsBackAFailedScript() {
        val broken = SqlMigration.parse("V2__broken.sql", "CREATE TABLE b (x INTEGER); INSERT INTO nowhere VALUES (1);")
        SqlMigrator(listOf(v1)).migrate(db)
        assertThrows(MigrationException::class.java) { SqlMigrator(listOf(v1, broken)).migrate(db) }
        assertEquals(1, long("PRAGMA user_version"))
        assertEquals(0, long("SELECT COUNT(*) FROM sqlite_master WHERE name = 'b'"))
    }
}
