package io.github.ns2pro.protocol

/** A BLE connection alone never implies that another app receives events. */
enum class Access { MISSING, STOPPED, REQUEST, MANAGE, GRANTED }
enum class GameStep { PREPARE, CONNECT, WAIT_INPUT, RESUME, ENABLE, CHECK, READY }

data class OutputState(
    val access: Access,
    val running: Boolean,
    val input: Boolean,
    val capturing: Boolean,
    val enabled: Boolean,
    val recognized: Boolean,
    val dsu: Boolean,
    val clients: Int
) {
    val game: GameStep get() = when {
        access != Access.GRANTED -> GameStep.PREPARE
        !running -> GameStep.CONNECT
        !input -> GameStep.WAIT_INPUT
        capturing -> GameStep.RESUME
        !enabled -> GameStep.ENABLE
        !recognized -> GameStep.CHECK
        else -> GameStep.READY
    }
    val sendingDsu get() = running && input && !capturing && dsu && clients > 0
}
