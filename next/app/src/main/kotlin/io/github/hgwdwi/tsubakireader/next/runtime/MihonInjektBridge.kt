package io.github.hgwdwi.tsubakireader.next.runtime

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import kotlinx.serialization.SerialFormat
import kotlinx.serialization.StringFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import nl.adaptivity.xmlutil.XmlDeclMode
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import tachiyomi.core.common.preference.AndroidPreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import java.util.concurrent.TimeUnit

/**
 * Minimal Mihon-compatible dependency graph for extension classes.
 * Cloudflare/WebView challenge support is a separate runtime capability and is not claimed here.
 */
class MihonInjektBridge(context: Context) {
    private val application = context.applicationContext as Application
    private val cookieJar = AndroidCookieJar()
    private val client = OkHttpClient.Builder()
        // Mihon 1.6+ extensions require this interceptor to exist on NetworkHelper.client.
        // It must be outermost so extension-thrown non-I/O exceptions become IOExceptions.
        .addInterceptor(UncaughtExceptionInterceptor())
        .addInterceptor(UserAgentInterceptor { DEFAULT_USER_AGENT })
        .addInterceptor(CloudflareInterceptor(application, cookieJar) { DEFAULT_USER_AGENT })
        .cookieJar(cookieJar)
        .callTimeout(2, TimeUnit.MINUTES)
        .build()
    private val networkHelper = object : NetworkHelper(application) {
        override val client: OkHttpClient
            get() = this@MihonInjektBridge.client

        override val cookieJar: AndroidCookieJar
            get() = this@MihonInjektBridge.cookieJar

        override fun defaultUserAgentProvider(): String = DEFAULT_USER_AGENT
    }
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val xml = XML.v1 {
        policy {
            ignoreUnknownChildren()
            autoPolymorphic = true
        }
        xmlDeclMode = XmlDeclMode.Charset
        xmlVersion = XmlVersion.XML10
        setIndent(2)
    }
    private val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(application)
    private val preferenceStore = AndroidPreferenceStore(application, sharedPreferences)

    fun initialize() {
        if (initialized) return
        synchronized(INIT_LOCK) {
            if (initialized) return
            Injekt.importModule(object : InjektModule {
                override fun InjektRegistrar.registerInjectables() {
                    addSingleton(application)
                    addSingletonFactory<Context> { application }
                    addSingletonFactory<NetworkHelper> { networkHelper }
                    addSingletonFactory<OkHttpClient> { networkHelper.client }
                    addSingletonFactory<CookieJar> { networkHelper.client.cookieJar }
                    addSingletonFactory<AndroidCookieJar> { cookieJar }
                    addSingletonFactory<SharedPreferences> { sharedPreferences }
                    addSingletonFactory<PreferenceStore> { preferenceStore }
                    addSingletonFactory<Json> { json }
                    addSingletonFactory<StringFormat> { json }
                    addSingletonFactory<SerialFormat> { json }
                    addSingletonFactory<XML> { xml }
                    addSingletonFactory<ProtoBuf> { ProtoBuf }
                    addSingletonFactory<JavaScriptEngine> { JavaScriptEngine(application) }
                }
            })
            initialized = true
        }
    }

    private companion object {
        @Volatile
        private var initialized = false
        private val INIT_LOCK = Any()

        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
