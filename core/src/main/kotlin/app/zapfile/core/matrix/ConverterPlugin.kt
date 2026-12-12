package app.zapfile.core.matrix

import app.zapfile.core.model.Operation
import app.zapfile.core.model.Route

/**
 * A converter "plugin" describes WHAT it can do. The matrix collects every plugin.
 *
 * HOW the work is done (the engine that touches real files) is added in Phase 1c
 * and is looked up by [id].
 */
interface ConverterPlugin {
    val id: String
    val routes: List<Route> get() = emptyList()
    val operations: List<Operation> get() = emptyList()
}
