package com.voicekanban.app.fitness

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voicekanban.app.data.Repository
import com.voicekanban.app.ui.theme.VK
import com.voicekanban.app.ui.theme.VoiceKanbanTheme

/**
 * Shown when Android Health Connect asks for Voxban's privacy policy and health permission usage.
 * Required for both Android 13 (ACTION_SHOW_PERMISSIONS_RATIONALE) and Android 14+ (ACTION_VIEW_PERMISSION_USAGE).
 */
class HealthPermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val themeMode = runCatching { Repository.get(applicationContext).state.value.settings.themeMode }
            .getOrDefault(com.voicekanban.app.data.ThemeMode.SYSTEM)
        setContent {
            VoiceKanbanTheme(themeMode) {
                HealthPrivacyScreen(onClose = { finish() })
            }
        }
    }
}

@Composable
private fun HealthPrivacyScreen(onClose: () -> Unit) {
    val c = VK.colors
    Column(
        Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Voxban & Google Health Connect", style = MaterialTheme.typography.titleLarge, color = c.ink)
        Text(
            "How Voxban uses your Health Connect permissions",
            fontSize = 13.sp,
            color = c.inkSecondary,
        )

        InfoCard(
            title = "What Voxban reads",
            body = "Workouts (exercise sessions), daily steps, distance, active/total calories burned, heart rate, and body weight. Voxban uses this to display your daily progress on the Dashboard and Workout screen and keep your workout history unified across devices and wearables.",
        )
        InfoCard(
            title = "What Voxban writes",
            body = "When you finish a workout in Voxban with Google Health sync enabled, Voxban saves that exercise session along with its steps, distance, and estimated calories into Health Connect.",
        )
        InfoCard(
            title = "Private & on-device",
            body = "Voxban stores your health and workout records locally on your device. Health data is never sold, used for advertising, or sent to third-party servers. You can revoke permissions at any time inside Android Health Connect settings.",
        )

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onClose,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.raised),
        ) {
            Text("Done", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    val c = VK.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised)
            .border(1.dp, c.border, RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        Text(body, fontSize = 13.sp, color = c.inkSecondary, lineHeight = 19.sp)
    }
}
