package com.atmosphere.engine

import android.app.WallpaperManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.atmosphere.engine.core.AppIcon
import com.atmosphere.engine.core.Background
import com.atmosphere.engine.core.EngineConfig
import com.atmosphere.engine.core.GpuInfo
import com.atmosphere.engine.core.GpuProbe
import com.atmosphere.engine.core.IconSwitcher
import com.atmosphere.engine.core.ImageLoader
import com.atmosphere.engine.core.MediaStorage
import com.atmosphere.engine.core.Quality
import com.atmosphere.engine.core.SettingsStore
import com.atmosphere.engine.core.SourceType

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
    var source by remember { mutableStateOf(store.loadSource()) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var importing by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var fpsSlider by remember { mutableFloatStateOf(config.targetFps.toFloat()) }
    var qualitySlider by remember {
        mutableFloatStateOf(config.quality.ordinal.toFloat())
    }
    var currentIcon by remember { mutableStateOf(IconSwitcher.current(context)) }
    var gpu by remember { mutableStateOf<GpuInfo?>(null) }
    var probing by remember { mutableStateOf(false) }

    fun apply(newConfig: EngineConfig) {
        config = newConfig
        store.save(newConfig)
    }

    // Состояние источника обновляется, если его изменил сервис обоев.
    DisposableEffect(Unit) {
        val listener = store.registerListener {
            source = store.loadSource()
        }
        onDispose { store.unregisterListener(listener) }
    }

    // Предпросмотр фото загружается в фоне.
    DisposableEffect(source.version, source.type) {
        var cancelled = false

        if (source.type == SourceType.PHOTO) {
            val file = MediaStorage.fileFor(context, source.fileName)
            Background.run {
                val bitmap = file?.let { ImageLoader.decodePreview(it, 720) }
                Background.post {
                    if (cancelled) {
                        bitmap?.recycle()
                    } else {
                        preview = bitmap?.asImageBitmap()
                    }
                }
            }
        } else {
            preview = null
        }

        onDispose { cancelled = true }
    }

    val pickPhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            importing = true
            Background.run {
                val ok = MediaStorage.importPhoto(context, uri)
                Background.post {
                    importing = false
                    Toast.makeText(
                        context,
                        if (ok) "Фото выбрано"
                        else "Не удалось открыть файл. Формат не поддерживается " +
                            "или файл повреждён.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val tabs = listOf("Мои обои", "Фото", "Графика", "Настройки")
    val icons = listOf("⌂", "▣", "▦", "⚙")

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
                            Text(
                                "Источник: " +
                                    if (source.type == SourceType.PHOTO) "фото"
                                    else "не выбран (нейтральный фон)"
                            )
                            Button(
                                onClick = { openWallpaperPreview(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Предпросмотр и установка")
                            }
                            FilledTonalButton(
                                onClick = { tab = 1 },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Выбрать фото")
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
                        "Фотографии",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val shot = preview

                            if (source.type == SourceType.PHOTO && shot != null) {
                                Image(
                                    bitmap = shot,
                                    contentDescription = "Предпросмотр фото",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(320.dp)
                                        .clip(RoundedCornerShape(24.dp))
                                )
                            } else if (source.type == SourceType.PHOTO) {
                                Text("Загружаю предпросмотр…")
                            } else {
                                Text(
                                    "Фото не выбрано. Выбери снимок: он станет " +
                                        "основой живых обоев."
                                )
                            }

                            Button(
                                onClick = {
                                    pickPhoto.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                },
                                enabled = !importing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    when {
                                        importing -> "Загрузка…"
                                        source.type == SourceType.PHOTO -> "Заменить фото"
                                        else -> "Выбрать фото"
                                    }
                                )
                            }

                            if (source.type == SourceType.PHOTO) {
                                OutlinedButton(
                                    onClick = { MediaStorage.clear(context) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Убрать фото")
                                }
                            }

                            FilledTonalButton(
                                onClick = { openWallpaperPreview(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Предпросмотр и установка")
                            }

                            Text(
                                "Выбранный файл копируется внутрь приложения, " +
                                    "поэтому обои не пропадут, если оригинал " +
                                    "удалить или переместить. Если живые обои " +
                                    "уже установлены, новое фото применится " +
                                    "сразу."
                            )
                        }
                    }
                }

                2 -> {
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

                    Card {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Видеоускоритель",
                                style = MaterialTheme.typography.titleMedium
                            )

                            val info = gpu
                            if (info == null) {
                                Text(
                                    "Определи GPU, версию OpenGL ES и Vulkan " +
                                        "устройства. Это нужно для выбора " +
                                        "графического backend и совместимости " +
                                        "с драйверами."
                                )
                            } else {
                                Text(info.report())
                            }

                            Button(
                                onClick = {
                                    probing = true
                                    Background.run {
                                        val result = GpuProbe.probe(context)
                                        Background.post {
                                            gpu = result
                                            probing = false
                                        }
                                    }
                                },
                                enabled = !probing,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    when {
                                        probing -> "Определяю…"
                                        info == null -> "Определить GPU"
                                        else -> "Определить заново"
                                    }
                                )
                            }

                            if (info != null) {
                                OutlinedButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(
                                            Context.CLIPBOARD_SERVICE
                                        ) as ClipboardManager
                                        clipboard.setPrimaryClip(
                                            ClipData.newPlainText(
                                                "GPU",
                                                info.report()
                                            )
                                        )
                                        Toast.makeText(
                                            context,
                                            "Отчёт скопирован",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Скопировать отчёт")
                                }
                            }
                        }
                    }

                    SettingSwitch(
                        "Адаптивное качество",
                        config.adaptiveQuality
                    ) {
                        apply(config.copy(adaptiveQuality = it))
                    }
                }

                3 -> {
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
                            Text("Версия 0.3.1")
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
