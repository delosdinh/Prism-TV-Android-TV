#!/usr/bin/env python3
"""Writes core/src/main/kotlin/com/prismtv/core/settings/Catalogue.kt from the Kodi add-on's own settings list.

The Kodi add-on keeps every setting, its choices, its default and its help line in one list (tools/gen_settings.py:
SPEC, LABEL_OVERRIDES, DESCRIPTIONS, NAMES, HIDDEN; prismtv/switch_menu.py and prismtv/settings_menu.py for the
menus). The Android app uses the same ids and the same stored values, so a backup can later be read on either side.

Run from this repository's root, with a checkout of the add-on's repository (branch claude/spec-and-core):

    python3 tools/gen_catalogue.py ../AppleTV-Claude

Nothing private is read: only the add-on's settings list. The output is committed.
"""
import importlib.util
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(HERE, 'core', 'src', 'main', 'kotlin', 'com', 'prismtv', 'core', 'settings', 'Catalogue.kt')


def load(addon_repo):
    sys.path.insert(0, os.path.join(addon_repo, 'tests', 'stubs'))     # Kodi stand-ins, so the modules import
    sys.path.insert(0, os.path.join(addon_repo, 'tools'))
    import gen_settings as G                                            # noqa: E402
    lib = os.path.join(addon_repo, 'plugin.video.prismtv', 'resources', 'lib', 'prismtv')

    def module(name):
        spec = importlib.util.spec_from_file_location('pt_' + name, os.path.join(lib, name + '.py'))
        mod = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(mod)
        return mod
    with open(os.path.join(addon_repo, 'plugin.video.prismtv', 'addon.xml'), encoding='utf-8') as fh:
        head = fh.read(4000)
    version = head.split('version="', 2)[2].split('"', 1)[0]
    import setting_icons as SI                                         # noqa: E402
    return G, module('switch_menu'), module('settings_menu'), version, SI


def kt(text):
    """A Kotlin string literal."""
    return json.dumps(text, ensure_ascii=False).replace('$', '\\$')


def visible(dep, G):
    if dep is None:
        return 'null'
    parts = G.conditions(dep)
    conds = ', '.join('Cond(%s, %s, %s)' % (kt(name), kt(value.lstrip('!')), 'true' if value.startswith('!') else 'false')
                      for name, value in parts)
    return '%s(listOf(%s))' % ('Visible.Any' if isinstance(dep, dict) else 'Visible.All', conds)


def action_key(data):
    prefix = 'RunPlugin(plugin://plugin.video.prismtv/?action='
    if data.startswith(prefix):
        return data[len(prefix):].rstrip(')').split('&')[0]
    return 'kodi:' + data           # ActivateWindow(...): one of Kodi's own pages


def row(r, G, hidden):
    kind = r[0]
    if kind == 'action':
        label, desc = G.split_label(r[1], r[1])
        dep = r[3] if len(r) > 3 else None
        return 'Row.Action(%s, %s, %s, %s)' % (kt(action_key(r[2])), kt(label), kt(desc), visible(dep, G))
    if kind in ('menu', 'smenu'):
        label, desc = G.split_label(r[2], r[1])
        dep = r[3] if len(r) > 3 else None
        cls = 'Row.SwitchMenu' if kind == 'menu' else 'Row.SubMenu'
        return '%s(%s, %s, %s, %s)' % (cls, kt(r[1]), kt(label), kt(desc), visible(dep, G))
    if kind == 'status':
        return 'Row.Status(%s, %s)' % (kt(r[1]), kt(r[2]))
    key = r[1]
    label, desc = G.split_label(r[2], key)
    shown = 'false' if key in hidden else 'true'
    if kind == 'bool':
        dep = r[4] if len(r) > 4 else None
        return 'Row.Toggle(%s, %s, %s, %s, %s, %s)' % (kt(key), kt(label), kt(desc), 'true' if r[3] else 'false',
                                                       visible(dep, G), shown)
    if kind == 'pick':
        dep = r[5] if len(r) > 5 else None
        choices = ', '.join('Choice(%s, %s)' % (kt(str(v)), kt(n)) for v, n in r[4])
        return 'Row.Pick(%s, %s, %s, %s, listOf(%s), %s, %s)' % (kt(key), kt(label), kt(desc), kt(str(r[3])), choices,
                                                                  visible(dep, G), shown)
    if kind == 'int':
        dep = r[7] if len(r) > 7 else None
        return 'Row.Number(%s, %s, %s, %d, %d, %d, %d, %s, %s)' % (kt(key), kt(label), kt(desc), r[3], r[4], r[5], r[6],
                                                                   visible(dep, G), shown)
    if kind == 'text':
        dep = r[5] if len(r) > 5 else None
        return 'Row.Text(%s, %s, %s, %s, %s, %s, %s)' % (kt(key), kt(label), kt(desc), kt(r[3]), 'true' if r[4] else 'false',
                                                         visible(dep, G), shown)
    raise ValueError('unknown row kind %r' % (r,))


