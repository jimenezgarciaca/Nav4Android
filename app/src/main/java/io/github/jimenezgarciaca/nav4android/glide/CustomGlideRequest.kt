package io.github.jimenezgarciaca.nav4android.glide

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.appcompat.content.res.AppCompatResources
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestBuilder
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.signature.ObjectKey
import com.google.android.material.elevation.SurfaceColors
import io.github.jimenezgarciaca.nav4android.App
import io.github.jimenezgarciaca.nav4android.R
import io.github.jimenezgarciaca.nav4android.util.Preferences
import io.github.jimenezgarciaca.nav4android.util.Util

object CustomGlideRequest {
    @JvmField
    val CORNER_RADIUS: Int = if (Preferences.isCornerRoundingEnabled()) Preferences.getRoundedCornerSize() else 1

    @JvmField
    val DEFAULT_DISK_CACHE_STRATEGY: DiskCacheStrategy = DiskCacheStrategy.ALL

    enum class ResourceType {
        Unknown,
        Album,
        Artist,
        Playlist,
        Radio,
        Song,
    }

    @JvmStatic
    fun createRequestOptions(context: Context, item: String?, type: ResourceType): RequestOptions =
        RequestOptions()
            .placeholder(ColorDrawable(SurfaceColors.SURFACE_5.getColor(context)))
            .fallback(getPlaceholder(context, type))
            .error(getPlaceholder(context, type))
            .diskCacheStrategy(DEFAULT_DISK_CACHE_STRATEGY)
            .signature(ObjectKey(item ?: 0))
            .transform(CenterCrop(), RoundedCorners(CORNER_RADIUS))

    private fun getPlaceholder(context: Context, type: ResourceType): Drawable? = when (type) {
        ResourceType.Album -> AppCompatResources.getDrawable(context, R.drawable.ic_placeholder_album)
        ResourceType.Artist -> AppCompatResources.getDrawable(context, R.drawable.ic_placeholder_artist)
        ResourceType.Playlist -> AppCompatResources.getDrawable(context, R.drawable.ic_placeholder_playlist)
        ResourceType.Radio -> AppCompatResources.getDrawable(context, R.drawable.ic_placeholder_radio)
        ResourceType.Song -> AppCompatResources.getDrawable(context, R.drawable.ic_placeholder_song)
        ResourceType.Unknown -> ColorDrawable(SurfaceColors.SURFACE_5.getColor(context))
    }

    // El id también va codificado: con un & podía añadir parámetros a la petición (el proveedor de
    // carátulas está exportado y recibe ids de otras aplicaciones).
    @JvmStatic
    fun createUrl(item: String?, size: Int): String {
        val uri = App.getSubsonicClientInstance(false).buildUrl("getCoverArt")
        if (size != -1) uri.append("&size=").append(size)
        uri.append("&id=").append(if (item != null) Util.encode(item) else "")
        return uri.toString()
    }

    @JvmStatic
    fun loadAlbumArtBitmap(context: Context, coverId: String?, size: Int, target: CustomTarget<Bitmap>) {
        val url = createUrl(coverId, size)
        var builder = Glide.with(context)
            .asBitmap()
            .load(url)
            .apply(createRequestOptions(context, coverId, ResourceType.Album))
        if (Preferences.isDataSavingMode()) builder = builder.onlyRetrieveFromCache(true)
        builder.into(target)
    }

    class Builder private constructor(context: Context, item: String?, type: ResourceType) {
        private val requestManager: RequestManager = Glide.with(context)
        private val item: String? = item?.let { createUrl(it, Preferences.getImageSize()) }

        init {
            requestManager.applyDefaultRequestOptions(createRequestOptions(context, item, type))
        }

        fun build(): RequestBuilder<Drawable> {
            var builder = requestManager
                .load(item)
                .transition(DrawableTransitionOptions.withCrossFade())
            if (Preferences.isDataSavingMode()) builder = builder.onlyRetrieveFromCache(true)
            return builder
        }

        companion object {
            @JvmStatic
            fun from(context: Context, item: String?, type: ResourceType): Builder = Builder(context, item, type)
        }
    }
}
