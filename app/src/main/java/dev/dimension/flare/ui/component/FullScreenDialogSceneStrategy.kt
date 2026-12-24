package dev.dimension.flare.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import compose.icons.FontAwesomeIcons
import compose.icons.fontawesomeicons.Solid
import compose.icons.fontawesomeicons.solid.Pen
import dev.dimension.flare.ui.component.platform.LocalWindowSizeClass
import dev.dimension.flare.ui.component.platform.WindowSizeClass
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.lerp as lerpColor

internal data class FullScreenDialogProperties(
    val sharedBoundsKey: String? = null,
)

private data class InsetRoundedRectShape(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerRadii: DisplayCornerRadii,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val clampedRight = right.coerceAtLeast(left)
        val clampedBottom = bottom.coerceAtLeast(top)
        val maxRadius = (minOf(clampedRight - left, clampedBottom - top) * 0.5f).coerceAtLeast(0f)

        fun safeCorner(radius: Float): CornerRadius {
            val clamped = radius.coerceIn(0f, maxRadius)
            return CornerRadius(clamped, clamped)
        }

        return Outline.Rounded(
            RoundRect(
                left = left,
                top = top,
                right = clampedRight,
                bottom = clampedBottom,
                topLeftCornerRadius = safeCorner(cornerRadii.topLeft),
                topRightCornerRadius = safeCorner(cornerRadii.topRight),
                bottomRightCornerRadius = safeCorner(cornerRadii.bottomRight),
                bottomLeftCornerRadius = safeCorner(cornerRadii.bottomLeft),
            ),
        )
    }
}

internal fun computeFabExpandCornerRadii(
    fabCornerPx: Float,
    midFlightCornerPx: Float,
    screenCorners: DisplayCornerRadii,
    progress: Float,
): DisplayCornerRadii {
    val p = progress.coerceIn(0f, 1f)

    fun resolveCorner(targetPx: Float): Float =
        if (targetPx > 0f) {
            lerp(fabCornerPx, targetPx, p)
        } else {
            val midCorner = minOf(fabCornerPx, midFlightCornerPx)
            if (p <= 0.55f) {
                lerp(fabCornerPx, midCorner, p / 0.55f)
            } else {
                lerp(midCorner, 0f, ((p - 0.55f) / 0.45f).coerceIn(0f, 1f))
            }
        }

    return DisplayCornerRadii(
        topLeft = resolveCorner(screenCorners.topLeft),
        topRight = resolveCorner(screenCorners.topRight),
        bottomRight = resolveCorner(screenCorners.bottomRight),
        bottomLeft = resolveCorner(screenCorners.bottomLeft),
    )
}

internal fun computeDismissCornerRadii(
    fallbackTopCornerPx: Float,
    screenCorners: DisplayCornerRadii,
    detachProgress: Float,
): DisplayCornerRadii {
    val detachT = detachProgress.coerceIn(0f, 1f)
    val fallbackTop = lerp(0f, fallbackTopCornerPx, detachT)
    return DisplayCornerRadii(
        topLeft = if (screenCorners.topLeft > 0f) screenCorners.topLeft else fallbackTop,
        topRight = if (screenCorners.topRight > 0f) screenCorners.topRight else fallbackTop,
        bottomRight = screenCorners.bottomRight,
        bottomLeft = screenCorners.bottomLeft,
    )
}

private fun computeFabRevealRect(
    anchor: FabAnchorBounds,
    overlayOrigin: Offset,
    containerSize: Size,
    progress: Float,
): Rect {
    val fabLeft = (anchor.boundsInWindow.left - overlayOrigin.x).coerceIn(0f, containerSize.width)
    val fabTop = (anchor.boundsInWindow.top - overlayOrigin.y).coerceIn(0f, containerSize.height)
    val fabRight = (anchor.boundsInWindow.right - overlayOrigin.x).coerceIn(fabLeft, containerSize.width)
    val fabBottom = (anchor.boundsInWindow.bottom - overlayOrigin.y).coerceIn(fabTop, containerSize.height)
    val p = progress.coerceIn(0f, 1f)
    return Rect(
        left = lerp(fabLeft, 0f, p),
        top = lerp(fabTop, 0f, p),
        right = lerp(fabRight, containerSize.width, p),
        bottom = lerp(fabBottom, containerSize.height, p),
    )
}

