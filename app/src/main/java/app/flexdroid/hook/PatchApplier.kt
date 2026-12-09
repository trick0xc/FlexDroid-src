package app.flexdroid.hook

import android.util.Log
import com.highcapable.yukihookapi.hook.param.PackageParam
import app.flexdroid.model.Mode
import app.flexdroid.model.Patch
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Shared
import app.flexdroid.model.Types
import java.lang.reflect.Member

/**
 * Runs inside the target app: reads the enabled patches and installs one hook per unit.
 * It keeps looking at the patches while the app runs, so switching a patch or editing a
 * unit takes effect without restarting the app.
 */
object PatchApplier {

    /** Gives the replacement value for one call. Built ahead of time, so the hook does no parsing. */
    private fun interface Producer {
        fun get(self: Any?, args: Array<Any?>): Any?
    }

    private class Planned(val index: Int, val producer: Producer)

    /** A unit whose class was not there yet; tried again with each class loader the app creates. */
    private class Pending(val session: Session, val patchName: String, val unit: PatchUnit)

    /** What is installed for one package in this process. */
    private class Session(val param: PackageParam, val packageName: String, val classLoader: ClassLoader) {
        var current: List<Patch> = emptyList()

        /** The text the patches were last read from, so the same text is not parsed again. */
        var lastJson: String? = null
        var lastMeta: String? = null
        var lastRead: List<Patch> = emptyList()

        /** One per installed hook; calling it takes the hook out again. */
        val removers = ArrayList<() -> Unit>()
    }

    /** How often a running app looks for changed patches. */
    private const val WATCH_MILLIS = 400L

    @Volatile
    private var watchingLoaders = false

    private val pending = ArrayList<Pending>()

    /** Stops a retry from starting another one when hooking itself creates a class loader. */
    private val retrying = ThreadLocal<Boolean>()

    /** @param packageName the app the patches are looked up for; the system passes [Shared.SYSTEM] */
    fun apply(param: PackageParam, packageName: String = param.packageName) {
        // FlexDroid never patches itself: its limits are not for a patch to change.
        if (packageName == Shared.SELF || param.packageName == Shared.SELF) return
        val classLoader = param.hostClassLoader ?: return
        val session = Session(param, packageName, classLoader)
        load(session, read(session).orEmpty(), reloaded = false)

        var rounds = 0
        val watcher = Thread({
            while (true) {
                try {
                    Thread.sleep(WATCH_MILLIS)
                    // Null means the patches could not be read just now; keep what is installed.
                    val fresh = read(session) ?: continue
                    if (fresh != session.current) load(session, fresh, reloaded = true)
                    // Every couple of seconds: which units did something since the last look.
                    if (++rounds % 5 == 0) Hits.report(packageName)
                } catch (e: InterruptedException) {
                    return@Thread
                } catch (e: Throwable) {
                    Log.e(Shared.TAG, "Could not reload patches for $packageName", e)
                }
            }
        }, "FlexDroid-watch")
        watcher.isDaemon = true
        watcher.start()
    }

    /** The enabled patches of the session's package, or null when they cannot be read. */
    private fun read(session: Session): List<Patch>? = runCatching {
        val prefs = runCatching { session.param.preferences(Shared.PREFS_NAME) }.getOrNull()
        val meta = runCatching { prefs?.getString(Shared.KEY_META, "") }.getOrNull().orEmpty()
        if (meta.isNotEmpty()) {
            // Nothing was sent since the last look: nothing to put together or to read again.
            if (meta == session.lastMeta) return@runCatching session.lastRead
            val told = meta.split('|')
            val count = told.getOrNull(1)?.toIntOrNull() ?: 0
            val length = told.getOrNull(2)?.toIntOrNull() ?: -1
            val whole = StringBuilder(maxOf(length, 0))
            for (index in 0 until count) whole.append(prefs!!.getString(Shared.KEY_PART + index, ""))
            // Caught in the middle of a sending: what is installed stays until the next look.
            if (whole.length != length) return@runCatching null
            session.lastRead = Patch.listFromJson(whole.toString()).filter { it.enabled && it.packageName == session.packageName }
            session.lastMeta = meta
            return@runCatching session.lastRead
        }
        val remote = runCatching { prefs?.getString(Shared.KEY_PATCHES, "") }.getOrNull()
        // An app repackaged to run without root has no framework to bring the patches: ask FlexDroid.
        val json = if (remote.isNullOrBlank()) fromApp() ?: remote.orEmpty() else remote
        if (json != session.lastJson) {
            session.lastRead = Patch.listFromJson(json).filter { it.enabled && it.packageName == session.packageName }
            session.lastJson = json
        }
        session.lastRead
    }.onFailure { Log.e(Shared.TAG, "Could not read patches for ${session.packageName}", it) }.getOrNull()

