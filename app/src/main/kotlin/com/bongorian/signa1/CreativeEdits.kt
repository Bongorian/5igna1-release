package com.bongorian.signa1

/** The locks constrain shuffle and reseed only. Direct edits always remain possible. */
internal class RandomLocks private constructor(private val keys: Set<String>) {
    val level get() = LEVEL in keys
    val count get() = keys.size
    private val pinnedMask = keys.fold(0) { mask, key ->
        if (key == LEVEL) mask else mask or (1 shl key.substringBefore(':').toInt())
    }

    fun pins(id: Int) = pinnedMask and (1 shl id) != 0
    fun has(id: Int, key: String) = pins(id) && "$id:$key" in keys
    fun protects(id: Int, key: String) = has(id, ALL) || has(id, key)
    fun toggleLevel() = toggle(LEVEL)
    fun toggle(id: Int, key: String): RandomLocks {
        require(valid(id, key))
        return toggle("$id:$key")
    }

    private fun toggle(token: String) = RandomLocks(if (token in keys) keys - token else keys + token)
    fun encode() = keys.sorted().joinToString(",")
    fun same(other: RandomLocks) = keys == other.keys

    companion object {
        val NONE = RandomLocks(emptySet())
        const val ALL = "*"
        const val SEED = "#seed"
        const val EVENT = "#event"
        private const val LEVEL = "level"

        private fun valid(id: Int, key: String) = id in 1 until Effects.NAMES.size && when {
            key == ALL || key == SEED -> true
            key == EVENT -> FaultParameters.incidents(id)
            key.startsWith("@") -> FaultParameters.all(id).any { it.key == key.drop(1) }
            else -> Effects.CONTROLS[id].any { it.key == key }
        }

        fun decode(text: String): RandomLocks {
            if (text.isEmpty()) return NONE
            val keys = text.split(',').toSet()
            for (token in keys) if (token != LEVEL) {
                val id = token.substringBefore(':').toInt()
                val key = token.substringAfter(':')
                require(token == "$id:$key" && valid(id, key))
            }
            return RandomLocks(keys)
        }
    }
}

/** Never includes camera settings, permissions, LIVE inputs or a captured frame. */
internal class Look(val effects: EffectState, val locks: RandomLocks) {
    fun same(other: Look) = effects.sameControls(other.effects) && locks.same(other.locks)
    fun encode() = "1\n" + locks.encode() + "\n" + effects.encode()

    companion object {
        fun decode(text: String): Look {
            val parts = text.split('\n', limit = 3)
            require(parts.size == 3 && parts[0] == "1")
            return Look(EffectState.decode(parts[2]), RandomLocks.decode(parts[1]))
        }
    }
}

/** One timeline per camera session and a separate, throwaway timeline per editor. */
internal class LookHistory {
    private val past = ArrayDeque<Look>()
    private val future = ArrayDeque<Look>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(before: Look, after: Look) {
        if (before.same(after)) return
        if (past.size == LIMIT) past.removeFirst()
        past.addLast(before)
        future.clear()
    }

    fun step(current: Look, redo: Boolean): Look? {
        val from = if (redo) future else past
        val to = if (redo) past else future
        val next = from.removeLastOrNull() ?: return null
        to.addLast(current)
        return next
    }

    companion object { const val LIMIT = 50 }
}
