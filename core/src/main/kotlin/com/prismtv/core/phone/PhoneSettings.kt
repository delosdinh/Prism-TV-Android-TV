package com.prismtv.core.phone

import com.prismtv.core.net.bool
import com.prismtv.core.net.double
import com.prismtv.core.net.str
import com.prismtv.core.settings.AndroidCatalogue
import com.prismtv.core.settings.Cond
import com.prismtv.core.settings.Row
import com.prismtv.core.settings.SubMenuItem
import com.prismtv.core.settings.Visible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Prism TV's Settings on the phone (the add-on's phone_settings.py): the TV's tabs, groups and rows in the TV's order,
 * with the same "shown only while…" rules. The phone changes switches, lists of choices, numbers and the menus of
 * switches; a row that opens a page or runs something on the TV is listed in its place as kind "tv" (the phone opens
 * its own page for Accounts, Edit Home and Viewing stats, and names the others as ones to open on the TV). Not on the
 * phone: text and keys (the Accounts cards have those) and the phone app's own switch.
 */
object PhoneSettings {
    private val NOT_ON_PHONE = setOf("phone_app", "phone_behind")

    /** Rows that open something the phone app cannot: left out rather than listed as "On the TV". */
    private val LEFT_OUT_ACTIONS = setOf("phone")
    private val LEFT_OUT_MENUS = emptySet<String>()

    /** Sub-menus the page draws itself (backups are saved to and chosen on the phone). */
    private val PHONE_MENUS = setOf("backup")

    data class Spec(val tabs: List<JsonObject>, val changeable: Map<String, JsonObject>)

    private fun deps(v: Visible?): Pair<List<List<String>>, List<List<String>>> {
        fun c(x: Cond) = listOf(x.id, if (x.negate) "!is" else "is", x.value)
        return when (v) {
            null -> emptyList<List<String>>() to emptyList()
            is Visible.All -> v.conds.map(::c) to emptyList()
            is Visible.Any -> emptyList<List<String>>() to v.conds.map(::c)
        }
    }

    private fun base(id: String, label: String, help: String, v: Visible?): MutableMap<String, Any?> {
        val (all, any) = deps(v)
        return mutableMapOf("id" to id, "label" to label, "help" to help, "deps" to all, "any" to any.ifEmpty { null })
    }

    private fun row(r: Row, all: Boolean): Map<String, Any?>? = when (r) {
        is Row.Toggle -> if (!all && (!r.listed || r.id in NOT_ON_PHONE)) null else base(r.id, r.label, r.help, r.visible) + mapOf("kind" to "bool", "default" to r.default)
        is Row.Pick -> if (!all && !r.listed) null else base(r.id, r.label, r.help, r.visible) + mapOf(
            "kind" to "pick", "default" to r.default, "options" to r.choices.map { mapOf("value" to it.value, "label" to it.name) },
        )
        is Row.Number -> if (!all && !r.listed) null else base(r.id, r.label, r.help, r.visible) + mapOf(
            "kind" to "int", "min" to r.min, "step" to r.step, "max" to r.max, "default" to r.default,
        )
        is Row.Action -> if (r.action in LEFT_OUT_ACTIONS || r.action.startsWith("kodi:")) null
        else base("", r.label, r.help, r.visible) + mapOf("kind" to "tv", "act" to r.action, "menu" to "")
        is Row.SwitchMenu -> AndroidCatalogue.switchMenus[r.menu]?.takeIf { it.switches.isNotEmpty() }?.let { m ->
            base("", r.label.removeSuffix("…"), r.help, r.visible) + mapOf(
                "kind" to "menu",
                "switches" to m.switches.map { s ->
                    mapOf("id" to s.id, "label" to s.label, "kind" to "bool", "default" to s.default, "deps" to listOfNotNull(s.parent?.let { listOf(it, "is", "true") }))
                },
            )
        }
        is Row.SubMenu -> if (r.menu in LEFT_OUT_MENUS) null else {
            val inner = AndroidCatalogue.subMenus[r.menu]?.items.orEmpty().mapNotNull { item ->
                when (item) {
                    is SubMenuItem.Switch -> mapOf("id" to item.id, "label" to item.label, "kind" to "bool", "default" to item.default, "deps" to emptyList<Any>())
                    is SubMenuItem.Pick -> mapOf(
                        "id" to item.id, "label" to item.label, "kind" to "pick", "default" to item.default, "deps" to emptyList<Any>(),
                        "options" to item.choices.map { mapOf("value" to it.value, "label" to it.name) },
                    )
                    // the Sources menu (27 Dec 2026): its rows open the phone's lists of links, or a menu of switches
                    is SubMenuItem.Action -> if (r.menu != AndroidCatalogue.SOURCES_MENU_ID) null else sourcesRow(item)
                }
            }
            if (inner.isNotEmpty()) base("", r.label.removeSuffix("…"), r.help, r.visible) + mapOf("kind" to "menu", "switches" to inner)
            // the add-on's page also draws Help and diagnostics from its connection checks, which the TV's Accounts
            // page shows here: on the phone that one is a row that says it is on the TV
            else base("", r.label, r.help, r.visible) + mapOf("kind" to "tv", "act" to "settings_menu", "menu" to if (r.menu in PHONE_MENUS) r.menu else "")
        }
        is Row.Text, is Row.Status -> null
    }

