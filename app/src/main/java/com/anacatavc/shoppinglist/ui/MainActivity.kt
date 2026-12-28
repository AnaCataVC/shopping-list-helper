package com.anacatavc.shoppinglist.ui

import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.anacatavc.shoppinglist.R
import com.anacatavc.shoppinglist.data.AppDatabase
import com.anacatavc.shoppinglist.data.backupJson
import com.anacatavc.shoppinglist.data.update.GitHubUpdateChecker
import com.anacatavc.shoppinglist.data.update.UpdateCheckResult
import com.anacatavc.shoppinglist.data.update.UpdateInfo
import com.anacatavc.shoppinglist.ui.components.UpdateAvailableDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private enum class Tab(@StringRes val label: Int, val icon: ImageVector) {
    PENDING(R.string.tab_pending, Icons.Default.Home),
    SHOP(R.string.tab_shop, Icons.Default.ShoppingCart),
    CATEGORIES(R.string.tab_categories, Icons.AutoMirrored.Filled.List),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var themeMode by remember { mutableStateOf(loadThemeMode(this)) }
            val dark = themeMode.isDark()
            // System bar icons must follow the in-app theme, which can differ from the system one.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            AppTheme(themeMode) {
                App(themeMode, onThemeChange = { themeMode = it; saveThemeMode(this, it) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(themeMode: ThemeMode, onThemeChange: (ThemeMode) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    // null until Room's first emission, so screens (and dialogs restored after rotation) never see a fake empty list.
    val categories by dao.categories().collectAsState(initial = null)
    val items by dao.items().collectAsState(initial = null)
    var tab by rememberSaveable { mutableStateOf(Tab.PENDING) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var themeDialogOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteBought by rememberSaveable { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }

    LaunchedEffect(Unit) {
        val result = GitHubUpdateChecker.checkForUpdate(
            context = context,
            owner = "AnaCataVC",
            repo = "shopping-list-helper",
            force = false,
        )
        if (result is UpdateCheckResult.Available &&
            !GitHubUpdateChecker.isVersionDismissed(context, result.info.latestVersion)
        ) {
            availableUpdate = result.info
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val json = backupJson(dao.allCategories(), dao.allItems(), System.currentTimeMillis())
                    val outputStream = context.contentResolver.openOutputStream(uri)
                        ?: throw java.io.IOException("No output stream for $uri")
                    outputStream.use { it.write(json.toByteArray()) }
                }
            }
            result.exceptionOrNull()?.let { Log.w("ShoppingList", "Backup export failed", it) }
            Toast.makeText(context, if (result.isSuccess) R.string.export_ok else R.string.export_failed, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(tab.label)) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.menu_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_theme)) },
                            onClick = {
                                menuOpen = false
                                themeDialogOpen = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_export)) },
                            onClick = {
                                menuOpen = false
                                exportLauncher.launch(context.getString(R.string.export_file_name, LocalDate.now().toString()))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_delete_bought)) },
                            onClick = {
                                menuOpen = false
                                confirmDeleteBought = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.update_check_button)) },
                            onClick = {
                                menuOpen = false
                                scope.launch {
                                    when (
                                        val result = GitHubUpdateChecker.checkForUpdate(
                                            context = context,
                                            owner = "AnaCataVC",
                                            repo = "shopping-list-helper",
                                            force = true,
                                        )
                                    ) {
                                        is UpdateCheckResult.Available -> availableUpdate = result.info
                                        is UpdateCheckResult.UpToDate -> {
                                            Toast.makeText(context, R.string.update_up_to_date, Toast.LENGTH_SHORT).show()
                                        }
                                        is UpdateCheckResult.Error -> {
                                            Toast.makeText(context, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
                                        }
                                        is UpdateCheckResult.SkippedCooldown -> Unit
                                    }
                                }
                            },
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = tab == it,
                        onClick = { tab = it },
                        icon = { Icon(it.icon, null) },
                        label = { Text(stringResource(it.label)) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        val loadedCategories = categories ?: return@Scaffold
        val loadedItems = items ?: return@Scaffold
        when (tab) {
            Tab.PENDING -> PendingScreen(loadedItems, loadedCategories, dao, modifier)
            Tab.SHOP -> ShopScreen(loadedItems, loadedCategories, dao, modifier)
            Tab.CATEGORIES -> CategoriesScreen(loadedCategories, loadedItems, dao, modifier)
        }
    }

    if (confirmDeleteBought) {
        AlertDialog(
            onDismissRequest = { confirmDeleteBought = false },
            title = { Text(stringResource(R.string.menu_delete_bought)) },
            text = { Text(stringResource(R.string.delete_bought_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteBought = false
                    scope.launchWrite(context) { dao.deleteBought() }
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteBought = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (themeDialogOpen) {
        ThemeDialog(
            current = themeMode,
            onSelect = { onThemeChange(it); themeDialogOpen = false },
            onDismiss = { themeDialogOpen = false },
        )
    }

    availableUpdate?.let { info ->
        UpdateAvailableDialog(
            info = info,
            onDismissLater = {
                GitHubUpdateChecker.dismissVersion(context, info.latestVersion)
                availableUpdate = null
            },
            onDownloaded = { availableUpdate = null },
        )
    }
}

@Composable
private fun ThemeDialog(current: ThemeMode, onSelect: (ThemeMode) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.menu_theme)) },
        text = {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { mode ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = mode == current, onClick = { onSelect(mode) }, role = Role.RadioButton)
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = mode == current, onClick = null)
                        Text(stringResource(mode.label), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
