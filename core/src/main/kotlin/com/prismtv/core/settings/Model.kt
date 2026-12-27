package com.prismtv.core.settings

/**
 * The shape of Settings, as the Kodi add-on has it (tools/gen_settings.py): seven tabs, groups of rows, and rows
 * that are switches, lists of choices, numbers, text, buttons, or menus. Ids and stored values are the add-on's, so a
 * backup can be read on either side. Every value is stored as text, as Kodi stores an add-on's settings.
 */
data class Tab(val name: String, val groups: List<Group>)

data class Group(val label: String, val rows: List<Row>)

data class Choice(val value: String, val name: String)

/** One condition of a row's "shown only when": [id] is [value] (or is not, with [negate]). */
data class Cond(val id: String, val value: String, val negate: Boolean = false) {
    fun holds(values: (String) -> String): Boolean = (values(id) == value) != negate
}

/** When a row shows: all of its conditions hold, or any one of them. A child row hides while its parent is off. */
sealed interface Visible {
    fun holds(values: (String) -> String): Boolean

    data class All(val conds: List<Cond>) : Visible {
        override fun holds(values: (String) -> String) = conds.all { it.holds(values) }
    }

    data class Any(val conds: List<Cond>) : Visible {
        override fun holds(values: (String) -> String) = conds.any { it.holds(values) }
    }
}

sealed interface Row {
    val label: String
    val help: String
    val visible: Visible?

    /** A row stored as a setting. [listed] = false: stored, never a row of its own (a menu or a page holds it). */
    sealed interface Stored : Row {
        val id: String
        val listed: Boolean
        val defaultText: String
    }

    data class Toggle(
        override val id: String, override val label: String, override val help: String,
        val default: Boolean, override val visible: Visible?, override val listed: Boolean,
    ) : Stored {
        override val defaultText: String get() = default.toString()
    }

    data class Pick(
        override val id: String, override val label: String, override val help: String,
        val default: String, val choices: List<Choice>, override val visible: Visible?, override val listed: Boolean,
    ) : Stored {
        override val defaultText: String get() = default
        fun nameOf(value: String): String = choices.firstOrNull { it.value == value }?.name ?: value
    }

    data class Number(
        override val id: String, override val label: String, override val help: String,
        val default: Int, val min: Int, val step: Int, val max: Int,
        override val visible: Visible?, override val listed: Boolean,
    ) : Stored {
        override val defaultText: String get() = default.toString()
    }

    data class Text(
        override val id: String, override val label: String, override val help: String,
        val default: String, val secret: Boolean, override val visible: Visible?, override val listed: Boolean,
    ) : Stored {
        override val defaultText: String get() = default
    }

    /** A button. [action] is the Kodi add-on's action name; "kodi:..." is one of Kodi's own pages. */
    data class Action(
        val action: String, override val label: String, override val help: String, override val visible: Visible?,
    ) : Row

    /** A row that opens a menu of real switches ([Catalogue.switchMenus]). */
    data class SwitchMenu(
        val menu: String, override val label: String, override val help: String, override val visible: Visible?,
    ) : Row

    /** A row that opens a menu of rows ([Catalogue.subMenus]). */
    data class SubMenu(
        val menu: String, override val label: String, override val help: String, override val visible: Visible?,
    ) : Row

    /** A connection's status, written by the Accounts page; never a row. */
    data class Status(val id: String, override val label: String) : Row {
        override val help: String get() = ""
        override val visible: Visible? get() = null
    }
}

data class MenuSwitch(val id: String, val label: String, val default: Boolean, val parent: String?)

data class SwitchMenu(val heading: String, val switches: List<MenuSwitch>)

sealed interface SubMenuItem {
    data class Pick(val id: String, val label: String, val default: String, val choices: List<Choice>) : SubMenuItem
    data class Switch(val id: String, val label: String, val default: Boolean) : SubMenuItem
    /** [visible]: shown only while it holds (the Sources menu's rows, each while its page is on); null always. */
    data class Action(val action: String, val label: String, val closesSettings: Boolean, val visible: Visible? = null) : SubMenuItem
}

data class SubMenu(val heading: String, val items: List<SubMenuItem>)

/** A row's small tile: a Material Icons Round symbol on a vertical gradient from [top] to [bottom] (0xRRGGBB). */
data class Glyph(val icon: String, val top: Int, val bottom: Int)

/** The key a row's tile is kept under in [Catalogue.glyphs]. */
val Row.key: String?
    get() = when (this) {
        is Row.Action -> "action:$action"
        is Row.SwitchMenu -> "menu:$menu"
        is Row.SubMenu -> "menu:$menu"
        is Row.Status -> null
        is Row.Stored -> id
    }
