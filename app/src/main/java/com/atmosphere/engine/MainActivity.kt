package com.atmosphere.engine

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.atmosphere.engine.core.AppIcon
import com.atmosphere.engine.core.EngineConfig
import com.atmosphere.engine.core.IconSwitcher
import com.atmosphere.engine.core.Quality
import com.atmosphere.engine.core.SettingsStore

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

private fun openWallpaperPreview(context: Context) {
    try {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(context, AtmosphereWallpaperService::class.java)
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
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }

    var config by remember { mutableStateOf(store.load()) }
    var tab by remember { mutableIntStateOf(0) }
    var fpsSlider by remember { mutableFloatStateOf(config.targetFps.toFloat()) }
    var qualitySlider by remember {
        mutableFloatStateOf(config.quality.ordinal.toFloat())
    }
    var currentIcon by remember { mutableStateOf(IconSwitcher.current(context)) }

    fun apply(newConfig: EngineConfig) {
        config = newConfig
        store.save(newConfig)
    }

    val tabs = listOf("Мои обои", "Графика", "Настройки")
    val icons = listOf("⌂", "▦", "⚙")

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
                        "Мои обои",
                        style = MaterialTheme.typography.headlineMedium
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
                            Text("Источник: не выбран (нейтральный фон)")
                            Text(
                                "Выбор фото и видео и погодные эффекты " +
                                    "появятся на следующих этапах."
                            )
                            Button(
                                onClick = { openWallpaperPreview(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Предпросмотр и установка")
                            }
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Текущая конфигурация движка",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text("Частота кадров: ${config.targetFps} FPS")
                            Text("Качество: ${config.quality.label}")
                            Text(
                                "Адаптивное качество: " +
                                    if (config.adaptiveQuality) "включено"
                                    else "выключено"
                            )
                        }
                    }
                }

                1 -> {
                    Text(
                        "Графика и производительность",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Лимит частоты кадров",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text("${fpsSlider.toInt()} FPS")
                            Slider(
                                value = fpsSlider,
                                onValueChange = { fpsSlider = it },
                                onValueChangeFinished = {
                                    apply(config.copy(targetFps = fpsSlider.toInt()))
                                },
                                valueRange = 30f..120f,
                                steps = 2
                            )
                            Text(
                                "Движок читает лимит при каждом кадре. " +
                                    "Пока на обоях нет анимированных слоёв, " +
                                    "кадры не рисуются непрерывно, поэтому " +
                                    "разница станет заметна с видео и дождём."
                            )
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Качество эффектов",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(Quality.fromOrdinal(qualitySlider.toInt()).label)
                            Slider(
                                value = qualitySlider,
                                onValueChange = { qualitySlider = it },
                                onValueChangeFinished = {
                                    apply(
                                        config.copy(
                                            quality = Quality.fromOrdinal(
                                                qualitySlider.toInt()
                                            )
                                        )
                                    )
                                },
                                valueRange = 0f..2f,
                                steps = 1
                            )
                        }
                    }

                    SettingSwitch(
                        "Адаптивное качество",
                        config.adaptiveQuality
                    ) {
                        apply(config.copy(adaptiveQuality = it))
                    }
                }

                2 -> {
                    Text(
                        "Настройки",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Иконка приложения",
                                style = MaterialTheme.typography.titleMedium
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppIcon.values().forEach { icon ->
                                    IconChoice(
                                        icon = icon,
                                        selected = icon == currentIcon,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (IconSwitcher.select(context, icon)) {
                                            currentIcon = icon
                                            Toast.makeText(
                                                context,
                                                "Иконка изменена. Лаунчер может " +
                                                    "обновить её не сразу.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Не удалось сменить иконку",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Card {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                "Atmosfiks Build",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text("Версия 0.2.1")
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
                                "Atmosphere Engine: графический движок " +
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
fun IconChoice(
    icon: AppIcon,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val borderColor =
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Image(
            painter = painterResource(icon.previewRes),
            contentDescription = icon.title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .border(if (selected) 3.dp else 1.dp, borderColor, shape)
        )
        Text(
            icon.title,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center
        )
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
