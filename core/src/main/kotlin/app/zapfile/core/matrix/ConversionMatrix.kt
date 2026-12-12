package app.zapfile.core.matrix

import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.FormatFamily
import app.zapfile.core.model.Route
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolCategory
import app.zapfile.core.model.ToolKind

/**
 * The single source of truth for "what can become what".
 *
 * Home, All Tools, search and the "convert to" list all read from here, so registering
 * a plugin is the only step needed to make a new format appear everywhere.
 */
class ConversionMatrix(plugins: List<ConverterPlugin>, private val device: DeviceSupport = DeviceSupport.Everything) {

    private val routeOwners: Map<Route, String>

    /** Every route from every plugin. */
    val routes: List<Route>

    /** Every tool, in a stable order: single routes, then group tools, then operations. */
    val tools: List<Tool>

    private val toolsById: Map<String, Tool>

    init {
        val owners = LinkedHashMap<Route, String>()
        val seenPairs = HashMap<Pair<FileFormat, FileFormat>, String>()
        val pluginIds = HashSet<String>()
        for (plugin in plugins) {
            require(pluginIds.add(plugin.id)) { "Two plugins share the id '${plugin.id}'" }
            for (route in plugin.routes) {
                require(route.from != route.to) { "Plugin '${plugin.id}' has a route from ${route.from} to itself" }
                val earlier = seenPairs.put(route.from to route.to, plugin.id)
                require(earlier == null) {
                    "${route.from} to ${route.to} is registered twice (by '$earlier' and '${plugin.id}')"
                }
                // Only keep what this phone's hardware can really do (for example: no HEIC encoder, no HEIC output).
                if (device.canRead(route.from) && device.canWrite(route.to)) owners[route] = plugin.id
            }
        }
        routeOwners = owners
        routes = owners.keys.toList()

        val built = ArrayList<Tool>()
        routes.mapTo(built) { routeTool(it) }
        built += groupTools()
        for (plugin in plugins) {
            for (op in plugin.operations) {
                val inputs = op.inputs.filter { device.canRead(it) }.toSet()
                if ((inputs.isEmpty() && !op.anyFile) || !device.canRun(op.id) || op.output?.let { device.canWrite(it) } == false) continue
                built += Tool(
                    id = op.id,
                    kind = op.kind,
                    title = op.title,
                    subtitle = op.subtitle,
                    inputs = inputs,
                    output = op.output,
                    categories = setOf(op.category),
                    fidelity = op.fidelity,
                    notes = op.notes,
                    minSdk = op.minSdk,
                    pluginId = plugin.id,
                    keywords = op.keywords,
                    anyFile = op.anyFile,
                )
            }
        }
        val duplicateIds = built.groupBy { it.id }.filterValues { it.size > 1 }.keys
        require(duplicateIds.isEmpty()) { "Two tools share an id: $duplicateIds" }
        tools = built
        toolsById = built.associateBy { it.id }
    }

    fun tool(id: String): Tool? = toolsById[id]

    fun route(from: FileFormat, to: FileFormat): Route? =
        routes.firstOrNull { it.from == from && it.to == to }

    /** The formats a file of type [format] can be converted to on a phone running [sdkInt]. */
    fun outputsFor(format: FileFormat, sdkInt: Int = Int.MAX_VALUE): List<FileFormat> =
        routes.filter { it.from == format && it.minSdk <= sdkInt }.map { it.to }

    /** Every tool that accepts a file of type [format] on a phone running [sdkInt]. */
    fun toolsFor(format: FileFormat, sdkInt: Int = Int.MAX_VALUE): List<Tool> =
        tools.filter { accepts(it, format, sdkInt) }

    /** True if a file of type [format] can go into [tool] on a phone running [sdkInt]. */
    fun accepts(tool: Tool, format: FileFormat, sdkInt: Int = Int.MAX_VALUE): Boolean {
        if (tool.anyFile) return tool.minSdk <= sdkInt // "Create ZIP" takes anything
        // The phone must be able to open the file at all (HEIC needs Android 9).
        if (format !in tool.inputs || format.minSdkToRead > sdkInt) return false
        return when (tool.kind) {
            // A group tool like "Image to JPG" only counts if this exact format has a working route.
            ToolKind.CONVERT -> tool.output?.let { out -> route(format, out) }?.let { it.minSdk <= sdkInt } == true
            else -> tool.minSdk <= sdkInt
        }
    }

    fun toolsIn(category: ToolCategory): List<Tool> = tools.filter { category in it.categories }

    private fun routeTool(route: Route) = Tool(
        id = "${route.from.id}-to-${route.to.id}",
        kind = ToolKind.CONVERT,
        title = "${route.from.label} to ${route.to.label}",
        subtitle = "${route.from.description} to ${route.to.description}",
        inputs = setOf(route.from),
        output = route.to,
        categories = categoriesFor(route.from.family, route.from, route.to),
        fidelity = route.fidelity,
        notes = route.notes,
        minSdk = route.minSdk,
        pluginId = routeOwners.getValue(route),
        keywords = route.keywords,
    )

    /**
     * When two or more formats of one family can become the same output, a friendly group
     * tool is created by itself, e.g. JPG, PNG and HEIC to PDF gives "Image to PDF".
     */
    private fun groupTools(): List<Tool> =
        routes.groupBy { it.from.family to it.to }
            .filterValues { it.size >= 2 }
            .map { (key, members) ->
                val (family, to) = key
                Tool(
                    id = "${family.id}-to-${to.id}",
                    kind = ToolKind.CONVERT,
                    title = "${family.label} to ${to.label}",
                    subtitle = "${members.joinToString(", ") { it.from.label }} to ${to.description}",
                    inputs = members.map { it.from }.toSet(),
                    output = to,
                    categories = categoriesFor(family, members.first().from, to),
                    fidelity = members.maxOf { it.fidelity },
                    notes = members.firstOrNull { it.notes.isNotEmpty() }?.notes.orEmpty(),
                    minSdk = members.minOf { it.minSdk },
                    pluginId = routeOwners.getValue(members.first()),
                    keywords = members.flatMap { it.keywords }.toSet(),
                )
            }

    private fun categoriesFor(family: FormatFamily, from: FileFormat, to: FileFormat): Set<ToolCategory> = buildSet {
        add(family.category)
        add(to.family.category)
        if (from == FileFormat.PDF || to == FileFormat.PDF) add(ToolCategory.PDF_TOOLS)
    }
}
