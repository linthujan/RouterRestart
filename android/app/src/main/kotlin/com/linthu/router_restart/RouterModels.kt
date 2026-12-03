package com.linthu.router_restart

/** The kinds of web API the app can talk to. */
enum class ApiType { UFI, HIMI }

/** [title] is the title of the router's web page. */
data class RouterModel(val title: String, val api: ApiType, val needsSignIn: Boolean)

/** Add routers here. A model that is not listed needs a sign-in. */
private val MODELS = listOf(
    // Restarts without any sign-in (verified on the router).
    RouterModel("UFI-JZ_V3.0.0", ApiType.UFI, needsSignIn = false),
    // HiMILink pocket router.
    RouterModel("4G MIFI", ApiType.HIMI, needsSignIn = true),
)

fun apiType(title: String?): ApiType = MODELS.firstOrNull { it.title == title }?.api ?: ApiType.UFI

fun needsSignIn(title: String?): Boolean = MODELS.firstOrNull { it.title == title }?.needsSignIn ?: true
