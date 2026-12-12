package org.shadowgrove.passporta.ui.detail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import org.shadowgrove.passporta.data.importer.CameraCapture
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.shadowgrove.passporta.R
import org.shadowgrove.passporta.data.local.entity.BarcodeType
import org.shadowgrove.passporta.ui.components.BarcodeImage
import org.shadowgrove.passporta.ui.components.BarcodeZoomDialog
import org.shadowgrove.passporta.ui.components.PassFieldList
import org.shadowgrove.passporta.ui.components.PassLogo
import org.shadowgrove.passporta.ui.components.PassLogoSizeOnDetail
import org.shadowgrove.passporta.ui.components.copyOnLongPress
import org.shadowgrove.passporta.ui.model.PassUi
import java.text.DateFormat
import java.util.Date

/** Horizontal margin around the content. */
private val ContentHorizontalPadding = 24.dp

/**
 * Size of the code in the detail view.
 *
 * Deliberately compact: the full-screen zoom is used for scanning, here the code shouldn't
 * crowd out the other information. 1D formats need more width to stay readable.
 */
private val MaxBarcodeWidth2D: Dp = 190.dp
private val MaxBarcodeWidth1D: Dp = 300.dp

/** From this smallest width onward, a device counts as a tablet (Material: medium width). */
private const val TABLET_MIN_WIDTH_DP = 600

/** Border width of the button to the original document. */
private val OutlineWidth: Dp = 1.dp

