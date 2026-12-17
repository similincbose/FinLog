package dev.similin.finlog.data.backup

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add

/**
 * Google Drive's REST API, limited to the app's own hidden folder
 * (appDataFolder): the drive.appdata scope can't see or touch anything else in
 * the user's Drive, and the files don't clutter their Drive's file list.
 */
class GoogleDriveApis(private val client: HttpClient) {

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        private const val FILES_URL = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"
    }

    class DriveException(val status: Int, message: String) : Exception(message)

    @Serializable
    data class DriveFile(val id: String, val name: String)

    @Serializable
    private data class FileList(val files: List<DriveFile> = emptyList(), val nextPageToken: String? = null)

    /** Everything in the app folder, newest first. */
    suspend fun listFiles(token: String): List<DriveFile> {
        val files = mutableListOf<DriveFile>()
        var page: String? = null
        do {
            val list = client.get(FILES_URL) {
                bearerAuth(token)
                parameter("spaces", "appDataFolder")
                parameter("orderBy", "modifiedTime desc")
                parameter("fields", "nextPageToken,files(id,name)")
                parameter("pageSize", 1000)
                page?.let { parameter("pageToken", it) }
            }.checked().body<FileList>()
            files += list.files
            page = list.nextPageToken
        } while (page != null)
        return files
    }

    /**
     * Writes over the file with [existingId], or creates [name]. Resumable upload,
     * because simple and multipart uploads stop at 5 MB. One request opens the
     * upload (with the metadata that places a new file in the app folder), a
     * second sends the file.
     */
    suspend fun upload(token: String, existingId: String?, name: String, type: ContentType, content: ByteArray) {
        val start = if (existingId != null) {
            client.patch("$UPLOAD_URL/$existingId") {
                bearerAuth(token)
                parameter("uploadType", "resumable")
                header("X-Upload-Content-Type", type.toString())
                setBody(TextContent("{}", ContentType.Application.Json))
            }
        } else {
            val metadata = buildJsonObject {
                put("name", name)
                put("mimeType", type.toString())
                putJsonArray("parents") { add("appDataFolder") }
            }
            client.post(UPLOAD_URL) {
                bearerAuth(token)
                parameter("uploadType", "resumable")
                header("X-Upload-Content-Type", type.toString())
                setBody(TextContent(metadata.toString(), ContentType.Application.Json))
            }
        }
        val session = start.checked().headers[HttpHeaders.Location]
            ?: throw DriveException(start.status.value, "Drive didn't open an upload")
        client.put(session) { setBody(ByteArrayContent(content, type)) }.checked()
    }

    suspend fun download(token: String, id: String): ByteArray =
        client.get("$FILES_URL/$id") {
            bearerAuth(token)
            parameter("alt", "media")
        }.checked().body()

    suspend fun delete(token: String, id: String) {
        client.delete("$FILES_URL/$id") { bearerAuth(token) }.checked()
    }

    private suspend fun HttpResponse.checked(): HttpResponse {
        if (!status.isSuccess()) throw DriveException(status.value, bodyAsText().take(1000))
        return this
    }
}
