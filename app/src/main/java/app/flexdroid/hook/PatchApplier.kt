package app.flexdroid.hook

import android.util.Log
import com.highcapable.yukihookapi.hook.param.PackageParam
import app.flexdroid.model.Mode
import app.flexdroid.model.Patch
import app.flexdroid.model.PatchUnit
import app.flexdroid.model.Shared
import app.flexdroid.model.Types
import java.lang.reflect.Member

/** Runs inside the target app: reads the enabled patches and installs one hook per unit. */
object PatchApplier {

    /** Gives the replacement value for one call. Built ahead of time, so the hook does no parsing. */
    private fun interface Producer {
        fun get(self: Any?, args: Array<Any?>): Any?
    }

    private class Planned(val index: Int, val producer: Producer)

    /** A unit whose class was not there yet; tried again with each class loader the app creates. */
    private class Pending(val patchName: String, val unit: PatchUnit)

    private val pending = ArrayList<Pending>()

    /** Stops a retry from starting another one when hooking itself creates a class loader. */
    private val retrying = ThreadLocal<Boolean>()

    /** @param packageName the app the patches are looked up for; the system passes [Shared.SYSTEM] */
    fun apply(param: PackageParam, packageName: String = param.packageName) {
        val json = runCatching { param.preferences(Shared.PREFS_NAME).getString(Shared.KEY_PATCHES, "") }
            .onFailure { Log.e(Shared.TAG, "Could not read patches for $packageName", it) }
            .getOrDefault("")

        val patches = Patch.listFromJson(json).filter { it.enabled && it.packageName == packageName }
        if (patches.isEmpty()) return

        val classLoader = param.hostClassLoader ?: return
        // The same method may be listed in more than one patch; the first one wins.
        val seen = HashSet<String>()
        var installed = 0
        for (patch in patches) {
            // Created on first use and shared by the script units of the patch.
            val engine = lazy { ScriptEngine(classLoader) }
            for (unit in patch.units) {
                if (!unit.enabled || !unit.hasEffect || !seen.add(unit.signature)) continue
                runCatching { install(param, classLoader, unit, engine) }
                    .onSuccess { installed++ }
                    .onFailure {
                        if (it is ClassNotFoundException) {
                            // Probably a plugin or a module the app loads later.
                            synchronized(pending) { pending += Pending(patch.name, unit) }
                        } else {
                            Log.e(Shared.TAG, "Patch \"${patch.name}\": could not hook ${unit.signature}", it)
                        }
                    }
            }
        }
        val waiting = synchronized(pending) { pending.size }
        Log.i(
            Shared.TAG,
            "$packageName (${param.processName}): $installed unit(s) active" +
                if (waiting > 0) ", $waiting waiting for their class to be loaded" else ""
        )
        if (waiting > 0) watchClassLoaders(param)
    }

    /** Tries the pending units again whenever the app creates a class loader for extra code. */
    private fun watchClassLoaders(param: PackageParam) {
        runCatching {
            with(param) {
                for (constructor in dalvik.system.BaseDexClassLoader::class.java.declaredConstructors) {
                    constructor.hook {
                        after {
                            val loader = instanceOrNull as? ClassLoader ?: return@after
                            retryPending(param, loader)
                        }
                    }
                }
            }
        }.onFailure { Log.e(Shared.TAG, "Could not watch for classes loaded later", it) }
    }

    private fun retryPending(param: PackageParam, loader: ClassLoader) {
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
                runCatching { install(param, loader, unit, engine) }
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
        param: PackageParam,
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

        // hook() is declared inside PackageParam as an extension of Member.
        with(param) {
            member.hook {
                before {
                    val self = instanceOrNull
                    if (onlyClass != null && !onlyClass.isInstance(self)) return@before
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
            Mode.ENUM -> {
                val constant = enumConstant(toClass(classLoader, type), override.value.trim())
                Producer { _, _ -> constant }
            }
        }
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
