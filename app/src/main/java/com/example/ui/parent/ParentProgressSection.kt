package com.example.ui.parent

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.progress.StoryCompletion
import com.example.ui.theme.CalmAmberContainer
import com.example.ui.theme.CalmGreen
import com.example.ui.theme.CalmGreenContainer
import com.example.ui.theme.DeepNavy
import com.example.ui.theme.LearnerBlue
import com.example.ui.theme.LearnerBlueContainer
import com.example.ui.theme.MutedNavy
import com.example.ui.theme.WarmBorder
import com.example.ui.theme.WarmSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Parent tools to restore or set the child's progress after reinstalling the app or moving
 * to a new phone: level unlock, mark stories done, hide stories, and a backup file.
 */
@Composable
fun ParentProgressSection(viewModel: ParentViewModel) {
    val levels by viewModel.levelManagement.collectAsStateWithLifecycle()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    LevelManagementCard(
        state = levels,
        onSelectUnlockLevel = viewModel::setParentUnlockedUpToLevel,
        onSetDone = viewModel::setStoryDoneByParent,
        onSetHidden = viewModel::setStoryHidden,
        onDismissMessage = viewModel::clearLevelMessage
    )
    Spacer(modifier = Modifier.height(12.dp))
    BackupCard(viewModel = viewModel, state = backup)
}

