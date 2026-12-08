package io.snapbug.recorder.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.VertexMode
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp

@Composable
fun Modifier.meshGradient(
    points: List<List<Pair<Offset, Color>>>,
    resolutionX: Int = 1,
    resolutionY: Int = 1,
    showPoints: Boolean = false,
    indicesModifier: (List<Int>) -> List<Int> = { it },
): Modifier {
    val pointData by remember(points, resolutionX, resolutionY) {
        derivedStateOf {
            PointData(points, resolutionX, resolutionY)
        }
    }

    return drawBehind {
        drawIntoCanvas { canvas ->
            scale(
                scaleX = size.width,
                scaleY = size.height,
                pivot = Offset.Zero,
            ) {
                canvas.drawVertices(
                    vertices = Vertices(
                        vertexMode = VertexMode.Triangles,
                        positions = pointData.offsets,
                        textureCoordinates = pointData.offsets,
                        colors = pointData.colors,
                        indices = indicesModifier(pointData.indices),
                    ),
                    blendMode = BlendMode.Dst,
                    paint = meshPaint,
                )
            }

            if (showPoints) {
                val flattenedPaint = Paint()
                flattenedPaint.color = Color.White.copy(alpha = .9f)
                flattenedPaint.strokeWidth = 4f * .001f
                flattenedPaint.strokeCap = StrokeCap.Round
                flattenedPaint.blendMode = BlendMode.SrcOver

                scale(
                    scaleX = size.width,
                    scaleY = size.height,
                    pivot = Offset.Zero,
                ) {
                    canvas.drawPoints(
                        pointMode = PointMode.Points,
                        points = pointData.offsets,
                        paint = flattenedPaint,
                    )
                }
            }
        }
    }
}

class PointData(
    private val points: List<List<Pair<Offset, Color>>>,
    private val stepsX: Int,
    private val stepsY: Int,
) {
    val offsets: MutableList<Offset>
    val colors: MutableList<Color>
    val indices: List<Int>
    private val xLength: Int = (points[0].size * stepsX) - (stepsX - 1)
    private val yLength: Int = (points.size * stepsY) - (stepsY - 1)
    private val measure = PathMeasure()

    init {
        offsets = MutableList(xLength * yLength) { Offset(0f, 0f) }
        colors = MutableList(xLength * yLength) { Color.Transparent }

        indices = buildList {
            for (y in 0..yLength - 2) {
                for (x in 0..xLength - 2) {
                    val a = (y * xLength) + x
                    val b = a + 1
                    val c = ((y + 1) * xLength) + x
                    val d = c + 1
                    add(a); add(c); add(d)
                    add(a); add(b); add(d)
                }
            }
        }

        generateInterpolatedOffsets()
    }

    private fun generateInterpolatedOffsets() {
        for (y in 0..points.lastIndex) {
            for (x in 0..points[y].lastIndex) {
                this[x * stepsX, y * stepsY] = points[y][x].first
                setColor(x * stepsX, y * stepsY, points[y][x].second)

                if (x != points[y].lastIndex) {
                    val path = cubicPathX(
                        point1 = points[y][x].first,
                        point2 = points[y][x + 1].first,
                        when (x) {
                            0 -> 0
                            points[y].lastIndex - 1 -> 2
                            else -> 1
                        },
                    )
                    measure.setPath(path, false)

                    for (i in 1..<stepsX) {
                        measure.getPosition(i / stepsX.toFloat() * measure.length).let {
                            this[(x * stepsX) + i, (y * stepsY)] = Offset(it.x, it.y)
                            setColor(
                                (x * stepsX) + i, (y * stepsY),
                                lerp(points[y][x].second, points[y][x + 1].second, i / stepsX.toFloat()),
                            )
                        }
                    }
                }
            }
        }

        for (y in 0..<points.lastIndex) {
            for (x in 0..<this.xLength) {
                val path = cubicPathY(
                    point1 = this[x, y * stepsY].let { Offset(it.x, it.y) },
                    point2 = this[x, (y + 1) * stepsY].let { Offset(it.x, it.y) },
                    when (y) {
                        0 -> 0
                        points[y].lastIndex - 1 -> 2
                        else -> 1
                    },
                )
                measure.setPath(path, false)
                for (i in (1..<stepsY)) {
                    val point3 = measure.getPosition(i / stepsY.toFloat() * measure.length).let {
                        Offset(it.x, it.y)
                    }
                    this[x, ((y * stepsY) + i)] = point3
                    setColor(
                        x, ((y * stepsY) + i),
                        lerp(getColor(x, y * stepsY), getColor(x, (y + 1) * stepsY), i / stepsY.toFloat()),
                    )
                }
            }
        }
    }

    operator fun get(x: Int, y: Int): Offset = offsets[(y * xLength) + x]

    private fun getColor(x: Int, y: Int): Color = colors[(y * xLength) + x]

    private operator fun set(x: Int, y: Int, offset: Offset) {
        offsets[(y * xLength) + x] = Offset(offset.x, offset.y)
    }

    private fun setColor(x: Int, y: Int, color: Color) {
        colors[(y * xLength) + x] = color
    }
}

private fun cubicPathX(point1: Offset, point2: Offset, position: Int): Path {
    return Path().apply {
        moveTo(point1.x, point1.y)
        val delta = (point2.x - point1.x) * .5f
        when (position) {
            0 -> cubicTo(point1.x, point1.y, point2.x - delta, point2.y, point2.x, point2.y)
            2 -> cubicTo(point1.x + delta, point1.y, point2.x, point2.y, point2.x, point2.y)
            else -> cubicTo(point1.x + delta, point1.y, point2.x - delta, point2.y, point2.x, point2.y)
        }
        lineTo(point2.x, point2.y)
    }
}

private fun cubicPathY(point1: Offset, point2: Offset, position: Int): Path {
    return Path().apply {
        moveTo(point1.x, point1.y)
        val delta = (point2.y - point1.y) * .5f
        when (position) {
            0 -> cubicTo(point1.x, point1.y, point2.x, point2.y - delta, point2.x, point2.y)
            2 -> cubicTo(point1.x, point1.y + delta, point2.x, point2.y, point2.x, point2.y)
            else -> cubicTo(point1.x, point1.y + delta, point2.x, point2.y - delta, point2.x, point2.y)
        }
        lineTo(point2.x, point2.y)
    }
}

private val meshPaint = Paint()

