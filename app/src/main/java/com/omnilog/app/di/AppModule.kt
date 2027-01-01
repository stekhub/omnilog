package com.omnilog.app.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.omnilog.app.data.backup.BackupManager
import com.omnilog.app.data.db.MigratingDriver
import com.omnilog.app.data.db.OmnilogDatabase
import com.omnilog.app.data.db.SqlMigration
import com.omnilog.app.data.db.SqlMigrator
import com.omnilog.app.data.remote.ClaudeApi
import com.omnilog.app.data.remote.MealAnalyzer
import com.omnilog.app.data.remote.TrainingAnalyzer
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): OmnilogDatabase {
        BackupManager.applyPendingRestore(context)
        return openDatabase(context, OmnilogDatabase.FILE_NAME)
    }

    fun openDatabase(context: Context, name: String): OmnilogDatabase {
        val migrator = SqlMigrator(SqlMigration.fromAssets(context.assets))
        check(migrator.latestVersion == OmnilogDatabase.VERSION) { "OmnilogDatabase.VERSION does not match the SQL files" }
        return Room.databaseBuilder(context, OmnilogDatabase::class.java, name)
            .setDriver(MigratingDriver(BundledSQLiteDriver(), migrator))
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    @Provides fun profileDao(db: OmnilogDatabase) = db.profileDao()
    @Provides fun foodDao(db: OmnilogDatabase) = db.foodDao()
    @Provides fun stepsDao(db: OmnilogDatabase) = db.stepsDao()
    @Provides fun weightDao(db: OmnilogDatabase) = db.weightDao()
    @Provides fun trainingDao(db: OmnilogDatabase) = db.trainingDao()

    @Provides @Singleton
    fun httpClient(): HttpClient = HttpClient(OkHttp) {
        expectSuccess = true
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; coerceInputValues = true }) }
        install(HttpTimeout) { requestTimeoutMillis = 15_000; connectTimeoutMillis = 8_000 }
        install(UserAgent) { agent = "Omnilog/1.0 (Android)" }
    }

    @Provides @Singleton fun claudeApi() = ClaudeApi()
    @Provides fun mealAnalyzer(api: ClaudeApi) = MealAnalyzer(api)
    @Provides fun trainingAnalyzer(api: ClaudeApi) = TrainingAnalyzer(api)
}
