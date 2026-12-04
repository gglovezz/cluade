package com.silentcall.p0.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import com.silentcall.p0.data.P0_SCRIPT
import com.silentcall.p0.util.Files
import java.io.File

@Composable
fun HomeScreen(
    number: String,
    onNumberChange: (String) -> Unit,
    source: String,
    onSourceChange: (String) -> Unit,
    stream: Int,
    onStreamChange: (Int) -> Unit,
    autoSpeaker: Boolean,
    onAutoSpeakerChange: (Boolean) -> Unit,
    overlayGranted: Boolean,
    onRequestOverlay: () -> Unit,
    onStart: () -> Unit,
    recordings: List<File>,
    onShare: (File) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "电话助手",
                style = MaterialTheme.typography.displayLarge
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "P0",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
        Text(
            text = "声学桥接验证 · 本机号码 · 离线",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 20.dp)
        )

        IosCard {
            SectionLabel("打给谁")
            OutlinedTextField(
                value = number,
                onValueChange = onNumberChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("输入手机号或固话，例如 10086") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
            )
        }

        Spacer(Modifier.height(14.dp))

        IosCard {
            SectionLabel("AI 会按这个顺序说")
            P0_SCRIPT.forEachIndexed { index, line ->
                Text(
                    text = if (index == 0) "开场" else if (index == P0_SCRIPT.lastIndex) "结束" else "问题 ${index}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (index == 0) 0.dp else 12.dp)
                )
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        IosCard {
            SectionLabel("录音源")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("UNPROCESSED", "VOICE_RECOGNITION", "MIC").forEach {
                    OptionPill(label = it, selected = source == it) { onSourceChange(it) }
                }
            }
            Spacer(Modifier.height(16.dp))
            SectionLabel("TTS 输出")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OptionPill(label = "通话流", selected = stream == 0) { onStreamChange(0) }
                OptionPill(label = "媒体流", selected = stream == 1) { onStreamChange(1) }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动开免提", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "失败时会提示你手动点免提",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OptionPill(label = if (autoSpeaker) "开" else "关", selected = autoSpeaker) {
                    onAutoSpeakerChange(!autoSpeaker)
                }
            }
        }

        if (!overlayGranted) {
            Spacer(Modifier.height(14.dp))
            IosCard {
                Text(
                    "需要悬浮窗权限",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFFF9F0A)
                )
                Text(
                    "通话时 App 会被系统电话界面挡住，悬浮窗用来显示状态、免提提醒和「下一句」按钮。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
                TextButton(onClick = onRequestOverlay, modifier = Modifier.padding(top = 4.dp)) {
                    Text("去开启悬浮窗")
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = onStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text("开始 P0 测试", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = "流程：拨号 → 接通后自动播报 → 每问静音 30 秒推进 → 3 分钟自动结束。录音只存本机。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (recordings.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            SectionLabel("最近录音")
            recordings.take(8).forEach { file ->
                IosCard(modifier = Modifier.padding(bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${Files.formatSize(file.length())} · ${Files.formatTime(file.lastModified())}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onShare(file) }) {
                            Text("导出")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(32.dp))
    }
}
