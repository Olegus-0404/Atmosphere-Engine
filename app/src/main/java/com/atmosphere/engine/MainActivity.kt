package com.atmosphere.engine

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.os.Build

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val dark = isSystemInDarkTheme()
            val context = LocalContext.current

            val colors = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context)
                else dynamicLightColorScheme(context)
            } else {
                if (dark) darkColorScheme()
                else lightColorScheme()
            }

            MaterialTheme(colorScheme = colors) {
                AtmosphereApp()
            }
        }
    }
}

private fun openWallpaperPreview(context: android.content.Context) {
    try {
        val intent = Intent(
            android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER
        ).apply {
            putExtra(
                android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(
                    context,
                    AtmosphereWallpaperService::class.java
                )
            )
        }

        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(
            context,
            "Не удалось открыть установку обоев",
            Toast.LENGTH_LONG
        ).show()
    }
}

@Composable
fun AtmosphereApp() {
    var tab by remember { mutableIntStateOf(0) }
    var fps by remember { mutableFloatStateOf(60f) }
    var quality by remember { mutableFloatStateOf(2f) }
    var adaptive by remember { mutableStateOf(true) }
    var shadows by remember { mutableStateOf(true) }
    var blur by remember { mutableStateOf(true) }
    var selectedScene by remember { mutableIntStateOf(0) }

    val context = LocalContext.current
    val scenes = listOf("Космос", "Горный пейзаж", "Океан", "Абстракция")
    val tabs = listOf("Главная", "Сцены", "Графика", "Настройки")
    val icons = listOf("⌂", "◈", "▦", "⚙")

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Text(icons[index]) },
                        label = { Text(title) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (tab) {
                0 -> {
                    Text(
                        "Atmosfiks Build",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Text(
                        "Graphics Engine · 0.1.0",
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Живые обои",
                                style = MaterialTheme.typography.titleLarge
                            )

                            Text("Текущая сцена: Космос")

                            Text(
                                "Анимация работает, пока обои видимы. " +
                                    "При блокировке экрана рендеринг приостанавливается."
                            )

                            Button(
                                onClick = {
                                    openWallpaperPreview(context)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Предпросмотр и установка")
                            }
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Текущая конфигурация",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("Частота кадров: ${fps.toInt()} FPS")
                            Text("Качество: ${quality.toInt() + 1}/3")
                            Text(
                                "Адаптивное качество: " +
                                    if (adaptive) "Включено" else "Выключено"
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = { tab = 1 },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Выбрать сцену")
                    }
                }

                1 -> {
                    Text(
                        "Сцены",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Text("Выбери оформление живых обоев.")

                    scenes.forEachIndexed { index, scene ->
                        Card(
                            onClick = { selectedScene = index },
                            colors = CardDefaults.cardColors(
                                containerColor =
                                    if (selectedScene == index)
                                        MaterialTheme.colorScheme.secondaryContainer
                                    else
                                        MaterialTheme.colorScheme.surfaceContainer
                            )
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    scene,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                RadioButton(
                                    selected = selectedScene == index,
                                    onClick = { selectedScene = index }
                                )
                            }
                        }
                    }

                    Text("Выбрана сцена: ${scenes[selectedScene]}")

                    if (selectedScene == 0) {
                        Text("Сцена «Космос» уже доступна для установки.")
                        Button(
                            onClick = {
                                openWallpaperPreview(context)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Установить сцену")
                        }
                    } else {
                        Text(
                            "Эта сцена пока находится в разработке. " +
                                "Сейчас доступна только сцена «Космос»."
                        )
                    }
                }

                2 -> {
                    Text(
                        "Графика",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Целевая частота кадров",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text("${fps.toInt()} FPS")

                            Slider(
                                value = fps,
                                onValueChange = { fps = it },
                                valueRange = 30f..120f,
                                steps = 2
                            )

                            Text(
                                "Настройка пока сохраняется в интерфейсе. " +
                                    "Подключение к рендереру будет следующим этапом."
                            )
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Качество графики",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                listOf(
                                    "Низкое",
                                    "Среднее",
                                    "Высокое"
                                )[quality.toInt()]
                            )

                            Slider(
                                value = quality,
                                onValueChange = { quality = it },
                                valueRange = 0f..2f,
                                steps = 1
                            )
                        }
                    }

                    SettingSwitch("Адаптивное качество", adaptive) {
                        adaptive = it
                    }
                    SettingSwitch("Тени", shadows) {
                        shadows = it
                    }
                    SettingSwitch("Размытие", blur) {
                        blur = it
                    }
                }

                3 -> {
                    Text(
                        "Настройки",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Atmosfiks Build",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text("Версия 0.1.0")
                            Text("Material You · Material 3")
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "О приложении",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Atmosphere Engine — графический движок " +
                                    "живых обоев для Android."
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Card {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium
            )

            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
    }
}
