package com.kurtz.homerecord.housemodel.scene

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.toArgb
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.kurtz.homerecord.coreui.shell.LocalTagPrefix
import com.google.android.filament.Engine
import io.github.sceneview.FrameRatePolicy
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Texture
import com.kurtz.homerecord.housemodel.blueprint.RoomPalette
import com.kurtz.homerecord.housemodel.walls.WallStage
import dev.romainguy.kotlin.math.Float2
import io.github.sceneview.RenderQuality
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import dev.romainguy.kotlin.math.Float3
import dev.romainguy.kotlin.math.Mat4
import dev.romainguy.kotlin.math.lookAt
import io.github.sceneview.createDefaultCameraManipulator
import io.github.sceneview.gesture.CameraGestureDetector
import io.github.sceneview.rememberOnGestureListener
import com.kurtz.homerecord.housemodel.ui.SceneCamera
import io.github.sceneview.geometries.Geometry
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Direction
import io.github.sceneview.math.Position
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.safeDestroyGeometry
import io.github.sceneview.safeDestroyTexture
import io.github.sceneview.texture.ImageTexture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The live 3D floor (AC-C20, AC-C21) on SceneView/Filament. The scene is merged off the main thread into one renderable
 * per room and material ([SceneBatcher], AC-C24), so Filament culls room by room and a three-floor home stays near three
 * draws per room; wall faces with a picture at [stage] are textured (decoded off the main thread at the size
 * [TextureBudget] allows for every picture the scene holds, one texture per file) and keep the room's tint until their
 * texture arrives; other faces are lit in the room's tint, floors neutral, glass translucent, floors below the chosen one
 * a faint see-through grey. One finger orbits, two pan, pinch zooms (SceneView's camera manipulator); a new
 * [resetCount] puts the camera back where it started: south of the floor, turned and looking down as in
 * [SceneProjection]. With [SceneCamera.roomId] set the camera stands inside that room instead ([RoomViewpoint],
 * [LookAround], AC-C22); otherwise a tap on a room reports it through [SceneCamera.onRoomTap]. Every two seconds while frames are drawn it logs [FrameStats] under [PERF_TAG], timed from
 * [openedAtNanos] (the screen opening), for QA's AC-C24 measurement.
 */
@Composable
fun FloorSceneView(
    scene: FloorScene,
    camera: SceneCamera,
    modifier: Modifier = Modifier,
    openedAtNanos: Long = remember { System.nanoTime() },
) {
    val stage = camera.stage
    val resetCount = camera.resetCount
    val room = camera.roomId?.let { scene.rooms[it] }
    val engine = rememberEngine()
    val materialLoader = rememberMaterialLoader(engine)
    // Declared before SceneView so they are released after its nodes (Compose forgets in reverse order).
    val resources = remember(engine, materialLoader) { SceneResources(engine, materialLoader) }
    DisposableEffect(resources) { onDispose { resources.destroy() } }
    val batches by produceState(emptyList<DrawBatch>(), scene, stage) {
        value = withContext(Dispatchers.Default) { SceneBatcher.batch(scene, stage) }
    }
    val geometries = remember(engine, batches) { batches.map { it to it.mesh.toGeometry(engine) } }
    DisposableEffect(geometries) { onDispose { geometries.forEach { (_, g) -> engine.safeDestroyGeometry(g) } } }
    // Overlays and items on their walls and floors (AC-C23): one small node each, named so a tap finds its marker.
    val markerGeometries = remember(engine, camera.markers) {
        camera.markers.mapNotNull { m -> MarkerMeshBuilder.build(m).takeIf { it.triangleCount > 0 }?.let { m to it.toGeometry(engine) } }
    }
    DisposableEffect(markerGeometries) { onDispose { markerGeometries.forEach { (_, g) -> engine.safeDestroyGeometry(g) } } }
    val markerByName by rememberUpdatedState(markerGeometries.mapIndexed { i, (m, _) -> "$MARKER_PREFIX$i" to m }.toMap())
    val onMarkerTap by rememberUpdatedState(camera.onMarkerTap)

    // Sized for every picture the scene may show at any stage, so switching stages never needs a bigger budget.
    val texturePx = remember(scene) { TextureBudget.maxSidePx(scene.pictures.values.flatMap { it.values }.distinct().size) }
    val pictures = remember(batches) { batches.mapNotNull { (it.material as? DrawMaterial.Picture)?.path }.distinct() }
    // Decoded pictures are handed to Filament and not kept: the GPU copy is the only one held while the screen is open.
    val unreadable = remember { java.util.Collections.synchronizedSet(mutableSetOf<String>()) }
    LaunchedEffect(pictures, texturePx) {
        pictures.filterNot(resources::hasTexture).forEach { path ->
            val bitmap = withContext(Dispatchers.IO) { decode(path, texturePx) }
            if (bitmap == null) {
                unreadable += path // keeps its tint; the scene does not wait for it
                return@forEach
            }
            resources.addTexture(path, bitmap)
        }
    }
    // Another floor's pictures are released once its nodes are gone (R10): flipping floors, rotating or coming back
    // never holds more than this scene's pictures (every stage, so a stage switch needs no reload) within the budget.
    val keep = remember(scene, pictures) { scene.pictures.values.flatMap { it.values }.toSet() + pictures }
    LaunchedEffect(keep) { resources.retainOnly(keep) }

    val stats = remember(openedAtNanos) { FrameStats(openedAtNanos) }
    val draws by rememberUpdatedState(geometries.size)
    val onRoomTap by rememberUpdatedState(camera.onRoomTap)
    LaunchedEffect(stats) {
        var logged = -1L
        while (true) {
            delay(PERF_LOG_MS)
            if (stats.frames != logged) {
                logged = stats.frames
                Log.i(PERF_TAG, stats.summary(draws = draws, textures = resources.textureCount, texturePx = texturePx))
            }
        }
    }

    val bounds = scene.focus
    val lookAtY = scene.lookAtY
    val viewpoint = remember(room) { room?.let(RoomViewpoint::inside) }
    // The floor view fits the whole floor in the view whatever its shape ([SceneFraming]); set once the view is measured.
    var aspect by remember { mutableFloatStateOf(0f) }
    val manipulator = remember(bounds, lookAtY, resetCount, room, viewpoint, aspect) {
        if (room != null && viewpoint != null) return@remember LookAroundManipulator(LookAround(viewpoint, room))
        val target = Position(bounds.centerX, lookAtY, bounds.centerZ)
        val distance = SceneFraming.fitDistance(bounds.radius, aspect, minRadius = MIN_RADIUS_M)
        val yaw = Math.toRadians(SceneProjection.START_YAW_DEG.toDouble())
        val pitch = Math.toRadians(SceneProjection.START_PITCH_DEG.toDouble())
        val eye = Position(
            target.x + (distance * sin(yaw) * cos(pitch)).toFloat(),
            target.y + (distance * sin(pitch)).toFloat(),
            target.z + (distance * cos(yaw) * cos(pitch)).toFloat(),
        )
        createDefaultCameraManipulator(eyePosition = eye, targetPosition = target)
    }

    // `<app>_3d_scene_drawn` appears once this scene (these batches, every picture loaded) has drawn a few frames, so a
    // flow on a slow software-rendered emulator screenshots the house, not the blank surface ([judge:qa-3d-blank-emulator]).
    // Held once (SceneView may keep its first onFrame) and reset when the scene's batches change.
    // It also needs the pixels: a PixelCopy of the view must show walls or floors standing out from the background
    // ([SceneFrameCheck]), so a frame Filament drew that never reached the screen keeps the tag off
    // ([judge:qa-3d-drawn-tag-blank]); a blank check waits [DRAWN_RETRY_FRAMES] and looks again.
    // Two good checks in a row ([SceneDrawnGate]), each also measured against the surface the scene clears to, so a white
    // or surface-coloured room view never gets the tag ([judge:hm-3d-room-blank-recurs]).
    val surfaceArgb = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
    val surfaceNow by rememberUpdatedState(surfaceArgb)
    val gate = remember { SceneDrawnGate() }
    val sceneFrames = remember { intArrayOf(0) }
    val checking = remember { booleanArrayOf(false) }
    val clearLogged = remember { booleanArrayOf(false) }
    // The skybox last recoloured and the surface colour it was given ([builder:3d-black-sky]).
    val skyApplied = remember { arrayOfNulls<Any>(2) }
    var drawn by remember { mutableStateOf(false) }
    val window = androidx.compose.ui.platform.LocalView.current.context.findWindow()
    val sceneRect = remember { android.graphics.Rect() }
    var viewSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // A new camera (standing in a room, a reset) or a new view size needs its own drawn frames: the floor view's tag
    // must not carry over to the room view ([judge:hm-3d-room-blank]).
    DisposableEffect(geometries, room?.id, resetCount, viewSize) {
        sceneFrames[0] = 0
        gate.reset()
        drawn = false
        onDispose { }
    }
    // Once drawn the scene draws on demand, so a surface that loses its picture afterwards (a resize, a shared-bounds
    // transition ending) would stay blank under the tag ([judge:hm-3d-room-blank]: a white room view passed H09/H11).
    // While the tag is shown the pixels are checked again every [RECHECK_MS]; a blank view drops the tag and goes
    // back to drawing continuously until the house is on screen again.
    LaunchedEffect(drawn) {
        while (drawn) {
            delay(RECHECK_MS)
            if (!checkOnScreen(window, sceneRect, surfaceNow)) {
                sceneFrames[0] = 0
                gate.reset()
                drawn = false
            }
        }
    }
    val loadedPictures by rememberUpdatedState(pictures)
    val prefix = LocalTagPrefix.current
    // Room names over the boxes, as the blueprint labels its rooms ([judge:hm-3d-rooms-unlabeled]); not while standing
    // inside a room. Re-placed each frame from the camera, published only when a label moves by a pixel or more.
    val cameraNode = io.github.sceneview.rememberCameraNode(engine)
    // A wider lens standing in a room, so the corner and the floor are in view ([SceneFraming]).
    val focalMm = if (room != null && viewpoint != null) SceneFraming.ROOM_FOCAL_MM else SceneFraming.FLOOR_FOCAL_MM
    LaunchedEffect(cameraNode, focalMm) { cameraNode.focalLength = focalMm }
    // Our own Filament view and renderer. The scene is opaque: a see-through (TRANSLUCENT) view makes Filament build
    // translucent post-processing programs (FXAA, then "blitLow" with FXAA off) that the emulator's GL cannot compile,
    // and Filament aborted the app on the first 3D frame ([auto:flow:house-manual:H10-3d] on a0ab29b0 and 51342ee8).
    // The opaque programs are the ones the SurfaceView build drew with for weeks. Instead of showing the screen through,
    // the renderer clears to the screen's surface colour ([SceneClearColor]), so light and dark still match.
    val filamentView = io.github.sceneview.rememberView(engine)
    val renderer = io.github.sceneview.rememberRenderer(engine)
    var labels by remember { mutableStateOf(emptyList<RoomLabel>()) }
    val labelRooms by rememberUpdatedState(if (room == null) scene.rooms.values else emptyList())
    // A label's size estimated from its text style (labelMedium, padded 6 by 2 dp) so overlapping names are left out
    // ([judge:hm-3d-labels-overlap]); a little generous, as glyphs average about 0.6 of the font size across.
    val labelStyle = androidx.compose.material3.MaterialTheme.typography.labelMedium
    val density = androidx.compose.ui.platform.LocalDensity.current
    val labelSize = remember(labelStyle, density) {
        with(density) {
            val fontPx = labelStyle.fontSize.toPx()
            val lineHeight = labelStyle.lineHeight
            val linePx = if (lineHeight.isSp) lineHeight.toPx() else fontPx * 1.4f
            val padX = 12.dp.toPx()
            val padY = 4.dp.toPx()
            val estimate: (String) -> Pair<Float, Float> = { name -> (name.length * fontPx * 0.6f + padX) to (linePx + padY) }
            estimate
        }
    }
    Box(
        modifier
            .onSizeChanged {
                viewSize = it
                if (it.width > 0 && it.height > 0) aspect = it.width.toFloat() / it.height
            }
            .onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                sceneRect.set(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
            }
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        SceneView(
            modifier = Modifier.matchParentSize(),
            // A TextureView draws the scene inline with the screen. The default SurfaceView sits behind the window and
            // shows through a hole Compose leaves for it; once a layer above it (a screen transition, the shared room
            // bounds) composites offscreen the hole is painted over, and the device showed a white or grey box with a
            // faint slab where the walls should be ([judge:hm-3d-live-no-walls], [judge:fl-3d-live-no-walls]).
            surfaceType = SurfaceType.TextureSurface,
            isOpaque = true,
            engine = engine,
            view = filamentView,
            // SceneView's Default quality (no dynamic resolution); [PlainPostProcessing] below then turns post-processing
            // off altogether, so no grading, FXAA or blit program runs on the emulator's GL.
            renderQuality = RenderQuality.Default,
            renderer = renderer,
            cameraNode = cameraNode,
            // SceneView draws on demand by default, so a still scene drew one frame and stopped: pictures decoded after
            // it never reached the screen and the drawn tag never came ([auto:flow:house-manual:H10-3d]). Frames run
            // continuously until this scene has drawn with every picture, then on demand (gestures, camera moves).
            frameRatePolicy = if (drawn) FrameRatePolicy.OnDemand() else FrameRatePolicy.Continuous(),
            materialLoader = materialLoader,
            cameraManipulator = manipulator,
            autoCenterContent = false,
            // A tap on a marker opens it (AC-C23); a tap on a room's walls or floor stands the camera inside it; other taps
            // inside a room do nothing.
            onGestureListener = rememberOnGestureListener(
                onSingleTapConfirmed = { _, node ->
                    val name = node?.name
                    val marker = name?.let(markerByName::get)
                    when {
                        marker != null -> onMarkerTap(marker)
                        name != null && room == null && !name.startsWith(MARKER_PREFIX) -> onRoomTap(name)
                    }
                },
            ),
            // Timed once the scene is on screen: the first frame counted is the first with the house in it.
            onFrame = { nanos ->
                // SceneView may apply its render quality again (a recomposition, a new view); keep the plain path.
                if (filamentView.isPostProcessingEnabled) PlainPostProcessing.apply(filamentView)
                // SceneView's effect clears an opaque view to black and may run after ours: keep the surface colour.
                val wantClear = SceneClearColor.forDirectOutput(surfaceNow)
                val clearNow = renderer.clearOptions
                if (SceneClearColor.needsReapply(clearNow.clear, clearNow.clearColor, wantClear)) {
                    if (!clearLogged[0]) {
                        clearLogged[0] = true
                        Log.i(PERF_TAG, "clear colour reapplied (was clear=${clearNow.clear} ${clearNow.clearColor?.joinToString()})")
                    }
                    renderer.clearOptions = com.google.android.filament.Renderer.ClearOptions().apply {
                        clear = true
                        clearColor = wantClear
                    }
                }
                // An opaque SceneView builds its own black skybox ([createEnvironment] with isOpaque), and a skybox paints
                // over the clear: the 1f04d878 run was still black above the walls. Give that skybox the surface colour.
                val sky = filamentView.scene?.skybox
                if (sky != null && (sky !== skyApplied[0] || skyApplied[1] != surfaceNow)) {
                    sky.setColor(SceneClearColor.skybox(surfaceNow))
                    if (skyApplied[0] == null) Log.i(PERF_TAG, "skybox set to the surface colour")
                    skyApplied[0] = sky
                    skyApplied[1] = surfaceNow
                }
                if (draws > 0) {
                    stats.onFrame(nanos)
                    if (!drawn && !checking[0] && loadedPictures.all { resources.hasTexture(it) || it in unreadable } &&
                        ++sceneFrames[0] >= DRAWN_AFTER_FRAMES
                    ) {
                        checking[0] = true
                        checkOnScreen(window, sceneRect, surfaceNow) { onScreen ->
                            checking[0] = false
                            if (gate.onCheck(onScreen)) {
                                drawn = true
                            } else {
                                sceneFrames[0] = if (onScreen) -CONFIRM_FRAMES else -DRAWN_RETRY_FRAMES
                            }
                        }
                    }
                }
                val clip = cameraNode.projectionTransform * cameraNode.viewTransform
                val next = RoomLabels.place(labelRooms, viewSize.width, viewSize.height, labelSize) { x, y, z ->
                    val c = clip * dev.romainguy.kotlin.math.Float4(x, y, z, 1f)
                    floatArrayOf(c.x, c.y, c.z, c.w)
                }.map { it.copy(x = kotlin.math.round(it.x), y = kotlin.math.round(it.y)) }
                if (next != labels) labels = next
            },
        ) {
            geometries.forEach { (batch, geometry) ->
                val material = when (val m = batch.material) {
                    is DrawMaterial.Picture -> resources.textured(m.path) ?: resources.tint(m.fallback)
                    is DrawMaterial.Tint -> resources.tint(m.index)
                    DrawMaterial.Floor -> resources.floor
                    DrawMaterial.Glass -> resources.glass
                    DrawMaterial.Ghost -> resources.ghost
                }
                MeshNode(
                    primitiveType = RenderableManager.PrimitiveType.TRIANGLES,
                    vertexBuffer = geometry.vertexBuffer,
                    indexBuffer = geometry.indexBuffer,
                    boundingBox = geometry.boundingBox,
                    materialInstance = material,
                    apply = { name = batch.roomId },
                )
            }
            markerGeometries.forEachIndexed { i, (marker, geometry) ->
                MeshNode(
                    primitiveType = RenderableManager.PrimitiveType.TRIANGLES,
                    vertexBuffer = geometry.vertexBuffer,
                    indexBuffer = geometry.indexBuffer,
                    boundingBox = geometry.boundingBox,
                    materialInstance = resources.marker(MarkerColors.of(marker)),
                    apply = { name = "$MARKER_PREFIX$i" },
                )
            }
        }
        // After SceneView's own effects (they run in composition order), which apply its render quality.
        LaunchedEffect(filamentView) { PlainPostProcessing.apply(filamentView) }
        // After SceneView's own effects (they run in composition order), which clear an opaque view to black.
        LaunchedEffect(renderer, surfaceArgb) {
            renderer.clearOptions = com.google.android.filament.Renderer.ClearOptions().apply {
                clear = true
                clearColor = SceneClearColor.forDirectOutput(surfaceArgb)
            }
        }
        // No pointer input on the labels either: a tap on a name still reaches the room below.
        labels.forEach { label ->
            androidx.compose.material3.Text(
                label.name,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                // The label keeps its measured size (a 0x0 node is left out of the accessibility tree, so Maestro and
                // TalkBack never saw the names: [auto:flow:house-manual:H10-3d]); the tag sits on the placed content.
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        layout(p.width, p.height) { p.place(label.x.toInt() - p.width / 2, label.y.toInt() - p.height / 2) }
                    }
                    .testTag("${prefix}_3d_label_${label.id}")
                    .background(
                        androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                        androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        // No pointer input: touches still reach the scene below.
        if (drawn) Box(Modifier.matchParentSize().testTag("${prefix}_3d_scene_drawn"))
    }
}

/**
 * The room view's camera (AC-C22) for SceneView: one finger turns the [look] where it stands, a pinch steps it forward
 * or back inside the room. SceneView hands over touch points with y measured up from the bottom of the view, so a drag's
 * y is turned back to screen pixels (down) before [LookAround] sees it.
 */
private class LookAroundManipulator(private val look: LookAround) : CameraGestureDetector.CameraManipulator {
    private var lastX = 0
    private var lastY = 0

    override fun setViewport(width: Int, height: Int) = Unit

    override fun getTransform(): Mat4 {
        val e = look.eye
        val t = look.target
        return lookAt(Float3(e.x, e.y, e.z), Float3(t.x, t.y, t.z), Float3(0f, 1f, 0f))
    }

    override fun grabBegin(x: Int, y: Int, strafe: Boolean) {
        lastX = x
        lastY = y
    }

    override fun grabUpdate(x: Int, y: Int) {
        look.drag((x - lastX).toFloat(), -(y - lastY).toFloat())
        lastX = x
        lastY = y
    }

    override fun grabEnd() = Unit

    override fun scrollBegin(x: Int, y: Int, separation: Float) = Unit

    override fun scrollUpdate(x: Int, y: Int, prevSeparation: Float, currSeparation: Float) =
        look.zoom(prevSeparation, currSeparation)

    override fun scrollEnd() = Unit

    override fun update(deltaTime: Float) = Unit
}

/** Material instances and textures for one engine, made on first use and released together. Main thread only. */
private class SceneResources(private val engine: Engine, private val loader: MaterialLoader) {
    private val tints = HashMap<Int, MaterialInstance>()
    /** Snapshot state, so a texture arriving recomposes the nodes that can now show it. */
    private val textures = mutableStateMapOf<String, Pair<Texture, MaterialInstance>>()
    private var destroyed = false

    val floor: MaterialInstance by lazy { loader.createColorInstance(RoomPalette.floor, roughness = 0.9f) }
    val glass: MaterialInstance by lazy { loader.createColorInstance(RoomPalette.glass, roughness = 0.1f) }
    val ghost: MaterialInstance by lazy { loader.createColorInstance(RoomPalette.ghost, roughness = 1f) }

    private val markers = HashMap<ULong, MaterialInstance>()

    /** A marker's flat layer color, a little glossy so it reads as a pipe or wire over the matte wall. */
    fun marker(color: androidx.compose.ui.graphics.Color): MaterialInstance =
        markers.getOrPut(color.value) { loader.createColorInstance(color, roughness = 0.5f) }

    fun tint(index: Int): MaterialInstance = tints.getOrPut(index) { loader.createColorInstance(RoomPalette.tint(index), roughness = 0.8f) }

    fun hasTexture(path: String) = path in textures

    val textureCount: Int get() = textures.size

    fun textured(path: String): MaterialInstance? = textures[path]?.second

    fun addTexture(path: String, bitmap: Bitmap) {
        if (destroyed || path in textures) return
        try {
            val texture = ImageTexture.Builder().bitmap(bitmap).build(engine)
            textures[path] = texture to loader.createTextureInstance(texture, roughness = 0.8f)
        } catch (e: Exception) {
            // A picture the GPU refuses leaves the wall in its tint.
            Log.w(TAG, "Wall texture not loaded", e)
        }
    }

    /** Releases the textures of pictures not in [paths]; called after the nodes that drew them are gone. */
    fun retainOnly(paths: Set<String>) {
        textures.keys.filter { it !in paths }.forEach { path ->
            val (texture, material) = textures.remove(path) ?: return@forEach
            loader.destroyMaterialInstance(material)
            engine.safeDestroyTexture(texture)
        }
    }

    fun destroy() {
        destroyed = true
        textures.values.forEach { (texture, material) ->
            loader.destroyMaterialInstance(material)
            engine.safeDestroyTexture(texture)
        }
        textures.clear()
        tints.values.forEach(loader::destroyMaterialInstance)
        tints.clear()
        markers.values.forEach(loader::destroyMaterialInstance)
        markers.clear()
    }
}

private fun MeshPart.toGeometry(engine: Engine): Geometry {
    val vertices = List(vertexCount) { i ->
        // Wall space keeps v from the top; SceneView's materials flip v when sampling (TextureUv).
        val (u, v) = TextureUv.forFilament(uvs[i * 2], uvs[i * 2 + 1])
        Geometry.Vertex(
            position = Position(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2]),
            normal = Direction(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2]),
            uvCoordinate = Float2(u, v),
        )
    }
    return Geometry.Builder().vertices(vertices).indices(indices.toList()).build(engine)
}

private fun MarkerMesh.toGeometry(engine: Engine): Geometry {
    val vertices = List(vertexCount) { i ->
        Geometry.Vertex(
            position = Position(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2]),
            normal = Direction(normals[i * 3], normals[i * 3 + 1], normals[i * 3 + 2]),
            uvCoordinate = Float2(0f, 0f),
        )
    }
    return Geometry.Builder().vertices(vertices).indices(indices.toList()).build(engine)
}

