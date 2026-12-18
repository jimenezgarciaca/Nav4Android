package io.github.jimenezgarciaca.nav4android.ui.login

import io.github.jimenezgarciaca.nav4android.util.CredentialCipher
import io.github.jimenezgarciaca.nav4android.util.LocalNetworkUtil
import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.URLUtil
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.databinding.FragmentLoginServerBinding
import io.github.jimenezgarciaca.nav4android.interfaces.SystemCallback
import io.github.jimenezgarciaca.nav4android.model.Server
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.SystemRepository
import io.github.jimenezgarciaca.nav4android.subsonic.utils.CacheUtil
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.util.CustomHeaders
import io.github.jimenezgarciaca.nav4android.viewmodel.ServerViewModel
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID
import com.google.android.material.dialog.MaterialAlertDialogBuilder

private const val ARG_SINGLE_PAGE_MODE = "single_page_mode"

class LoginServerFragment : Fragment() {
    private var singlePageMode: Boolean = false

    private var _binding: FragmentLoginServerBinding? = null // memory-leak safe
    private val binding // only valid between onCreateView and onDestroyView.
        get() = _binding!!
    private lateinit var serverViewModel: ServerViewModel
    private lateinit var serverList: List<Server>
    private var selectedServerPosition: Int = 0
    private var isInitialSyncDone = false

    // Con el servidor en la red local (Android 17+) se pide el permiso antes de probar la conexión;
    // si se deniega, la prueba se hace igualmente y mostrará el error de red.
    private val localNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> runConnectionTest() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            singlePageMode = it.getBoolean(ARG_SINGLE_PAGE_MODE)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLoginServerBinding.inflate(inflater, container, false)

