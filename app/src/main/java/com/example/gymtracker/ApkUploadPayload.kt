package com.example.gymtracker

import android.util.Base64
import android.util.Base64OutputStream
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

/** Writes the JSON body in bounded memory; the caller owns both streams. */
internal fun writeApkUploadPayload(input: InputStream, output: OutputStream, message: String, branch: String) {
    val header = "{\"message\":${JSONObject.quote(message)},\"branch\":${JSONObject.quote(branch)},\"content\":\""
    output.write(header.toByteArray(Charsets.UTF_8))
    Base64OutputStream(output, Base64.NO_WRAP or Base64.NO_CLOSE).use { encoded -> input.copyTo(encoded) }
    output.write("\"}".toByteArray(Charsets.UTF_8))
}
