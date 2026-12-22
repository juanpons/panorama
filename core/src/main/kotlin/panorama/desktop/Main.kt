package panorama.desktop

import panorama.Http
import panorama.Refused
import panorama.Service
import panorama.Store
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import kotlin.system.exitProcess

/**
 * `panorama`, the service's command line (FUNCTIONAL-SPECS.md, "Starting the service, with no
 * phone"):
 *
 * ```text
 * panorama serve --http <host>:<port> [--person <host>:<port>] --state <directory>
 * panorama connection add <name> --state <directory>
 * panorama connection remove <name> --state <directory>
 * panorama person token --state <directory>
 * ```
 *
 * The exit status is 0, or 1 with a line on standard error saying why; 2 for a command line
 * that is none of these.
 */
private const val USAGE = """usage:
  panorama serve --http <host>:<port> [--person <host>:<port>] --state <directory>
  panorama connection add <name> --state <directory>
  panorama connection remove <name> --state <directory>
  panorama person token --state <directory>"""

private class Usage(message: String) : Exception(message)

fun main(args: Array<String>) {
    exitProcess(run(args.toList()))
}

/** Opens the state directory, making it and its database when they are not there. */
fun open(state: File): Store {
    if (!state.isDirectory && !state.mkdirs()) throw Refused("the state directory ${state.path} could not be made")
    // The person's and the connections' own: no one else on the machine reads it.
    runCatching { Files.setPosixFilePermissions(state.toPath(), PosixFilePermissions.fromString("rwx------")) }
    return Store(JdbcSql(File(state, "panorama.db")), state)
}

private fun address(text: String, option: String): Pair<String, Int> {
    val colon = text.lastIndexOf(':')
    val port = if (colon > 0) text.substring(colon + 1).toIntOrNull()?.takeIf { it in 0..65535 } else null
    if (port == null) throw Usage("$option takes an address, <host>:<port>, not '$text'")
    return text.substring(0, colon).removePrefix("[").removeSuffix("]") to port
}

private fun shown(host: String, port: Int) = if (':' in host) "[$host]:$port" else "$host:$port"

fun run(args: List<String>): Int {
    try {
        val options = HashMap<String, String>()
        val words = ArrayList<String>()
        var i = 0
        while (i < args.size) {
            val a = args[i]
            if (a in setOf("--state", "--http", "--person")) {
                options[a] = args.getOrNull(i + 1) ?: throw Usage("$a takes a value")
                i += 2
            } else if (a.startsWith("--")) {
                throw Usage("panorama has no option $a")
            } else {
                words.add(a)
                i++
            }
        }
        val state = File(options["--state"] ?: throw Usage("--state <directory> is needed"))
        val serving = words == listOf("serve")
        if (!serving && (options.containsKey("--http") || options.containsKey("--person"))) throw Usage("--http and --person are serve's")
        when {
            serving -> return serve(state, options["--http"] ?: throw Usage("serve needs --http <host>:<port>"), options["--person"])
            words.size == 3 && words[0] == "connection" && words[1] == "add" -> {
                val store = open(state)
                val token = try { store.addConnection(words[2]) } finally { store.close() }
                println(token)
            }
            words.size == 3 && words[0] == "connection" && words[1] == "remove" -> {
                val store = open(state)
                try { store.removeConnection(words[2]) } finally { store.close() }
            }
            words == listOf("person", "token") -> {
                val store = open(state)
                val token = try { store.newPersonToken() } finally { store.close() }
                println(token)
            }
            else -> throw Usage("panorama has no command '${words.joinToString(" ")}'")
        }
        return 0
    } catch (e: Usage) {
        System.err.println("panorama: ${e.message}\n$USAGE")
        return 2
    } catch (e: Refused) {
        System.err.println("panorama: ${e.message}")
        return 1
    } catch (e: Exception) {
        System.err.println("panorama: ${e::class.simpleName}: ${e.message}")
        return 1
    }
}

/** Serves until the process is told to stop: SIGTERM ends it at once, nothing being left half written. */
private fun serve(state: File, http: String, person: String?): Int {
    val (host, port) = address(http, "--http")
    val personAt = person?.let { address(it, "--person") }
    val store = open(state)
    store.sweep()
    val service = Service(store, ImageIoPictures())
    val served = Http(store, service)
    val taken = served.serveConnections(host, port).port
    val personTaken = personAt?.let { (h, p) -> served.servePerson(h, p).port }
    // One line for each address once it listens, with the port it took: whoever started it
    // reads there that it is up, and where.
    println("listening ${shown(host, taken)}")
    if (personAt != null) println("person ${shown(personAt.first, personTaken!!)}")
    System.out.flush()
    System.err.println("panorama: serving at http://${shown(host, taken)}/mcp")
    CountDownLatch(1).await()
    return 0
}
