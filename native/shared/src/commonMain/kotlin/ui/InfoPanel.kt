package app.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.kinora.player.InfoGroup

/** What is on screen now: source, player, video and audio. Anything the player cannot report is left out, never guessed. */
@Composable
fun InfoPanel(modifier: Modifier, source: String?, release: String, player: String?, groups: List<InfoGroup>) {
    Column(
        modifier.widthIn(max = 620.dp).background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(16.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            InfoHeading("SOURCE")
            source?.let { Txt(it, T.body(Color.White)) }
            if (release.isNotBlank()) Txt(release, T.small(), maxLines = 3)
        }
        player?.let { Column { InfoHeading("PLAYER"); Txt(it, T.body(Color.White)) } }
        for (group in groups) Column {
            InfoHeading(group.title)
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                for ((label, value) in group.rows) Column {
                    Txt(label, T.small())
                    Txt(value, T.body(Color.White))
                }
            }
        }
    }
}

@Composable
private fun InfoHeading(text: String) = Txt(text, T.small(K.muted))