def row_key(r):
    """The key a row's glyph is kept under: its setting id, or its action or menu."""
    if r[0] == 'action':
        return 'action:' + action_key(r[2])
    if r[0] in ('menu', 'smenu'):
        return 'menu:' + r[1]
    if r[0] == 'status':
        return None
    return r[1]


# Symbols of the rows that exist only on Android (core's AndroidCatalogue.ANDROID_GLYPHS)
ANDROID_ICONS = {'settings', 'badge', 'format_size', 'system_update', 'memory', 'surround_sound', 'settings_input_hdmi', 'speaker', 'save', 'lan', 'view_agenda', 'toc'}


def code_icons():
    """Every symbol the app's own Kotlin names (Glyph("x", ...) or glyphIcon("x")), so a regen never drops one."""
    found = set()
    for top in ('core', 'app'):
        for root, _dirs, files in os.walk(os.path.join(HERE, top, 'src', 'main')):
            for name in files:
                if name.endswith('.kt') and name != 'Catalogue.kt':
                    with open(os.path.join(root, name), encoding='utf-8') as fh:
                        found |= set(re.findall(r'(?:Glyph|glyphIcon)\("([a-z_]+)"', fh.read()))
    return found
ICONS_OUT = os.path.join(HERE, 'design', 'src', 'main', 'kotlin', 'com', 'prismtv', 'design', 'components', 'GlyphIcons.kt')


def camel(name):
    parts = name.split('_')
    out = ''.join(p[:1].upper() + p[1:] for p in parts)
    return ('_' + out) if out[:1].isdigit() else out


