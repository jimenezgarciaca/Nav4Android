package io.github.jimenezgarciaca.nav4android.ui.login

import android.Manifest
import android.content.Intent
import android.webkit.URLUtil
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.interfaces.SystemCallback
import io.github.jimenezgarciaca.nav4android.model.Server
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.SystemRepository
import io.github.jimenezgarciaca.nav4android.subsonic.utils.CacheUtil
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.nav.Page
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.CredentialCipher
import io.github.jimenezgarciaca.nav4android.util.CustomHeaders
import io.github.jimenezgarciaca.nav4android.util.LocalNetworkUtil
import io.github.jimenezgarciaca.nav4android.viewmodel.ServerViewModel
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

/**
 * Editor de servidores (R4d, antes LoginActivity con tres páginas): elegir uno guardado o «nuevo»,
 * sus datos, certificado de cliente y cabeceras propias opcionales; Probar (mantener pulsado entra
 * con el guardado sin probar), Eliminar y Guardar. La contraseña y las cabeceras se guardan cifradas.
 */
@UnstableApi
class ServerEditorPage : Page() {
    private lateinit var viewModel: ServerViewModel
    private var selected by mutableStateOf<Server?>(null)
    private var name by mutableStateOf("")
    private var user by mutableStateOf("")
    private var password by mutableStateOf("")
    private var address by mutableStateOf("")
    private var certOn by mutableStateOf(false)
    private var cert by mutableStateOf("")
    private var headersOn by mutableStateOf(false)
    private var headers by mutableStateOf("")
    private var error by mutableStateOf<Field?>(null)
    private var errorText by mutableStateOf("")
    private var testing by mutableStateOf(false)
    private var httpWarning by mutableStateOf(false)
    private var menu by mutableStateOf(false)

    private enum class Field { NAME, USER, PASSWORD, ADDRESS, HEADERS }

