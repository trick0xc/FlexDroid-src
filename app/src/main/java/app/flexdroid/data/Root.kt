package app.flexdroid.data

/** Runs shell commands as root through `su`. */
object Root {

    /**
     * Runs [command] and waits for it. Returns whether it succeeded and what it printed.
     * Fails (false, "") when the device has no root or the user denies the request.
     */
    fun run(command: String): Pair<Boolean, String> = runCatching {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        // Read before waiting, or a long output fills the pipe and blocks the command.
        val output = process.inputStream.bufferedReader().use { it.readText() }
        Pair(process.waitFor() == 0, output)
    }.getOrDefault(Pair(false, ""))
}
