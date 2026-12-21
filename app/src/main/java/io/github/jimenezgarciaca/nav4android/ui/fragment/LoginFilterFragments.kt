package io.github.jimenezgarciaca.nav4android.ui.fragment

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.interfaces.SystemCallback
import io.github.jimenezgarciaca.nav4android.model.Server
import io.github.jimenezgarciaca.nav4android.repository.PlaylistRepository
import io.github.jimenezgarciaca.nav4android.repository.SystemRepository
import io.github.jimenezgarciaca.nav4android.ui.activity.MainActivity
import io.github.jimenezgarciaca.nav4android.ui.login.LoginActivity
import io.github.jimenezgarciaca.nav4android.ui.theme.ScreenTheme
import io.github.jimenezgarciaca.nav4android.util.Constants
import io.github.jimenezgarciaca.nav4android.viewmodel.FilterViewModel
import io.github.jimenezgarciaca.nav4android.viewmodel.LoginViewModel

/** Elegir servidor (R3): un toque entra; «Añadir servidor» abre el formulario de acceso. */
@UnstableApi
class LoginFragment : Fragment() {
    private val activity get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val viewModel = ViewModelProvider(requireActivity())[LoginViewModel::class.java]
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val servers by viewModel.serverList.observeAsState()
                ScreenTheme {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        Text(stringResource(R.string.login_title_expanded), style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp))
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val list = servers.orEmpty()
                            if (servers != null && list.isEmpty()) {
                                Text(stringResource(R.string.login_empty), style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(32.dp))
                            }
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(list) { server -> ServerRow(server) }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { openLogin(advanced = false) }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.menu_login_button))
                            }
                            Button(onClick = { openLogin(advanced = true) }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.la_button_advanced_editor), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun ServerRow(server: Server) {
        Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { signIn(server) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(server.serverName.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(server.address.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    // Los mismos extras que antes: el formulario simple o el editor avanzado del servidor.
    private fun openLogin(advanced: Boolean) {
        startActivity(Intent(requireActivity(), LoginActivity::class.java).apply {
            putExtra("HIDE_TAB_LAYOUT", advanced)
            putExtra("HIDE_TOPAPPBAR_LAYOUT", !advanced)
            putExtra("SELECT_FRAGMENT", if (advanced) 2 else 0)
        })
    }

    private fun signIn(server: Server) {
        App.signIn(server)
        SystemRepository().checkUserCredential(object : SystemCallback {
            override fun onError(exception: Exception) {
                App.signOut()
                val context = context ?: return
                if (isAdded) Toast.makeText(context, exception.message, Toast.LENGTH_SHORT).show()
            }

            override fun onSuccess(password: String?, token: String?, salt: String?) {
                PlaylistRepository().refreshAllPlaylists()
                activity.goFromLogin()
            }
        })
    }
}

/** Filtrar por varios géneros (R3): chips y «Ver canciones» con dos o más. */
@UnstableApi
class FilterFragment : Fragment() {
    private val activity get() = requireActivity() as MainActivity

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val viewModel = ViewModelProvider(requireActivity())[FilterViewModel::class.java]
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val genres by remember { viewModel.genreList }.observeAsState()
                val selected = remember { mutableStateListOf<String>().apply { addAll(viewModel.filters) } }
                ScreenTheme {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { activity.navController.navigateUp() }) {
                                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.content_description_back))
                            }
                            Text(stringResource(R.string.filter_title_expanded), style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f).padding(start = 8.dp))
                            Button(onClick = { finish(viewModel) }, modifier = Modifier.padding(end = 8.dp)) {
                                Text(stringResource(R.string.filter_show_songs))
                            }
                        }
                        if (genres == null) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        } else {
                            FlowRow(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                genres.orEmpty().forEach { genre ->
                                    val name = genre.genre.orEmpty()
                                    val on = name in selected
                                    FilterChip(selected = on, label = { Text(name) }, onClick = {
                                        if (on) { selected.remove(name); viewModel.removeFilter(name, name) }
                                        else { selected.add(name); viewModel.addFilter(name, name) }
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun finish(viewModel: FilterViewModel) {
        if (viewModel.filters.size > 1) {
            activity.navController.navigate(R.id.songListPageFragment, Bundle().apply {
                putString(Constants.MEDIA_BY_GENRES, Constants.MEDIA_BY_GENRES)
                putStringArrayList("filters_list", viewModel.filters)
                putStringArrayList("filter_name_list", viewModel.filterNames)
            })
        } else {
            Toast.makeText(requireContext(), getString(R.string.filter_info_selection), Toast.LENGTH_SHORT).show()
        }
    }
}
