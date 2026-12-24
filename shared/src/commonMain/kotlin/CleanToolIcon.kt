import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/** Shared, resolution-independent line icons. No platform fonts or extra dependencies. */
@Composable
internal fun CleanToolIcon(id: CleanKitTool, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val unit = minOf(size.width, size.height) / 24f
        val origin = Offset((size.width - 24f * unit) / 2f, (size.height - 24f * unit) / 2f)
        fun point(x: Float, y: Float) = origin + Offset(x * unit, y * unit)
        val stroke = Stroke(width = 1.65f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x: Float, y: Float, a: Float, b: Float) = drawLine(color, point(x,y), point(a,b), stroke.width, StrokeCap.Round)
        fun rect(x: Float, y: Float, a: Float, b: Float) = drawRect(color, point(x,y), Size((a-x)*unit,(b-y)*unit), style = stroke)
        fun circle(x: Float, y: Float, r: Float) = drawCircle(color, r*unit, point(x,y), style = stroke)
        fun dot(x: Float, y: Float) = drawCircle(color, 1.1f*unit, point(x,y))
        fun poly(vararg xy: Float) {
            val path = Path()
            val first = point(xy[0], xy[1]); path.moveTo(first.x, first.y)
            for (i in 2 until xy.size step 2) { val p = point(xy[i], xy[i+1]); path.lineTo(p.x,p.y) }
            drawPath(path, color, style = stroke)
        }
        when (id) {
            CleanKitTool.SCREEN_RECORDER -> { rect(2f,4f,22f,18f); circle(12f,11f,3f); line(8f,22f,16f,22f); line(12f,18f,12f,22f) }
            CleanKitTool.VOICE_RECORDER -> { rect(9f,2f,15f,14f); poly(5f,10f,5f,14f,8f,18f,16f,18f,19f,14f,19f,10f); line(12f,18f,12f,22f); line(8f,22f,16f,22f) }
            CleanKitTool.AUDIO_EXTRACTOR -> { rect(2f,3f,22f,21f); poly(5f,12f,8f,12f,10f,7f,13f,17f,16f,10f,19f,12f) }
            CleanKitTool.TEXT_TO_SPEECH -> { poly(3f,3f,21f,3f,21f,16f,10f,16f,5f,21f,5f,16f,3f,16f,3f,3f); for (x in listOf(7f,12f,17f)) dot(x,9f) }
            CleanKitTool.VIDEO_TOOLKIT -> { rect(2f,4f,22f,20f); poly(10f,8f,16f,12f,10f,16f,10f,8f) }
            CleanKitTool.PHOTO_TOOLKIT -> { rect(2f,3f,22f,21f); circle(16f,8f,2f); poly(3f,18f,9f,11f,14f,17f,17f,14f,21f,18f) }
            CleanKitTool.HUB -> Unit
        }
    }
}
