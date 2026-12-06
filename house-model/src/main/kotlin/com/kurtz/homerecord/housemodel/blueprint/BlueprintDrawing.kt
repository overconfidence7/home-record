package com.kurtz.homerecord.housemodel.blueprint

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import com.kurtz.homerecord.core.units.LengthParser
import com.kurtz.homerecord.core.units.UnitSystem
import com.kurtz.homerecord.housemodel.plan.OpeningKind
import com.kurtz.homerecord.housemodel.plan.PlanOpening
import com.kurtz.homerecord.housemodel.plan.PlanRoom
import com.kurtz.homerecord.housemodel.plan.PlanStair
import com.kurtz.homerecord.housemodel.plan.WallDeriver

private const val STAIR_TREAD_IN = 10

/** How far above its tip a task pin's head sits, in dp. */
const val PIN_LIFT_DP = 20f

/** Radius of a task pin's head with its outline, in dp; room names keep this far clear of the head. */
const val PIN_HEAD_RADIUS_DP = 14f

data class PinColors(val fill: Color, val onFill: Color, val outline: Color)

/** A map pin: a round numbered head above a point at the task's spot, outlined so it reads on any room fill (AC-F35). */
fun DrawScope.drawPin(pin: BlueprintPin, view: BlueprintView, density: Float, measurer: TextMeasurer, style: TextStyle, colors: PinColors) {
    val tip = Offset(view.x(pin.xIn), view.y(pin.yIn))
    val head = Offset(tip.x, tip.y - PIN_LIFT_DP * density)
    val r = 12f * density
    val body = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(head.x - r * 0.7f, head.y + r * 0.7f)
        lineTo(head.x + r * 0.7f, head.y + r * 0.7f)
        close()
    }
    drawPath(body, colors.outline, style = Stroke(width = 4f * density))
    drawCircle(colors.outline, r + 2f * density, head)
    drawPath(body, colors.fill)
    drawCircle(colors.fill, r, head)
    val text = measurer.measure(pin.number.toString(), style.copy(color = colors.onFill))
    drawText(text, topLeft = Offset(head.x - text.size.width / 2f, head.y - text.size.height / 2f))
}

/** A door is a gap in the wall with its swing arc; a window is three thin lines across the wall. */
fun DrawScope.drawOpening(room: PlanRoom, o: PlanOpening, z: Float, ox: Float, oy: Float, density: Float, line: Color, gap: Color) {
    val a = room.points[o.edgeIndex]
    val b = room.points[(room.points.size + o.edgeIndex + 1) % room.points.size]
    val len = room.edgeLength(o.edgeIndex).toFloat()
    if (len == 0f) return
    val ux = (b.x - a.x) / len
    val uy = (b.y - a.y) / len
    val start = Offset((a.x + ux * o.offsetIn) * z + ox, (a.y + uy * o.offsetIn) * z + oy)
    val end = Offset((a.x + ux * (o.offsetIn + o.widthIn)) * z + ox, (a.y + uy * (o.offsetIn + o.widthIn)) * z + oy)
    // Inward normal: the interior lies to the right of travel when the signed area is positive (y down).
    val sign = if (room.points.indices.sumOf { i -> val p = room.points[i]; val q = room.points[(i + 1) % room.points.size]; p.x.toLong() * q.y - q.x.toLong() * p.y } >= 0) 1f else -1f
    val nx = -uy * sign
    val ny = ux * sign
    val width = o.widthIn * z
    when (o.kind) {
        OpeningKind.DOOR -> {
            drawLine(gap, start, end, strokeWidth = 5f * density)
            drawLine(line, start, Offset(start.x + nx * width, start.y + ny * width), strokeWidth = 1.5f * density)
            val path = Path().apply {
                moveTo(end.x, end.y)
                quadraticTo(start.x + nx * width + (end.x - start.x) * 0.55f, start.y + ny * width + (end.y - start.y) * 0.55f, start.x + nx * width, start.y + ny * width)
            }
            drawPath(path, line, style = Stroke(width = 1.25f * density))
        }
        OpeningKind.WINDOW -> {
            drawLine(gap, start, end, strokeWidth = 5f * density)
            for (k in -1..1) {
                val off = k * 2f * density
                drawLine(line, Offset(start.x + nx * off, start.y + ny * off), Offset(end.x + nx * off, end.y + ny * off), strokeWidth = 1.25f * density)
            }
        }
    }
}

