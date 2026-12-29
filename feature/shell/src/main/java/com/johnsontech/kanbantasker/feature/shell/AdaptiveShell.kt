@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.shell

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun AdaptiveShell(
    current: TopLevelDestination,
    onDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val layoutType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
    val compact = layoutType == NavigationSuiteType.NavigationBar
    val showAllLabels = !compact || LocalDensity.current.fontScale < 1.5f
    NavigationSuiteScaffold(
        layoutType = layoutType,
        navigationSuiteItems = {
            topLevelDestinations(compact).forEach { destination ->
                item(
                    modifier =
                        Modifier.padding(
                            top = if (!compact && destination == TopLevelDestination.TODAY) 12.dp else 0.dp,
                        ),
                    icon = { Icon(destination.icon(), contentDescription = destination.label) },
                    label = {
                        Text(
                            destination.label,
                            modifier = if (compact) Modifier else Modifier.padding(horizontal = 4.dp),
                            maxLines = if (compact) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    alwaysShowLabel = showAllLabels,
                    selected = destination == current.navigationSelection(compact),
                    onClick = { onDestination(destination) },
                )
            }
        },
        modifier = modifier,
        content = content,
    )
}

private fun TopLevelDestination.icon(): ImageVector =
    when (this) {
        TopLevelDestination.TODAY -> Icons.Outlined.Today
        TopLevelDestination.BOARDS -> Icons.Outlined.Dashboard
        TopLevelDestination.MY_PLATE -> Icons.Outlined.RestaurantMenu
        TopLevelDestination.CALENDAR -> Icons.Outlined.CalendarMonth
        TopLevelDestination.SCHEDULER -> Icons.Outlined.CalendarViewWeek
        TopLevelDestination.MORE -> Icons.Outlined.MoreHoriz
    }
