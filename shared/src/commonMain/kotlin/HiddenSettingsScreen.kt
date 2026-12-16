import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val HiddenOrange = Color(0xFFFF9F1C)

@Composable
fun HiddenSettingsScreen(
    strings: Map<String, String>
) {
    val controller = rememberHiddenSettingsController()
    var errorNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                horizontal = CleanRecDimens.ScreenPaddingH,
                vertical = CleanRecDimens.ScreenPaddingV
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringRes(strings, "hub_hidden_title", "Hidden Settings"),
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = CleanRecColors.TextPrimary
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = stringRes(
                strings,
                "hs_subtitle",
                "Direct shortcuts to built-in Android system screens"
            ),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            color = CleanRecColors.TextSecondary
        )

        if (errorNotice) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringRes(
                    strings,
                    "hs_restricted",
                    "Blocked by device firmware on this phone"
                ),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = CleanRecColors.AccentRed,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(CleanRecDimens.ItemSpacing),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(controller.items, key = { it.id }) { item ->
                HiddenScreenCard(
                    item = item,
                    strings = strings,
                    onClick = {
                        errorNotice = !controller.openScreen(item.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun HiddenScreenCard(
    item: HiddenScreenItem,
    strings: Map<String, String>,
    onClick: () -> Unit
) {
    val alpha = if (item.isSupported) 1f else 0.5f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CleanRecShapes.Card)
            .clickable(enabled = item.isSupported, onClick = onClick),
        color = CleanRecColors.SurfaceDark,
        shape = CleanRecShapes.Card,
        border = BorderStroke(
            width = 1.dp,
            color = if (item.isSupported) HiddenOrange.copy(alpha = 0.35f) else CleanRecColors.SurfaceElevated
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CleanRecDimens.CardPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CleanRecShapes.Small)
                            .background(HiddenOrange.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = item.badge,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = HiddenOrange.copy(alpha = alpha)
                        )
                    }

                    Text(
                        text = stringRes(strings, item.titleKey, item.titleFallback),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = CleanRecColors.TextPrimary.copy(alpha = alpha)
                    )
                }

                Text(
                    text = stringRes(strings, item.descKey, item.descFallback),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = CleanRecColors.TextSecondary.copy(alpha = alpha)
                )
            }

            Box(
                modifier = Modifier
                    .clip(CleanRecShapes.Button)
                    .background(
                        if (item.isSupported) HiddenOrange.copy(alpha = 0.18f)
                        else CleanRecColors.BgDark
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (item.isSupported) {
                        stringRes(strings, "hub_open", "OPEN")
                    } else {
                        "N/A"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (item.isSupported) HiddenOrange else CleanRecColors.TextSecondary
                )
            }
        }
    }
}
