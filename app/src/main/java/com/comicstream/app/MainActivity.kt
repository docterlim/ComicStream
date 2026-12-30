package com.comicstream.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.comicstream.app.domain.model.ServerConfig
import com.comicstream.app.ui.screens.*
import com.comicstream.app.ui.theme.ComicStreamTheme
import java.net.URLDecoder
import java.net.URLEncoder

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val storage = (application as ComicStreamApp).storage

        setContent {
            ComicStreamTheme {
                val navController = rememberNavController()
                val servers by storage.servers.collectAsState()
                var editingServer by remember { mutableStateOf<ServerConfig?>(null) }
                var folderViewerImages by remember { mutableStateOf<List<String>>(emptyList()) }

                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            storage = storage,
                            onAddServer = {
                                editingServer = null
                                navController.navigate("server_edit")
                            },
                            onEditServer = { srv ->
                                editingServer = srv
                                navController.navigate("server_edit")
                            },
                            onOpenServer = { srv ->
                                navController.navigate("browser/${srv.id}")
                            },
                            onOpenHistory = { item ->
                                folderViewerImages = emptyList()
                                val encPath = encode(item.filePath)
                                val encName = encode(item.fileName)
                                navController.navigate("viewer/${item.serverId}?path=$encPath&name=$encName&size=0")
                            },
                            onOpenFavorite = { fav ->
                                val encPath = encode(fav.folderPath)
                                navController.navigate("browser/${fav.serverId}?path=$encPath")
                            },
                            onOpenSettings = {
                                navController.navigate("settings")
                            }
                        )
                    }

                    composable("server_edit") {
                        ServerEditScreen(
                            storage = storage,
                            existingServer = editingServer,
                            onBack = { navController.popBackStack() },
                            onSaved = { navController.popBackStack() }
                        )
                    }

                    composable(
                        route = "browser/{serverId}?path={path}",
                        arguments = listOf(
                            navArgument("serverId") { type = NavType.StringType },
                            navArgument("path") { type = NavType.StringType; nullable = true; defaultValue = null }
                        )
                    ) { backStackEntry ->
                        val serverId = backStackEntry.arguments?.getString("serverId").orEmpty()
                        val initialPathOverride = backStackEntry.arguments?.getString("path")?.let { decode(it) }
                        val server = servers.firstOrNull { it.id == serverId }
                        if (server == null) {
                            LaunchedEffect(Unit) { navController.popBackStack() }
                        } else {
                            BrowserScreen(
                                storage = storage,
                                server = server,
                                initialPathOverride = initialPathOverride,
                                onBack = { navController.popBackStack() },
                                onOpenArchive = { entry ->
                                    folderViewerImages = emptyList()
                                    val encPath = encode(entry.path)
                                    val encName = encode(entry.name)
                                    navController.navigate("viewer/${server.id}?path=$encPath&name=$encName&size=${entry.size}")
                                },
                                onOpenImageFolder = { folderPath, imagePaths ->
                                    folderViewerImages = imagePaths
                                    val encPath = encode(folderPath)
                                    val encName = encode(folderPath.substringAfterLast('/').ifBlank { "이미지 폴더" })
                                    navController.navigate("viewer/${server.id}?path=$encPath&name=$encName&size=0")
                                }
                            )
                        }
                    }

                    composable(
                        route = "viewer/{serverId}?path={path}&name={name}&size={size}",
                        arguments = listOf(
                            navArgument("serverId") { type = NavType.StringType },
                            navArgument("path") { type = NavType.StringType },
                            navArgument("name") { type = NavType.StringType },
                            navArgument("size") { type = NavType.LongType; defaultValue = 0L }
                        )
                    ) { backStackEntry ->
                        val serverId = backStackEntry.arguments?.getString("serverId").orEmpty()
                        val remotePath = decode(backStackEntry.arguments?.getString("path").orEmpty())
                        val fileName = decode(backStackEntry.arguments?.getString("name").orEmpty())
                        val fileSize = backStackEntry.arguments?.getLong("size") ?: 0L
                        val server = servers.firstOrNull { it.id == serverId }

                        if (server == null) {
                            LaunchedEffect(Unit) { navController.popBackStack() }
                        } else {
                            ViewerScreen(
                                storage = storage,
                                server = server,
                                remotePath = remotePath,
                                fileName = fileName,
                                fileSize = fileSize,
                                folderImagePaths = folderViewerImages,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }

                    composable("settings") {
                        SettingsScreen(
                            storage = storage,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")
}
