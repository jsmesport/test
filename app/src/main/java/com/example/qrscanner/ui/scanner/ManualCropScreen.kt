package com.example.qrscanner.ui.scanner

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.qrscanner.scanner.NormalizedCropRect
import kotlin.math.hypot
import kotlin.math.min

private enum class DragMode {
    NONE,
    MOVE,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualCropScreen(
    documentBitmap: Bitmap,
    initialCropRect: NormalizedCropRect,
    onCropRectChanged: (NormalizedCropRect) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)

    val imageBitmap = remember(documentBitmap) { documentBitmap.asImageBitmap() }
    var activeRect by remember(initialCropRect) { mutableStateOf(initialCropRect) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cropper_title)) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.85f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.9f))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.cropper_instruction),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            activeRect = initialCropRect
                            onCropRectChanged(initialCropRect)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("reset_crop_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.cropper_reset),
                            color = Color.White,
                        )
                    }
                    Button(
                        onClick = onApply,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("apply_crop_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.cropper_apply))
                    }
                }
            }
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val scale = min(containerW / documentBitmap.width, containerH / documentBitmap.height)
            val imgDisplayW = documentBitmap.width * scale
            val imgDisplayH = documentBitmap.height * scale
            val imgOffsetX = (containerW - imgDisplayW) / 2f
            val imgOffsetY = (containerH - imgDisplayH) / 2f

            val handleTouchRadiusPx = with(LocalDensity.current) { 36.dp.toPx() }
            var dragMode by remember { mutableStateOf(DragMode.NONE) }

            Image(
                bitmap = imageBitmap,
                contentDescription = stringResource(R.string.cropper_title),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(imgDisplayW, imgDisplayH, imgOffsetX, imgOffsetY) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val l = imgOffsetX + activeRect.left * imgDisplayW
                                val t = imgOffsetY + activeRect.top * imgDisplayH
                                val r = imgOffsetX + activeRect.right * imgDisplayW
                                val b = imgOffsetY + activeRect.bottom * imgDisplayH

                                dragMode = when {
                                    hypot(start.x - l, start.y - t) <= handleTouchRadiusPx -> DragMode.TOP_LEFT
                                    hypot(start.x - r, start.y - t) <= handleTouchRadiusPx -> DragMode.TOP_RIGHT
                                    hypot(start.x - l, start.y - b) <= handleTouchRadiusPx -> DragMode.BOTTOM_LEFT
                                    hypot(start.x - r, start.y - b) <= handleTouchRadiusPx -> DragMode.BOTTOM_RIGHT
                                    start.x in l..r && start.y in t..b -> DragMode.MOVE
                                    else -> DragMode.NONE
                                }
                            },
                            onDragEnd = { dragMode = DragMode.NONE },
                            onDragCancel = { dragMode = DragMode.NONE },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val dx = dragAmount.x / imgDisplayW
                                val dy = dragAmount.y / imgDisplayH
                                val minSize = 0.08f
                                val cur = activeRect
                                val updated = when (dragMode) {
                                    DragMode.MOVE -> {
                                        val w = cur.right - cur.left
                                        val h = cur.bottom - cur.top
                                        val nl = (cur.left + dx).coerceIn(0f, 1f - w)
                                        val nt = (cur.top + dy).coerceIn(0f, 1f - h)
                                        NormalizedCropRect(nl, nt, nl + w, nt + h)
                                    }
                                    DragMode.TOP_LEFT -> cur.copy(
                                        left = (cur.left + dx).coerceIn(0f, cur.right - minSize),
                                        top = (cur.top + dy).coerceIn(0f, cur.bottom - minSize),
                                    )
                                    DragMode.TOP_RIGHT -> cur.copy(
                                        right = (cur.right + dx).coerceIn(cur.left + minSize, 1f),
                                        top = (cur.top + dy).coerceIn(0f, cur.bottom - minSize),
                                    )
                                    DragMode.BOTTOM_LEFT -> cur.copy(
                                        left = (cur.left + dx).coerceIn(0f, cur.right - minSize),
                                        bottom = (cur.bottom + dy).coerceIn(cur.top + minSize, 1f),
                                    )
                                    DragMode.BOTTOM_RIGHT -> cur.copy(
                                        right = (cur.right + dx).coerceIn(cur.left + minSize, 1f),
                                        bottom = (cur.bottom + dy).coerceIn(cur.top + minSize, 1f),
                                    )
                                    DragMode.NONE -> cur
                                }
                                activeRect = updated
                                onCropRectChanged(updated)
                            },
                        )
                    },
            ) {
                val cropLeft = imgOffsetX + activeRect.left * imgDisplayW
                val cropTop = imgOffsetY + activeRect.top * imgDisplayH
                val cropRight = imgOffsetX + activeRect.right * imgDisplayW
                val cropBottom = imgOffsetY + activeRect.bottom * imgDisplayH
                val cropW = cropRight - cropLeft
                val cropH = cropBottom - cropTop

                // Dim outside crop region
                val fullPath = Path().apply {
                    addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
                }
                val holePath = Path().apply {
                    addRect(androidx.compose.ui.geometry.Rect(cropLeft, cropTop, cropRight, cropBottom))
                }
                val overlayPath = Path.combine(PathOperation.Difference, fullPath, holePath)
                drawPath(overlayPath, color = Color.Black.copy(alpha = 0.58f))

                // Crop border + rule-of-thirds guides
                drawRect(
                    color = Color(0xFF4FD1C5),
                    topLeft = Offset(cropLeft, cropTop),
                    size = Size(cropW, cropH),
                    style = Stroke(width = 2.5.dp.toPx()),
                )

                val gridColor = Color.White.copy(alpha = 0.35f)
                drawLine(gridColor, Offset(cropLeft + cropW / 3f, cropTop), Offset(cropLeft + cropW / 3f, cropBottom), 1.dp.toPx())
                drawLine(gridColor, Offset(cropLeft + 2f * cropW / 3f, cropTop), Offset(cropLeft + 2f * cropW / 3f, cropBottom), 1.dp.toPx())
                drawLine(gridColor, Offset(cropLeft, cropTop + cropH / 3f), Offset(cropRight, cropTop + cropH / 3f), 1.dp.toPx())
                drawLine(gridColor, Offset(cropLeft, cropTop + 2f * cropH / 3f), Offset(cropRight, cropTop + 2f * cropH / 3f), 1.dp.toPx())

                // Corner handles
                val handleRadius = 10.dp.toPx()
                val corners = listOf(
                    Offset(cropLeft, cropTop),
                    Offset(cropRight, cropTop),
                    Offset(cropLeft, cropBottom),
                    Offset(cropRight, cropBottom),
                )
                for (corner in corners) {
                    drawCircle(color = Color(0xFF4FD1C5), radius = handleRadius, center = corner)
                    drawCircle(color = Color.White, radius = handleRadius * 0.55f, center = corner)
                }
            }
        }
    }
}
