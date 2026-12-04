package app.flexdroid.hook

import android.util.Log
import bsh.BshMethod
import bsh.Capabilities
import bsh.Interpreter
import bsh.Primitive
import app.flexdroid.model.Shared

/**
 * Runs the code of script units with BeanShell, an interpreter for Java syntax.
 *
 * The user writes the body of a method. It runs before the hooked method and sees:
 * - `args`: the arguments as an array, and `arg0`, `arg1`… one by one
 * - `self`: the object the method was called on (null for static methods)
 * - `hook`: helpers, see [ScriptApi]
 *
 * A `return` in the script ends the hooked method with that value, so the original
 * code does not run. When the script reaches its end, the original method runs.
 *
 * One engine is shared by the units of a patch, so `global.name = value` in one
 * script can be read by the others.
 */
class ScriptEngine(classLoader: ClassLoader?) {

    private val interpreter = Interpreter()
    private var count = 0

    init {
        // Lets scripts read private fields and call private methods of the app.
        runCatching { Capabilities.setAccessibility(true) }
        if (classLoader != null) interpreter.setClassLoader(classLoader)
        interpreter.set(CONTINUE_NAME, CONTINUE)
    }

    /**
     * Defines the script as a function. Nothing runs yet.
     * @throws bsh.EvalError when the code has a syntax error
     */
    fun compile(body: String, paramCount: Int): Compiled {
        val name = "__unit" + count++
        val params = listOf("args", "self", "hook") + List(paramCount) { "arg$it" }
        interpreter.eval(
            name + params.joinToString(", ", "(", ")") + " { " + body + "\nreturn " + CONTINUE_NAME + ";\n}"
        )
        val signature = Array<Class<*>?>(params.size) { Any::class.java }
        val method = interpreter.nameSpace.getMethod(name, signature, false)
            ?: throw IllegalStateException("Script was not defined")
        return Compiled(interpreter, method)
    }

    class Compiled internal constructor(
        private val interpreter: Interpreter,
        private val method: BshMethod
    ) {
        /** Returns [CONTINUE] when the original method should run, else the value to return. */
        fun run(args: Array<Any?>, self: Any?, api: Any): Any? {
            val values = arrayOfNulls<Any>(3 + args.size)
            values[0] = args
            values[1] = self
            values[2] = api
            for (i in args.indices) values[3 + i] = args[i]
            // BeanShell refuses plain nulls as arguments.
            for (i in values.indices) if (values[i] == null) values[i] = Primitive.NULL
            val result = method.invoke(values, interpreter)
            return if (result === CONTINUE) CONTINUE else Primitive.unwrap(result)
        }
    }

    /** What scripts reach through the `hook` variable. */
    class ScriptApi(
        private val classLoader: ClassLoader,
        private val original: () -> Any?
    ) {
        /** Runs the original method with the current arguments and returns its result. */
        fun callOriginal(): Any? = original()

        /** Writes to logcat under the FlexDroid tag. */
        fun log(message: Any?) {
            Log.i(Shared.TAG, message.toString())
        }

        /** Loads a class of the app by name. */
        fun findClass(name: String): Class<*> = Class.forName(name, false, classLoader)
    }

    companion object {
        private const val CONTINUE_NAME = "__continue"

        /** Marker returned when the script finished without a `return`. */
        val CONTINUE = Any()

        /** Returns the syntax error of the code, or null when it is fine. */
        fun check(body: String, paramCount: Int): String? = try {
            ScriptEngine(null).compile(body, paramCount)
            null
        } catch (e: Throwable) {
            (e.message ?: e.javaClass.simpleName)
                .substringAfter("''", e.message ?: "")
                .trim()
                .ifEmpty { e.toString() }
        }
    }
}