    /** A row of the Sources menu: Music sources and Photo sources as their switches, the others as the TV's rows. */
    private fun sourcesRow(item: SubMenuItem.Action): Map<String, Any?>? {
        if (item.action.startsWith(AndroidCatalogue.OPEN_SWITCHES)) {
            val m = AndroidCatalogue.switchMenus[item.action.removePrefix(AndroidCatalogue.OPEN_SWITCHES)]?.takeIf { it.switches.isNotEmpty() } ?: return null
            return base("", item.label.removeSuffix("…"), "", item.visible) + mapOf(
                "kind" to "menu",
                "switches" to m.switches.map { sw ->
                    mapOf("id" to sw.id, "label" to sw.label, "kind" to "bool", "default" to sw.default, "deps" to listOfNotNull(sw.parent?.let { listOf(it, "is", "true") }))
                },
            )
        }
        return base("", item.label, "", item.visible) + mapOf("kind" to "tv", "act" to item.action, "menu" to "")
    }

    /** The phone's Settings as rows; [all]: also the rows the TV keeps off its lists (a backup's values are checked against those too). */
    fun spec(all: Boolean = false): Spec {
        val changeable = LinkedHashMap<String, JsonObject>()
        val tabs = AndroidCatalogue.tabs.mapNotNull { tab ->
            val groups = tab.groups.mapNotNull { g ->
                val rows = g.rows.mapNotNull { row(it, all) }
                if (rows.isEmpty()) null else obj("name" to g.label, "rows" to rows)
            }
            if (groups.isEmpty()) null else obj("id" to tab.name.lowercase(), "name" to tab.name, "groups" to groups)
        }
        // a menu's rows, and a menu's menu's (the Sources menu's Music sources and Photo sources)
        fun take(r: JsonObject) {
            if (r["kind"].str in CHANGEABLE) changeable[r["id"].str] = r
            (r["switches"] as? JsonArray)?.forEach { take(it as JsonObject) }
        }
        rows(tabs).forEach(::take)
        return Spec(tabs, changeable)
    }

    private val CHANGEABLE = setOf("bool", "pick", "int")

    private fun rows(tabs: List<JsonObject>): List<JsonObject> =
        tabs.flatMap { t -> (t["groups"] as JsonArray).flatMap { g -> ((g as JsonObject)["rows"] as JsonArray).map { it as JsonObject } } }

    private fun value(row: JsonObject, stored: String): JsonElement = when (row["kind"].str) {
        "bool" -> JsonPrimitive(stored == "true")
        "int" -> JsonPrimitive(stored.toIntOrNull() ?: row["default"].str.toIntOrNull() ?: 0)
        else -> JsonPrimitive(stored)
    }

    /** What the phone's Settings show: every tab with its rows, and the values now ([read] gives a setting with its default). */
    fun page(read: (String) -> String): JsonObject {
        val s = spec()
        val values = LinkedHashMap<String, JsonElement>()
        for ((id, row) in s.changeable) values[id] = value(row, read(id))
        // a row shown only while an unseen setting has a value: that value too, so the phone shows it when the TV does
        fun need(list: JsonElement?) = (list as? JsonArray)?.forEach { d ->
            val id = (d as? JsonArray)?.getOrNull(0).str
            if (id.isNotEmpty() && id !in values) values[id] = JsonPrimitive(read(id))
        }
        fun needs(o: JsonObject) {
            need(o["deps"])
            need(o["any"])
            (o["switches"] as? JsonArray)?.forEach { needs(it as JsonObject) }
        }
        rows(s.tabs).forEach(::needs)
        return obj("tabs" to s.tabs, "values" to JsonObject(values))
    }

    /**
     * A setting's stored text checked against its row (its kind, its choices, its range): the text to keep, or null
     * when the row isn't one of these or the value isn't one it can hold (a backup made by the Kodi add-on).
     */
    fun accept(id: String, text: String, s: Spec = spec()): String? {
        val row = s.changeable[id] ?: return null
        return when (row["kind"].str) {
            "bool" -> text.takeIf { it == "true" || it == "false" }
            "int" -> text.toDoubleOrNull()?.toInt()?.let { n ->
                n.coerceIn(row["min"].str.toInt(), row["max"].str.toInt()).toString()
            }
            else -> text.takeIf { t -> (row["options"] as JsonArray).any { (it as JsonObject)["value"].str == t } }
        }
    }

    /**
     * A row changed on the phone: checked against the same description (its kind, its choices, its range), then
     * stored with [write]. The answer: {ok, value} or {ok: false, error}.
     */
    fun change(body: JsonObject, write: (String, String) -> Unit): JsonObject {
        val id = body["id"].str
        val row = spec().changeable[id] ?: return obj("ok" to false, "error" to "That setting is not on the phone")
        val v = body["value"]
        val stored = when (row["kind"].str) {
            "bool" -> if (v.bool == true || v.str == "true" || v.str == "1") "true" else "false"
            "int" -> {
                val n = v.double?.toInt() ?: return obj("ok" to false, "error" to "Not a number")
                val min = row["min"].str.toInt()
                val max = row["max"].str.toInt()
                val step = row["step"].str.toInt().coerceAtLeast(1)
                (min + ((n.coerceIn(min, max) - min) / step) * step).toString()
            }
            else -> {
                val options = (row["options"] as JsonArray).map { (it as JsonObject)["value"].str }
                v.str.takeIf { it in options } ?: return obj("ok" to false, "error" to "Not one of its choices")
            }
        }
        write(id, stored)
        return obj("ok" to true, "value" to value(row, stored))
    }
}
