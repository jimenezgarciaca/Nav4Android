package io.github.jimenezgarciaca.nav4android.glide

import android.content.Context
import android.net.Uri
import android.util.Log
import com.bumptech.glide.Glide
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.Registry
import com.bumptech.glide.annotation.GlideModule
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory
import com.bumptech.glide.module.AppGlideModule
import com.bumptech.glide.request.RequestOptions
import io.github.jimenezgarciaca.nav4android.util.Preferences
import java.io.InputStream

@GlideModule
class CustomGlideModule : AppGlideModule() {
    override fun applyOptions(context: Context, builder: GlideBuilder) {
        val diskCacheSize = Preferences.getImageCacheSize().toLong() * 1024 * 1024
        builder.setDiskCache(InternalCacheDiskCacheFactory(context, "cache", diskCacheSize))
        builder.setDefaultRequestOptions(RequestOptions().format(DecodeFormat.PREFER_RGB_565))
        // Glide registra cada carga fallida en WARN con la dirección, que lleva las credenciales.
        builder.setLogLevel(Log.ERROR)
    }

    override fun registerComponents(context: Context, glide: Glide, registry: Registry) {
        registry.replace(String::class.java, InputStream::class.java, IPv6StringLoader.Factory())
        registry.prepend(Uri::class.java, InputStream::class.java, IPv6StringLoader.UriFactory())
    }
}
