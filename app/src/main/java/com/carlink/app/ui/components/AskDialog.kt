package com.carlink.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.FlowMaterial
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.theme.CarLinkTokens

/**
 * Every question CarLink asks over a screen: a title, what it means in grey, one solid answer and,
 * unless there is nothing to choose, a quiet one. [content] goes under [body] (a field, a list).
 */
@Composable
internal fun AskDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    /** The quiet answer's words; null when [confirm] is the only one. */
    decline: String? = null,
    /** What the quiet answer does, when it is more than closing. */
    onDecline: () -> Unit = onDismiss,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) = FlowMaterial {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(CarLinkTokens.dimens.targetGap)) {
                Text(body, style = flowText(flowSizes.label), color = flowColors.dim)
                content?.invoke(this)
            }
        },
        confirmButton = { FlowButton(confirm, ButtonStyle.SOLID, onConfirm, compact = true) },
        dismissButton = decline?.let { { FlowButton(it, ButtonStyle.GHOST, onDecline, compact = true) } },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}
