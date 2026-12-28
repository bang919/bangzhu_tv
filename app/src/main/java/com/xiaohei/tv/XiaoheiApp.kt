package com.xiaohei.tv

import com.xiaohei.tv.clash.AppProxy
import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.github.kr328.clash.common.Global
import com.xiaohei.tv.data.AppContainer
import com.xiaohei.tv.data.net.TlsCompat

class XiaoheiApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        TlsCompat.initialize(this)
        Global.init(this)
        container = AppContainer(this)
    }

    private val images = java.util.concurrent.ConcurrentHashMap<String, okhttp3.OkHttpClient>()

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .callFactory(okhttp3.Call.Factory { request ->
            val id = request.header("X-App-Source").orEmpty()
            val client = images.getOrPut(id) {
                TlsCompat.configure(AppProxy.configure(okhttp3.OkHttpClient.Builder(), id)).build()
            }
            client.newCall(request.newBuilder().removeHeader("X-App-Source").build())
        })
        .crossfade(true)
        .build()
}
