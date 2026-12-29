package com.headphones.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.headphones.app.R
import io.github.sceneview.Scene
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberNode
import io.github.sceneview.rememberOnGestureListener

/**
 * Interactive Filament hero — orbit / pinch like Link's GROUP_DEVICE_3D.
 * Link does not ship a T200x GLB in the APK (CDN by colorId), so we bundle a
 * compact stylized TWS mesh at assets/models/t200x_buds.glb.
 */
@Composable
fun BudsHero3D(
    sppConnected: Boolean,
    statusText: String,
    modifier: Modifier = Modifier,
) {
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val cameraNode = rememberCameraNode(engine) {
        position = Position(x = 0.0f, y = 0.15f, z = 1.85f)
    }
    var yaw by remember { mutableFloatStateOf(25f) }
    var userOrbitCooldown by remember { mutableFloatStateOf(0f) }

    val modelNode = rememberNode {
        ModelNode(
            modelInstance = modelLoader.createModelInstance(
                assetFileLocation = "models/t200x_buds.glb",
            ),
            scaleToUnits = 0.95f,
            centerOrigin = Position(0.0f, 0.0f, 0.0f),
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(236.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.hero_t200x),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 36.dp, vertical = 28.dp),
            contentScale = ContentScale.Fit,
            alpha = 0.18f,
        )

        Scene(
            modifier = Modifier.fillMaxSize(),
            engine = engine,
            modelLoader = modelLoader,
            isOpaque = false,
            cameraNode = cameraNode,
            cameraManipulator = rememberCameraManipulator(
                orbitHomePosition = cameraNode.worldPosition,
            ),
            childNodes = remember(modelNode) { listOf(modelNode) },
            onFrame = {
                if (userOrbitCooldown <= 0f) {
                    yaw = (yaw + 0.35f) % 360f
                    modelNode.rotation = Rotation(y = yaw)
                } else {
                    userOrbitCooldown -= 1f
                }
            },
            onGestureListener = rememberOnGestureListener(
                onScroll = { _, _, _, _ ->
                    userOrbitCooldown = 90f
                },
            ),
        )

        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (sppConnected) 1f else 0.65f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
        )
    }
}