@Composable
private fun SectionCard(testTag: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LevelManagementCard(
    state: LevelManagementUi,
    onSelectUnlockLevel: (Int) -> Unit,
    onSetDone: (String, Boolean) -> Unit,
    onSetHidden: (String, Boolean) -> Unit,
    onDismissMessage: () -> Unit
) {
    SectionCard(testTag = "level_management_card") {
        Text(
            text = "إدارة المستويات والقصص",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = DeepNavy
        )
        Text(
            text = "لو التطبيق اتمسح واتنزّل تاني، أو الطفل أكبر ومحتاج يبدأ من مستوى أعلى، افتح له المستويات أو علّم القصص اللي عدّاها قبل كده.",
            style = MaterialTheme.typography.bodyLarge,
            color = MutedNavy
        )
        Text(
            text = "افتح حتى المستوى:",
            style = MaterialTheme.typography.titleMedium,
            color = DeepNavy
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (level in 1..state.maxLevel) {
                FilterChip(
                    selected = state.parentUnlockedUpToLevel == level,
                    onClick = { onSelectUnlockLevel(level) },
                    label = {
                        Text(
                            text = if (level == 1) "بتقدّم الطفل" else "المستوى $level",
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("unlock_level_chip_$level")
                )
            }
        }
        state.messageAr?.let { msg ->
            Surface(
                color = CalmAmberContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDismissMessage)
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyLarge,
                    color = DeepNavy,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        state.levels.forEach { level ->
            LevelStoriesGroup(level = level, onSetDone = onSetDone, onSetHidden = onSetHidden)
        }
    }
}

@Composable
private fun LevelStoriesGroup(
    level: ManagedLevelUi,
    onSetDone: (String, Boolean) -> Unit,
    onSetHidden: (String, Boolean) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val doneCount = level.stories.count { it.completion != StoryCompletion.NOT_DONE }
    Surface(
        color = if (level.isOpen) LearnerBlueContainer else WarmSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, WarmBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .testTag("level_group_${level.level}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "المستوى ${level.level}" + if (level.isOpen) " — مفتوح" else " — مقفول",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = DeepNavy
                    )
                    Text(
                        text = "خلّص $doneCount من ${level.stories.size} قصص",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedNavy
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "إخفاء القصص" else "عرض القصص",
                    tint = LearnerBlue,
                    modifier = Modifier.size(32.dp)
                )
            }
            if (expanded) {
                level.stories.forEach { story ->
                    StoryManageRow(story = story, onSetDone = onSetDone, onSetHidden = onSetHidden)
                }
            }
        }
    }
}

@Composable
private fun StoryManageRow(
    story: ManagedStoryUi,
    onSetDone: (String, Boolean) -> Unit,
    onSetHidden: (String, Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .testTag("manage_story_${story.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = story.title,
            style = MaterialTheme.typography.titleMedium,
            color = if (story.hidden) MutedNavy else DeepNavy
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when (story.completion) {
                    StoryCompletion.EARNED -> "أنجزها الطفل بنفسه ✓"
                    StoryCompletion.PARENT_MARKED -> "عدّاها قبل كده"
                    StoryCompletion.NOT_DONE -> "عدّاها قبل كده"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (story.completion == StoryCompletion.EARNED) CalmGreen else DeepNavy,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = story.completion != StoryCompletion.NOT_DONE,
                enabled = story.completion != StoryCompletion.EARNED,
                onCheckedChange = { onSetDone(story.id, it) },
                modifier = Modifier.testTag("story_done_switch_${story.id}")
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "إخفاء عن الطفل",
                style = MaterialTheme.typography.bodyLarge,
                color = DeepNavy,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = story.hidden,
                enabled = story.hidden || story.canHide,
                onCheckedChange = { onSetHidden(story.id, it) },
                modifier = Modifier.testTag("story_hidden_switch_${story.id}")
            )
        }
    }
}

@Composable
private fun BackupCard(viewModel: ParentViewModel, state: BackupUi) {
    val context = LocalContext.current
    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) viewModel.exportBackupToUri(uri) }
    val openDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.loadBackupFromUri(uri) }

    SectionCard(testTag = "backup_card") {
        Text(
            text = "حفظ واستعادة التقدّم",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = DeepNavy
        )
        Text(
            text = "اعمل نسخة من تقدّم الطفل وابعتها لنفسك على واتساب أو احفظها على Drive. لو التطبيق اتمسح أو غيّرت الموبايل، رجّعها من هنا. الاستعادة بتدمج التقدّم ومابتمسحش حاجة.",
            style = MaterialTheme.typography.bodyLarge,
            color = MutedNavy
        )
        Button(
            onClick = {
                viewModel.exportBackupForShare { file ->
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(send, "مشاركة نسخة التقدّم").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            },
            enabled = !state.isWorking,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("backup_share_button")
        ) { Text("مشاركة نسخة احتياطية", style = MaterialTheme.typography.titleMedium) }
        OutlinedButton(
            onClick = {
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                createDocLauncher.launch("qiraa_progress_$date.json")
            },
            enabled = !state.isWorking,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("backup_save_file_button")
        ) { Text("حفظ في ملف", style = MaterialTheme.typography.titleMedium) }
        OutlinedButton(
            onClick = { openDocLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
            enabled = !state.isWorking,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("backup_restore_button")
        ) { Text("استعادة من ملف", style = MaterialTheme.typography.titleMedium) }

        if (state.isWorking) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("لحظة…", style = MaterialTheme.typography.bodyLarge, color = MutedNavy)
            }
        }
        state.messageAr?.let { msg ->
            Surface(
                color = CalmGreenContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodyLarge,
                    color = DeepNavy,
                    modifier = Modifier
                        .padding(12.dp)
                        .testTag("backup_message")
                )
            }
        }
    }

    state.pendingImport?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::cancelImport,
            modifier = Modifier.testTag("backup_import_dialog"),
            title = { Text("استعادة التقدّم؟") },
            text = {
                Text(
                    "الملف فيه: ${preview.passedStories} قصة خلصانة، ${preview.wordBankWords} كلمة في بنك الكلمات، " +
                        "و${preview.practiceDays} يوم تدريب.\nهيتدمج مع التقدّم الحالي ومش هيتمسح أي حاجة.",
                    style = MaterialTheme.typography.bodyLarge
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmImport,
                    modifier = Modifier.testTag("backup_import_confirm")
                ) { Text("استعادة") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelImport) { Text("إلغاء") }
            }
        )
    }
}
