package com.example.zpi_android.di

import android.content.Context
import com.example.zpi_android.BuildConfig
import com.example.zpi_android.data.powersync.PowerSyncSession
import com.example.zpi_android.data.powersync.ZpiSchema
import com.example.zpi_android.data.powersync.ZpiSupabaseConnector
import com.example.zpi_android.data.powersync.auth.SupabaseAuthRepository
import com.example.zpi_android.data.powersync.sync.PowerSyncRepository
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.sync.ISyncRepository
import com.powersync.DatabaseDriverFactory
import com.powersync.PowerSyncDatabase
import com.powersync.connectors.PowerSyncBackendConnector
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
class DatabaseProvider {

    @Provides
    @Singleton
    fun provideApplicationScope(): CoroutineScope {
        return CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @Provides
    @Singleton
    fun provideSupabaseClient(): SupabaseClient {
        check(BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()) {
            "Set SUPABASE_URL and SUPABASE_ANON_KEY in local.properties, then rebuild"
        }
        return createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY) {
            install(Auth)
            install(Postgrest) { defaultSchema = "app" }
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        scope: CoroutineScope,
    ): PowerSyncDatabase {
        return PowerSyncDatabase(
            factory = DatabaseDriverFactory(context),
            schema = ZpiSchema,
            dbFilename = "zpi-powersync.db",
            scope = scope,
        )
    }

    @Provides
    @Singleton
    fun provideConnector(client: SupabaseClient): PowerSyncBackendConnector {
        check(BuildConfig.POWERSYNC_URL.isNotBlank()) { "Set POWERSYNC_URL in local.properties, then rebuild" }
        return ZpiSupabaseConnector(client, BuildConfig.POWERSYNC_URL)
    }

    @Provides
    @Singleton
    fun providePowerSyncSession(
        database: PowerSyncDatabase,
        connector: PowerSyncBackendConnector,
        @ApplicationContext context: Context,
    ): PowerSyncSession {
        return PowerSyncSession(database, connector, context)
    }

    @Provides
    @Singleton
    fun provideAuthRepository(
        client: SupabaseClient,
        session: PowerSyncSession,
        scope: CoroutineScope,
    ): IAuthRepository {
        return SupabaseAuthRepository(client, session, scope)
    }

    @Provides
    @Singleton
    fun provideSyncRepository(
        database: PowerSyncDatabase,
        scope: CoroutineScope,
    ): ISyncRepository {
        return PowerSyncRepository(database, scope)
    }
}
