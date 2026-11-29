package com.example.zpi_android.data.diagnostics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Recordings of sets for diagnostics, kept in the files of the app until deleted and excluded from its backup.
 * Whether sets are recorded is remembered on the phone.
 */
@Singleton
class SetRecordings @Inject constructor(@ApplicationContext private val context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    var isEnabled: Boolean
        get() = preferences.getBoolean(KEY_ENABLED, false)
        set(value) = preferences.edit().putBoolean(KEY_ENABLED, value).apply()

    fun files(): List<File> = directory().listFiles { file -> file.extension == EXTENSION }.orEmpty().sortedBy { it.name }

    fun deleteAll() {
        files().forEach { it.delete() }
    }

    /** Starts recording set [setNumber] in a new file named after the time it starts. */
    fun start(setNumber: Int): SetRecorder {
        val now = LocalDateTime.now()
        val file = File(directory(), "seria-${now.format(FILE_TIME)}-$setNumber.$EXTENSION")
        return SetRecorder(
            file,
            header = listOf(
                "seria $setNumber, ${now.format(HEADER_TIME)}",
                "zegar: epoch_ms=${System.currentTimeMillis()}, elapsed_realtime_us=${SystemClock.elapsedRealtimeNanos() / 1_000}",
                "telefon: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            ),
        )
    }

    private fun directory(): File = File(context.filesDir, DIRECTORY).apply { mkdirs() }

    private companion object {
        const val PREFERENCES = "diagnostics"
        const val KEY_ENABLED = "record_sets"

        /** Shared through the FileProvider, see res/xml/recordings_paths.xml. */
        const val DIRECTORY = "recordings"
        const val EXTENSION = "csv"
        val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
        val HEADER_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
