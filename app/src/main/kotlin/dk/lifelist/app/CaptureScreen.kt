package dk.lifelist.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import dk.lifelist.core.Evidence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The longest edge a decoded photograph is allowed to have.
 *
 * A 12-megapixel picture is 48 MB as ARGB_8888, and picking five of them at once — which is
 * now one gesture — is 240 MB against a default heap of around 256. Capping is not optional.
 *
 * The worry was that pre-shrinking would move the model's answers, since the ONNX graph does
 * its own antialiased resize to 224 px and a second resample is a second chance to drift
 * (§22 cost 8% of predictions that way). Measured instead of assumed, on eight 2048 px
 * photographs through the shipped model: capping to 1024 changed the top class in **0 of 8**
 * and moved its probability by 0.25% on average; capping to 512 also agreed 8 of 8, at 0.65%.
 * The 224 px resize dominates everything above it. 2048 is far inside that margin.
 */
const val MAX_DECODE_EDGE = 2048

/**
 * Decode a gallery image to a *software* bitmap, no larger than [MAX_DECODE_EDGE].
 *
 * `ImageDecoder` hands back a hardware bitmap by default, and `getPixels` throws on those —
 * the pixels live on the GPU. The identifier reads pixels, so it must be told otherwise.
 */
fun decodeSoftware(context: Context, uri: Uri): Bitmap {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = false
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > MAX_DECODE_EDGE) {
            val scale = MAX_DECODE_EDGE.toFloat() / longest
            decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
}

/** Turned clockwise, or itself when it is already upright. */
private fun Bitmap.turned(degrees: Int): Bitmap =
    if (degrees % 360 == 0) this
    else Bitmap.createBitmap(
        this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true
    )

/** The same cap for a bitmap already in hand — the camera hands back full sensor resolution. */
fun capSize(bitmap: Bitmap, longest: Int = MAX_DECODE_EDGE): Bitmap {
    val biggest = maxOf(bitmap.width, bitmap.height)
    if (biggest <= longest) return bitmap
    val scale = longest.toFloat() / biggest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * scale).toInt().coerceAtLeast(1),
        (bitmap.height * scale).toInt().coerceAtLeast(1),
        true,
    )
}

/**
 * Capture, as a moment rather than a home screen.
 *
 * The viewfinder used to *be* the app: cold launch straight into a live camera, which is why
 * nothing felt like it belonged to anything. Now you arrive here on purpose, from your list,
 * by pressing one button — and there is an X in the corner that takes you back, which is what
 * makes it read as a thing you opened rather than the place you live.
 *
 * Full-bleed and dark, because a viewfinder framed inside a paper-coloured card is a viewfinder
 * pretending to be a document. When the camera is the whole screen, the phone's own camera
 * vocabulary — reticle, shutter, close — does the explaining.
 */
/**
 * How many photographs of one individual are worth fusing.
 *
 * Five angles of the same moth is thorough; twenty is a gallery, and each one costs an
 * inference pass and a slot in memory.
 */
