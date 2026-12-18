package com.carlink.app.ui.home

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.UiProfile

private val car: Boolean @Composable get() = CarLinkTokens.profile == UiProfile.CAR

/** Panel corner radius: a large automotive radius that still reads as a bar, not a pill. */
@Composable
internal fun statusPanelShape() = RoundedCornerShape(if (car) 32.dp else 24.dp)