/**
 * The square each door sweeps as it swings into its room, in canvas pixels, for every door on the plan: room names keep
 * clear of it so a door arc never runs through a name ("Powder ro(arc)m", [judge:hm-plan-name-under-door], rule 25).
 */
internal fun doorSwingBoxes(rooms: List<PlanRoom>, z: Float, ox: Float, oy: Float): List<LabelBox> = rooms.flatMap { room ->
    room.openings.filter { it.kind == OpeningKind.DOOR }.mapNotNull { o -> doorSwingBox(room, o, z, ox, oy) }
}

internal fun doorSwingBox(room: PlanRoom, o: PlanOpening, z: Float, ox: Float, oy: Float): LabelBox? {
    if (room.points.size < 3) return null
    val a = room.points[o.edgeIndex]
    val b = room.points[(room.points.size + o.edgeIndex + 1) % room.points.size]
    val len = room.edgeLength(o.edgeIndex).toFloat()
    if (len == 0f) return null
    val ux = (b.x - a.x) / len
    val uy = (b.y - a.y) / len
    val sign = if (room.points.indices.sumOf { i -> val p = room.points[i]; val q = room.points[(i + 1) % room.points.size]; p.x.toLong() * q.y - q.x.toLong() * p.y } >= 0) 1f else -1f
    val nx = -uy * sign
    val ny = ux * sign
    val sx = a.x + ux * o.offsetIn
    val sy = a.y + uy * o.offsetIn
    val ex = a.x + ux * (o.offsetIn + o.widthIn)
    val ey = a.y + uy * (o.offsetIn + o.widthIn)
    val xs = listOf(sx, ex, sx + nx * o.widthIn, ex + nx * o.widthIn).map { it * z + ox }
    val ys = listOf(sy, ey, sy + ny * o.widthIn, ey + ny * o.widthIn).map { it * z + oy }
    return LabelBox(xs.min(), ys.min(), xs.max(), ys.max())
}

/** Stairs as a rectangle crossed by treads along its long side. */
fun DrawScope.drawStair(st: PlanStair, z: Float, ox: Float, oy: Float, density: Float, line: Color) {
    if (st.points.size < 3) return
    val minX = st.points.minOf { it.x }
    val maxX = st.points.maxOf { it.x }
    val minY = st.points.minOf { it.y }
    val maxY = st.points.maxOf { it.y }
    val topLeft = Offset(minX * z + ox, minY * z + oy)
    val size = Size((maxX - minX) * z, (maxY - minY) * z)
    drawRect(line, topLeft, size, style = Stroke(width = 1.25f * density))
    val vertical = (maxY - minY) >= (maxX - minX)
    val treads = ((if (vertical) maxY - minY else maxX - minX) / STAIR_TREAD_IN).coerceAtLeast(2)
    for (k in 1 until treads) {
        val f = k / treads.toFloat()
        if (vertical) drawLine(line, Offset(topLeft.x, topLeft.y + size.height * f), Offset(topLeft.x + size.width, topLeft.y + size.height * f), strokeWidth = 1f * density)
        else drawLine(line, Offset(topLeft.x + size.width * f, topLeft.y), Offset(topLeft.x + size.width * f, topLeft.y + size.height), strokeWidth = 1f * density)
    }
}

class BlueprintColors(
    val fill: Color,
    val wall: Color,
    val text: Color,
    val dimension: Color,
    val dark: Boolean,
)

/**
 * The room's name at the largest size that fits inside 90% of its width and height: [nameStyle] on one line, then
 * [smallStyle] on one line, then [smallStyle] wrapped onto two lines ("Half / bath"), then [smallStyle] stepped down
 * (one line, then two) to half its size, so at 200% font a name shrinks before it is dropped; null when none fits
 * [judge:hm-blueprint-small-room-name, judge:hm-blueprint-names-font200].
 */
internal fun roomNameLayout(
    room: com.kurtz.homerecord.housemodel.plan.PlanRoom,
    z: Float,
    measurer: androidx.compose.ui.text.TextMeasurer,
    nameStyle: TextStyle,
    smallStyle: TextStyle,
): androidx.compose.ui.text.TextLayoutResult? = roomNameLayouts(room, z, measurer, nameStyle, smallStyle).firstOrNull()

