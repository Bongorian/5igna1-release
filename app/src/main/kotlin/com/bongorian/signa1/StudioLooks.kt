package com.bongorian.signa1

/** Immutable, version-independent starting points shared by the camera and the photo workspace. */
internal object StudioLooks {
    private fun build(level: Float, vararg stages: Pair<Int, Map<String, Float>>): Look {
        var params = EffectParameters.defaults()
        var mask = 0
        for ((id, values) in stages) {
            mask = mask or (1 shl id)
            for ((key, value) in values) params = params.with(id, key, value)
        }
        return Look(EffectState.defaults().edit(stages.size > 1, mask, params).amount(level), RandomLocks.NONE)
    }

    val collection by lazy {
        listOf(
            build(.76f,
                Effects.CHROMA_ERROR to mapOf("separation" to .28f, "sampling" to .21f),
                Effects.VHS to mapOf("bandwidth" to .86f, "tracking" to .17f, "tapeDamage" to .57f, "noise" to .38f)),
            build(.82f,
                Effects.COLOR_MAP to mapOf("palette" to .65f, "cycles" to .18f, "mix" to .64f),
                Effects.CRT to mapOf("scan" to .54f, "convergence" to .24f, "sync" to .06f)),
            build(.91f,
                Effects.CHROMA_ERROR to mapOf("separation" to .37f, "direction" to .68f),
                Effects.STREAM_ERROR to mapOf("feedback" to .91f, "lineDecay" to .44f, "loss" to .04f)),
            build(.9f,
                Effects.BLOCK_ERROR to mapOf("quantization" to .63f, "block_size" to .68f),
                Effects.STREAM_ERROR to mapOf("datamosh" to .98f, "region" to .62f, "lineDecay" to .33f)),
            build(.72f,
                Effects.STREAM_ERROR to mapOf("streamModel" to 1f, "fpvQuality" to .36f, "fpvColor" to .75f),
                Effects.CRT to mapOf("scan" to .48f, "sync" to .09f, "convergence" to .26f)),
            build(.85f,
                Effects.VHS to mapOf("tracking" to .12f, "noise" to .27f, "dropout" to .33f),
                Effects.CRT to mapOf("phosphor" to 1f, "scan" to .69f, "sync" to .06f, "convergence" to .08f)),
            build(.72f,
                Effects.DEMOSAIC_ERROR to mapOf("interpolation" to .56f, "sampling" to .54f),
                Effects.COLOR_MAP to mapOf("palette" to .22f, "cycles" to .49f, "mix" to .83f)),
            build(.78f,
                Effects.CHROMA_ERROR to mapOf("separation" to .55f, "direction" to .1f),
                Effects.CRT to mapOf("transport" to 1f, "scan" to .15f, "convergence" to .36f, "sync" to .23f))
        )
    }
}
