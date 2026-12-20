package com.bongorian.signa1

import java.util.Collections
import java.util.TreeMap
import kotlin.math.max
import kotlin.math.min

/** Immutable named UI macros. There is no strength/param1/param2/seed stride or physical ABI. */
internal class EffectParameters
private constructor(
    private val values: Map<Int, Map<String, Float>>,
    private val identities: Map<Int, Long>,
    private val overrides: Map<Int, Map<String, Float>> = emptyMap(),
    private val eventIdentities: Map<Int, Long> = emptyMap(),
) {
    // Only defaults and these private edits construct snapshots. Never publish a mutable
    // map, including nested stage controls returned by overrides(). Unchanged stages are shared.
    private fun <K, V : Any> Map<K, V>.edited(key: K, value: V?): Map<K, V> {
        if (this[key] == value) return this
        val next = LinkedHashMap(this)
        if (value == null) next.remove(key) else next[key] = value
        return Collections.unmodifiableMap(next)
    }

    fun get(id: Int, key: String): Float {
        val v = values.getValue(id)[key]
        requireNotNull(v) { "Unknown control: " + id + " / " + key }
        return v
    }

    fun transportKind(id: Int): Int = if (id != Effects.VHS && id != Effects.CRT) 0
        else kotlin.math.round(resolved(id, "transportKind", get(id, "transport") * 3)).toInt().coerceIn(0, 3)

    fun analogFpv(id: Int): Boolean = id == Effects.STREAM_ERROR &&
        resolved(id, "streamKind", get(id, "streamModel")) >= .5f

    /** Compare one stage without allocating or serializing a whole chain on each UI tick. */
    fun sameStage(id: Int, other: EffectParameters): Boolean =
        values[id] == other.values[id] && identities[id] == other.identities[id] &&
            overrides(id) == other.overrides(id) && eventIdentities[id] == other.eventIdentities[id]

    fun identity(id: Int): Long {
        return identities.getValue(id)
    }

    fun with(id: Int, key: String, value: Float): EffectParameters {
        val next = unit(value)
        if (get(id, key).toRawBits() == next.toRawBits()) return this
        val stage = values.getValue(id).edited(key, next)
        return EffectParameters(values.edited(id, stage), identities, overrides, eventIdentities)
    }

    fun reseed(id: Int, seed: Long): EffectParameters {
        require(id in identities) { "Fault ID" }
        return EffectParameters(values, identities.edited(id, seed), overrides, eventIdentities)
    }

    fun reset(id: Int): EffectParameters = EffectParameters(
        values.edited(id, defaults().values.getValue(id)), identities,
        overrides.edited(id, null), eventIdentities.edited(id, null),
    )

    fun fixedEventIdentity(id: Int): Boolean {
        return eventIdentities.containsKey(id)
    }

    fun eventIdentity(id: Int, fallback: Long): Long {
        return eventIdentities.getOrDefault(id, fallback)
    }

    fun withEventIdentity(id: Int, value: Long?): EffectParameters {
        require(FaultParameters.incidents(id)) { "No event generator" }
        return EffectParameters(values, identities, overrides, eventIdentities.edited(id, value))
    }

    fun overrides(id: Int): Map<String, Float> = overrides[id].orEmpty()

    fun manual(id: Int, key: String): Boolean = overrides[id]?.containsKey(key) == true

    fun resolved(id: Int, key: String, automatic: Float): Float = overrides[id]?.get(key) ?: automatic

    fun override(id: Int, key: String, value: Float): EffectParameters {
        FaultParameters.spec(id, key).validate(value)
        val stage = overrides(id).edited(key, value)
        return EffectParameters(values, identities, overrides.edited(id, stage), eventIdentities)
    }

    fun automatic(id: Int, key: String): EffectParameters {
        FaultParameters.spec(id, key)
        if (!manual(id, key)) return this
        val stage = overrides(id).edited(key, null)
        return EffectParameters(values, identities, overrides.edited(id, stage.ifEmpty { null }), eventIdentities)
    }

    /** Build each selected stage once, instead of copying both maps per slider. */
    fun shuffled(id: Int, locks: RandomLocks, random: java.util.Random): EffectParameters {
        if (locks.has(id, RandomLocks.ALL)) return this
        val seed = if (locks.has(id, RandomLocks.SEED)) identities else identities.edited(id, random.nextLong())
        val stage = values.getValue(id).mapValues { (key, current) ->
            if (locks.has(id, key)) current else random.nextFloat()
        }.immutableCopy()
        val fixed = overrides(id).filterKeys { key ->
            locks.has(id, "@$key") || locks.has(id, when (key) {
                "streamKind" -> "streamModel"
                "transportKind" -> "transport"
                "mediaReduce" -> "reduce"
                "cableKind" -> "cable"
                else -> key
            })
        }
        return EffectParameters(values.edited(id, stage), seed,
            overrides.edited(id, fixed.takeIf { it.isNotEmpty() }?.immutableCopy()),
            if (locks.has(id, RandomLocks.EVENT)) eventIdentities else eventIdentities.edited(id, null))
    }

    fun clearOverrides(id: Int): EffectParameters =
        EffectParameters(values, identities, overrides.edited(id, null), eventIdentities.edited(id, null))

    fun encode(): String {
        val s = StringBuilder()
        for (id in Effects.ORDER) {
            if (id == 0) continue
            s.append(';').append(id).append(':').append(identity(id))
            for (c in Effects.CONTROLS[id]) s.append(',')
                .append(c.key)
                .append('=')
                .append(get(id, c.key))
            if (fixedEventIdentity(id)) s.append(",@eventIdentity=").append(eventIdentity(id, 0))
            for (entry in TreeMap<String, Float>(overrides(id)).entries) s.append(",@")
                .append(entry.key)
                .append('=')
                .append(entry.value)
        }
        return s.toString()
    }

    fun describe(ids: IntArray): String {
        val s = StringBuilder()
        for (id in ids) {
            s.append(" | ").append(Effects.name(id)).append(" identity=").append(identity(id))
            for (c in Effects.CONTROLS[id].filter { (it.key !in setOf("transport", "reduce", "cable", "upconvert", "ledRate") && it.key !in NetworkDisplay.keys && !(id == Effects.STREAM_ERROR && (it.key == "streamModel" || it.key.startsWith("fpv")))) || get(id, it.key) != it.initial }) s.append(' ')
                .append(c.key)
                .append('=')
                .append(get(id, c.key))
            if (fixedEventIdentity(id)) s.append(" eventIdentity=").append(eventIdentity(id, 0))
            if (!overrides(id).isEmpty()) s.append(" overrides=").append(overrides(id))
        }
        return s.toString()
    }

    companion object {
        fun unit(value: Float): Float {
            return if (value.isFinite()) max(0f, min(1f, value)) else 0f
        }

        private val initial by lazy {
            val values = Effects.ORDER.associateWith { id ->
                Effects.CONTROLS[id].associate { it.key to it.initial }.immutableCopy()
            }
            val identities = Effects.ORDER.associateWith { 0x51a1L + it * 1000003L }
            EffectParameters(values.immutableCopy(), identities.immutableCopy())
        }

        fun defaults(): EffectParameters = initial

        fun decode(text: String): EffectParameters {
            var p: EffectParameters = defaults()
            val seen: MutableSet<Int> = HashSet<Int>()
            for (group in text.split(';').dropLastWhile { it.isEmpty() }) {
                if (group.isEmpty()) continue
                val entries =
                    group.split(',').dropLastWhile { it.isEmpty() }
                val head =
                    entries[0].split(':').dropLastWhile { it.isEmpty() }
                require(head.size == 2) { "Fault identity" }
                val id = head[0].toInt()
                require(!(id <= 0 || id >= Effects.NAMES.size || !seen.add(id))) { "Fault ID" }
                p = p.reseed(id, head[1].toLong())
                val keys: MutableSet<String> = HashSet<String>()
                for (i in 1..<entries.size) {
                    val pair =
                        entries[i]
                            .split('=')
                            .dropLastWhile { it.isEmpty() }
                    require(!(pair.size != 2 || !keys.add(pair[0]))) { "Fault control" }
                    if (pair[0] == "@eventIdentity") {
                        p = p.withEventIdentity(id, pair[1].toLong())
                        continue
                    }
                    val value = pair[1].toFloat()
                    if (pair[0].startsWith("@")) {
                        p = p.override(id, pair[0].substring(1), value)
                    } else {
                        require(!(!value.isFinite() || value < 0 || value > 1)) { "Control bounds" }
                        p = p.with(id, pair[0], value)
                    }
                }
                require(Effects.CONTROLS[id].all { it.key in keys || (id == Effects.STREAM_ERROR && (it.key == "streamModel" || it.key.startsWith("fpv"))) || it.key in setOf("transport", "reduce", "cable", "upconvert", "ledRate") || it.key in NetworkDisplay.keys }) {
                    "Missing controls"
                }
            }
            require((1..Effects.CRT).all { it in seen }) { "Missing legacy faults" }
            return p
        }
    }
}