private class FullScreenDialogScene<T : Any>(
    override val key: Any,
    override val previousEntries: List<NavEntry<T>>,
    override val overlaidEntries: List<NavEntry<T>>,
    private val entry: NavEntry<T>,
    private val properties: FullScreenDialogProperties,
    private val onBack: () -> Unit,
) : OverlayScene<T> {
    override val entries: List<NavEntry<T>> = listOf(entry)

    // Start closed on frame 0 so cold composition of ComposeScreen finishes before the
    // M3 Emphasized enter clock begins (prevents skipping the FAB takeoff frames).
    private val visibleState = MutableTransitionState(false)
    private val dismissRequestedState = mutableStateOf(false)
    private val inputFocusReadyState = mutableStateOf(false)
    private var isOverlayAttached by mutableStateOf(false)

    override val content: @Composable (() -> Unit) = {
        val overlayHost = LocalFullScreenDialogOverlayHost.current
        // Capture the triggering FAB's window bounds once before it hides on open.
        val capturedFabAnchor =
            remember(this, overlayHost, properties.sharedBoundsKey) {
                properties.sharedBoundsKey?.let { overlayHost?.fabAnchor(it) }
            }
        val overlayComposable: @Composable () -> Unit =
            remember(this, capturedFabAnchor) {
                {
                    DisposableEffect(this) {
                        isOverlayAttached = true
                        onDispose {
                            isOverlayAttached = false
                        }
                    }
                    LaunchedEffect(this) {
                        withFrameNanos { }
                        if (!dismissRequestedState.value) {
                            visibleState.targetState = true
                        }
                    }

                    val isCompact = LocalWindowSizeClass.current == WindowSizeClass.Compact
                    val isDark = MaterialTheme.colorScheme.isDarkComposeSurface()
                    val isDismissing = dismissRequestedState.value || (visibleState.currentState && !visibleState.targetState)
                    val hasCompactFabReveal = isCompact && capturedFabAnchor != null
                    val density = LocalDensity.current
                    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
                    val scrimTargetAlpha =
                        when {
                            isCompact && isDark -> 0.40f
                            isCompact -> 0.28f
                            isDark -> 0.56f
                            else -> 0.36f
                        }

                    val dialogTransition = rememberTransition(visibleState, label = "FullScreenDialogOverlay")
                    val scrimAlpha by dialogTransition.animateFloat(
                        transitionSpec = {
                            if (targetState) {
                                tween(durationMillis = 200, easing = LinearOutSlowInEasing)
                            } else {
                                tween(durationMillis = 180, easing = FastOutLinearInEasing)
                            }
                        },
                        label = "FullScreenDialogScrimAlpha",
                    ) { visible ->
                        if (visible) scrimTargetAlpha else 0f
                    }
                    // Compact:
                    // - Open from FAB (M3 Emphasized container transform + GM3_Dialogs_Guidelines_25):
                    //   450ms two-segment Emphasized S-curve (gentle takeoff -> fast sweep -> long settle).
                    // - Open without FAB: 320ms Emphasized Decelerate slide-up.
                    // - Close (M3 GM3_Dialogs_Guidelines_26): 240ms Emphasized Accelerate downward slide-out.
                    // Expanded / Medium (M3 GM3_Dialogs_Guidelines_37):
                    // - Open: 280ms Emphasized Decelerate vertical top-down unmask.
                    // - Close: 200ms Emphasized Accelerate vertical collapse.
                    val motionProgress by dialogTransition.animateFloat(
                        transitionSpec = {
                            when {
                                isCompact && targetState -> {
                                    tween(
                                        durationMillis = if (hasCompactFabReveal) 450 else 320,
                                        easing =
                                            if (hasCompactFabReveal) {
                                                M3EmphasizedEasing
                                            } else {
                                                M3EmphasizedDecelerateEasing
                                            },
                                    )
                                }

                                isCompact -> {
                                    tween(
                                        durationMillis = 240,
                                        easing = M3EmphasizedAccelerateEasing,
                                    )
                                }

                                targetState -> {
                                    tween(
                                        durationMillis = 280,
                                        easing = M3EmphasizedDecelerateEasing,
                                    )
                                }

                                else -> {
                                    tween(
                                        durationMillis = 200,
                                        easing = M3EmphasizedAccelerateEasing,
                                    )
                                }
                            }
                        },
                        label = "FullScreenDialogMotionProgress",
                    ) { visible ->
                        if (visible) 1f else 0f
                    }
                    // Clean fades (M3 Applying Transitions):
                    // 1) Outgoing FAB pen icon dissolves cleanly during takeoff (0..65ms).
                    // 2) Incoming Compose content fades in strictly after icon disappears (70..230ms).
                    // 3) Container background blends primaryContainer -> targetSurface across mid-sweep (65..250ms).
                    val fabIconFadeAlpha by dialogTransition.animateFloat(
                        transitionSpec = {
                            if (targetState) {
                                tween(
                                    durationMillis = 65,
                                    easing = FastOutLinearInEasing,
                                )
                            } else {
                                snap()
                            }
                        },
                        label = "FullScreenDialogFabIconAlpha",
                    ) { visible ->
                        if (visible) 0f else 1f
                    }
                    val fabRevealContentAlpha by dialogTransition.animateFloat(
                        transitionSpec = {
                            if (targetState) {
                                tween(
                                    durationMillis = 160,
                                    delayMillis = 70,
                                    easing = LinearOutSlowInEasing,
                                )
                            } else {
                                snap()
                            }
                        },
                        label = "FullScreenDialogFabContentAlpha",
                    ) { visible ->
                        if (visible) 1f else 0f
                    }
                    LaunchedEffect(this, hasCompactFabReveal) {
                        if (inputFocusReadyState.value) return@LaunchedEffect
                        if (hasCompactFabReveal) {
                            // Wait past the 0..70ms FAB takeoff & pen-icon dissolve so IME IPC
                            // doesn't drop takeoff frames, then let the keyboard rise in parallel
                            // with the rest of the 450ms M3 Emphasized container transform.
                            snapshotFlow {
                                dismissRequestedState.value ||
                                    (visibleState.targetState && (fabRevealContentAlpha > 0f || visibleState.isIdle))
                            }.first { it }
                        } else {
                            // Wait for frame 0 cold composition to settle and the enter transition
                            // clock to kick off, then open the keyboard in lockstep with the dialog.
                            snapshotFlow {
                                dismissRequestedState.value || visibleState.targetState
                            }.first { it }
                            if (!dismissRequestedState.value) {
                                withFrameNanos { }
                            }
                        }
                        if (!dismissRequestedState.value) {
                            inputFocusReadyState.value = true
                        }
                    }
                    val fabSurfaceBlend by dialogTransition.animateFloat(
                        transitionSpec = {
                            if (targetState) {
                                tween(
                                    durationMillis = 185,
                                    delayMillis = 65,
                                    easing = FastOutSlowInEasing,
                                )
                            } else {
                                snap()
                            }
                        },
                        label = "FullScreenDialogFabSurfaceBlend",
                    ) { visible ->
                        if (visible) 1f else 0f
                    }
                    val modalFadeAlpha by dialogTransition.animateFloat(
                        transitionSpec = {
                            if (targetState) {
                                tween(
                                    durationMillis = if (isCompact) 160 else 120,
                                    easing = LinearOutSlowInEasing,
                                )
                            } else {
                                tween(
                                    durationMillis = 140,
                                    easing = FastOutLinearInEasing,
                                )
                            }
                        },
                        label = "FullScreenDialogModalAlpha",
                    ) { visible ->
                        if (visible) 1f else 0f
                    }

                    val targetSurfaceColor = adaptiveComposeContainerColor(isDialog = !isCompact)
                    val fabContainerColor = MaterialTheme.colorScheme.primaryContainer
                    val fabIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    val dialogOutlineColor =
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.38f else 0.25f)

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { coordinates ->
                                    if (coordinates.isAttached) {
                                        overlayOrigin = coordinates.positionInWindow()
                                    }
                                }.semantics(mergeDescendants = false) {
                                    isTraversalGroup = true
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .matchParentSize()
                                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = scrimAlpha))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {},
                                    ).clearAndSetSemantics {},
                        )
                        BackHandler(enabled = !isDismissing, onBack = onBack)

                        if (isCompact) {
                            val isFabExpanding = hasCompactFabReveal && !isDismissing && motionProgress < 0.999f
                            val screenCorners = LocalDisplayCornerRadii.current ?: rememberDisplayCornerRadii()
                            val screenCornerShape =
                                remember(screenCorners, density) {
                                    screenCorners.toShape(density)
                                }
                            val fabCornerPx =
                                with(density) { (capturedFabAnchor?.cornerRadius ?: 28.dp).toPx() }
                            val midFlightCornerPx = with(density) { 24.dp.toPx() }
                            val fabShadowElevationPx = with(density) { 8.dp.toPx() }
                            val dismissTopCornerPx = with(density) { 20.dp.toPx() }
                            val dismissShadowElevationPx = with(density) { 10.dp.toPx() }
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val p = motionProgress.coerceIn(0f, 1f)
                                            val isModalOpening = !hasCompactFabReveal && !isDismissing && p < 0.999f
                                            when {
                                                isFabExpanding -> {
                                                    val revealRect =
                                                        computeFabRevealRect(
                                                            anchor = capturedFabAnchor,
                                                            overlayOrigin = overlayOrigin,
                                                            containerSize = size,
                                                            progress = p,
                                                        )
                                                    val corners =
                                                        computeFabExpandCornerRadii(
                                                            fabCornerPx = fabCornerPx,
                                                            midFlightCornerPx = midFlightCornerPx,
                                                            screenCorners = screenCorners,
                                                            progress = p,
                                                        )
                                                    val shadowFadeT = ((p - 0.70f) / 0.30f).coerceIn(0f, 1f)
                                                    translationY = 0f
                                                    alpha = 1f
                                                    shadowElevation = lerp(fabShadowElevationPx, 0f, shadowFadeT)
                                                    shape =
                                                        InsetRoundedRectShape(
                                                            left = revealRect.left,
                                                            top = revealRect.top,
                                                            right = revealRect.right,
                                                            bottom = revealRect.bottom,
                                                            cornerRadii = corners,
                                                        )
                                                    clip = true
                                                }

                                                // Official M3 close (GM3_Dialogs_Guidelines_26): slide cleanly downward off screen
                                                // aligned to physical display corners (or subtle top-corner lift on flat displays)
                                                // with elevation lift for clear light-mode separation.
                                                isDismissing -> {
                                                    val dismissProgress = (1f - p).coerceIn(0f, 1f)
                                                    val detachT = (dismissProgress / 0.20f).coerceIn(0f, 1f)
                                                    translationY = dismissProgress * size.height
                                                    alpha = 1f
                                                    shadowElevation = lerp(0f, dismissShadowElevationPx, detachT)
                                                    shape =
                                                        if (screenCorners.topLeft > 0f && screenCorners.topRight > 0f) {
                                                            screenCornerShape
                                                        } else {
                                                            InsetRoundedRectShape(
                                                                left = 0f,
                                                                top = 0f,
                                                                right = size.width,
                                                                bottom = size.height,
                                                                cornerRadii =
                                                                    computeDismissCornerRadii(
                                                                        fallbackTopCornerPx = dismissTopCornerPx,
                                                                        screenCorners = screenCorners,
                                                                        detachProgress = detachT,
                                                                    ),
                                                            )
                                                        }
                                                    clip = true
                                                }

                                                // Non-FAB full-screen modal open (Reply / Quote / Draft): clean vertical slide-up + fade
                                                // aligned to physical display corners while in motion.
                                                isModalOpening -> {
                                                    translationY = (1f - p) * (size.height * 0.12f)
                                                    alpha = modalFadeAlpha
                                                    if (screenCorners.hasAnyRadius) {
                                                        shape = screenCornerShape
                                                        clip = true
                                                    } else {
                                                        shape = RectangleShape
                                                        clip = false
                                                    }
                                                    shadowElevation = 0f
                                                }

                                                else -> {
                                                    translationY = 0f
                                                    alpha = 1f
                                                    shape = RectangleShape
                                                    clip = false
                                                    shadowElevation = 0f
                                                }
                                            }
                                        }.drawBehind {
                                            if (isFabExpanding) {
                                                drawRect(
                                                    color =
                                                        lerpColor(
                                                            fabContainerColor,
                                                            targetSurfaceColor,
                                                            fabSurfaceBlend.coerceIn(0f, 1f),
                                                        ),
                                                )
                                            }
                                        },
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                if (isFabExpanding) {
                                                    val revealRect =
                                                        computeFabRevealRect(
                                                            anchor = capturedFabAnchor,
                                                            overlayOrigin = overlayOrigin,
                                                            containerSize = size,
                                                            progress = motionProgress,
                                                        )
                                                    val widthFraction =
                                                        if (size.width > 0f) {
                                                            (revealRect.width / size.width).coerceIn(0.84f, 1f)
                                                        } else {
                                                            1f
                                                        }
                                                    transformOrigin = TransformOrigin(0f, 0f)
                                                    scaleX = widthFraction
                                                    scaleY = widthFraction
                                                    translationX = revealRect.left
                                                    translationY = revealRect.top
                                                    alpha = fabRevealContentAlpha.coerceIn(0f, 1f)
                                                } else {
                                                    transformOrigin = TransformOrigin.Center
                                                    scaleX = 1f
                                                    scaleY = 1f
                                                    translationX = 0f
                                                    translationY = 0f
                                                    alpha = 1f
                                                }
                                            },
                                ) {
                                    entry.Content()
                                }
                                // Dissolve the FAB's pen icon inside the launching container bounds before content fades in.
                                if (isFabExpanding && fabIconFadeAlpha > 0.01f) {
                                    val anchor = capturedFabAnchor
                                    val fabWidthDp =
                                        with(density) {
                                            anchor.boundsInWindow.width
                                                .coerceAtLeast(1f)
                                                .toDp()
                                        }
                                    val fabHeightDp =
                                        with(density) {
                                            anchor.boundsInWindow.height
                                                .coerceAtLeast(1f)
                                                .toDp()
                                        }
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(width = fabWidthDp, height = fabHeightDp)
                                                .graphicsLayer {
                                                    val p = motionProgress.coerceIn(0f, 1f)
                                                    val fabLeft = anchor.boundsInWindow.left - overlayOrigin.x
                                                    val fabTop = anchor.boundsInWindow.top - overlayOrigin.y
                                                    translationX = lerp(fabLeft, 0f, p * 0.25f)
                                                    translationY = lerp(fabTop, 0f, p * 0.25f)
                                                    alpha = fabIconFadeAlpha.coerceIn(0f, 1f)
                                                },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = FontAwesomeIcons.Solid.Pen,
                                            contentDescription = null,
                                            tint = fabIconColor,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            // Official M3 basic modal dialog enter/exit (GM3_Dialogs_Guidelines_37):
                            // 1:1 full-width vertical unmask from top with 28dp rounded corners and crisp fade.
                            val dialogCornerPx = with(density) { 28.dp.toPx() }
                            val dialogTravelPx = with(density) { 20.dp.toPx() }
                            val borderStrokePx = with(density) { 1.dp.toPx() }
                            Box(
                                modifier =
                                    Modifier
                                        .safeDrawingPadding()
                                        .imePadding()
                                        .padding(24.dp)
                                        .graphicsLayer {
                                            val p = motionProgress.coerceIn(0f, 1f)
                                            translationY = -dialogTravelPx * (1f - p)
                                            alpha = modalFadeAlpha.coerceIn(0f, 1f)
                                        }.drawWithCache {
                                            val revealPath = Path()
                                            onDrawWithContent {
                                                val p = motionProgress.coerceIn(0f, 1f)
                                                if (p < 0.999f) {
                                                    val revealHeight = (size.height * lerp(0.28f, 1f, p)).coerceAtLeast(dialogCornerPx * 2f)
                                                    val clampedHeight = revealHeight.coerceAtMost(size.height)
                                                    revealPath.reset()
                                                    revealPath.addRoundRect(
                                                        RoundRect(
                                                            left = 0f,
                                                            top = 0f,
                                                            right = size.width,
                                                            bottom = clampedHeight,
                                                            cornerRadius = CornerRadius(dialogCornerPx, dialogCornerPx),
                                                        ),
                                                    )
                                                    clipPath(revealPath) {
                                                        this@onDrawWithContent.drawContent()
                                                    }
                                                    drawPath(
                                                        path = revealPath,
                                                        color = dialogOutlineColor,
                                                        style = Stroke(width = borderStrokePx),
                                                    )
                                                } else {
                                                    drawContent()
                                                }
                                            }
                                        },
                            ) {
                                entry.Content()
                            }
                        }
                    }
                }
            }
        if (overlayHost != null) {
            DisposableEffect(overlayHost, overlayComposable) {
                overlayHost.show(
                    content = overlayComposable,
                    sharedBoundsKey = properties.sharedBoundsKey,
                    visibleState = visibleState,
                    dismissRequested = dismissRequestedState,
                    inputFocusReady = inputFocusReadyState,
                )
                onDispose {
                    overlayHost.clearIfMatches(overlayComposable)
                }
            }
        } else {
            overlayComposable()
        }
    }

    override suspend fun onRemove() {
        dismissRequestedState.value = true
        visibleState.targetState = false
        if (!isOverlayAttached) return
        snapshotFlow {
            !isOverlayAttached || (visibleState.isIdle && !visibleState.currentState)
        }.first { it }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as FullScreenDialogScene<*>

        return key == other.key &&
            previousEntries.map { it.contentKey } == other.previousEntries.map { it.contentKey } &&
            overlaidEntries.map { it.contentKey } == other.overlaidEntries.map { it.contentKey } &&
            entry.contentKey == other.entry.contentKey &&
            properties == other.properties
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + previousEntries.map { it.contentKey }.hashCode()
        result = 31 * result + overlaidEntries.map { it.contentKey }.hashCode()
        result = 31 * result + entry.contentKey.hashCode()
        result = 31 * result + properties.hashCode()
        return result
    }
}

@Composable
internal fun <T : Any> rememberFullScreenDialogSceneStrategy(): FullScreenDialogSceneStrategy<T> =
    remember {
        FullScreenDialogSceneStrategy()
    }

internal class FullScreenDialogSceneStrategy<T : Any> : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        if (entries.size <= 1) return null
        val lastEntry = entries.lastOrNull() ?: return null
        val properties = lastEntry.metadata[FULL_SCREEN_DIALOG_KEY] as? FullScreenDialogProperties ?: return null
        val underlyingEntries = entries.dropLast(1)
        return FullScreenDialogScene(
            key = lastEntry.contentKey,
            previousEntries = underlyingEntries,
            overlaidEntries = underlyingEntries,
            entry = lastEntry,
            properties = properties,
            onBack = onBack,
        )
    }

    companion object {
        internal const val FULL_SCREEN_DIALOG_KEY = "full_screen_dialog"

        fun fullScreenDialog(sharedBoundsKey: String? = null): Map<String, Any> =
            mapOf(
                FULL_SCREEN_DIALOG_KEY to FullScreenDialogProperties(sharedBoundsKey = sharedBoundsKey),
            )
    }
}
