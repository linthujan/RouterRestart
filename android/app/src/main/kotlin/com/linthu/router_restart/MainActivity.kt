package com.linthujan.router-restart

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private var openedFromIcon = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // Only a fresh tap on the icon counts, not a screen rebuild or a return from Recents.
        openedFromIcon = savedInstanceState == null &&
            intent?.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        super.onCreate(savedInstanceState)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val channel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "router")
        channel.setMethodCallHandler { call, result ->
            val store = ProfileStore(this)
            when (call.method) {
                "load" -> {
                    val active = store.active()
                    result.success(
                        mapOf(
                            "profiles" to store.all().map {
                                mapOf(
                                    "id" to it.id,
                                    "name" to it.name,
                                    "host" to it.host,
                                    "account" to it.account,
                                    "saved" to store.ready(it),
                                    "noLogin" to it.noLogin,
                                    "restartOnOpen" to it.restartOnOpen,
                                )
                            },
                            "activeId" to active?.id,
                            "countdown" to (openedFromIcon && active != null &&
                                active.restartOnOpen && store.ready(active)),
                        )
                    )
                    openedFromIcon = false
                }
                "detect" -> RouterClient.detect(this) { host, model ->
                    result.success(mapOf("host" to host, "name" to model, "needsSignIn" to needsSignIn(model),
                        "supported" to (model == null || isSupported(model))))
                }
                "openPage" -> {
                    routerHost(call.arguments as String)?.let {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$it/")))
                    }
                    result.success(null)
                }
                "save" -> RouterClient.save(
                    this, call.argument<String>("id"), call.argument<String>("name")!!,
                    call.argument<String>("host")!!, call.argument<String>("account")!!,
                    call.argument<String>("password")!!,
                ) { result.success(it) }
                "select" -> {
                    store.select(call.arguments as String)
                    result.success(null)
                }
                "delete" -> {
                    store.delete(call.arguments as String)
                    result.success(null)
                }
                "restart" -> {
                    RouterClient.restart(this, call.arguments as String) { text, finished ->
                        channel.invokeMethod("progress", mapOf("text" to text, "finished" to finished))
                    }
                    result.success(null)
                }
                "setRestartOnOpen" -> {
                    store.active()?.let { store.put(it.copy(restartOnOpen = call.arguments as Boolean)) }
                    result.success(null)
                }
                "addTile" -> result.success(addTile())
                "addWidget" -> result.success(addWidget())
                else -> result.notImplemented()
            }
        }
    }

    /** Returns false when the phone can't prompt, so the user has to add it by hand. */
    private fun addTile(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, RestartTileService::class.java),
            "Restart router",
            Icon.createWithResource(this, R.drawable.ic_restart),
            mainExecutor,
        ) {}
        return true
    }

    private fun addWidget(): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val manager = getSystemService(AppWidgetManager::class.java)
        if (!manager.isRequestPinAppWidgetSupported) return false
        return manager.requestPinAppWidget(ComponentName(this, RestartWidget::class.java), null, null)
    }
}
