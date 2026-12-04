package com.silentcall.p0.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing

@Composable
fun PermissionScreen(
    callGranted: Boolean,
    micGranted: Boolean,
    phoneStateGranted: Boolean,
    overlayGranted: Boolean,
    onRequest: () -> Unit,
    onRequestOverlay: () -> Unit
) {
    val allGranted = callGranted && micGranted && phoneStateGranted
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp)
    ) {
        Text(
            text = "开始前",
            style = MaterialTheme.typography.displayLarge
        )
        Text(
            text = "P0 需要三个核心权限",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp, bottom = 24.dp)
        )

        IosCard {
            PermissionRow("拨打电话", "使用本机号码呼出", callGranted)
            Spacer(Modifier.height(14.dp))
            PermissionRow("录音", "录下对方声音用于验证", micGranted)
            Spacer(Modifier.height(14.dp))
            PermissionRow("电话状态", "判断是否接通、是否挂断", phoneStateGranted)
            Spacer(Modifier.height(14.dp))
            PermissionRow("悬浮窗（可选）", "通话中显示控制面板", overlayGranted)
        }

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = onRequest,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp)
        ) {
            Text(if (allGranted) "重新检查权限" else "授予权限", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }

        if (!overlayGranted) {
            TextButton(onClick = onRequestOverlay, modifier = Modifier.fillMaxWidth()) {
                Text("开启悬浮窗权限")
            }
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = "小米 HyperOS 如果拦截，请到「设置 → 应用设置 → 应用管理 → SilentCall P0 → 权限」里手动打开；悬浮窗在「其他权限」里。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PermissionRow(title: String, subtitle: String, granted: Boolean) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = if (granted) "已授予" else "未授予",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
    }
}
