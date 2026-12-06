package com.openminis.desktop.compat

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import com.openminis.app.MinisApp
import kotlin.reflect.KClass

/**
 * The factory for every ViewModel the desktop builds from the navigation graph.
 *
 * Why this exists: `lifecycle-viewmodel` 2.9.x ships ONE `ViewModelProvider.Factory`
 * member on this platform —
 *
 *     fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T
 *
 * — whose default body throws
 * `"Factory.create(String, CreationExtras) is not implemented…"` (the text is
 * inherited from the common source set; see `ViewModelProviders.unsupportedCreateViewModel`
 * in `lifecycle-viewmodel-desktop-2.9.2.jar`). Upstream's screens that call
 * `viewModel()` with no factory never reach a real implementation: the nav back
 * stack entry supplies its own default factory, and that factory is not the one
 * our `:syncUpstream` rewrite turned into a `create(KClass, CreationExtras)`
 * implementation. Tapping "Restore from backup" therefore threw from inside the
 * composition and the screen never recovered.
 *
 * This object implements that one method by reflection: the Application
 * constructor, then a Context constructor, then a no-arg constructor. Every
 * failure is wrapped in an exception that names the ViewModel, so a screen that
 * cannot be built says which one instead of failing anonymously.
 */
object DesktopVmFactory : ViewModelProvider.Factory {

    /**
     * The only member of `ViewModelProvider.Factory` on this artifact. Because it
     * is overridden here, the "not implemented" default can no longer run for a
     * ViewModel this factory builds — which is what makes that error unreachable
     * for the four no-factory call sites `:syncUpstream` rewrites.
     */
    override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
        instantiate(modelClass.java)

    /**
     * The class-name entry point. Not an override: this `lifecycle-viewmodel`
     * version has no `create(String, CreationExtras)` member (verified against the
     * artifact's bytecode — the error message above merely *mentions* one). It
     * exists so a future lifecycle release that adds the String overload — or a
     * caller holding only a name — can be served without touching the strategies
     * below, and it names the class it could not resolve.
     */
    fun createByName(className: String, extras: CreationExtras): ViewModel {
        val cls = try {
            Class.forName(className)
        } catch (t: Throwable) {
            throw IllegalStateException(
                "DesktopVmFactory: no class named '$className'. The ViewModel could not be " +
                    "resolved by name, so this screen cannot be built.",
                t,
            )
        }
        if (!ViewModel::class.java.isAssignableFrom(cls)) {
            throw IllegalStateException(
                "DesktopVmFactory: '$className' is not a androidx.lifecycle.ViewModel, so it " +
                    "cannot be created as one.",
            )
        }
        @Suppress("UNCHECKED_CAST")
        return instantiate(cls as Class<ViewModel>)
    }

    /**
     * Constructs [cls] the way Android's `ViewModelProvider` would: an
     * `Application` constructor first (the desktop's Application is [MinisApp]),
     * then a plain `Context` constructor, then no-arg. Anything else — or a
     * constructor that throws — is reported with the class name.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T : ViewModel> instantiate(cls: Class<T>): T {
        val constructors = cls.constructors
        val appCtor = constructors.firstOrNull {
            it.parameterCount == 1 && it.parameterTypes[0] == Application::class.java
        }
        if (appCtor != null) return invoke(appCtor, MinisApp, cls)
        // Not a subclass of Application (`Context` is checked second, because an
        // Application parameter is also a Context).
        val contextCtor = constructors.firstOrNull {
            it.parameterCount == 1 && it.parameterTypes[0] == Context::class.java
        }
        if (contextCtor != null) return invoke(contextCtor, MinisApp, cls)
        val noArg = constructors.firstOrNull { it.parameterCount == 0 }
        if (noArg != null) return invoke(noArg, null, cls)
        throw IllegalStateException(
            "DesktopVmFactory: ${cls.name} has no constructor taking Application or Context " +
                "and no no-arg constructor. Available: " +
                constructors.joinToString("; ") { c -> c.parameterTypes.joinToString(", ") { it.simpleName } },
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> invoke(ctor: java.lang.reflect.Constructor<*>, argument: Any?, cls: Class<*>): T {
        try {
            ctor.isAccessible = true
            val instance = if (argument == null) ctor.newInstance() else ctor.newInstance(argument)
            return instance as T
        } catch (t: Throwable) {
            val cause = if (t is java.lang.reflect.InvocationTargetException) t.targetException ?: t else t
            throw IllegalStateException(
                "DesktopVmFactory: ${cls.name} threw while being constructed " +
                    "(${ctor.parameterTypes.joinToString(", ") { it.simpleName }}): ${cause.message}",
                cause,
            )
        }
    }
}
