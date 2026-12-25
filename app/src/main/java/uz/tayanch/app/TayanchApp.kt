package uz.tayanch.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import io.ktor.client.HttpClient
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import uz.tayanch.app.core.LocaleUtil
import uz.tayanch.app.di.appModule

class TayanchApp : Application(), SingletonImageLoader.Factory {
    override fun attachBaseContext(base: Context) {
        // Force Uzbek; the wrapped context is what Koin hands to ResourceProvider.
        super.attachBaseContext(LocaleUtil.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@TayanchApp)
            modules(appModule)
        }
    }

    /** Images use the API client: same token, request signature and pinned TLS; cached in memory and on disk. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory(get<HttpClient>())) }
            .crossfade(true)
            .build()
}