/**
 * Detail view of a pass: logo, card number, owner, additional fields and the barcode.
 *
 * The screen adopts the pass's color - the text color comes from the contrast logic.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PassDetailScreen(
    passId: String,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenOriginal: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PassDetailViewModel = viewModel(
        key = passId,
        factory = PassDetailViewModel.factory(passId),
    ),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pass = state.pass

    // After deletion (or if the id no longer exists), go back to the overview.
    LaunchedEffect(state.isLoading, pass) {
        if (!state.isLoading && pass == null) onBack()
    }

    var showDeleteDialog by remember { mutableStateOf(false) }
    // Saveable: rotating the device recreates the activity, and the code must not disappear.
    var showZoom by rememberSaveable(passId) { mutableStateOf(false) }
    var selectedBarcodeIndex by rememberSaveable(passId) { mutableIntStateOf(0) }
    var showAddBarcodeSheet by remember { mutableStateOf(false) }
    var captionCandidate by remember { mutableStateOf<BarcodeCandidate?>(null) }
    val barcodeSearch by viewModel.barcodeSearch.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val pickPkPass = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::findBarcodesInPkPass)
    }
    val pickScanSource = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::findBarcodesInImage)
    }
    var captureTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val target = captureTarget?.let(Uri::parse)
        captureTarget = null
        when {
            !success || target == null -> Unit
            !CameraCapture.hasContent(context, target) ->
                Toast.makeText(context, R.string.camera_capture_failed, Toast.LENGTH_SHORT).show()
            else -> viewModel.findBarcodesInImage(target)
        }
    }

    // Setting "open barcode immediately": applies once, as soon as the pass is loaded.
    // Deliberately tied to the pass id and not to `Unit` - otherwise the effect would stay
    // dormant after closing the full screen when the user switches to a different pass.
    // Remembered as saveable so that a rotation or returning from the editor doesn't reopen it.
    val openFullscreen = state.openBarcodeFullscreen
    var openedBySetting by rememberSaveable(passId) { mutableStateOf(false) }
    LaunchedEffect(passId, pass != null, openFullscreen) {
        if (openFullscreen && pass != null && !openedBySetting) {
            openedBySetting = true
            showZoom = true
        }
    }

    // In landscape, the code of the regular layout lies below the visible area of a phone. The
    // full-screen code takes over there, and closes again when rotating back - unless the user
    // had opened it themselves. Tablets have enough height for the regular layout.
    val configuration = LocalConfiguration.current
    val isPhoneLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        configuration.smallestScreenWidthDp < TABLET_MIN_WIDTH_DP
    var handledLandscape by rememberSaveable(passId) { mutableStateOf(false) }
    var openedByRotation by rememberSaveable(passId) { mutableStateOf(false) }
    LaunchedEffect(passId, pass != null, isPhoneLandscape) {
        if (pass == null || isPhoneLandscape == handledLandscape) return@LaunchedEffect
        handledLandscape = isPhoneLandscape
        if (isPhoneLandscape) {
            // Adding a barcode is in progress (e.g. returning from the camera): don't cover it.
            val addingBarcode = captureTarget != null || viewModel.barcodeSearch.value != null
            if (!showZoom && !addingBarcode) {
                showZoom = true
                openedByRotation = true
            }
        } else if (openedByRotation) {
            showZoom = false
            openedByRotation = false
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = pass?.palette?.background ?: MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    navigationIconContentColor = pass?.palette?.content
                        ?: MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = pass?.palette?.content
                        ?: MaterialTheme.colorScheme.onBackground,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.detail_back),
                        )
                    }
                },
                actions = {
                    if (pass != null) {
                        IconButton(onClick = { showAddBarcodeSheet = true }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.detail_add_barcode),
                            )
                        }
                        IconButton(onClick = viewModel::toggleFavorite) {
                            Icon(
                                imageVector = if (pass.isFavorite) {
                                    Icons.Default.Favorite
                                } else {
                                    Icons.Default.FavoriteBorder
                                },
                                contentDescription = stringResource(
                                    if (pass.isFavorite) {
                                        R.string.detail_favorite_remove
                                    } else {
                                        R.string.detail_favorite_add
                                    },
                                ),
                            )
                        }
                        IconButton(onClick = { onEdit(pass.id) }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.detail_edit),
                            )
                        }
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.detail_delete),
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (pass != null) {
            PassDetailContent(
                pass = pass,
                onBarcodeClick = { index ->
                    selectedBarcodeIndex = index
                    showZoom = true
                },
                onBarcodePageChange = { index -> selectedBarcodeIndex = index },
                onOpenOriginal = { onOpenOriginal(pass.id) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }

    if (showZoom && pass != null) {
        BarcodeZoomDialog(
            pass = pass,
            initialBarcodeIndex = selectedBarcodeIndex,
            onDismiss = {
                showZoom = false
                openedByRotation = false
            },
        )
    }

    if (showAddBarcodeSheet) {
        AddBarcodeSourceSheet(
            onDismiss = { showAddBarcodeSheet = false },
            onImportPkPass = {
                showAddBarcodeSheet = false
                pickPkPass.launch(PKPASS_MIME_TYPES)
            },
            onCapturePhoto = {
                showAddBarcodeSheet = false
                val uri = CameraCapture.createTargetUri(context)
                if (uri == null) {
                    Toast.makeText(context, R.string.camera_unavailable, Toast.LENGTH_SHORT).show()
                } else {
                    captureTarget = uri.toString()
                    try {
                        takePhoto.launch(uri)
                    } catch (_: ActivityNotFoundException) {
                        captureTarget = null
                        Toast.makeText(context, R.string.camera_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onScanSource = {
                showAddBarcodeSheet = false
                pickScanSource.launch(SCAN_MIME_TYPES)
            },
        )
    }

    barcodeSearch?.let { search ->
        FoundBarcodesDialog(
            state = search,
            onAdd = { captionCandidate = it },
            onDone = viewModel::closeBarcodeSearch,
        )
    }

    captionCandidate?.let { candidate ->
        BarcodeCaptionDialog(
            candidate = candidate,
            onConfirm = { caption ->
                viewModel.addBarcode(candidate.copy(altText = caption.trim().ifBlank { null }))
                captionCandidate = null
            },
            onDismiss = { captionCandidate = null },
        )
    }

    if (showDeleteDialog && pass != null) {
        DeleteConfirmationDialog(
            passTitle = pass.title,
            onConfirm = {
                showDeleteDialog = false
                viewModel.delete()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

@Composable
private fun PassDetailContent(
    pass: PassUi,
    onBarcodeClick: (Int) -> Unit,
    onBarcodePageChange: (Int) -> Unit,
    onOpenOriginal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ContentHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PassLogo(pass = pass, size = PassLogoSizeOnDetail)

        if (pass.isUpcoming) {
            UpcomingBadge(pass = pass, modifier = Modifier.padding(top = 12.dp))
        } else if (pass.isExpired) {
            ExpiredBadge(pass = pass, modifier = Modifier.padding(top = 12.dp))
        }

        if (pass.identifier != null) {
            Text(
                text = pass.identifier,
                style = MaterialTheme.typography.labelLarge,
                color = pass.palette.secondaryContent,
                textAlign = TextAlign.Center,
                // The card number is the most frequently used value - long press copies it.
                modifier = Modifier
                    .padding(top = 20.dp)
                    .copyOnLongPress(value = pass.identifier),
            )
        }

        Text(
            text = pass.ownerName,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = pass.palette.content,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )

        if (pass.subtitle != null) {
            Text(
                text = pass.subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = pass.palette.secondaryContent,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        BarcodePanel(
            pass = pass,
            onClick = { index -> onBarcodeClick(index) },
            onPageChange = onBarcodePageChange,
            modifier = Modifier.padding(top = 28.dp),
        )

        MetaRows(pass = pass, modifier = Modifier.padding(top = 16.dp))

        PassFieldList(
            fields = pass.fields,
            palette = pass.palette,
            modifier = Modifier.padding(top = 16.dp),
        )

        if (pass.originalFile != null) {
            OutlinedButton(
                onClick = onOpenOriginal,
                // Without these colors, Material would draw the button in the theme's primary
                // color - on a colored pass it would then be barely readable.
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = pass.palette.content,
                ),
                border = BorderStroke(
                    width = OutlineWidth,
                    color = pass.palette.secondaryContent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
            ) {
                Text(stringResource(R.string.detail_open_original))
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

/** Location and expiration date - both optional. */
@Composable
private fun MetaRows(pass: PassUi, modifier: Modifier = Modifier) {
    if (!pass.hasLocation && pass.expirationDate == null && pass.startDate == null) return

    val context = LocalContext.current

    Column(modifier = modifier.fillMaxWidth()) {
        if (pass.hasLocation) {
            MetaRow(
                icon = Icons.Default.Place,
                iconDescription = stringResource(R.string.detail_location),
                text = pass.location ?: formatCoordinates(pass).orEmpty(),
                pass = pass,
                onClick = { openInMaps(context, pass) },
            )
        }

        // Combined into a single line - "valid from X to Y" reads as one span, not as two
        // unrelated facts stacked on top of each other.
        DateRangeRow(pass = pass)
    }
}

