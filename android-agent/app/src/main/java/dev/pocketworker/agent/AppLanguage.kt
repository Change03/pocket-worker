package dev.pocketworker.agent

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

class PocketWorkerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguage.initialize(this)
    }
}

object AppLanguage {
    private lateinit var app: Context
    fun initialize(context: Context) {
        app = context.applicationContext
        val appearance = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val edition = BuildConfig.INITIAL_APP_LANGUAGE
        if (appearance.getString("installedEdition", "system") != edition) {
            if (edition == "en") select(app, "en")
            appearance.edit().putString("installedEdition", edition).apply()
        }
    }

    fun activityContext(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val language = choice(base)
        if (language == "system") return base
        val configuration = Configuration(base.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(language))
        return base.createConfigurationContext(configuration)
    }

    fun choice(context: Context = app): String {
        if (Build.VERSION.SDK_INT >= 33) {
            return context.getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.language ?: "system"
        }
        return context.getSharedPreferences("appearance", 0).getString("language","system") ?: "system"
    }
    fun active(context: Context = app): String {
        val choice = choice(context)
        val language = if (choice == "system") context.resources.configuration.locales[0].language else choice
        return if (language == "ko") "ko" else "en"
    }
    fun select(context: Context, value: String) {
        require(value in setOf("system","en","ko"))
        if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                if (value == "system") LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(value)
        } else context.getSharedPreferences("appearance",0).edit().putString("language",value).apply()
    }
    fun inLanguage(tag: String, resource: Int, vararg args: Any): String {
        val configuration = Configuration(app.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(if (tag == "ko") "ko" else "en"))
        val resources = app.createConfigurationContext(configuration).resources
        return if (args.isEmpty()) resources.getString(resource) else resources.getString(resource,*args)
    }
}

fun tr(resource: Int, vararg args: Any) = AppLanguage.inLanguage(AppLanguage.active(),resource,*args)
