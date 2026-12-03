package com.linthu.router_restart

/** [title] is the title of the router's web page. */
data class RouterModel(val title: String, val needsSignIn: Boolean)

/** Add routers here. A model that is not listed needs a sign-in. */
private val MODELS = listOf(
    // Restarts without any sign-in (verified on the router).
    RouterModel("UFI-JZ_V3.0.0", needsSignIn = false),
)

fun needsSignIn(title: String?): Boolean = MODELS.firstOrNull { it.title == title }?.needsSignIn ?: true
