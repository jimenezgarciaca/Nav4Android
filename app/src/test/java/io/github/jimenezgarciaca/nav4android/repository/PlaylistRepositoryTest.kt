package io.github.jimenezgarciaca.nav4android.repository

import io.github.jimenezgarciaca.nav4android.subsonic.base.ApiResponse
import io.github.jimenezgarciaca.nav4android.subsonic.models.ResponseStatus
import io.github.jimenezgarciaca.nav4android.subsonic.models.SubsonicResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class PlaylistRepositoryTest {

    private fun responseWith(status: String?): Response<ApiResponse> =
        Response.success(ApiResponse().apply { subsonicResponse = SubsonicResponse().apply { this.status = status } })

    @Test
    fun okIsAccepted() {
        assertTrue(PlaylistRepository.isAccepted(responseWith(ResponseStatus.OK)))
    }

    @Test
    fun failedInsideHttp200IsRefused() {
        assertFalse("a refusal carried by a 200 must not read as a save", PlaylistRepository.isAccepted(responseWith(ResponseStatus.FAILED)))
    }

    @Test
    fun missingStatusIsRefused() {
        assertFalse(PlaylistRepository.isAccepted(responseWith(null)))
    }

    @Test
    fun httpErrorIsRefused() {
        val error = Response.error<ApiResponse>(500, "{}".toResponseBody("application/json".toMediaType()))
        assertFalse(PlaylistRepository.isAccepted(error))
    }
}
