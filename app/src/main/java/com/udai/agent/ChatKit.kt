package com.udai.agent

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Chat kit (v2.0) — FoneClaw-style structured reply components, fresh code:
 * StatusChip, ToolCallCard, ExecutionProcess block, Thinking block,
 * ApprovalCard, ErrorCard, starter prompts.
 */

@Composable
fun StatusChip(status: ToolStatus) {
    val (label, bg, fg) = when (status) {
        ToolStatus.RUNNING -> Triple("Running", Color(0xFFE3F0FA), Brand.Blue)
        ToolStatus.DONE -> Triple("Done", Color(0xFFE6F4EA), Color(0xFF137333))
        ToolStatus.FAILED -> Triple("Failed", Color(0xFFF9DEDC), Color(0xFFB3261E))
        ToolStatus.APPROVAL_NEEDED -> Triple("Approval needed", Color(0xFFFFE9DE), Color(0xFFB23C00))
        ToolStatus.APPROVED -> Triple("Approved", Color(0xFFE3F0FA), Brand.Blue)
        ToolStatus.REJECTED -> Triple("Rejected", Color(0xFFE8EAED), Color(0xFF5F6368))
        ToolStatus.CANCELLED -> Triple("Cancelled", Color(0xFFE8EAED), Color(0xFF5F6368))
        ToolStatus.UNKNOWN -> Triple("Outcome unknown", Color(0xFFF1F3F4), Color(0xFF5F6368))
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (status == ToolStatus.RUNNING) {
                CircularProgressIndicator(
                    color = fg, strokeWidth = 2.dp, modifier = Modifier.size(11.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(label, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ToolCallCardView(tool: ToolCallState, textMain: Color, textDim: Color) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable { if (tool.detail.isNotBlank()) expanded = !expanded }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val (icon, tint) = when (tool.status) {
            ToolStatus.RUNNING -> Icons.Filled.Autorenew to Brand.Blue
            ToolStatus.DONE, ToolStatus.APPROVED -> Icons.Filled.CheckCircle to Color(0xFF188038)
            ToolStatus.FAILED -> Icons.Filled.Error to Color(0xFFD93025)
            ToolStatus.APPROVAL_NEEDED -> Icons.Filled.PauseCircle to Brand.Orange
            ToolStatus.REJECTED, ToolStatus.CANCELLED -> Icons.Filled.Cancel to Color(0xFF80868B)
            ToolStatus.UNKNOWN -> Icons.Filled.Help to Color(0xFF80868B)
        }
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(tool.title, color = textMain, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            if (tool.detail.isNotBlank() && (expanded || tool.status == ToolStatus.FAILED)) {
                Text(tool.detail, color = textDim, fontSize = 12.sp)
            }
        }
        StatusChip(tool.status)
    }
}

@Composable
fun RunBlockView(block: ChatItem.RunBlock, surface: Color, innerSurface: Color, textMain: Color, textDim: Color) {
    var expanded by remember { mutableStateOf(true) }
    var thinkingOpen by remember { mutableStateOf(false) }
    Surface(color = surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
            ) {
                Icon(
                    Icons.Filled.PlaylistPlay, contentDescription = null,
                    tint = textDim, modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "Execution process", color = textMain,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                StatusChip(block.overall)
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null, tint = textDim, modifier = Modifier.size(18.dp)
                )
            }
            if (expanded) {
                if (block.thinking.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(color = innerSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { thinkingOpen = !thinkingOpen }
                            ) {
                                Icon(Icons.Filled.Psychology, contentDescription = null, tint = textDim, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Thinking", color = textDim, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Icon(
                                    if (thinkingOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null, tint = textDim, modifier = Modifier.size(15.dp)
                                )
                            }
                            if (thinkingOpen) {
                                Text(block.thinking, color = textDim, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
                block.tools.forEach { tool ->
                    ToolCallCardView(tool, textMain, textDim)
                }
            }
        }
    }
}

@Composable
fun ApprovalCardView(
    req: ApprovalRequest,
    surface: Color,
    textMain: Color,
    textDim: Color,
    accent: Color,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        color = surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Shield, contentDescription = null, tint = Brand.Orange, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(req.title, color = textMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                StatusChip(ToolStatus.APPROVAL_NEEDED)
            }
            Spacer(Modifier.height(4.dp))
            Text("Review the details before continuing.", color = textDim, fontSize = 12.5.sp)
            Spacer(Modifier.height(8.dp))
            req.fields.forEach { (label, value) ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(label, color = textDim, fontSize = 12.5.sp, modifier = Modifier.width(86.dp))
                    val shown = if (label.contains("key", true) || label.contains("password", true) ||
                        label.contains("token", true)
                    ) "••••••••" else value
                    Text(shown, color = textMain, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(50)
                ) { Text("Confirm", color = Color.White) }
                OutlinedButton(
                    onClick = onCancel,
                    shape = RoundedCornerShape(50)
                ) { Text("Cancel") }
            }
        }
    }
}

@Composable
fun ErrorCardView(item: ChatItem.ErrorCard, textMain: Color, textDim: Color) {
    Surface(color = Color(0xFFF9DEDC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = Color(0xFFB3261E), modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(9.dp))
            Column {
                Text(item.title, color = Color(0xFF410E0B), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                if (item.detail.isNotBlank()) {
                    Text(item.detail, color = Color(0xFF601410), fontSize = 12.5.sp)
                }
            }
        }
    }
}

@Composable
fun WorkflowSavePromptView(
    item: ChatItem.WorkflowSavePrompt,
    surface: Color,
    textMain: Color,
    textDim: Color,
    accent: Color,
    onSave: () -> Unit,
    onSkip: () -> Unit
) {
    Surface(color = surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Ye kaam workflow ki tarah save karun?",
                    color = textMain, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "Agli baar yahi command doge to bina AI ke, seedha replay ho jayega (${item.steps.size} steps).",
                color = textDim, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            if (!item.decided) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSave,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(50)
                    ) { Text("Save karo", color = Color.White, fontSize = 13.sp) }
                    OutlinedButton(onClick = onSkip, shape = RoundedCornerShape(50)) {
                        Text("Rehne do", fontSize = 13.sp)
                    }
                }
            } else {
                Text(
                    if (item.saved) "✓ Workflow save ho gaya" else "Theek hai, save nahi kiya",
                    color = textDim, fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
fun StarterPromptCard(text: String, surface: Color, border: Color, textMain: Color, onClick: () -> Unit) {
    Surface(
        color = surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Brand.Orange, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(9.dp))
            Text(text, color = textMain, fontSize = 13.5.sp)
        }
    }
}
