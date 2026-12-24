package com.fincazerostudio.fzdraw.ui.gallery

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fincazerostudio.fzdraw.model.CanvasPresets
import com.fincazerostudio.fzdraw.model.ProjectSummary
import com.fincazerostudio.fzdraw.ui.studio.StudioViewModel
import com.fincazerostudio.fzdraw.ui.theme.FzColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class GallerySort(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    NAME("Name A–Z"),
    BIGGEST("Biggest canvas");

    fun apply(projects: List<ProjectSummary>, search: String): List<ProjectSummary> {
        val found = projects.filter { it.title.contains(search.trim(), ignoreCase = true) }
        return when (this) {
            NEWEST -> found.sortedByDescending { it.updatedAt }
            OLDEST -> found.sortedBy { it.updatedAt }
            NAME -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            BIGGEST -> found.sortedByDescending { it.width.toLong() * it.height }
        }
    }
}

@Composable
fun GalleryScreen(viewModel: StudioViewModel) {
    var showNewCanvasDialog by remember { mutableStateOf(false) }
    var renamingProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var renameText by remember { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(GallerySort.NEWEST) }
    var menuOpen by remember { mutableStateOf(false) }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.backUpEverything(uri)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.restoreBackup(uri)
    }
    val startBackup = {
        backupLauncher.launch("FZ Draw backup ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.zip")
    }
    val shown = remember(viewModel.projects, search, sort) { sort.apply(viewModel.projects, search) }
    var deletingProject by remember { mutableStateOf<ProjectSummary?>(null) }

    val openPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openPhotoAsNewDocument(uri)
    }
    val openPsdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importPsdDocument(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FzColors.CanvasBackdrop)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(FzColors.PanelSurfaceElevated)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Brush,
                        contentDescription = null,
                        tint = FzColors.AccentAmber,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "FZ Draw",
                        color = FzColors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = FzColors.Success,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Offline Photo & Drawing Studio · PSD · Masks · 0 Permissions",
                            color = FzColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    OutlinedButton(
                        onClick = { menuOpen = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
                    ) {
                        Icon(Icons.Rounded.Archive, contentDescription = null, tint = FzColors.Success, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Backup", color = FzColors.TextPrimary, fontSize = 13.sp)
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Back up everything...", color = FzColors.TextPrimary) },
                            onClick = { menuOpen = false; startBackup() }
                        )
                        DropdownMenuItem(
                            text = { Text("Restore from a backup...", color = FzColors.TextPrimary) },
                            onClick = { menuOpen = false; restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) }
                        )
                    }
                }
                OutlinedButton(
                    onClick = { openPhotoLauncher.launch(arrayOf("image/*")) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = FzColors.TextPrimary, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Photo", color = FzColors.TextPrimary, fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = { openPsdLauncher.launch(arrayOf("*/*")) },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = FzColors.AccentAmber, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open .PSD", color = FzColors.TextPrimary, fontSize = 13.sp)
                }

                Button(
                    onClick = { showNewCanvasDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FzColors.AccentSky,
                        contentColor = Color(0xFF0A141A)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("New Canvas", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        if (viewModel.projects.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .width(480.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(FzColors.PanelSurface)
                        .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(22.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(FzColors.AccentAmber.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Brush,
                            contentDescription = null,
                            tint = FzColors.AccentAmber,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Desktop-Class Studio for Your Tablet",
                        color = FzColors.TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Layers, non-destructive Layer Masks, fx styles, Marquee/Lasso/Magic Wand selections, live HSL/Levels/Blur filters, Type, Shapes, Gradients, 90 Hz stylus pressure & tilt, and layered .PSD import/export — 100% offline with zero tracking.",
                        color = FzColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(
                        onClick = { viewModel.createNewProject("Untitled 1", 2560, 1600) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FzColors.AccentSky,
                            contentColor = Color(0xFF0A141A)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "New 2.5K Canvas (2560 × 1600)",
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { openPhotoLauncher.launch(arrayOf("image/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Edit a Photo", color = FzColors.TextPrimary)
                        }
                        OutlinedButton(
                            onClick = { openPsdLauncher.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Open Layered .PSD", color = FzColors.AccentAmber)
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    singleLine = true,
                    placeholder = { Text("Search by name", color = FzColors.TextMuted, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = FzColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.width(280.dp)
                )
                GallerySort.entries.forEach { option ->
                    FilterChip(selected = sort == option, onClick = { sort = option }, label = { Text(option.label, fontSize = 12.sp) })
                }
            }
            if (shown.isEmpty()) {
                Text("No drawings match \"${search.trim()}\"", color = FzColors.TextSecondary, fontSize = 14.sp)
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 240.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(shown, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        onOpen = { viewModel.openProject(project.id) },
                        onRename = {
                            renamingProject = project
                            renameText = project.title
                        },
                        onShare = { viewModel.shareProject(project.id) },
                        onDuplicate = { viewModel.duplicateProject(project.id) },
                        onDelete = { deletingProject = project }
                    )
                }
            }
        }
    }

    if (showNewCanvasDialog) {
        NewCanvasDialog(
            nextIndex = viewModel.projects.size + 1,
            onDismiss = { showNewCanvasDialog = false },
            onCreate = { title, w, h, bg ->
                showNewCanvasDialog = false
                viewModel.createNewProject(title, w, h, bg)
            }
        )
    }

    val projectToDelete = deletingProject
    if (projectToDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingProject = null },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Delete \"${projectToDelete.title}\"?", color = FzColors.TextPrimary) },
            text = { Text("This permanently erases the artwork. It can't be undone.", color = FzColors.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProject(projectToDelete.id)
                    deletingProject = null
                }) { Text("Delete", color = FzColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deletingProject = null }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }

    val projectToRename = renamingProject
    if (projectToRename != null) {
        AlertDialog(
            onDismissRequest = { renamingProject = null },
            containerColor = FzColors.PanelSurfaceElevated,
            title = { Text("Rename Document", color = FzColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Title") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameProject(projectToRename.id, renameText)
                    renamingProject = null
                }) { Text("Save", color = FzColors.AccentSky) }
            },
            dismissButton = {
                TextButton(onClick = { renamingProject = null }) { Text("Cancel", color = FzColors.TextSecondary) }
            }
        )
    }
}

@Composable
private fun ProjectCard(
    project: ProjectSummary,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val thumb = remember(project.thumbnailPath, project.updatedAt) {
        project.thumbnailPath?.let { path -> BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    val dateLabel = remember(project.updatedAt) {
        SimpleDateFormat("MMM d · h:mm a", Locale.US).format(Date(project.updatedAt))
    }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(FzColors.PanelSurface)
            .border(1.dp, FzColors.PanelBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.45f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(project.backgroundColor)),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = project.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.title,
                    color = FzColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${project.width} × ${project.height} · ${project.layerCount}L · $dateLabel",
                    color = FzColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.MoreVert, "Options", tint = FzColors.TextSecondary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.background(FzColors.PanelSurfaceElevated)
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename", color = FzColors.TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = FzColors.TextSecondary) },
                        onClick = { menuExpanded = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Share picture...", color = FzColors.TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.Share, null, tint = FzColors.TextSecondary) },
                        onClick = { menuExpanded = false; onShare() }
                    )
                    DropdownMenuItem(
                        text = { Text("Duplicate", color = FzColors.TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null, tint = FzColors.TextSecondary) },
                        onClick = { menuExpanded = false; onDuplicate() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = FzColors.Danger) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = FzColors.Danger) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun NewCanvasDialog(
    nextIndex: Int,
    onDismiss: () -> Unit,
    onCreate: (String, Int, Int, Int) -> Unit
) {
    var title by remember { mutableStateOf("Document $nextIndex") }
    var widthText by remember { mutableStateOf("2560") }
    var heightText by remember { mutableStateOf("1600") }
    var selectedBg by remember { mutableIntStateOf(0xFFFFFFFF.toInt()) }

    val paperOptions = listOf(
        "White" to 0xFFFFFFFF.toInt(),
        "Warm Paper" to 0xFFF7F2E7.toInt(),
        "Sketch Grey" to 0xFFE5E2DC.toInt(),
        "Dark Slate" to 0xFF1E2028.toInt()
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FzColors.PanelSurfaceElevated,
        title = { Text("New Canvas", color = FzColors.TextPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Quick Presets", color = FzColors.TextSecondary, fontSize = 12.sp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CanvasPresets.all.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { preset ->
                                val chosen = widthText == preset.width.toString() && heightText == preset.height.toString()
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (chosen) FzColors.AccentSky.copy(alpha = 0.18f) else FzColors.CanvasBackdrop)
                                        .border(1.dp, if (chosen) FzColors.AccentSky else FzColors.Hairline, RoundedCornerShape(10.dp))
                                        .clickable {
                                            widthText = preset.width.toString()
                                            heightText = preset.height.toString()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text(preset.name, color = FzColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${preset.width} × ${preset.height}", color = FzColors.TextMuted, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { widthText = it.filter(Char::isDigit).take(4) },
                        singleLine = true,
                        label = { Text("Width px") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it.filter(Char::isDigit).take(4) },
                        singleLine = true,
                        label = { Text("Height px") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Background Tone", color = FzColors.TextSecondary, fontSize = 12.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    paperOptions.forEach { (label, colorInt) ->
                        val active = selectedBg == colorInt
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(FzColors.CanvasBackdrop)
                                .border(1.dp, if (active) FzColors.AccentSky else FzColors.Hairline, RoundedCornerShape(8.dp))
                                .clickable { selectedBg = colorInt }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color(colorInt))
                                    .border(1.dp, FzColors.PanelBorder, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(label.substringBefore(" "), color = FzColors.TextPrimary, fontSize = 10.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val w = (widthText.toIntOrNull() ?: 2560).coerceIn(256, 4096)
                    val h = (heightText.toIntOrNull() ?: 1600).coerceIn(256, 4096)
                    onCreate(title, w, h, selectedBg)
                },
                colors = ButtonDefaults.buttonColors(containerColor = FzColors.AccentSky, contentColor = Color(0xFF0A141A))
            ) { Text("Create Canvas", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = FzColors.TextSecondary) }
        }
    )
}
