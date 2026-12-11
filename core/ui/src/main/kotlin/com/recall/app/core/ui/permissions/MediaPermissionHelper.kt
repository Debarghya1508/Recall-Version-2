package com.recall.app.core.ui.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.recall.app.core.model.MediaAccessLevel

/**
 * Shared runtime permission helper for automatic MediaStore photo & screenshot discovery.
 */
object MediaPermissionHelper {

    fun requiredMediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
        )
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
        )
    }

    fun resolveAccessLevel(context: Context): MediaAccessLevel = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> when {
            context.hasPermission(Manifest.permission.READ_MEDIA_IMAGES) -> MediaAccessLevel.FULL
            context.hasPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccessLevel.PARTIAL
            else -> MediaAccessLevel.NONE
        }
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
            if (context.hasPermission(Manifest.permission.READ_MEDIA_IMAGES)) {
                MediaAccessLevel.FULL
            } else {
                MediaAccessLevel.NONE
            }
        }
        else -> {
            if (context.hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)) {
                MediaAccessLevel.FULL
            } else {
                MediaAccessLevel.NONE
            }
        }
    }

    private fun Context.hasPermission(permission: String): Boolean =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
