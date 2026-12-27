package com.prismtv.core.play

/**
 * Which of the box's decoders a Dolby Vision video is offered to, and in what order (the player's video renderer asks
 * this for every Dolby Vision video).
 *
 * Media3 decides this itself unless told otherwise: whenever Android doesn't list Dolby Vision among the TV's HDR
 * kinds (some boxes list nothing at all, or list it only in some modes), it offers the video only to the decoders of
 * the picture underneath, so Dolby Vision plays as HDR10 whatever Settings › Playback › Dolby Vision says (Trung,
 * 20 Dec 2026: "a title that was profile 8.1 ... just plays in HDR"). And Prism TV used to offer every Dolby Vision
 * video to the HEVC decoders as the picture underneath, though AV1's Dolby Vision (profile 10) has an AV1 picture.
 * Here: [DvPlan.route] decides, and the picture underneath is decoded by its own codec's decoders.
 */
object DvDecoders {
    const val HEVC = "video/hevc"
    const val AVC = "video/avc"
    const val AV1 = "video/av01"

    /** Dolby Vision's profile in a codecs string ("dvhe.08.06" is 8, "dav1.10.06" is 10), or null. */
    fun profile(codecs: String?): Int? = codecs?.split('.')?.getOrNull(1)?.toIntOrNull()

    /**
     * The codec of the picture underneath, from the codecs string's first part: dvhe and dvh1 HEVC (profiles 4 to 8),
     * dvav and dva1 AVC (9), dav1 AV1 (10). Null when it is none of those.
     */
    fun baseMime(codecs: String?): String? = when (codecs?.substringBefore('.')?.trim()?.lowercase()) {
        "dvhe", "dvh1" -> HEVC
        "dvav", "dva1" -> AVC
        "dav1" -> AV1
        else -> null
    }

    /** The picture underneath, as its codec's name for Stream info: HEVC, AVC or AV1; null when unknown. */
    fun baseName(codecs: String?): String? = when (baseMime(codecs)) {
        HEVC -> "HEVC"
        AVC -> "AVC"
        AV1 -> "AV1"
        else -> null
    }

    /** The kind of picture underneath a Dolby Vision video, from its colour transfer. */
    enum class Picture { HDR10, HLG, SDR }

    /**
     * The profile as Stream info says it (Trung, 25 Dec 2026: it said "profile 8" for an 8.1 film): with the kind of
     * picture underneath where the profile has one, 8.1 and 10.1 over HDR10, 8.4 and 10.4 over HLG, 8.2, 9.2 and 10.2
     * over SDR; the profile alone otherwise (5 and 7 never have one, and 8 when the picture isn't known).
     */
    fun profileName(profile: Int, picture: Picture?): String {
        val sub = when (picture) {
            Picture.HDR10 -> 1
            Picture.HLG -> 4
            Picture.SDR -> 2
            null -> null
        }
        val has = when (profile) {
            8, 10 -> sub != null
            9 -> sub == 2
            else -> false
        }
        return if (has) "$profile.$sub" else "$profile"
    }

    /**
     * True when the picture underneath can be shown as it is (HDR10, SDR or HLG): not profile 5, whose picture is
     * Dolby's own colours (IPT), nor profile 10 with a full-range PQ picture (10.0, the same; Media3's own test).
     */
    fun hasOwnPicture(codecs: String?, pqFullRange: Boolean): Boolean {
        val p = profile(codecs)
        if (p == 5) return false
        if (p == 10 && pqFullRange) return false
        return baseMime(codecs) != null
    }

    /**
     * The decoders in the order they are tried: [dolbyTaking] (the box's Dolby Vision decoders that list this video's
     * profile and level), [base] (the picture underneath's decoders, best first), [dolbyOther] (its other Dolby Vision
     * decoders, last of all). The Dolby Vision decoder first unless the route is HDR10 first; always first for a
     * picture that can't be shown as it is ([ownPicture] false), and alone once [dolbyOnly] (profile 5 found on
     * another decoder and played again).
     */
    fun <T> order(route: DvRoute, ownPicture: Boolean, dolbyOnly: Boolean, dolbyTaking: List<T>, base: List<T>, dolbyOther: List<T>): List<T> = when {
        dolbyOnly && dolbyTaking.isNotEmpty() -> dolbyTaking
        !ownPicture || route == DvRoute.DOLBY_FIRST -> dolbyTaking + base + dolbyOther
        else -> base + dolbyTaking + dolbyOther
    }

    /**
     * Why a Dolby Vision video of [profile] (as told to the decoder: 8 for profile 7 played as 8.1) went to the
     * decoder of the picture underneath, for Stream info and the log: one short reason.
     */
    fun whyHdr10(profile: Int?, mode: DvMode, caps: BoxCaps): String = when {
        caps.dvProfiles.isEmpty() -> "the box has no Dolby Vision decoder"
        profile != null && profile !in caps.dvProfiles ->
            "the box’s Dolby Vision decoder doesn’t take profile $profile" + (if (profile == 10) " (AV1)" else "")
        mode == DvMode.HDR10 -> "Settings › Playback › Dolby Vision says HDR10 picture"
        mode == DvMode.AUTO && caps.tvDolby == false -> "Android says the TV doesn’t show Dolby Vision"
        else -> "the Dolby Vision decoder didn’t start"
    }

    /** One line for the log on a Dolby Vision video's way: what it is, what the TV and box say, and where it went. */
    fun logLine(codecs: String?, mode: DvMode, caps: BoxCaps, decoder: String, asDolby: Boolean, told: Int?): String {
        val tv = when (val h = caps.tvHdr) {
            null -> "doesn’t say"
            else -> if (h.isEmpty()) "no HDR" else BoxCaps.Hdr.entries.filter { it in h }.joinToString(", ") { it.title }
        }
        val box = if (caps.dvProfiles.isEmpty()) "none" else caps.dvProfiles.sorted().joinToString(", ")
        val way = if (asDolby) "as Dolby Vision" else "as the picture underneath, because " + whyHdr10(told, mode, caps)
        return "Dolby Vision ${codecs ?: "?"}: decoder $decoder, $way · TV (as Android says): $tv · " +
            "box's Dolby Vision profiles: $box · setting: ${mode.title}"
    }
}