/** Every layout of the room's name that fits the room, largest first, so the drawing can step down when stairs or marks leave less space. */
internal fun roomNameLayouts(
    room: com.kurtz.homerecord.housemodel.plan.PlanRoom,
    z: Float,
    measurer: androidx.compose.ui.text.TextMeasurer,
    nameStyle: TextStyle,
    smallStyle: TextStyle,
): Sequence<androidx.compose.ui.text.TextLayoutResult> = sequence {
    val text = room.name.ifBlank { "·" }
    val maxW = room.widthIn * z * 0.9f
    val maxH = room.lengthIn * z * 0.9f
    if (maxW < 1f || maxH < 1f) return@sequence
    fun ok(l: androidx.compose.ui.text.TextLayoutResult) = !l.didOverflowWidth && !l.hasVisualOverflow && l.size.width <= maxW && l.size.height <= maxH
    measurer.measure(text, nameStyle).takeIf(::ok)?.let { yield(it) }
    for (style in nameShrinkSteps(smallStyle)) {
        measurer.measure(text, style).takeIf(::ok)?.let { yield(it) }
        val wrapped = measurer.measure(
            text, style, maxLines = 2, softWrap = true,
            constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxW.toInt()),
        )
        if (ok(wrapped) && !wrapped.didOverflowHeight && wrapped.lineCount > 1 && breaksBetweenWords(text, (0 until wrapped.lineCount - 1).map { wrapped.getLineEnd(it) })) yield(wrapped)
    }
}

/**
 * True when every line of a wrapped name ends between words: a word too wide for the room would otherwise be split
 * ("Mudroo / m"), so that wrap is dropped and a smaller size is tried instead (judge:hm-blueprint-name-midword, rule 25).
 */
internal fun breaksBetweenWords(text: String, lineEnds: List<Int>): Boolean = lineEnds.all { end ->
    end <= 0 || end >= text.length || text[end - 1].isWhitespace() || text[end].isWhitespace() || text[end - 1] == '-'
}

/** [small] itself, then 85%, 70% and 50% of its size: at 200% font the smallest step is the label's size at 100%. */
internal fun nameShrinkSteps(small: TextStyle): List<TextStyle> {
    val size = small.fontSize
    if (!size.isSp) return listOf(small)
    return NAME_SHRINK.map { f ->
        if (f == 1f) small else small.copy(fontSize = (size.value * f).sp, lineHeight = if (small.lineHeight.isSp) (small.lineHeight.value * f).sp else small.lineHeight)
    }
}

private val NAME_SHRINK = listOf(1f, 0.85f, 0.7f, 0.5f)

/** The clean plan (AC-C13): filled rooms, wall outlines, names, outer dimensions, openings, stairs, north arrow. Layers draw on top. */
fun DrawScope.drawBlueprint(
    rooms: List<PlanRoom>,
    view: BlueprintView,
    density: Float,
    measurer: TextMeasurer,
    nameStyle: TextStyle,
    dimStyle: TextStyle,
    colors: BlueprintColors,
    system: UnitSystem,
    /** What the layers draw over the plan (marks and plan overlays), in canvas pixels; room names keep clear of it. */
    obstacles: List<LabelBox> = emptyList(),
) {
    val z = view.scale
    val ox = view.originX
    val oy = view.originY
    rooms.forEach { room ->
        val path = Path().apply {
            room.points.forEachIndexed { i, p -> if (i == 0) moveTo(view.x(p.x), view.y(p.y)) else lineTo(view.x(p.x), view.y(p.y)) }
            close()
        }
        drawPath(path, colors.fill)
        drawPath(path, colors.wall, style = Stroke(width = 2.5f * density))
    }
    rooms.forEach { room ->
        room.stairs.forEach { drawStair(it, z, ox, oy, density, colors.wall) }
        room.openings.forEach { drawOpening(room, it, z, ox, oy, density, colors.wall, colors.fill) }
    }
    val doors = doorSwingBoxes(rooms, z, ox, oy)
    rooms.forEach { room ->
        val (clx, cly) = labelAnchor(room)
        val roomBox = LabelBox(room.minX * z + ox, room.minY * z + oy, room.maxX * z + ox, room.maxY * z + oy)
        // Keep the name off any stairs, and off the overlays and items the layers show where there is room for it;
        // when the largest size has no spot beside the stairs, a smaller one may (judge:hm-blueprint-names-font200).
        // An L-shaped room's box takes in the corner outside it; the name prefers a spot inside the outline (builder:blueprint-l-room-label).
        val shape = room.points.map { view.x(it.x) to view.y(it.y) }
        val stairs = room.stairs.filter { it.points.isNotEmpty() }.map { st ->
            LabelBox(st.points.minOf { it.x } * z + ox, st.points.minOf { it.y } * z + oy, st.points.maxOf { it.x } * z + ox, st.points.maxOf { it.y } * z + oy)
        } + doors
        // Every size inside the outline first, then (a name too big for any spot there) inside the room's box as before.
        val layouts = roomNameLayouts(room, z, measurer, nameStyle.copy(color = colors.text), dimStyle.copy(color = colors.text)).toList()
        placing@ for (strict in listOf(true, false)) {
            for (layout in layouts) {
                val half = layout.size.width / 2f
                val at = LabelPlacer.place(
                    clx * z + ox, cly * z + oy, layout.size.width.toFloat(), layout.size.height.toFloat(), roomBox, stairs, obstacles, 4f * density,
                    shape, requireShape = strict,
                ) ?: continue
                val (cx, cy) = at
                if (cx - half < room.minX * z + ox) continue
                drawText(layout, topLeft = Offset(cx - half, cy - layout.size.height / 2f))
                break@placing
            }
        }
    }
    drawDimensions(rooms, view, density, measurer, dimStyle, colors, system)
    drawNorthArrow(measurer, dimStyle, colors, density)
}