/** Decodes a wall picture no larger than [maxSidePx] on its long side, or null when it cannot be read. */
private fun decode(path: String, maxSidePx: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val sample = TextureBudget.sampleSize(bounds.outWidth, bounds.outHeight, maxSidePx)
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
} catch (e: Exception) {
    Log.w(TAG, "Wall picture unreadable", e)
    null
}

private const val TAG = "FloorScene"
/** Marker nodes are named with this prefix and their index; room nodes carry the room id. */
private const val MARKER_PREFIX = "marker:"
/** Logcat tag of the AC-C24 measurement line: `adb logcat -s HomeRecord3D`. */
const val PERF_TAG = "HomeRecord3D"
private const val PERF_LOG_MS = 2_000L
/** Frames with every picture loaded before the scene counts as drawn for `<app>_3d_scene_drawn`. */
private const val DRAWN_AFTER_FRAMES = 3
/** Frames to wait after a blank [SceneFrameCheck] before copying the view again. */
private const val DRAWN_RETRY_FRAMES = 15
/** Frames to wait after a good [SceneFrameCheck] before the confirming copy ([SceneDrawnGate]). */
private const val CONFIRM_FRAMES = 10
/** The copy checked for the drawn tag is this many times smaller than the view on each side. */
private const val CHECK_DOWNSCALE = 8
/** Share of the view's width and height left out on each side of the drawn check, clear of overlaid controls. */
private const val CHECK_INSET = 0.2f
/** How often a drawn scene's pixels are checked again, so a view that goes blank loses `<app>_3d_scene_drawn`. */
private const val RECHECK_MS = 3_000L

