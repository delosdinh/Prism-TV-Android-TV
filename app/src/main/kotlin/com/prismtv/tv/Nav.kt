package com.prismtv.tv

/** The remote's keys as Prism TV's screens use them. */
enum class Nav { UP, DOWN, LEFT, RIGHT, OK, BACK, MENU, PLAY_PAUSE }

/**
 * The remote's media keys that are not for moving about: Fast-forward and Rewind (and Skip forward / back) skip, Stop
 * stops (AppGraph.onMediaKey). Kept out of [Nav], so the screens that don't play anything never see them.
 */
enum class MediaKey { FORWARD, REWIND, STOP }

/** Prism TV's screens. */
enum class Screen { HOME, SETTINGS, SAMPLES, CONTROL_CENTRE, ACCOUNTS, TITLE, SEARCH, FOLDER, SOURCES, PLAYER, PARTY, UPCOMING, EDIT_HOME, YOUTUBE, MUSIC, ALBUM, NOW_PLAYING, LIVE, PHOTOS, STATS, PHONE, SPORT, WEATHER }
