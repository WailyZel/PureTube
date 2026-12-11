package com.example.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.model.SmartCollectionRule
import com.example.domain.model.SmartCollectionTemplates
import com.example.domain.model.SmartSourceScope
import com.example.domain.model.SmartWatchFilter
import com.example.ui.components.WrapFlowRow

@Composable
fun SmartCollectionRuleDialog(
    initialRule: SmartCollectionRule? = null,
    onDismiss: () -> Unit,
    onSave: (SmartCollectionRule) -> Unit
) {
    var title by remember(initialRule) { mutableStateOf(initialRule?.title.orEmpty()) }
    var description by remember(initialRule) { mutableStateOf(initialRule?.description.orEmpty()) }
    var keywordsText by remember(initialRule) {
        mutableStateOf(initialRule?.keywords?.joinToString(", ").orEmpty())
    }
    var channelFilter by remember(initialRule) { mutableStateOf(initialRule?.channelFilter.orEmpty()) }
    var watchFilter by remember(initialRule) {
        mutableStateOf(initialRule?.watchFilter ?: SmartWatchFilter.ANY)
    }
    var sourceScope by remember(initialRule) {
        mutableStateOf(initialRule?.sourceScope ?: SmartSourceScope.ALL_LOCAL)
    }
    var minDurationText by remember(initialRule) {
        mutableStateOf(
            initialRule?.minDurationMin?.takeIf { it > 0 }?.toString().orEmpty()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialRule == null) "Новая умная коллекция"
                else "Правила коллекции"
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (initialRule == null) {
                    Text(
                        text = "Быстрые шаблоны",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    WrapFlowRow(
                        horizontalSpacing = 6.dp,
                        verticalSpacing = 4.dp
                    ) {
                        SmartCollectionTemplates.presets.forEach { tpl ->
                            SuggestionChip(
                                onClick = {
                                    title = tpl.title
                                    description = tpl.description
                                    keywordsText = tpl.keywords.joinToString(", ")
                                    channelFilter = tpl.channelFilter
                                    watchFilter = tpl.watchFilter
                                    sourceScope = tpl.sourceScope
                                    minDurationText = tpl.minDurationMin.takeIf { it > 0 }?.toString().orEmpty()
                                },
                                label = { Text(tpl.label) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Название коллекции") },
                    placeholder = { Text("Например: Учим Kubernetes") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("smart_rule_title_input")
                )

                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = { keywordsText = it },
                    label = { Text("Ключевые слова (через запятую)") },
                    placeholder = { Text("kubernetes, k8s, helm") },
                    supportingText = { Text("Ищет в названии, описании и канале") },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = channelFilter,
                    onValueChange = { channelFilter = it },
                    label = { Text("Автор / канал (необязательно)") },
                    placeholder = { Text("Имя канала или @хэндл") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Статус просмотра",
                    style = MaterialTheme.typography.labelLarge
                )
                WrapFlowRow(
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 4.dp
                ) {
                    SmartWatchFilter.entries.forEach { wf ->
                        FilterChip(
                            selected = watchFilter == wf,
                            onClick = { watchFilter = wf },
                            label = { Text(wf.label) }
                        )
                    }
                }

                Text(
                    text = "Источник видео",
                    style = MaterialTheme.typography.labelLarge
                )
                WrapFlowRow(
                    horizontalSpacing = 6.dp,
                    verticalSpacing = 4.dp
                ) {
                    SmartSourceScope.entries.forEach { scope ->
                        FilterChip(
                            selected = sourceScope == scope,
                            onClick = { sourceScope = scope },
                            label = { Text(scope.label) }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = minDurationText,
                        onValueChange = { input ->
                            minDurationText = input.filter { it.isDigit() }.take(3)
                        },
                        label = { Text("Мин. длительность (мин)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Заметка (необязательно)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsedKeywords = keywordsText.split(',')
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                    val minMin = minDurationText.toIntOrNull() ?: 0
                    val rule = SmartCollectionRule(
                        id = initialRule?.id ?: 0L,
                        title = title.trim(),
                        description = description.trim(),
                        keywords = parsedKeywords,
                        channelFilter = channelFilter.trim(),
                        watchFilter = watchFilter,
                        sourceScope = sourceScope,
                        minDurationMin = minMin,
                        createdAt = initialRule?.createdAt ?: 0L
                    )
                    onSave(rule)
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("smart_rule_save_button")
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}
