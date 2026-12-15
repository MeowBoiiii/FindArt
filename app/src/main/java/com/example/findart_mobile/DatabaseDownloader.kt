package com.example.findart_mobile

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class DatabaseDownloader(private val context: Context) {

    // BEZ ukośnika na końcu – inaczej "$serverUrl/api/..." daje "//api/..."
    private val serverUrl = "https://gdc2845k-8001.eun1.devtunnels.ms"

    private val databaseFile = File(context.filesDir, "bwa.db")

    fun updateDatabase(): String {
        val serverInfo = getServerDatabaseInfo()

        val localVersion = if (databaseFile.exists()) {
            calculateSha256(databaseFile)
        } else {
            null
        }

        if (localVersion == serverInfo.first) {
            return "Baza danych jest aktualna."
        }

        downloadDatabase()

        val downloadedVersion = calculateSha256(databaseFile)

        if (downloadedVersion != serverInfo.first) {
            databaseFile.delete()
            throw Exception("Pobrana baza ma nieprawidłową wersję.")
        }

        return "Baza danych została zaktualizowana."
    }

    private fun getServerDatabaseInfo(): Pair<String, Long> {
        val url = URL("$serverUrl/api/version")
        Log.i("FindArt", "GET $url")

        val connection = url.openConnection() as HttpURLConnection

        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.requestMethod = "GET"
        connection.setRequestProperty("X-Tunnel-Skip-AntiPhishing-Page", "true")
        // NIE wymuszaj JSON – pozwól serwerowi wybrać format.
        connection.setRequestProperty("Accept", "*/*")
        connection.setRequestProperty("User-Agent", "FindArt/1.0")

        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""

            Log.i("FindArt", "HTTP $code, body length=${response.length}")
            Log.d("FindArt", "Body (first 500 chars): ${response.take(500)}")

            if (code !in 200..299) {
                throw Exception("Serwer zwrócił HTTP $code. Treść: ${response.take(300)}")
            }

            val json = try {
                JSONObject(response)
            } catch (e: Exception) {
                throw Exception(
                    "Serwer nie zwrócił JSON (dostałem HTML?). " +
                            "Pierwsze 300 znaków: ${response.take(300)}"
                )
            }

            return Pair(
                json.getString("version"),
                json.getLong("size")
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadDatabase() {
        val url = URL("$serverUrl/api/database")
        Log.i("FindArt", "GET $url")

        val connection = url.openConnection() as HttpURLConnection

        connection.connectTimeout = 10000
        connection.readTimeout = 30000
        connection.requestMethod = "GET"
        connection.setRequestProperty("X-Tunnel-Skip-AntiPhishing-Page", "true")

        val temporaryFile = File(context.filesDir, "bwa_temp.db")

        try {
            val code = connection.responseCode
            Log.i("FindArt", "HTTP $code (download)")

            if (code !in 200..299) {
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                throw Exception("Serwer zwrócił HTTP $code przy pobieraniu bazy. Treść: ${body.take(300)}")
            }

            connection.inputStream.use { input ->
                temporaryFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            if (temporaryFile.length() == 0L) {
                throw Exception("Pobrany plik bazy jest pusty.")
            }

            Log.i("FindArt", "Pobrano ${temporaryFile.length()} bajtów")

            if (databaseFile.exists()) {
                databaseFile.delete()
            }

            if (!temporaryFile.renameTo(databaseFile)) {
                throw Exception("Nie udało się zapisać nowej bazy.")
            }
        } finally {
            connection.disconnect()
            if (temporaryFile.exists()) {
                temporaryFile.delete()
            }
        }
    }

    private fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")

        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val bytesRead = input.read(buffer)
                if (bytesRead == -1) break
                digest.update(buffer, 0, bytesRead)
            }
        }

        return digest.digest().joinToString("") {
            "%02x".format(it)
        }
    }
}