def write_icons(icons):
    lines = ['// Generated by tools/gen_catalogue.py: the Material Icons Round symbols the settings tiles use. Do not edit by hand.',
             'package com.prismtv.design.components', '',
             'import androidx.compose.material.icons.Icons',
             'import androidx.compose.material.icons.rounded.*',
             'import androidx.compose.ui.graphics.vector.ImageVector', '',
             '/** A Material icon by its name (Kodi: tools/setting_icons.py), Round style. */',
             'fun glyphIcon(name: String): ImageVector = when (name) {']
    for ic in icons:
        lines.append('    %s -> Icons.Rounded.%s' % (kt(ic), camel(ic)))
    lines.append('    else -> Icons.Rounded.Tune')
    lines.append('}')
    os.makedirs(os.path.dirname(ICONS_OUT), exist_ok=True)
    with open(ICONS_OUT, 'w', encoding='utf-8') as fh:
        fh.write('\n'.join(lines) + '\n')


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    G, SW, SM, version, SI = load(sys.argv[1])
    hidden = set(G.HIDDEN)
    out = ['// Generated by tools/gen_catalogue.py from the Kodi add-on %s (tools/gen_settings.py). Do not edit by hand:' % version,
           '// change the add-on\'s list, or AndroidCatalogue.kt for what differs on Android, and run the script again.',
           'package com.prismtv.core.settings', '',
           '@Suppress("LargeClass", "MaxLineLength")',
           'object Catalogue {',
           '    /** The Kodi add-on version this list was read from. */',
           '    const val FROM_ADDON = %s' % kt(version), '',
           '    /** Settings as the Kodi add-on shows them: its seven tabs, their groups and rows, in order. */',
           '    val tabs: List<Tab> = listOf(']
    for tab, groups in G.SPEC:
        out.append('        Tab(%s, listOf(' % kt(tab))
        for glabel, rows in groups:
            out.append('            Group(%s, listOf(' % kt(glabel))
            for r in rows:
                out.append('                %s,' % row(r, G, hidden))
            out.append('            )),')
        out.append('        )),')
    out.append('    )')
    out.append('')
    out.append('    /** Menus of real switches (Kodi: prismtv/switch_menu.py MENUS): menu -> heading and switches. */')
    out.append('    val switchMenus: Map<String, SwitchMenu> = mapOf(')
    for menu, (heading, rows) in SW.MENUS.items():
        items = ', '.join('MenuSwitch(%s, %s, %s, %s)' % (kt(k), kt(n), 'true' if d else 'false', kt(p) if p else 'null')
                          for k, n, d, p in rows)
        out.append('        %s to SwitchMenu(%s, listOf(%s)),' % (kt(menu), kt(heading), items))
    out.append('    )')
    out.append('')
    out.append('    /** Menus of rows (Kodi: prismtv/settings_menu.py MENUS): menu -> heading and rows. */')
    out.append('    val subMenus: Map<String, SubMenu> = mapOf(')
    for menu, (heading, rows) in SM.MENUS.items():
        items = []
        for r in rows:
            if r[0] == 'pick':
                choices = ', '.join('Choice(%s, %s)' % (kt(v), kt(n)) for v, n in r[4])
                items.append('SubMenuItem.Pick(%s, %s, %s, listOf(%s))' % (kt(r[1]), kt(r[2]), kt(r[3]), choices))
            elif r[0] == 'switch':
                items.append('SubMenuItem.Switch(%s, %s, %s)' % (kt(r[1]), kt(r[2]), 'true' if r[3] else 'false'))
            else:
                items.append('SubMenuItem.Action(%s, %s, %s)' % (kt(r[2]), kt(r[1]), 'true' if r[3] else 'false'))
        out.append('        %s to SubMenu(%s, listOf(%s)),' % (kt(menu), kt(heading), ', '.join(items)))
    out.append('    )')
    out.append('')
    out.append('    /**')
    out.append('     * Each row\'s small tile (Kodi: tools/setting_icons.py): a Material Icons Round symbol on a coloured pair, by')
    out.append('     * [Row.key]. Rows of a menu take theirs by setting id. The same in every look.')
    out.append('     */')
    out.append('    val glyphs: Map<String, Glyph> = mapOf(')
    seen = {}
    for tab, groups in G.SPEC:
        for glabel, rows in groups:
            for r in rows:
                key = row_key(r)
                if key is None:
                    continue
                written = r[1] if r[0] in ('action',) else (r[2] if r[0] in ('menu', 'smenu') else r[1])
                seen[key] = SI.icon_for(glabel, written)
    for menu, (heading, rows) in SW.MENUS.items():
        for k, _n, _d, _p in rows:
            seen.setdefault(k, SI.ROWS.get(k) or SI.DEFAULT)
    for menu, (heading, rows) in SM.MENUS.items():
        for r in rows:
            k = r[1] if r[0] in ('pick', 'switch') else 'action:' + r[2]
            seen.setdefault(k, SI.ROWS.get(r[1]) or SI.ROWS.get(r[2] if r[0] != 'action' else r[1]) or SI.icon_for(heading, r[1]))
    for key, (icon, pair) in sorted(seen.items()):
        top, bottom = SI.PAIRS[pair]
        out.append('        %s to Glyph(%s, 0x%s, 0x%s),' % (kt(key), kt(icon), top, bottom))
    out.append('    )')
    out.append('')
    out.append('    /** A group\'s tile, for a row with none of its own. */')
    out.append('    val groupGlyphs: Map<String, Glyph> = mapOf(')
    for g, (icon, pair) in sorted(SI.GROUPS.items()):
        top, bottom = SI.PAIRS[pair]
        out.append('        %s to Glyph(%s, 0x%s, 0x%s),' % (kt(g), kt(icon), top, bottom))
    out.append('    )')
    top, bottom = SI.PAIRS[SI.DEFAULT[1]]
    out.append('    val defaultGlyph = Glyph(%s, 0x%s, 0x%s)' % (kt(SI.DEFAULT[0]), top, bottom))
    out.append('}')
    icons = sorted({ic for ic, _p in seen.values()} | {ic for ic, _p in SI.GROUPS.values()} | {SI.DEFAULT[0]} | ANDROID_ICONS | code_icons())
    write_icons(icons)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, 'w', encoding='utf-8') as fh:
        fh.write('\n'.join(out) + '\n')
    print('wrote', os.path.relpath(OUT, HERE))


if __name__ == '__main__':
    main()
