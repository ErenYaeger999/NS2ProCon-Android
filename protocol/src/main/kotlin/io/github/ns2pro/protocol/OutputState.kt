package io.github.ns2pro.protocol

/** A BLE connection alone never implies that another app receives events. */
enum class Access { MISSING, STOPPED, REQUEST, MANAGE, GRANTED }
enum class GameStep(val stage: Int) {
    CONNECT(1), WAIT_INPUT(1), RESUME(1),
    INSTALL(2), START(2), AUTHORIZE(2), MANAGE(2),
    ENABLE(3), CHECK(3), READY(3)
}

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
        !running -> GameStep.CONNECT
        !input -> GameStep.WAIT_INPUT
        capturing -> GameStep.RESUME
        access == Access.MISSING -> GameStep.INSTALL
        access == Access.STOPPED -> GameStep.START
        access == Access.REQUEST -> GameStep.AUTHORIZE
        access == Access.MANAGE -> GameStep.MANAGE
        !enabled -> GameStep.ENABLE
        !recognized -> GameStep.CHECK
        else -> GameStep.READY
    }
    val sendingDsu get() = running && input && !capturing && dsu && clients > 0
}
