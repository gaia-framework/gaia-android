package com.gaiaframework.gaia.core.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import okhttp3.OkHttpClient

internal val LocalSourceIconImageLoader = staticCompositionLocalOf<ImageLoader?> { null }

@Composable
internal fun rememberSourceIconImageLoader(): ImageLoader {
    val context = LocalContext.current
    val supplied = LocalSourceIconImageLoader.current
    val loader = remember(context, supplied) { supplied ?: sourceIconImageLoader(context) }

    DisposableEffect(loader) {
        onDispose { if (supplied == null) loader.shutdown() }
    }

    return loader
}

internal fun sourceIconImageLoader(
    context: Context,
    client: OkHttpClient = sourceIconHttpClient(),
): ImageLoader =
    ImageLoader
        .Builder(context)
        .diskCache(null)
        .memoryCache(null)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
        .build()

@Composable
internal fun SourceIcon(
    url: String?,
    imageLoader: ImageLoader,
) {
    val context = LocalContext.current
    val allowed = url?.let(SourceIconPolicy::url)
    var loaded by remember(allowed) { mutableStateOf(false) }

    Box(Modifier.size(24.dp)) {
        if (loaded) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(20.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xff767676))
                    .testTag("source-icon-backplate"),
            )
        }

        if (!loaded) {
            Icon(
                Icons.Outlined.Language,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp).testTag("source-icon-globe"),
            )
        }

        if (allowed != null) {
            val request =
                remember(context, allowed) {
                    ImageRequest
                        .Builder(context)
                        .data(allowed)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .build()
                }

            AsyncImage(
                model = request,
                imageLoader = imageLoader,
                contentDescription = null,
                onSuccess = { loaded = true },
                onError = { loaded = false },
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .size(20.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .testTag(if (loaded) "source-icon-image" else "source-icon-loading"),
            )
        }
    }
}
