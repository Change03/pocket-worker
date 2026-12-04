package dev.pocketworker.agent.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal val Pine = Color(0xff173c38)
internal val Mint = Color(0xffabe7c2)

internal val DayPalette = lightColorScheme(
    primary = Color(0xff206650), onPrimary = Color.White, secondary = Color(0xff4a615c),
    background = Color(0xfff5f6f2), surface = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xffe9eee7), onSurface = Color(0xff152824), onSurfaceVariant = Color(0xff50615a),
    outlineVariant = Color(0xffd6dfd7)
)
internal val NightPalette = darkColorScheme(
    primary = Mint, onPrimary = Pine, secondary = Color(0xffb1c7bc),
    background = Color(0xff101916), surface = Color(0xff19231f), surfaceContainerLow = Color(0xff19231f),
    surfaceContainer = Color(0xff27372f), onSurface = Color(0xffe4ece5), onSurfaceVariant = Color(0xffb4c3b9),
    outlineVariant = Color(0xff394a40)
)

@Composable internal fun DeviceLinkArt(linked: Boolean) {
    Canvas(Modifier.size(65.dp,60.dp)) {
        val s = size.width / 68f
        fun handset(x: Float,y: Float,w: Float,h: Float,color: Color) {
            drawRoundRect(Pine, Offset(x*s,y*s), Size(w*s,h*s), CornerRadius(4*s), style=androidx.compose.ui.graphics.drawscope.Fill)
            drawRoundRect(color, Offset(x*s,y*s), Size(w*s,h*s), CornerRadius(4*s), style=Stroke(2*s))
            drawLine(color,Offset((x+w*.37f)*s,(y+h-4)*s),Offset((x+w*.63f)*s,(y+h-4)*s),1.7f*s)
        }
        handset(5f,6f,25f,40f,Color(0xff7fbaaa))
        handset(35f,15f,25f,40f,Mint)
        drawLine(Mint,Offset(22*s,26*s),Offset(43*s,37*s),2*s)
        drawCircle(if(linked) Mint else Color(0xfff1cf8c),4*s,Offset(33*s,32*s))
    }
}

@Composable internal fun StatusPill(label: String) {
    Row(Modifier.background(Color(0xff2a504a), CircleShape).padding(horizontal=10.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,color=Color(0xffd8eee0),style=MaterialTheme.typography.labelMedium)
    }
}

@Composable internal fun SetupRow(mark: String, title: String, detail: String, ready: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).padding(horizontal=16.dp,vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(34.dp).background(scheme.surfaceContainer,RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center) {
            Text(mark,color=scheme.primary,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
            Text(detail,style=MaterialTheme.typography.bodySmall,color=scheme.onSurfaceVariant)
        }
        Text(if(ready) "✓" else "›",color=scheme.primary,style=MaterialTheme.typography.titleLarge)
    }
}

@Composable internal fun CardGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surface) {
        Column(content=content)
    }
}
