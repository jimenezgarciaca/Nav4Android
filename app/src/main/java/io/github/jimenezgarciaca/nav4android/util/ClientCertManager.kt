package io.github.jimenezgarciaca.nav4android.util

import android.content.Context
import android.security.KeyChain
import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Socket
import java.security.KeyStore
import java.security.KeyManagementException
import java.security.NoSuchAlgorithmException
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.net.ssl.X509KeyManager

object ClientCertManager {

    private const val TAG = "ClientCertManager"

    // El de la plataforma, que aplica network_security_config. Antes salía de
    // okhttp3.internal.platform, API interna que OkHttp 5 estable ya no deja usar.
    val trustManager: X509TrustManager =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
            init(null as KeyStore?)
            trustManagers.filterIsInstance<X509TrustManager>().first()
        }
    var sslSocketFactory: SSLSocketFactory? = null
        private set

    @JvmStatic
    fun setupSslSocketFactory(context: Context) {
        sslSocketFactory = createSslSocketFactory(context)
        sslSocketFactory?.let {
            // ExoPlayer uses HttpsURLConnection in DefaultHttpDataSource.
            // Glide configures its OkHttp client with this socket factory in IPv6StringLoader.
            HttpsURLConnection.setDefaultSSLSocketFactory(it)
        }
    }

    /**
     * Si [socket] va al servidor de la sesión. Se compara con el host con el que se abrió la
     * conexión TLS y sin distinguir mayúsculas: inetAddress.hostName podía hacer una consulta DNS
     * inversa y devolver otro nombre.
     */
    private fun isPeer(serverHost: String, socket: Socket?): Boolean {
        val peerHost = runCatching { (socket as? SSLSocket)?.handshakeSession?.peerHost }.getOrNull()
        if (peerHost != null) return serverHost.equals(peerHost.trim('[', ']'), ignoreCase = true)
        // Sin sesión de handshake: una IP se compara sin DNS; un nombre, con el que se resolvió.
        val address = socket?.inetAddress ?: return false
        return serverHost.equals(address.hostAddress, ignoreCase = true) ||
                serverHost.equals(address.hostName, ignoreCase = true)
    }

    private fun createSslSocketFactory(context: Context): SSLSocketFactory? {
        return try {
            val clientKeyManager = object : X509KeyManager {
                override fun getClientAliases(keyType: String?, issuers: Array<Principal>?) = null

                // Un fallo aquí no debe tumbar el handshake: sin certificado, el servidor decide.
                override fun chooseClientAlias(
                    keyType: Array<String>?,
                    issuers: Array<Principal>?,
                    socket: Socket?
                ): String? = try {
                    val clientCert = Preferences.getClientCert()?.takeIf { it.isNotBlank() }
                    val serverHost = Preferences.getServer()?.trim()?.toHttpUrlOrNull()?.host
                    if (clientCert != null && serverHost != null && isPeer(serverHost, socket)) {
                        clientCert
                    } else null
                } catch (e: Exception) {
                    Log.w(TAG, "No se pudo elegir el certificado de cliente", e)
                    null
                }

                override fun getServerAliases(keyType: String?, issuers: Array<Principal>?) = null

                override fun chooseServerAlias(
                    keyType: String?,
                    issuers: Array<Principal>?,
                    socket: Socket?
                ) = null

                // KeyChain lanza si se revocó el permiso o se borró el certificado.
                override fun getCertificateChain(alias: String?): Array<X509Certificate>? = try {
                    val clientCert = Preferences.getClientCert()
                    if (alias == clientCert && clientCert != null) {
                        KeyChain.getCertificateChain(context, clientCert)
                    } else null
                } catch (e: Exception) {
                    Log.w(TAG, "No se pudo leer el certificado de cliente", e)
                    null
                }

                override fun getPrivateKey(alias: String?): PrivateKey? = try {
                    val clientCert = Preferences.getClientCert()
                    if (alias == clientCert && clientCert != null) {
                        KeyChain.getPrivateKey(context, clientCert)
                    } else null
                } catch (e: Exception) {
                    Log.w(TAG, "No se pudo leer la clave del certificado de cliente", e)
                    null
                }
            }

            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(arrayOf(clientKeyManager), arrayOf(trustManager), null)
            sslContext.socketFactory
        } catch (e: NoSuchAlgorithmException) {
            Log.e(TAG, "Failed setting mTLS", e)
            null
        } catch (e: KeyManagementException) {
            Log.e(TAG, "Failed setting mTLS", e)
            null
        }
    }
}