/**
 * Copies what the window shows inside [rect] (scene, labels and all) and reports whether [SceneFrameCheck] finds the
 * house on it; logs the share under [PERF_TAG] for QA. Without a window (previews, tests) the scene counts as shown.
 */
private suspend fun checkOnScreen(window: android.view.Window?, rect: android.graphics.Rect, surface: Int): Boolean =
    kotlinx.coroutines.suspendCancellableCoroutine { cont -> checkOnScreen(window, rect, surface) { if (cont.isActive) cont.resumeWith(Result.success(it)) } }

private fun checkOnScreen(
    window: android.view.Window?,
    rect: android.graphics.Rect,
    surface: Int,
    onResult: (Boolean) -> Unit,
) {
    if (window == null) return onResult(true)
    if (rect.width() <= 0 || rect.height() <= 0) return onResult(false)
    // Only the middle of the scene: the buttons laid over its bottom edge (Back to floor, Reset view) stood out from a
    // white room view on their own and let it pass ([judge:hm-3d-room-blank-recurs]).
    val dx = (rect.width() * CHECK_INSET).toInt()
    val dy = (rect.height() * CHECK_INSET).toInt()
    val middle = android.graphics.Rect(rect.left + dx, rect.top + dy, rect.right - dx, rect.bottom - dy)
    if (middle.width() <= 0 || middle.height() <= 0) return onResult(false)
    val bitmap = Bitmap.createBitmap(
        max(1, middle.width() / CHECK_DOWNSCALE), max(1, middle.height() / CHECK_DOWNSCALE), Bitmap.Config.ARGB_8888,
    )
    val handler = android.os.Handler(android.os.Looper.getMainLooper())
    try {
        android.view.PixelCopy.request(window, middle, bitmap, { code ->
            val ok = code == android.view.PixelCopy.SUCCESS
            val result = if (ok) {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                SceneFrameCheck.check(pixels, surface)
            } else {
                SceneFrameCheck.Result(false, 0f)
            }
            bitmap.recycle()
            Log.i(PERF_TAG, "on screen: ${result.drawn}; ${(result.share * 100).toInt()}% of the view stands out (copy $code)")
            onResult(result.drawn)
        }, handler)
    } catch (e: IllegalArgumentException) {
        // The window has no surface yet (opening or closing): try again on a later frame.
        bitmap.recycle()
        onResult(false)
    }
}

