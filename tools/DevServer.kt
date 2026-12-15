import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import pokedice.data.*
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop preview of the app: serves the web UI, answers /rpc with the same Api the Android app uses,
 * and proxies sprite images (the browser in the preview sandbox can't reach the sprite host directly).
 *
 * Usage: DevServer <projectDir> [port] [rosterFile]
 */
fun main(args: Array<String>) {
    val root = File(args[0])
    val port = args.getOrNull(1)?.toInt() ?: 8765
    val rosterFile = File(args.getOrNull(2) ?: "/tmp/pokedice-roster.json")
    val dex = PokedexLoader.loadDir(File(root, "assets"), true)
    val api = Api(dex, object : Api.Store {
        override fun load() = rosterFile.takeIf { it.exists() }?.readText()
        override fun save(text: String) = rosterFile.writeText(text)
    }, 6, PokedexLoader.loadShop(File(root, "assets/items.json").readText(), File(root, "assets/evoreq.json").readText()), PokedexLoader.loadQuest(File(root, "assets/quest.json").readText()))
    val web = File(root, "web")
    val spriteCache = ConcurrentHashMap<String, Pair<String, ByteArray>>()

    fun send(ex: HttpExchange, code: Int, type: String, body: ByteArray) {
        ex.responseHeaders.add("Content-Type", type)
        ex.responseHeaders.add("Cache-Control", "no-store")
        ex.sendResponseHeaders(code, body.size.toLong()); ex.responseBody.use { it.write(body) }
    }

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
    server.executor = java.util.concurrent.Executors.newFixedThreadPool(16)

    server.createContext("/rpc") { ex ->
        val req = Json.parse(ex.requestBody.readBytes().toString(Charsets.UTF_8)).obj()
        send(ex, 200, "application/json", api.call(req["method"].str(), req["args"] as String? ?: "{}").toByteArray())
    }

    server.createContext("/sprite") { ex ->
        val u = ex.requestURI.rawQuery.removePrefix("u=").let { java.net.URLDecoder.decode(it, "UTF-8") }
        if (!u.startsWith("https://raw.githubusercontent.com/PokeAPI/sprites/")) { send(ex, 403, "text/plain", "no".toByteArray()); return@createContext }
        val hit = spriteCache.getOrPut(u) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000
            if (c.responseCode == 200) (c.contentType ?: "image/png") to c.inputStream.readBytes() else "text/plain" to ByteArray(0)
        }
        if (hit.second.isEmpty()) { spriteCache.remove(u); send(ex, 404, "text/plain", "missing".toByteArray()) }
        else send(ex, 200, hit.first, hit.second)
    }

    server.createContext("/") { ex ->
        val path = ex.requestURI.path.let { if (it == "/") "/index.html" else it }
        val f = File(web, path.removePrefix("/")).canonicalFile
        if (!f.path.startsWith(web.canonicalPath) || !f.isFile) { send(ex, 404, "text/plain", "not found".toByteArray()); return@createContext }
        val type = when (f.extension) { "html" -> "text/html; charset=utf-8"; "css" -> "text/css"; "js" -> "text/javascript"; "png" -> "image/png"; "svg" -> "image/svg+xml"; else -> "application/octet-stream" }
        send(ex, 200, type, f.readBytes())
    }

    server.start()
    println("PokeDice preview on http://127.0.0.1:$port")
}
