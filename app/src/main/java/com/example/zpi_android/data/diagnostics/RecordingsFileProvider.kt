package com.example.zpi_android.data.diagnostics

import androidx.core.content.FileProvider

/** Shares recordings of sets with other apps; a class of its own, so it cannot clash with a provider of a library. */
class RecordingsFileProvider : FileProvider() {
    companion object {
        fun authority(packageName: String): String = "$packageName.recordings"
    }
}