private tailrec fun android.content.Context.findWindow(): android.view.Window? = when (this) {
    is android.app.Activity -> window
    is android.content.ContextWrapper -> baseContext.findWindow()
    else -> null
}
private const val MIN_RADIUS_M = 2f

/**
 * No post-processing for flat-tinted boxes. Bloom and SSAO drew the house as a washed-out pink haze on the emulator's GL
 * (4-5% of the view standing out, [auto:3d:house-manual:house-manual] on c2b1b764); FXAA does not compile there and
 * Filament aborts on a program that fails to build (555d27cc). With all three off the haze stayed (884bf2f4): the
 * suite's F10 shot reads the clear colour (surfaceContainerLow) back as FEFEFE and the floor as FFF7FE, brighter than
 * anything the scene or the screen holds, so the last pass left, colour grading, is what lifts every pixel to white
 * on that GL. Post-processing is now off altogether: Filament writes the lit colours and the clear straight to the
 * surface, with no tone mapping, no grading LUT and no extra programs. The clear colour is given as stored
 * ([SceneClearColor.forDirectOutput]) to match the screen; lit walls come out a little deeper, which reads fine on the
 * light and dark surfaces and gives the drawn check ([SceneFrameCheck]) a clear step.
 */
internal object PlainPostProcessing {
    fun apply(view: com.google.android.filament.View) {
        view.isPostProcessingEnabled = false
        view.antiAliasing = com.google.android.filament.View.AntiAliasing.NONE
        view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply { enabled = false }
        view.ambientOcclusionOptions = view.ambientOcclusionOptions.apply { enabled = false }
        view.bloomOptions = view.bloomOptions.apply { enabled = false }
        view.dynamicResolutionOptions = view.dynamicResolutionOptions.apply { enabled = false }
        view.setShadowingEnabled(false)
    }
}