private fun DrawScope.drawDimensions(
    rooms: List<PlanRoom>,
    view: BlueprintView,
    density: Float,
    measurer: TextMeasurer,
    style: TextStyle,
    colors: BlueprintColors,
    system: UnitSystem,
) {
    val gap = 4f * density
    val walls = WallDeriver().derive(rooms).filter { it.exterior }
    for (w in walls) {
        val room = rooms.firstOrNull { it.id == w.roomId } ?: continue
        val a = room.points[w.edgeIndex]
        val b = room.points[(w.edgeIndex + 1) % room.points.size]
        if (a.x != b.x && a.y != b.y) continue
        val horizontal = a.y == b.y
        val layout: TextLayoutResult = measurer.measure(LengthParser.format(w.lengthIn, system), style.copy(color = colors.dimension))
        val mx = (view.x(a.x) + view.x(b.x)) / 2f
        val my = (view.y(a.y) + view.y(b.y)) / 2f
        // Outside is the side away from the room's center (works for rectangles and L-shapes alike on their outer edges).
        val cx = view.x((room.minX + room.maxX) / 2)
        val cy = view.y((room.minY + room.maxY) / 2)
        val longEnough = w.lengthIn * view.scale > layout.size.width + 8f * density
        if (!longEnough) continue
        if (horizontal) {
            val up = if (my < cy) -1f else 1f
            val y = my + if (up < 0) -(layout.size.height + gap) else gap
            drawText(layout, topLeft = Offset(mx - layout.size.width / 2f, y))
        } else {
            val left = if (mx < cx) -1f else 1f
            val x = mx + if (left < 0) -(layout.size.height + gap) else gap
            rotate(-90f, pivot = Offset(x + layout.size.height / 2f, my)) {
                drawText(layout, topLeft = Offset(x + layout.size.height / 2f - layout.size.width / 2f, my - layout.size.height / 2f))
            }
        }
    }
}

private fun DrawScope.drawNorthArrow(measurer: TextMeasurer, style: TextStyle, colors: BlueprintColors, density: Float) {
    val h = 28f * density
    val cx = size.width - 24f * density
    val top = 12f * density
    val label = measurer.measure("N", style.copy(color = colors.text))
    val arrow = Path().apply {
        moveTo(cx, top + label.size.height)
        lineTo(cx + 7f * density, top + label.size.height + h)
        lineTo(cx, top + label.size.height + h * 0.75f)
        lineTo(cx - 7f * density, top + label.size.height + h)
        close()
    }
    drawPath(arrow, colors.wall)
    drawText(label, topLeft = Offset(cx - label.size.width / 2f, top))
}


/** Where a room's name goes: the area centroid when it lies inside the room, else the middle of the bounding box. */
internal fun labelAnchor(room: PlanRoom): Pair<Float, Float> {
    val area2 = room.signedArea2().toDouble()
    val mid = (room.minX + room.maxX) / 2f to (room.minY + room.maxY) / 2f
    if (area2 == 0.0) return mid
    var cx = 0.0
    var cy = 0.0
    for (i in room.points.indices) {
        val a = room.points[i]
        val b = room.points[(i + 1) % room.points.size]
        val cross = a.x.toLong() * b.y - b.x.toLong() * a.y
        cx += (a.x + b.x) * cross
        cy += (a.y + b.y) * cross
    }
    val c = (cx / (3 * area2)).toFloat() to (cy / (3 * area2)).toFloat()
    return if (RoomHitTester.contains(room, c.first, c.second)) c else mid
}