const val MAX_PHOTOS = 6

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun CaptureScreen(
    onCapture: (List<Shot>) -> Unit,
    onClose: () -> Unit,
    /** Photographs of the same thing already taken. */
    addingTo: Int,
    /** Closed with photographs taken and not identified. They are kept, not dropped. */
    onStash: (List<Shot>) -> Unit = {},
    /** The moment the shutter fires, so the camera roll has it whatever happens next. */
    onShot: (Shot) -> Unit = {},
    /** Chosen rather than taken, and possibly of different things. */
    onPicked: (List<Shot>) -> Unit = onCapture,
    modifier: Modifier = Modifier,
) {
    val permission = rememberPermissionState(Manifest.permission.CAMERA)
    val capture = remember { mutableStateOf<ImageCapture?>(null) }
    var firing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shutterScale by animateFloatAsState(if (firing) 0.86f else 1f, label = "shutter")

    // Several angles of one thing, gathered before anything is identified.
    var several by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<Shot>>(emptyList()) }
    fun close() { if (pending.isNotEmpty()) onStash(pending) else onClose() }
    BackHandler { close() }

    fun landed(shot: Shot?) {
        if (shot == null) { onCapture(emptyList()); return }
        onShot(shot)
        if (several) pending = pending + shot else onCapture(listOf(shot))
    }

    // The system photo picker: no permission, no gallery access, the user hands over the
    // images and nothing else.
    //
    // *Multiple* images, because that is how the photographs actually get taken: "I often take
    // out my phone and take a few pics of a bug and then feed it into the app later." One at a
    // time meant one round trip through the picker per angle of the same moth.
    val pick = rememberLauncherForActivityResult(
        PickPhotos()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val chosen = withContext(Dispatchers.IO) { uris.mapNotNull { shotFrom(context, it) } }
                if (several) pending = (pending + chosen).take(MAX_PHOTOS) else onPicked(chosen)
            }
        }
    }

    fun fire() {
        val imageCapture = capture.value
        firing = true
        if (imageCapture == null) {
            firing = false
            landed(null)
            return
        }
        imageCapture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    // The buffer comes as the sensor saw it. Upright is up to us, and the model
                    // was trained on animals the right way up.
                    val turn = image.imageInfo.rotationDegrees
                    val bitmap = runCatching { image.toBitmap().turned(turn) }.getOrNull()
                    image.close()
                    firing = false
                    landed(
                        bitmap?.let {
                            Shot(capSize(it), Evidence(System.currentTimeMillis(), fromCamera = true))
                        }
                    )
                }

                override fun onError(exception: ImageCaptureException) {
                    firing = false
                    landed(null)
                }
            },
        )
    }

    // The volume keys, for as long as this screen is up. Registered after `fire` exists so it
    // is the real shutter being called, and handed back on the way out so the keys go back to
    // being volume keys everywhere else.
    DisposableEffect(Unit) {
        VolumeShutter.listen { if (!firing) fire() }
        onDispose { VolumeShutter.listen(null) }
    }

    Column(modifier.fillMaxSize().background(Color(0xFF0D0F11))) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (permission.status.isGranted) {
                CameraPreview(Modifier.fillMaxSize(), onBound = { capture.value = it })
            } else {
                PermissionPanel(onAllow = { permission.launchPermissionRequest() })
            }

            // A frame to aim inside, and it used to be a lie: it was drawn at two-thirds of
            // the width while the model centre-cropped to the *full* width, so anything lined
            // up inside it was seen at two-thirds the scale the photographer intended. It is
            // now the square the model actually starts from. Filling it still helps — the
            // identifier zooms in when the subject is small (§54), but it cannot invent detail
            // that was never in the pixels.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .fillMaxWidth(1f)
                        .aspectRatio(1f)
                        .border(1.5.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                )
            }

            Row(
                Modifier.fillMaxWidth().safeDrawingPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = ::close,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.36f),
                        contentColor = Color.White,
                    ),
                ) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        addingTo + pending.size > 0 && several -> "${addingTo + pending.size} of $MAX_PHOTOS, one sighting"
                        addingTo > 0 -> "Add to this sighting"
                        else -> "Photo"
                    },
                    color = Color.White.copy(alpha = 0.92f),
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }

            Text(
                if (addingTo + pending.size > 0) "Another angle of the same one"
                else "Fill the frame with one living thing",
                color = Color.White.copy(alpha = 0.86f),
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 18.dp, start = 24.dp, end = 24.dp),
            )
        }

        Column(Modifier.fillMaxWidth().background(Look.Dark).navigationBarsPadding()) {
            if (addingTo == 0) Row(
                Modifier.fillMaxWidth()
                    .toggleable(several, role = Role.Checkbox) { if (pending.isEmpty()) several = it }
                    .heightIn(min = 52.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    several, onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color.White, uncheckedColor = Color.White, checkmarkColor = Look.Ink,
                    ),
                )
                Spacer(Modifier.width(10.dp))
                Text("Several photos of one thing", color = Color.White)
            }
            Row(
                Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) {
                        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Gallery", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
                Shutter(scale = shutterScale, onClick = { if (!firing && addingTo + pending.size < MAX_PHOTOS) fire() })
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (pending.isNotEmpty()) Press("Identify", { onCapture(pending) }, small = true)
                }
            }
        }
    }
}

/** A shutter that looks like every other shutter: a ring with a disc inside it. */
@Composable
private fun Shutter(scale: Float, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(4.dp, Color.White),
        modifier = Modifier.size(76.dp).semantics { contentDescription = "Take photo" },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(58.dp)
                    .scale(scale)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun PermissionPanel(onAllow: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Life List identifies from a photograph, so it needs the camera. " +
                "Nothing leaves the device.",
            color = Color.White,
            style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Press("Allow camera", onAllow)
        Spacer(Modifier.height(10.dp))
        // After a second refusal Android stops asking, and the button above does nothing at all.
        Press("Open phone settings", { openPhoneSettings(context) }, small = true)
    }
}

/** This app's page in the phone's settings, the only way back from "Don't ask again". */
fun openPhoneSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
private fun CameraPreview(
    modifier: Modifier = Modifier,
    onBound: (ImageCapture) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            val provider = future.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture
                )
                onBound(capture)
            }
        }
        future.addListener(listener, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { future.get().unbindAll() } }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}