/** Single combined line for start and/or expiration date - never two separate rows. */
@Composable
private fun DateRangeRow(pass: PassUi, modifier: Modifier = Modifier) {
    // The start date is only worth mentioning while it still lies in the future; once passed,
    // it adds no information beyond what the expiration date already says.
    val showStart = pass.startDate != null && pass.isUpcoming
    val showEnd = pass.expirationDate != null
    if (!showStart && !showEnd) return

    val text = when {
        showStart && showEnd -> stringResource(
            R.string.detail_valid_range,
            formatDate(pass.startDate),
            formatDate(pass.expirationDate),
        )

        showStart -> stringResource(R.string.detail_valid_from, formatDate(pass.startDate))

        else -> stringResource(
            if (pass.isExpired) R.string.detail_expired_on else R.string.detail_valid_until,
            formatDate(pass.expirationDate!!),
        )
    }

    MetaRow(
        icon = Icons.Default.DateRange,
        iconDescription = null,
        text = text,
        pass = pass,
        onClick = null,
    )
}

@Composable
private fun formatDate(millis: Long): String = remember(millis) {
    DateFormat.getDateInstance(DateFormat.LONG).format(Date(millis))
}

@Composable
private fun MetaRow(
    icon: ImageVector,
    iconDescription: String?,
    text: String,
    pass: PassUi,
    onClick: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .let { base -> if (onClick != null) base.clickable(onClick = onClick) else base }
            .padding(vertical = 8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = iconDescription,
            tint = pass.palette.secondaryContent,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = pass.palette.secondaryContent,
        )
    }
}

@Composable
private fun ExpiredBadge(pass: PassUi, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.detail_expired_badge),
        style = MaterialTheme.typography.labelLarge,
        color = pass.palette.background,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(pass.palette.content)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun UpcomingBadge(pass: PassUi, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.detail_upcoming_badge),
        style = MaterialTheme.typography.labelLarge,
        color = pass.palette.background,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(pass.palette.content)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * Barcode on a white background.
 *
 * Scanners expect dark modules on a light background—so the spot color must not
 * show through here. Tapping opens zoom mode at full brightness. With several barcodes, the
 * user can swipe between them; small dots below show the current position.
 */
@Composable
private fun BarcodePanel(
    pass: PassUi,
    onClick: (Int) -> Unit,
    onPageChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barcodes = pass.barcodes.ifEmpty { listOfNotNull(pass.primaryBarcode) }
    if (barcodes.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { barcodes.size })

    // The full-screen view opened by a rotation should show the code that was just visible.
    val currentOnPageChange by rememberUpdatedState(onPageChange)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { currentOnPageChange(it) }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White),
    ) {
        val maxAllowed = { type: BarcodeType ->
            when (type) {
                BarcodeType.QR, BarcodeType.DATA_MATRIX, BarcodeType.AZTEC -> MaxBarcodeWidth2D
                BarcodeType.PDF417, BarcodeType.CODE128, BarcodeType.ITF,
                BarcodeType.UPC, BarcodeType.EAN -> MaxBarcodeWidth1D
            }
        }
        // Captured here: inside the pager's content lambda, `maxWidth` would no longer resolve
        // to this `BoxWithConstraints` scope's implicit receiver.
        val availableWidth = maxWidth

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                val barcode = barcodes[page]
                val barcodeWidth = minOf(availableWidth - 32.dp, maxAllowed(barcode.type))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onClick(page) }
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BarcodeImage(
                        barcode = barcode,
                        width = barcodeWidth,
                        accessibilityLabel = stringResource(R.string.detail_barcode, pass.title),
                    )

                    val caption = barcode.altText ?: pass.identifier
                    if (caption != null) {
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.Black,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Text(
                        text = stringResource(R.string.zoom_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (barcodes.size > 1) {
                BarcodeDots(
                    pageCount = barcodes.size,
                    currentPage = pagerState.currentPage,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
    }
}

/** Small dots below the barcode panel, indicating which of several barcodes is shown. */
@Composable
private fun BarcodeDots(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        repeat(pageCount) { index ->
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (index == currentPage) Color.Black else Color.Black.copy(alpha = 0.25f),
                    ),
            )
        }
    }
}

