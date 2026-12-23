package com.quillandcell.ps1.ui.common

import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

/** Small toolbar icons drawn here (the core icon set has no grid / sort glyphs). */
object LibraryIcons {
    val Grid: ImageVector by lazy {
        materialIcon(name = "Den.Grid") {
            materialPath {
                moveTo(4f, 4f); horizontalLineToRelative(7f); verticalLineToRelative(7f); horizontalLineToRelative(-7f); close()
                moveTo(13f, 4f); horizontalLineToRelative(7f); verticalLineToRelative(7f); horizontalLineToRelative(-7f); close()
                moveTo(4f, 13f); horizontalLineToRelative(7f); verticalLineToRelative(7f); horizontalLineToRelative(-7f); close()
                moveTo(13f, 13f); horizontalLineToRelative(7f); verticalLineToRelative(7f); horizontalLineToRelative(-7f); close()
            }
        }
    }

    val List: ImageVector by lazy {
        materialIcon(name = "Den.List") {
            materialPath {
                for (y in listOf(4f, 10.5f, 17f)) {
                    moveTo(3f, y); horizontalLineToRelative(4f); verticalLineToRelative(3f); horizontalLineToRelative(-4f); close()
                    moveTo(9f, y); horizontalLineToRelative(12f); verticalLineToRelative(3f); horizontalLineToRelative(-12f); close()
                }
            }
        }
    }

    val Sort: ImageVector by lazy {
        materialIcon(name = "Den.Sort") {
            materialPath {
                moveTo(3f, 6f); horizontalLineToRelative(18f); verticalLineToRelative(2f); horizontalLineToRelative(-18f); close()
                moveTo(3f, 11f); horizontalLineToRelative(12f); verticalLineToRelative(2f); horizontalLineToRelative(-12f); close()
                moveTo(3f, 16f); horizontalLineToRelative(6f); verticalLineToRelative(2f); horizontalLineToRelative(-6f); close()
            }
        }
    }
}
