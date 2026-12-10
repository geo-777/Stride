package com.stride.rpg.model

/** Poll responses may arrive after a newer action or after the user opens another battle. */
internal fun acceptBattleSnapshot(current: BattleState?, incoming: BattleState): Boolean {
    if (current == null || current.id != incoming.id || incoming.turn < current.turn) return false
    if (current.status !in setOf("pending", "active") && incoming.status in setOf("pending", "active")) return false
    if (current.status == "active" && incoming.status == "pending") return false
    return true
}
