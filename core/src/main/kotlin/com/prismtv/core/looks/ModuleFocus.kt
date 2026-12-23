package com.prismtv.core.looks

/**
 * The glass plate a focused "module" lies on: the title page's Information row in the skin (prismtv-title.xml,
 * button 600 in group 601, texture module_1760x210, glassify's 'module' = radius 30 px, the 'float' fill). In Light it
 * is the look's own smoky plate, never the pale one (glassify leaves module's focus out of PALE), so white words read.
 *
 * Colours measured at the middle of the skin's pictures (skin.prismtv/media/prismtv/dx/<look>/module_1760x210.png).
 */
object ModuleFocus {
    /** The plate's fill: colour at the middle, alpha 0..1. */
    fun fill(look: GlassLook, step: MaterialDesign): Tint = when (look) {
        GlassLook.BALANCED -> when (step) {
            MaterialDesign.FROSTED -> Tint(0x666E94, 204 / 255f)
            MaterialDesign.CLEAR_FROSTED -> Tint(0x686E95, 154 / 255f)
            MaterialDesign.LIQUID -> Tint(0x494973, 124 / 255f)
            MaterialDesign.CLEAR_LIQUID -> Tint(0x56567C, 89 / 255f)
            MaterialDesign.OPAQUE -> Tint(0x666C94, 239 / 255f)
        }
        GlassLook.DARK -> when (step) {
            MaterialDesign.FROSTED -> Tint(0x32353E, 204 / 255f)
            MaterialDesign.CLEAR_FROSTED -> Tint(0x333640, 159 / 255f)
            MaterialDesign.LIQUID -> Tint(0x262629, 163 / 255f)
            MaterialDesign.CLEAR_LIQUID -> Tint(0x323234, 115 / 255f)
            MaterialDesign.OPAQUE -> Tint(0x30343C, 239 / 255f)
        }
        GlassLook.LIGHT -> when (step) {
            MaterialDesign.FROSTED -> Tint(0x6F7588, 209 / 255f)
            MaterialDesign.CLEAR_FROSTED -> Tint(0x707688, 159 / 255f)
            MaterialDesign.LIQUID -> Tint(0x6C6F82, 139 / 255f)
            MaterialDesign.CLEAR_LIQUID -> Tint(0x777B8E, 101 / 255f)
            MaterialDesign.OPAQUE -> Tint(0x6E7488, 242 / 255f)
        }
        GlassLook.CLEAR -> when (step) {
            MaterialDesign.FROSTED -> Tint(0x333840, 103 / 255f)
            MaterialDesign.CLEAR_FROSTED -> Tint(0xFFFFFF, 41 / 255f)
            MaterialDesign.LIQUID -> Tint(0xFFFFFF, 26 / 255f)
            MaterialDesign.CLEAR_LIQUID -> Tint(0xFFFFFF, 26 / 255f)
            MaterialDesign.OPAQUE -> Tint(0x31343D, 140 / 255f)
        }
    }

    /** The lighter top (the 'float' sheen): white at this alpha at the top edge, gone by 55 % down. */
    fun sheen(look: GlassLook): Float = if (look == GlassLook.LIGHT) 0.14f else 0.12f

    /** The rim: white, alpha at the top and at the bottom, 1 dp. */
    const val RIM_TOP = 0.22f
    const val RIM_BOTTOM = 0.06f

    /** The skin's corner: 30 px. */
    const val CORNER_DP = 15f
}
