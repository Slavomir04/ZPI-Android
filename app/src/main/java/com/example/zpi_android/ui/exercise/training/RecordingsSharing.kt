package com.example.zpi_android.ui.exercise.training

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.zpi_android.data.diagnostics.RecordingsFileProvider
import java.io.File

/** Opens the system share sheet for recordings of sets, e.g. to send them by e-mail or save them on a drive. */
fun shareRecordings(context: Context, files: List<File>) {
    if (files.isEmpty()) return
    val authority = RecordingsFileProvider.authority(context.packageName)
    val uris = files.map { FileProvider.getUriForFile(context, authority, it) }
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    intent.type = "text/csv"
    intent.clipData = ClipData.newRawUri("Nagrania serii", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Udostępnij nagrania serii"))
}