    /** The patches as FlexDroid's own provider gives them, or null when it cannot be reached. */
    private fun fromApp(): String? = runCatching {
        val app = Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null)
            as? android.content.Context ?: return null
        app.contentResolver.call(android.net.Uri.parse("content://app.flexdroid.patches"), "patches", null, null)
            ?.getString("json")
    }.getOrNull()

    /** Takes out whatever the session had installed and installs [patches] instead. */
    @Synchronized
    private fun load(session: Session, patches: List<Patch>, reloaded: Boolean) {
        val param = session.param
        val packageName = session.packageName
        val classLoader = session.classLoader
        session.removers.forEach { remove -> runCatching { remove() } }
        session.removers.clear()
        synchronized(pending) { pending.removeAll { it.session === session } }
        val resourcesBefore = resourceUnits(session.current)
        session.current = patches
        // Functions of native libraries go to the native side; the rest is hooked from here.
        runCatching {
            NativeBridge.apply(patches.flatMap { it.units }.filter { it.isNative && it.enabled && it.hasEffect }.distinctBy { it.signature })
        }.onFailure { Log.e(Shared.TAG, "native: could not apply the native units", it) }
        // Values of resources are answered where the app reads them.
        runCatching {
            ResourceHooks.install(
                param, packageName,
                patches.flatMap { it.units }.filter { it.isResource && it.enabled && it.hasEffect }.distinctBy { it.signature },
                session.removers
            )
        }.onFailure { Log.e(Shared.TAG, "resources: could not apply the resource units", it) }
        // What is on screen was drawn with the old values: draw it again, so the change shows at once.
        if (reloaded && resourcesBefore != resourceUnits(patches)) redrawScreens()
        if (patches.isEmpty()) {
            if (reloaded) Log.i(Shared.TAG, "$packageName (${param.processName}): patches changed, none active now")
            return
        }

        // The same method may be listed in more than one patch; the first one wins.
        val seen = HashSet<String>()
        var installed = 0
        for (patch in patches) {
            // Created on first use and shared by the script units of the patch.
            val engine = lazy { ScriptEngine(classLoader) }
            for (unit in patch.units) {
                if (!unit.isCode || !unit.enabled || !unit.hasEffect || !seen.add(unit.signature)) continue
                runCatching { install(session, classLoader, unit, engine) }
                    .onSuccess { installed++ }
                    .onFailure {
                        if (it is ClassNotFoundException) {
                            // Probably a plugin or a module the app loads later.
                            synchronized(pending) { pending += Pending(session, patch.name, unit) }
                        } else {
                            Log.e(Shared.TAG, "Patch \"${patch.name}\": could not hook ${unit.signature}", it)
                        }
                    }
            }
        }
        val waiting = synchronized(pending) { pending.count { it.session === session } }
        Log.i(
            Shared.TAG,
            "$packageName (${param.processName}): " + (if (reloaded) "patches changed, " else "") +
                "$installed unit(s) active" +
                if (waiting > 0) ", $waiting waiting for their class to be loaded" else ""
        )
        if (waiting > 0 && !watchingLoaders) {
            watchingLoaders = true
            watchClassLoaders(param)
        }
    }

    private fun resourceUnits(patches: List<Patch>): List<String> =
        patches.flatMap { it.units }.filter { it.isResource && it.enabled && it.hasEffect }
            .map { it.signature + "=" + it.returnOverride.value }

    /** Makes the app's open screens build themselves again, which reads every resource anew. */
    private fun redrawScreens() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                val threadClass = Class.forName("android.app.ActivityThread")
                val thread = threadClass.getMethod("currentActivityThread").invoke(null)
                val records = threadClass.getDeclaredField("mActivities").apply { isAccessible = true }.get(thread) as Map<*, *>
                for (record in records.values.toList()) {
                    val activity = record?.javaClass?.getDeclaredField("activity")?.apply { isAccessible = true }
                        ?.get(record) as? android.app.Activity ?: continue
                    if (!activity.isFinishing && !activity.isDestroyed) activity.recreate()
                }
            }.onFailure { Log.w(Shared.TAG, "resources: could not redraw the open screens", it) }
        }
    }

    /** Tries the pending units again whenever the app creates a class loader for extra code. */
    private fun watchClassLoaders(param: PackageParam) {
        runCatching {
            with(param) {
                for (constructor in dalvik.system.BaseDexClassLoader::class.java.declaredConstructors) {
                    constructor.hook {
                        after {
                            val loader = instanceOrNull as? ClassLoader ?: return@after
                            retryPending(loader)
                        }
                    }
                }
            }
        }.onFailure { Log.e(Shared.TAG, "Could not watch for classes loaded later", it) }
    }

    private fun retryPending(loader: ClassLoader) {
        if (retrying.get() == true) return
        retrying.set(true)
        try {
            val candidates = synchronized(pending) { ArrayList(pending) }
            if (candidates.isEmpty()) return
            val engine = lazy { ScriptEngine(loader) }
            for (candidate in candidates) {
                val unit = candidate.unit
                // Only this loader's own answer matters; a missing class is the normal case.
                if (runCatching { Class.forName(unit.className, false, loader) }.isFailure) continue
                // Another thread may have taken it in the meantime.
                if (!synchronized(pending) { pending.remove(candidate) }) continue
                runCatching { install(candidate.session, loader, unit, engine) }
                    .onSuccess { Log.i(Shared.TAG, "Late class found, unit active: ${unit.signature}") }
                    .onFailure {
                        Log.e(Shared.TAG, "Patch \"${candidate.patchName}\": could not hook ${unit.signature}", it)
                    }
            }
        } finally {
            retrying.set(false)
        }
    }

    private fun install(
        session: Session,
        classLoader: ClassLoader,
        unit: PatchUnit,
        engine: Lazy<ScriptEngine>
    ) {
        val member = resolve(classLoader, unit)

        val arguments = unit.argOverrides.entries
            .filter { it.value.mode != Mode.KEEP && it.key in unit.paramTypes.indices }
            .map { (index, override) ->
                Planned(index, producer(classLoader, unit.paramTypes[index], override, isReturn = false))
            }

        val returnOverride = unit.returnOverride
        // Constructors have no return value to replace.
        val replaceResult = returnOverride.mode != Mode.KEEP && !unit.isConstructor
        val resultProducer = if (replaceResult) {
            producer(classLoader, unit.returnType, returnOverride, isReturn = true)
        } else null
        val script = if (unit.script.isNotBlank()) {
            engine.value.compile(unit.script, unit.paramTypes.size)
        } else null
        // Static methods have no object to compare with.
        val onlyClass = if (unit.onlyClass.isNotBlank() && !unit.isStatic) {
            Class.forName(unit.onlyClass, false, classLoader)
        } else null
        val logCalls = unit.logCalls
        if (arguments.isEmpty() && !replaceResult && script == null && !logCalls) return
        val shortLabel = unit.className.substringAfterLast('.') + "." + unit.methodName
        val isConstructor = unit.isConstructor
        val returnType = unit.returnType
        val label = unit.signature
        val hits = Hits.counter(label)

        // hook() is declared inside PackageParam as an extension of Member.
        with(session.param) {
            val handle = member.hook {
                before {
                    val self = instanceOrNull
                    if (onlyClass != null && !onlyClass.isInstance(self)) return@before
                    hits.hit()
                    if (logCalls) Log.i(Shared.TAG, describeCall(shortLabel, self, args))
                    for (planned in arguments) {
                        if (planned.index < args.size) args[planned.index] = planned.producer.get(self, args)
                    }
                    if (script != null) {
                        val api = ScriptEngine.ScriptApi(classLoader) { callOriginal() }
                        val returned = try {
                            val value = script.run(args, self, api)
                            if (value === ScriptEngine.CONTINUE) value else Types.coerce(returnType, value)
                        } catch (e: Throwable) {
                            // A broken script must not break the app: fall back to the original.
                            Log.e(Shared.TAG, "Script failed in $label", e)
                            ScriptEngine.CONTINUE
                        }
                        // A constructor cannot be skipped, so its script result is ignored.
                        if (returned !== ScriptEngine.CONTINUE && !isConstructor) {
                            result = returned
                            return@before
                        }
                    }
                    // Setting the result here skips the original method.
                    if (resultProducer != null) result = resultProducer.get(self, args)
                }
            }
            synchronized(session.removers) { session.removers += { handle.remove() } }
        }
    }

    /** One log line for a call: `Job.A0O em com.x.SendReadReceiptJob (1, "a")`. */
    private fun describeCall(label: String, self: Any?, args: Array<Any?>): String {
        val values = args.joinToString(", ", "(", ")") { value ->
            val text = runCatching { if (value is CharSequence) "\"$value\"" else value.toString() }
                .getOrDefault("?")
            if (text.length > 120) text.take(120) + "…" else text
        }
        val owner = if (self == null) "" else " em " + self.javaClass.name
        return "chamada: $label$owner $values"
    }

    private fun producer(classLoader: ClassLoader, type: String, override: app.flexdroid.model.Override, isReturn: Boolean): Producer {
        require(Types.isValid(type, override, isReturn)) { "Bad value for ${Types.readable(type)}" }
        return when (override.mode) {
            Mode.KEEP, Mode.NULL -> Producer { _, _ -> null }
            Mode.VALUE -> {
                val value = Types.parse(type, override.value)
                Producer { _, _ -> value }
            }
            Mode.ARG -> {
                val index = override.value.toInt()
                Producer { _, args -> args.getOrNull(index) }
            }
            Mode.SELF -> Producer { self, _ -> self }
            // A new one per call: the app may add to it.
            Mode.EMPTY -> if (Types.isArray(type)) {
                val component = toClass(classLoader, type.substring(1))
                Producer { _, _ -> java.lang.reflect.Array.newInstance(component, 0) }
            } else {
                Producer { _, _ -> Types.newEmpty(type) }
            }
            Mode.TYPED -> {
                val value = fit(Types.typed(override.value), toClass(classLoader, type))
                Producer { _, _ -> value }
            }
            Mode.ENUM -> {
                val constant = enumConstant(toClass(classLoader, type), override.value.trim())
                Producer { _, _ -> constant }
            }
        }
    }

    /**
     * A value of a chosen kind as the slot's own type takes it: as it is when it fits, a colour
     * as android.graphics.Color and a date as a Calendar where those are asked for.
     * @throws IllegalArgumentException when it cannot go there, so the app never gets a wrong object
     */
    private fun fit(value: Any, wanted: Class<*>): Any = when {
        wanted.isInstance(value) -> value
        value is Int && wanted == android.graphics.Color::class.java -> android.graphics.Color.valueOf(value)
        value is java.util.Date && java.util.Calendar::class.java.isAssignableFrom(wanted) &&
            wanted.isAssignableFrom(java.util.GregorianCalendar::class.java) ->
            java.util.GregorianCalendar().apply { time = value }
        value is Number && wanted == java.math.BigDecimal::class.java -> java.math.BigDecimal(value.toString())
        else -> throw IllegalArgumentException("a ${value.javaClass.simpleName} cannot go where ${wanted.name} is expected")
    }

    /** Finds an enum constant by its name or, when [text] is a number, by its position. */
    private fun enumConstant(type: Class<*>, text: String): Any {
        val constants = type.enumConstants
        require(constants != null && constants.isNotEmpty()) { "${type.name} is not an enum" }
        val position = text.toIntOrNull()
        if (position != null) {
            require(position in constants.indices) { "${type.name} has no constant at position $position" }
            return constants[position]!!
        }
        return constants.firstOrNull { (it as Enum<*>).name == text }
            ?: throw IllegalArgumentException("${type.name} has no constant named $text")
    }

    private fun resolve(classLoader: ClassLoader, unit: PatchUnit): Member {
        val owner = Class.forName(unit.className, false, classLoader)
        val parameters = Array(unit.paramTypes.size) { toClass(classLoader, unit.paramTypes[it]) }
        return if (unit.isConstructor) {
            owner.getDeclaredConstructor(*parameters)
        } else {
            owner.getDeclaredMethod(unit.methodName, *parameters)
        }
    }

    private fun toClass(classLoader: ClassLoader, descriptor: String): Class<*> = when (descriptor) {
        "Z" -> Boolean::class.javaPrimitiveType!!
        "B" -> Byte::class.javaPrimitiveType!!
        "S" -> Short::class.javaPrimitiveType!!
        "C" -> Char::class.javaPrimitiveType!!
        "I" -> Int::class.javaPrimitiveType!!
        "J" -> Long::class.javaPrimitiveType!!
        "F" -> Float::class.javaPrimitiveType!!
        "D" -> Double::class.javaPrimitiveType!!
        else -> if (descriptor.startsWith("[")) {
            // Class.forName understands array descriptors once the slashes become dots.
            Class.forName(descriptor.replace('/', '.'), false, classLoader)
        } else {
            Class.forName(descriptor.substring(1, descriptor.length - 1).replace('/', '.'), false, classLoader)
        }
    }
}