    override fun onCreate() {
        viewModel = ViewModelProvider(viewModelStoreOwner)[ServerViewModel::class.java]
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    override fun Content() {
        val servers by viewModel.allServers.observeAsState()
        // Con el servidor en la red local (Android 17+) se pide el permiso antes de probar; si se
        // deniega, la prueba se hace igualmente y mostrará el error de red.
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { runConnectionTest() }
        ScreenTheme {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { activity.navController.navigateUp() }) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
                    }
                    Text(stringResource(R.string.la_appbar_server_title), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = 8.dp))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val newLabel = stringResource(R.string.la_server_new)
                    ExposedDropdownMenuBox(expanded = menu, onExpandedChange = { menu = it }) {
                        OutlinedTextField(selected?.serverName ?: newLabel, {}, readOnly = true, singleLine = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menu) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable))
                        ExposedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(newLabel) }, onClick = { select(null); menu = false })
                            servers.orEmpty().forEach { server ->
                                DropdownMenuItem(text = { Text(server.serverName.orEmpty()) }, onClick = { select(server); menu = false })
                            }
                        }
                    }
                    Field(name, { name = it }, R.string.la_server_field_server_name, Field.NAME)
                    Field(user, { user = it }, R.string.la_server_field_server_user, Field.USER)
                    Field(password, { password = it }, R.string.la_server_field_server_pass, Field.PASSWORD, password = true)
                    Field(address, { address = it }, R.string.la_server_field_server_url, Field.ADDRESS, keyboard = KeyboardType.Uri)
                    SwitchRow(R.string.la_server_switch_cert, certOn) { on ->
                        certOn = on
                        cert = if (on) selected?.clientCert.orEmpty() else ""
                    }
                    if (certOn) OutlinedTextField(cert, { cert = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.la_server_field_server_cert)) })
                    SwitchRow(R.string.la_server_switch_headers, headersOn) { on ->
                        headersOn = on
                        // Apagarlo quita las cabeceras al guardar.
                        headers = if (on) CredentialCipher.decrypt(selected?.customHeaders).orEmpty() else ""
                    }
                    if (headersOn) Field(headers, { headers = it }, R.string.la_server_field_server_headers, Field.HEADERS, singleLine = false)
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val saved = selected
                    // Botón propio: mantener pulsado entra sin probar, y OutlinedButton no admite pulsación larga.
                    val canTest = saved != null && !testing
                    Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(CircleShape)
                        .border(1.dp, if (canTest) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), CircleShape)
                        .combinedClickable(enabled = canTest,
                            onClick = {
                                if (!validate()) return@combinedClickable
                                if (LocalNetworkUtil.needsPermission(requireContext(), address)) permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                                else runConnectionTest()
                            },
                            onLongClick = { saved?.let(::enterWithoutTest) }),
                        contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.la_server_button_test), style = MaterialTheme.typography.labelLarge,
                            color = if (canTest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                    }
                    OutlinedButton(onClick = ::delete, enabled = saved != null, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.la_server_button_delete))
                    }
                    Button(onClick = ::onSave, modifier = Modifier.weight(1f)) {
                        Text(stringResource(if (saved == null) R.string.la_server_button_create else R.string.la_server_button_update))
                    }
                }
            }
            if (httpWarning) AlertDialog(
                onDismissRequest = { httpWarning = false },
                title = { Text(stringResource(R.string.la_server_http_warning_title)) },
                text = { Text(stringResource(R.string.la_server_http_warning_message)) },
                confirmButton = { TextButton(onClick = { httpWarning = false; save() }) { Text(stringResource(R.string.la_server_http_warning_continue)) } },
                dismissButton = { TextButton(onClick = { httpWarning = false }) { Text(stringResource(R.string.la_server_http_warning_cancel)) } },
            )
        }
    }

    @Composable
    private fun Field(value: String, onChange: (String) -> Unit, label: Int, field: Field, password: Boolean = false,
                      keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true) {
        val isError = error == field
        OutlinedTextField(value, { onChange(it); if (isError) error = null }, Modifier.fillMaxWidth(), singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            label = { Text(stringResource(label)) }, isError = isError,
            supportingText = if (isError) { { Text(errorText) } } else null,
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard))
    }

    @Composable
    private fun SwitchRow(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }

    private fun select(server: Server?) {
        selected = server
        error = null
        name = server?.serverName.orEmpty()
        user = server?.username.orEmpty()
        password = server?.let { CredentialCipher.decrypt(it.password) }.orEmpty()
        address = server?.address.orEmpty()
        cert = server?.clientCert.orEmpty()
        certOn = cert.isNotEmpty()
        headers = server?.let { CredentialCipher.decrypt(it.customHeaders) }.orEmpty()
        headersOn = headers.isNotBlank()
    }

    private fun validate(): Boolean {
        val empty = getString(R.string.la_server_field_server_empty_error)
        val fail = when {
            name.isEmpty() -> Field.NAME to empty
            user.isEmpty() -> Field.USER to empty
            password.isEmpty() -> Field.PASSWORD to empty
            address.isEmpty() -> Field.ADDRESS to empty
            !URLUtil.isValidUrl(address) || address.toHttpUrlOrNull() == null -> Field.ADDRESS to getString(R.string.la_server_field_server_url_error)
            headersOn -> CustomHeaders.invalidLineNumbers(headers).firstOrNull()
                ?.let { Field.HEADERS to getString(R.string.error_custom_headers_invalid, it.toString()) }
            else -> null
        }
        error = fail?.first
        errorText = fail?.second.orEmpty()
        return fail == null
    }

    private fun onSave() {
        if (!validate()) return
        // HTTP fuera de la red local: usuario y token viajan en claro en cada petición.
        val url = address.trim().toHttpUrlOrNull()
        if (url != null && !url.isHttps && !LocalNetworkUtil.isLocalUrl(address)) {
            httpWarning = true
            return
        }
        save()
    }

    private fun save() {
        val existing = selected
        // Id aleatorio para uno nuevo: con número de filas + 1 y REPLACE, borrar uno y añadir otro sobrescribía el siguiente.
        val server = formServer(existing?.serverId ?: UUID.randomUUID().toString())
        if (existing == null) viewModel.insertServer(server) else viewModel.updateServer(server)
        toast(if (existing == null) R.string.la_server_toast_created else R.string.la_server_toast_updated)
        select(null)
    }

    private fun delete() {
        val server = selected ?: return
        viewModel.deleteServer(server)
        select(null)
        toast(R.string.la_server_toast_deleted)
    }

    /** El servidor tal como está escrito en el formulario. */
    private fun formServer(serverId: String): Server = Server(
        serverId = serverId,
        serverName = name,
        username = user,
        password = CredentialCipher.encrypt(password) ?: "",
        address = address,
        // La columna sigue en la tabla por el esquema de Room, pero ya no se usa.
        localAddress = null,
        timestamp = System.currentTimeMillis(),
        isLowSecurity = false,
        clientCert = if (certOn) cert else "",
        customHeaders = CredentialCipher.encrypt(headers.trim().ifEmpty { null }),
    )

    // Se prueba lo escrito en el formulario, no la fila guardada: así se comprueba un cambio antes de guardarlo.
    private fun runConnectionTest() {
        val server = selected ?: return
        testing = true
        toast(R.string.la_server_toast_connection_testing)
        SystemRepository().checkUserCredential(App.getSubsonicClientInstance(formServer(server.serverId)), object : SystemCallback {
            override fun onNetworkFailure(exception: Exception) = result(R.string.la_server_toast_connection_error, exception.message)

            override fun onError(exception: Exception) {
                // El servidor contestó, así que no es un fallo de red; sin red, la caché crea su propio 504 que llega aquí.
                result(if (CacheUtil.isConnected()) R.string.la_server_toast_connection_failure else R.string.la_server_toast_connection_error,
                    exception.message)
            }

            override fun onSuccess(password: String?, token: String?, salt: String?) = result(R.string.la_server_toast_connection_success, null)
        })
    }

    private fun result(messageId: Int, detail: String?) {
        testing = false
        if (!isAdded) return
        val message = getString(messageId) + if (detail == null) "" else "\n" + detail
        Toast.makeText(activity, message, if (detail == null) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
    }

    /**
     * Entra con el servidor guardado sin probarlo. Se rehace la actividad: con sesión iniciada (atajo
     * del lanzador) aún tendría los datos de la anterior.
     */
    private fun enterWithoutTest(server: Server) {
        App.signIn(server)
        PlaylistRepository().refreshAllPlaylists()
        activity.startActivity(Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        activity.finish()
    }

    private fun toast(id: Int) = Toast.makeText(activity, id, Toast.LENGTH_SHORT).show()
}