        init()

        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null // release from memory
    }

    fun init() {
        setupServerDropdownSelector()
        initTestButton()
        initCreateOrUpdateButton()
        initDeleteButton()
        initOldLoginButton()
        initClientCertSwitch()
        initCustomHeadersSwitch()
    }

    @OptIn(UnstableApi::class)
    fun setupServerDropdownSelector() {
        serverViewModel = ViewModelProvider(this)[ServerViewModel::class.java]
        initServerListSync()
        initServerListSelector()
    }

    /**
     * Keeps the dropdown list up-to-date with changes on the database
     */
    fun initServerListSync() {

        val defaultServer = Server(
            serverId = "Unselected",
            serverName = "Add new server",
            username = "",
            password = "",
            address = "",
            localAddress = null,
            timestamp = 0,
            isLowSecurity = false,
            clientCert = "",
            customHeaders = ""
        )

        serverViewModel.allServers.observe(viewLifecycleOwner) { servers ->
            serverList = listOf(defaultServer) + servers.orEmpty()
            val adapter = ArrayAdapter(
                requireContext(),
                R.layout.item_login_server2,
                serverList.map { it.serverName }.toTypedArray()
            )
            adapter.setDropDownViewResource(R.layout.item_login_server2)
            binding.serversList.setAdapter(adapter)
            // Don't start dropdown with blank item, use the first dummy item
            if (!isInitialSyncDone && serverList.isNotEmpty()) {
                binding.serversList.setText(serverList[0].serverName, false)
                binding.createOrUpdateButton.text = getString(R.string.la_server_button_create)
                binding.deleteButton.isEnabled = false
                binding.testButton.isEnabled = false
                isInitialSyncDone = true
            }
        }
    }

    /**
     * React to server selection and trigger a custom action
     */
    fun initServerListSelector() {
        binding.serversList.setOnItemClickListener { _, _, position, _ ->
            selectedServerPosition = position
            if (position == 0) {
                onFirstServerSelected()
            } else {
                onNonFirstServerSelected(position)
            }
        }
    }

    private fun onFirstServerSelected() {
        binding.createOrUpdateButton.text = getString(R.string.la_server_button_create)
        binding.deleteButton.isEnabled = false
        binding.testButton.isEnabled = false
        binding.serverNameField.setText("")
        binding.serverUserField.setText("")
        binding.serverPasswordField.setText("")
        binding.serverPublicUrlField.setText("")
        binding.serverCertSwitch.isChecked = false
        binding.serverCertFieldContainer.visibility = View.GONE
        binding.serverCertField.setText("")
        binding.serverHeadersSwitch.isChecked = false
        binding.serverHeadersFieldContainer.visibility = View.GONE
        binding.serverHeadersField.setText("")
    }

    private fun onNonFirstServerSelected(position: Int) {
        binding.createOrUpdateButton.text = getString(R.string.la_server_button_update)
        binding.deleteButton.isEnabled = true
        binding.testButton.isEnabled = true
        binding.serverNameField.setText(serverList[position].serverName)
        binding.serverUserField.setText(serverList[position].username)
        binding.serverPasswordField.setText(CredentialCipher.decrypt(serverList[position].password))
        binding.serverPublicUrlField.setText(serverList[position].address)
        // Sin esto, guardar un servidor editado le quitaba la baja seguridad.

        /* Optional field */
        val clientCert: String? = serverList[position].clientCert
        if (!clientCert.isNullOrEmpty()) {
            binding.serverCertSwitch.isChecked = true
            binding.serverCertFieldContainer.visibility = View.VISIBLE
            binding.serverCertField.setText(clientCert)
        } else {
            binding.serverCertSwitch.isChecked = false
            binding.serverCertFieldContainer.visibility = View.GONE
            binding.serverCertField.setText("") // migrate old null to string
        }

        /* Optional field */
        val customHeaders: String? = CredentialCipher.decrypt(serverList[position].customHeaders)
        if (!customHeaders.isNullOrBlank()) {
            binding.serverHeadersSwitch.isChecked = true
            binding.serverHeadersFieldContainer.visibility = View.VISIBLE
            binding.serverHeadersField.setText(customHeaders)
        } else {
            binding.serverHeadersSwitch.isChecked = false
            binding.serverHeadersFieldContainer.visibility = View.GONE
            binding.serverHeadersField.setText("")
        }
    }

    private fun updateSelectedServer(position: Int) {
        if (position == 0) {
            onFirstServerSelected()
            selectedServerPosition = 0 // particularly for the delete button
        } else {
            onNonFirstServerSelected(position)
        }
        binding.serversList.setText(serverList[position].serverName, false)
        binding.serversList.performCompletion()
    }

    @OptIn(UnstableApi::class)
    fun initTestButton() {
        binding.testButton.setOnLongClickListener {
            App.signIn(serverList[selectedServerPosition])
            PlaylistRepository().refreshAllPlaylists()
            openMainActivity(null)
            return@setOnLongClickListener true
        }
        binding.testButton.setOnClickListener {
            testConnection()
        }
    }

    fun initDeleteButton() {
        binding.deleteButton.setOnClickListener {
            serverViewModel.deleteServer(serverList[selectedServerPosition])
            updateSelectedServer(0)
            Toast.makeText(
                context,
                getString(R.string.la_server_toast_deleted),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    @OptIn(UnstableApi::class)
    fun initOldLoginButton() {
        binding.goToLoginButton.setOnClickListener {
            openMainActivity("open_legacy_login_fragment")
        }
    }

    // Esta pantalla también se abre con sesión iniciada (atajo del lanzador): CLEAR_TASK cierra la
    // MainActivity que hubiera debajo, que aún tendría los datos de la sesión anterior.
    @OptIn(UnstableApi::class)
    private fun openMainActivity(trigger: String?) {
        val intent = Intent(requireActivity(), MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (trigger != null) putExtra("LOGIN_ACTIVITY_INTENT", trigger)
        }
        startActivity(intent)
        requireActivity().finish()
    }

    fun initClientCertSwitch() {
        binding.serverCertSwitch.setOnClickListener {
            if (binding.serverCertSwitch.isChecked) {
                binding.serverCertFieldContainer.visibility = View.VISIBLE
                // elvis operator because old configs save null
                binding.serverCertField.setText(serverList[selectedServerPosition].clientCert ?: "")
            } else {
                binding.serverCertFieldContainer.visibility = View.GONE
                binding.serverCertField.setText("")
            }
        }
    }

    fun initCustomHeadersSwitch() {
        binding.serverHeadersSwitch.setOnClickListener {
            if (binding.serverHeadersSwitch.isChecked) {
                binding.serverHeadersFieldContainer.visibility = View.VISIBLE
                binding.serverHeadersField.setText(CredentialCipher.decrypt(serverList[selectedServerPosition].customHeaders) ?: "")
            } else {
                // Turning the switch off removes the headers when the server is saved
                binding.serverHeadersFieldContainer.visibility = View.GONE
                binding.serverHeadersField.setText("")
            }
        }
    }

    fun initCreateOrUpdateButton() {

        binding.createOrUpdateButton.setOnClickListener {

            if (!inputSanitization()) return@setOnClickListener

            val address = binding.serverPublicUrlField.text.toString()
            if (isUnencryptedRemote(address)) {
                // HTTP fuera de la red local: usuario y token viajan en claro en cada petición.
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.la_server_http_warning_title)
                    .setMessage(R.string.la_server_http_warning_message)
                    .setNegativeButton(R.string.la_server_http_warning_cancel, null)
                    .setPositiveButton(R.string.la_server_http_warning_continue) { _, _ -> saveServer() }
                    .show()
                return@setOnClickListener
            }
            saveServer()
        }
    }

    /** HTTP a un host que no es de la red local (ver [LocalNetworkUtil.isLocalUrl]). */
    private fun isUnencryptedRemote(address: String): Boolean {
        val url = address.trim().toHttpUrlOrNull() ?: return false
        return !url.isHttps && !LocalNetworkUtil.isLocalUrl(address)
    }

    private fun saveServer() {
        // Id aleatorio para uno nuevo: con número de filas + 1 y REPLACE, borrar el servidor 2 y
        // añadir otro sobrescribía el 3.
        val serverId = if (selectedServerPosition == 0) {
            UUID.randomUUID().toString()
        } else {
            serverList[selectedServerPosition].serverId
        }

        val newServer = formServer(serverId)

        if (selectedServerPosition == 0) {
            serverViewModel.insertServer(newServer)
            Toast.makeText(
                context,
                getString(R.string.la_server_toast_created),
                Toast.LENGTH_SHORT
            ).show()
            updateSelectedServer(0)
        } else {
            serverViewModel.updateServer(newServer)
            Toast.makeText(
                context,
                getString(R.string.la_server_toast_updated),
                Toast.LENGTH_SHORT
            ).show()
            updateSelectedServer(0)
        }
    }

    /** El servidor tal como está escrito en el formulario. */
    private fun formServer(serverId: String): Server = Server(
        serverId = serverId,
        serverName = binding.serverNameField.text.toString(),
        username = binding.serverUserField.text.toString(),
        password = CredentialCipher.encrypt(binding.serverPasswordField.text.toString()) ?: "",
        address = binding.serverPublicUrlField.text.toString(),
        // La columna sigue en la tabla por el esquema de Room, pero ya no se usa.
        localAddress = null,
        timestamp = System.currentTimeMillis(),
        isLowSecurity = false,
        clientCert = binding.serverCertField.text.toString(),
        customHeaders = CredentialCipher.encrypt(binding.serverHeadersField.text.toString().trim().ifEmpty { null })
    )

    private fun inputSanitization(): Boolean {

        val errMsgEmpty: String = getString(R.string.la_server_field_server_empty_error)
        val errMsgUrl: String = getString(R.string.la_server_field_server_url_error)
        if (binding.serverNameField.text.toString().isEmpty()) {
            binding.serverNameField.error = errMsgEmpty
            return false
        } else if (binding.serverUserField.text.toString().isEmpty()) {
            binding.serverUserField.error = errMsgEmpty
            return false
        } else if (binding.serverPasswordField.text.toString().isEmpty()) {
            binding.serverPasswordField.error = errMsgEmpty
            return false
        } else if (binding.serverPublicUrlField.text.toString().isEmpty()) {
            binding.serverPublicUrlField.error = errMsgEmpty
            return false
        } else if (!urlSanitization(binding.serverPublicUrlField.text.toString())) {
            binding.serverPublicUrlField.error = errMsgUrl
            return false
        } else if (binding.serverHeadersSwitch.isChecked) {
            val invalidLines = CustomHeaders.invalidLineNumbers(binding.serverHeadersField.text.toString())
            if (invalidLines.isNotEmpty()) {
                binding.serverHeadersField.error =
                    getString(R.string.error_custom_headers_invalid, invalidLines.first().toString())
                return false
            }
        }
        return true
    }

    private fun urlSanitization(url: String): Boolean {
        if (!URLUtil.isValidUrl(url)) {
            return false
        } else if (url.toHttpUrlOrNull() == null) {
            return false
        }
        return true
    }

    // Se prueba lo escrito en el formulario, no la fila guardada: así se puede comprobar un cambio
    // antes de guardarlo.
    private fun testConnection() {
        if (!inputSanitization()) return
        if (LocalNetworkUtil.needsPermission(requireContext(), binding.serverPublicUrlField.text.toString())) {
            localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            return
        }
        runConnectionTest()
    }

    private fun runConnectionTest() {
        val binding = _binding ?: return
        binding.testButton.isEnabled = false
        Toast.makeText(
            context,
            getString(R.string.la_server_toast_connection_testing),
            Toast.LENGTH_SHORT
        ).show()

        SystemRepository().checkUserCredential(
            App.getSubsonicClientInstance(formServer(serverList[selectedServerPosition].serverId)),
            object : SystemCallback {
                override fun onNetworkFailure(exception: Exception) {
                    showTestResult(
                        R.string.la_server_toast_connection_error,
                        exception.message,
                        Toast.LENGTH_LONG
                    )
                }

                override fun onError(exception: Exception) {
                    // The server answered, so this is not a network fault. With no network at
                    // all it never answered, and the cache makes a 504 of its own that arrives
                    // here instead of through onNetworkFailure.
                    val messageId = if (CacheUtil.isConnected())
                        R.string.la_server_toast_connection_failure
                    else
                        R.string.la_server_toast_connection_error

                    showTestResult(messageId, exception.message, Toast.LENGTH_LONG)
                }

                override fun onSuccess(password: String?, token: String?, salt: String?) {
                    showTestResult(
                        R.string.la_server_toast_connection_success,
                        null,
                        Toast.LENGTH_SHORT
                    )
                }
            }
        )
    }

    // The answer can arrive after the screen is gone. The text is resolved past the guard because
    // getString reaches requireContext, which throws once the fragment is detached.
    private fun showTestResult(messageId: Int, detail: String?, duration: Int) {
        val binding = _binding ?: return
        binding.testButton.isEnabled = true

        val message = getString(messageId) + if (detail == null) "" else "\n" + detail
        Toast.makeText(context, message, duration).show()
    }

    companion object {
        @JvmStatic
        fun newInstance(singlePageMode: Boolean = false): LoginServerFragment =
            LoginServerFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_SINGLE_PAGE_MODE, singlePageMode)
                }
            }
    }
}