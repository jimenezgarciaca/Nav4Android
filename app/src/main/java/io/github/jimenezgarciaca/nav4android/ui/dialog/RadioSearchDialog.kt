package io.github.jimenezgarciaca.nav4android.ui.dialog

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.util.UnstableApi
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.glide.CustomGlideRequest
import io.github.jimenezgarciaca.nav4android.radiobrowser.RadioBrowserClient
import io.github.jimenezgarciaca.nav4android.radiobrowser.RadioBrowserCountry
import io.github.jimenezgarciaca.nav4android.radiobrowser.RadioBrowserStation
import io.github.jimenezgarciaca.nav4android.ui.nav.Overlay
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * Directorio de emisoras (Radio Browser): busca por nombre, por país o por los dos. «Usar» pasa la
 * emisora al editor y cierra. Los países se piden una vez y se guardan mientras dure la app.
 */
@UnstableApi
class RadioSearchDialog : Overlay() {
    var initialQuery: String = ""
    var onPick: ((RadioBrowserStation) -> Unit)? = null

    private var query by mutableStateOf("")
    private var country by mutableStateOf("")
    private var queryError by mutableStateOf(false)
    private var countryMenu by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var results by mutableStateOf<List<RadioBrowserStation>?>(null)

    override fun onCreate(): Boolean {
        query = initialQuery
        loadCountries()
        if (query.isNotEmpty()) search()
        return true
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        AlertDialog(
            onDismissRequest = ::dismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier.padding(horizontal = 16.dp),
            title = { Text(stringResource(R.string.radio_editor_search_directory)) },
            text = {
                Column {
                    OutlinedTextField(query, { query = it; queryError = false }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.radio_search_hint)) }, isError = queryError,
                        supportingText = if (queryError) { { Text(stringResource(R.string.radio_search_empty_query)) } } else null)
                    val filtered = countries.filter { country.isBlank() || it.contains(country.trim(), ignoreCase = true) }.take(50)
                    ExposedDropdownMenuBox(expanded = countryMenu && filtered.isNotEmpty(), onExpandedChange = { countryMenu = it },
                        modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedTextField(country, { country = it; countryMenu = true },
                            Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable), singleLine = true,
                            label = { Text(stringResource(R.string.radio_search_country_hint)) },
                            trailingIcon = {
                                if (country.isNotEmpty()) IconButton(onClick = { country = "" }) {
                                    Icon(painterResource(R.drawable.ic_close), contentDescription = null)
                                } else ExposedDropdownMenuDefaults.TrailingIcon(countryMenu)
                            })
                        ExposedDropdownMenu(expanded = countryMenu && filtered.isNotEmpty(), onDismissRequest = { countryMenu = false }) {
                            filtered.forEach { name ->
                                DropdownMenuItem(text = { Text(name) }, onClick = { country = name; countryMenu = false })
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp).padding(top = 12.dp), contentAlignment = Alignment.Center) {
                        val list = results
                        when {
                            loading && list.isNullOrEmpty() -> CircularProgressIndicator()
                            list != null && list.isEmpty() -> Text(stringResource(R.string.radio_search_no_results),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            list != null -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(list) { station -> StationRow(station) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = ::onSearchClick) { Text(stringResource(R.string.radio_search_button)) } },
            dismissButton = { TextButton(onClick = ::dismiss) { Text(stringResource(R.string.radio_editor_dialog_negative_button)) } },
        )
    }

    @OptIn(ExperimentalGlideComposeApi::class)
    @Composable
    private fun StationRow(station: RadioBrowserStation) {
        val context = LocalContext.current
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val favicon = station.favicon
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                if (!favicon.isNullOrEmpty()) {
                    GlideImage(model = favicon, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(40.dp),
                        requestBuilderTransform = { it.apply(CustomGlideRequest.createRequestOptions(context, favicon, CustomGlideRequest.ResourceType.Radio)) })
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(station.name.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val details = listOfNotNull(station.country?.takeIf { it.isNotEmpty() }, station.codec?.takeIf { it.isNotEmpty() },
                    station.bitrate.takeIf { it > 0 }?.let { "$it kbps" }).joinToString(" · ")
                if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = { onPick?.invoke(station); dismiss() }) { Text(stringResource(R.string.radio_search_use)) }
        }
    }

    private fun onSearchClick() {
        if (query.isBlank() && country.isBlank()) {
            queryError = true
            return
        }
        countryMenu = false
        search()
    }

    private fun search() {
        val q = query.trim()
        val c = country.trim()
        val client = RadioBrowserClient.getInstance()
        val call = when {
            q.isNotEmpty() && c.isNotEmpty() -> client.searchAdvanced(q, c, null, null)
            c.isNotEmpty() -> client.searchByCountryExact(c)
            else -> client.searchByName(q)
        }
        loading = true
        val appContext = main.applicationContext
        call.enqueue(object : Callback<List<RadioBrowserStation>> {
            override fun onResponse(call: Call<List<RadioBrowserStation>>, response: Response<List<RadioBrowserStation>>) {
                loading = false
                results = if (response.isSuccessful) response.body().orEmpty() else emptyList()
            }

            override fun onFailure(call: Call<List<RadioBrowserStation>>, t: Throwable) {
                loading = false
                results = emptyList()
                Toast.makeText(appContext, appContext.getString(R.string.radio_search_error, t.message), Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun loadCountries() {
        if (countries.isNotEmpty()) return
        RadioBrowserClient.getInstance().getCountries().enqueue(object : Callback<List<RadioBrowserCountry>> {
            override fun onResponse(call: Call<List<RadioBrowserCountry>>, response: Response<List<RadioBrowserCountry>>) {
                val list = response.body() ?: return
                countries = list.filter { it.stationCount > 0 }.mapNotNull { it.name }.sortedWith(String.CASE_INSENSITIVE_ORDER)
            }

            override fun onFailure(call: Call<List<RadioBrowserCountry>>, t: Throwable) {}
        })
    }

    private companion object {
        var countries by mutableStateOf<List<String>>(emptyList())
    }
}