private val PKPASS_MIME_TYPES = arrayOf(
    "application/vnd.apple.pkpass",
    "application/vnd.apple.pkpasses",
    "application/zip",
    "application/octet-stream",
)
private val SCAN_MIME_TYPES = arrayOf("image/*", "application/pdf")

/** Source selection for additional barcodes - same sources as on the overview. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddBarcodeSourceSheet(
    onDismiss: () -> Unit,
    onImportPkPass: () -> Unit,
    onCapturePhoto: () -> Unit,
    onScanSource: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 32.dp)) {
            Text(
                text = stringResource(R.string.add_barcode_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.add_pkpass_title)) },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onImportPkPass),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.add_camera_title)) },
                leadingContent = { Icon(Icons.Default.PhotoCamera, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onCapturePhoto),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.add_scan_title)) },
                leadingContent = { Icon(Icons.Default.DocumentScanner, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onScanSource),
            )
        }
    }
}

/** List of found barcodes; each can be added individually, "Done" closes the dialog. */
@Composable
private fun FoundBarcodesDialog(
    state: BarcodeSearchState,
    onAdd: (BarcodeCandidate) -> Unit,
    onDone: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.detail_found_barcodes_title)) },
        text = {
            when {
                state.isLoading -> Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                ) { CircularProgressIndicator() }

                state.candidates.isEmpty() -> Text(
                    stringResource(
                        if (state.failed) {
                            R.string.detail_found_barcodes_failed
                        } else {
                            R.string.detail_found_barcodes_empty
                        },
                    ),
                )

                else -> LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(state.candidates, key = { "${it.type}:${it.data}" }) { candidate ->
                        ListItem(
                            overlineContent = { Text(candidate.type.name) },
                            headlineContent = {
                                Text(
                                    text = candidate.data,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = candidate.altText?.takeIf { it.isNotBlank() }?.let { alt ->
                                { Text(alt) }
                            },
                            trailingContent = {
                                IconButton(
                                    onClick = { onAdd(candidate) },
                                    enabled = !candidate.added,
                                ) {
                                    Icon(
                                        imageVector = if (candidate.added) Icons.Default.Check else Icons.Default.Add,
                                        contentDescription = stringResource(
                                            if (candidate.added) {
                                                R.string.detail_barcode_added
                                            } else {
                                                R.string.detail_add_barcode
                                            },
                                        ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDone) {
                Text(stringResource(R.string.detail_found_barcodes_done))
            }
        },
    )
}

/** Asks for the caption shown below the new barcode; a detected caption is prefilled. */
@Composable
private fun BarcodeCaptionDialog(
    candidate: BarcodeCandidate,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var caption by remember(candidate) { mutableStateOf(candidate.altText.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_barcode_caption_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "${candidate.type.name} · ${candidate.data}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    label = { Text(stringResource(R.string.detail_barcode_caption_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(caption) }) {
                Text(stringResource(R.string.detail_add_barcode))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun DeleteConfirmationDialog(
    passTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_delete)) },
        text = { Text(passTitle) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.detail_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

private fun formatCoordinates(pass: PassUi): String? {
    val latitude = pass.locationLatitude ?: return null
    val longitude = pass.locationLongitude ?: return null
    return "%.5f, %.5f".format(latitude, longitude)
}

/**
 * Opens the location in a maps app.
 *
 * The `geo:` scheme is a pure display intent: PassPorta needs neither a permission nor network
 * access for it - whether the target app goes online is entirely up to the user.
 */
private fun openInMaps(context: Context, pass: PassUi) {
    val latitude = pass.locationLatitude
    val longitude = pass.locationLongitude
    val query = pass.location?.takeIf { it.isNotBlank() }

    val uri = when {
        latitude != null && longitude != null && query != null ->
            "geo:$latitude,$longitude?q=${Uri.encode(query)}".toUri()

        latitude != null && longitude != null -> "geo:$latitude,$longitude".toUri()
        query != null -> "geo:0,0?q=${Uri.encode(query)}".toUri()
        else -> return
    }

    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.detail_no_maps_app, Toast.LENGTH_SHORT).show()
    }
}













