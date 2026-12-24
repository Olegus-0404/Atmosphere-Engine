package com.atmosphere.engine

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.atmosphere.engine.core.SavedTheme
import com.atmosphere.engine.core.ThemeStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ThemeStudioScreen(onApplied: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var themes by remember { mutableStateOf(ThemeStore.list(context)) }
    var renameTarget by remember { mutableStateOf<SavedTheme?>(null) }
    var renameValue by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Сохранённые темы", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Сохраняй целиком настройки Atmosfiks: обои, эффекты, производительность, " +
                "медиа, иконку и собственные виджеты."
        )

        Card {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Создать снимок текущей конфигурации")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название темы") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val saved = ThemeStore.create(context, name)
                        if (saved != null) {
                            name = ""
                            themes = ThemeStore.list(context)
                            Toast.makeText(context, "Тема сохранена", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Не удалось сохранить тему", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Сохранить всю тему")
                }
            }
        }

        Text("Мои темы · ${themes.size}", style = MaterialTheme.typography.titleLarge)

        if (themes.isEmpty()) {
            Text("Пока нет сохранённых тем. Создай первую.")
        }

        themes.forEach { theme ->
            Card {
                Column(
                    Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(theme.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Обои: ${when (theme.source) {
                            "PHOTO" -> "фото"
                            "VIDEO" -> "видео"
                            else -> "не выбраны"
                        }} · Дождь: ${if (theme.rainEnabled) "включён" else "выключен"}"
                    )
                    Text(
                        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                            .format(Date(theme.createdAt))
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (ThemeStore.apply(context, theme.id)) {
                                    onApplied()
                                    Toast.makeText(context, "Тема применена", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Не удалось применить тему", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Применить")
                        }
                        OutlinedButton(
                            onClick = {
                                renameTarget = theme
                                renameValue = theme.name
                            }
                        ) {
                            Text("Имя")
                        }
                        OutlinedButton(
                            onClick = {
                                if (ThemeStore.delete(context, theme.id)) {
                                    themes = ThemeStore.list(context)
                                }
                            }
                        ) {
                            Text("Удалить")
                        }
                    }
                }
            }
        }
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Переименовать тему") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    singleLine = true,
                    label = { Text("Новое название") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = renameTarget
                    if (target != null && ThemeStore.rename(context, target.id, renameValue)) {
                        themes = ThemeStore.list(context)
                    }
                    renameTarget = null
                }) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}
