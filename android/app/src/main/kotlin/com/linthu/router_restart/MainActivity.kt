package com.linthujan.router_restart

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private var openedFromIcon = false
    private var permissionResult: MethodChannel.Result? = null
    private var updateUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Only a fresh tap on the icon counts, not a screen rebuild or a return from Recents.
        openedFromIcon = savedInstanceState == null &&
            intent?.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
        if (savedInstanceState == null) ProfileStore(this).follow(RouterClient.currentWifi(this))
        super.onCreate(savedInstanceState)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != LOCATION_REQUEST) return
        permissionResult?.success(grantResults.any { it == PackageManager.PERMISSION_GRANTED })
        permissionResult = null
    }

    /** Android only reveals the Wi-Fi name to apps with the location permission. */
    private fun askWifiName(result: MethodChannel.Result) {
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        if (checkSelfPermission(fine) == PackageManager.PERMISSION_GRANTED) return result.success(true)
        if (permissionResult != null) return result.success(false)
        permissionResult = result
        requestPermissions(arrayOf(fine, Manifest.permission.ACCESS_COARSE_LOCATION), LOCATION_REQUEST)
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
                                    "model" to it.model,
                                    "ssid" to it.ssid,
                                    "restartOnOpen" to it.restartOnOpen,
                                )
                            },
                            "activeId" to active?.id,
                            "hasWidget" to hasWidget(),
                            "countdown" to (openedFromIcon && active != null &&
                                active.restartOnOpen && store.ready(active) &&
                                wifiMismatch(active.ssid, active.bssids, RouterClient.currentWifi(this)) == null),
                        )
                    )
                    openedFromIcon = false
                }
                "detect" -> RouterClient.detect(this) { host, model ->
                    val ssid = RouterClient.currentWifi(this).ssid
                    result.success(mapOf("host" to host, "model" to model, "ssid" to ssid, "needsSignIn" to needsSignIn(model),
                        "supported" to (model == null || isSupported(model))))
                }
                "askWifiName" -> askWifiName(result)
                "connected" -> RouterClient.connected(this) { found ->
                    result.success(
                        mapOf(
                            "host" to found.host,
                            "model" to found.model,
                            "supported" to (found.model != null && isSupported(found.model)),
                            "profileId" to found.profile?.id,
                        )
                    )
                }
                "checkUpdate" -> RouterClient.checkUpdate { release, reached ->
                    val installed = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    val newer = release?.takeIf { isNewer(it.version, installed) }
                    updateUrl = newer?.url
                    result.success(
                        mapOf("installed" to installed, "latest" to newer?.version, "reached" to reached)
                    )
                }
                // Opens only the address found by the check above.
                "update" -> {
                    updateUrl?.let {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                    }
                    result.success(null)
                }
                "openPage" -> {
                    routerHost(call.arguments as String)?.let {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$it/")))
                    }
                    result.success(null)
                }
                // Only these fixed addresses, so the screen can't be used to open anything else.
                "openLink" -> {
                    val repo = "https://github.com/linthujan/RouterRestart"
                    val link = when (call.arguments as String) {
                        "github" -> "https://github.com/linthujan"
                        "linkedin" -> "https://www.linkedin.com/in/linthujan/"
                        "instagram" -> "https://www.instagram.com/linthujan_v/"
                        "source" -> repo
                        "problem" -> "$repo/issues/new"
                        "router" -> "$repo/issues/new?title=Router+support:+"
                        else -> null
                    }
                    val opened = link != null && runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                    }.isSuccess
                    result.success(opened)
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

    private companion object {
        const val LOCATION_REQUEST = 1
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

    /** One button serves every router, so one is enough. */
    private fun hasWidget(): Boolean = getSystemService(AppWidgetManager::class.java)
        .getAppWidgetIds(ComponentName(this, RestartWidget::class.java)).isNotEmpty()

    private fun addWidget(): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val manager = getSystemService(AppWidgetManager::class.java)
        if (!manager.isRequestPinAppWidgetSupported) return false
        return manager.requestPinAppWidget(ComponentName(this, RestartWidget::class.java), null, null)
    }
}
