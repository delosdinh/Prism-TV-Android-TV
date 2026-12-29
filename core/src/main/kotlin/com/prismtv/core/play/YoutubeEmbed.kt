package com.prismtv.core.play

import com.prismtv.core.net.invoke
import com.prismtv.core.net.obj
import com.prismtv.core.net.objs
import com.prismtv.core.net.parseJson
import com.prismtv.core.net.str

/**
 * A YouTube trailer inside Prism TV, in YouTube's own player (the IFrame Player API in the box's WebView), the way
 * YouTube allows apps to show its videos. Trung, 10 Dec 2026: "Are we able to play trailers in the app from YouTube
 * source?". Prism TV's own player would need YouTube's internal stream links, which YouTube's terms forbid and which
 * break often, so YouTube's player it is; the box's YouTube app stays a choice (Trailers from › YouTube app).
 *
 * YouTube's rules for embedded players (Required Minimum Functionality, Dec 2026): the page names the app in its
 * Referer, an https address made of the app's id ([baseUrl], given to WebView's loadDataWithBaseURL, and the
 * widget_referrer parameter); nothing is drawn over the player; at least 200 x 200 px. YouTube picks the picture
 * quality itself (the API's quality calls do nothing since 2019). The privacy-enhanced host keeps the trailer out of
 * a YouTube history, as the add-on's incognito trailers.
 *
 * The page tells the app what happens through [BRIDGE] (a WebView JavaScript interface, every argument a string, as
 * Android matches its methods by name and count): ready(), state(n), error(n), time(seconds, length) once a second,
 * and tracks(json), the subtitles ([Captions]).
 */
object YoutubeEmbed {
    const val BRIDGE = "PrismYT"
    const val HOST = "https://www.youtube-nocookie.com"

    /** No answer from YouTube in this long (no network, the API's script blocked): said, and the page closes. */
    const val READY_TIMEOUT_MS = 20_000L

    /** The page's address: the app's id as an https address (YouTube's client identity for WebView apps). */
    fun baseUrl(appId: String): String = "https://${appId.lowercase()}/"

    /** The player's page for the video [key]; null when the key is not a YouTube id. */
    fun page(key: String, appId: String): String? {
        if (!Trailers.isYoutubeKey(key)) return null
        val origin = baseUrl(appId).trimEnd('/')
        return PAGE.replace("{KEY}", key).replace("{ORIGIN}", origin).replace("{HOST}", HOST).replace("{BRIDGE}", BRIDGE)
    }

    /** JavaScript for the page: play, pause, or move by [seconds] (never before the start). */
    const val PLAY = "player&&player.playVideo&&player.playVideo()"
    const val PAUSE = "player&&player.pauseVideo&&player.pauseVideo()"

    fun seekBy(seconds: Int): String =
        "player&&player.seekTo&&player.seekTo(Math.max(0,(player.getCurrentTime()||0)+($seconds)),true)"

    /**
     * Subtitles in YouTube's player, through its captions module (the player's own; its buttons can't be reached with a
     * remote, and nothing may be drawn over it): the page tells the tracks the video has and the one on show ("tracks",
     * [Captions.parse]) whenever the module loads or a track is chosen. YouTube's own options for the module are
     * fontSize and reload; the list and the track it reads and sets are the module's too (the API's getOption /
     * setOption), not in its reference.
     */
    data class Track(val code: String, val name: String, val auto: Boolean)

    data class Captions(val tracks: List<Track>, val on: String) {
        /** The words for the subtitles button: the track on show, or Off. */
        val words: String get() = tracks.firstOrNull { it.code == on }?.name?.ifEmpty { null } ?: if (on.isEmpty()) "Off" else on

        /** The next choice of the button: Off, then each track in turn, then Off again. */
        fun next(): String {
            if (tracks.isEmpty()) return ""
            val at = tracks.indexOfFirst { it.code == on }
            return if (at + 1 >= tracks.size) "" else tracks[at + 1].code
        }

        companion object {
            val NONE = Captions(emptyList(), "")

            /** What the page told: {"list":[{"code","name","kind"}],"now":"en"}; NONE for anything odd. */
            fun parse(text: String): Captions {
                val o = parseJson(text).obj ?: return NONE
                val tracks = o("list").objs.mapNotNull { t ->
                    val code = t("code").str
                    if (!LANGUAGE.matches(code)) null else Track(code, t("name").str.take(60), t("kind").str == "asr")
                }.distinctBy { it.code }
                return Captions(tracks, o("now").str.takeIf { LANGUAGE.matches(it) }.orEmpty())
            }
        }
    }

    /** A language code as YouTube writes them (en, en-GB, zh-Hans, pt-BR): nothing else goes into the page's script. */
    private val LANGUAGE = Regex("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8}){0,2}")

    /** Asks the page for the tracks (the module loaded first, so a video with subtitles off says its tracks too). */
    const val CAPTIONS_ASK = "captionsAsk()"

    /** Shows the track [code] ("" turns the subtitles off); null when the code is not a language code. */
    fun captions(code: String): String? = when {
        code.isEmpty() -> "captionsOff()"
        LANGUAGE.matches(code) -> "captionsOn('$code')"
        else -> null
    }

    /** The player's states, as the API numbers them. */
    enum class State(val code: Int) {
        UNSTARTED(-1), ENDED(0), PLAYING(1), PAUSED(2), BUFFERING(3), CUED(5);

        companion object {
            fun of(code: Int): State? = entries.firstOrNull { it.code == code }
        }
    }

    /** What an API error means for the person, and whether the YouTube app may still play it. */
    data class Failure(val words: String, val tryApp: Boolean)

    fun failure(code: Int): Failure = when (code) {
        2 -> Failure("This trailer’s YouTube link isn’t right.", false)
        5 -> Failure("YouTube’s player couldn’t play this trailer on this box.", true)
        100 -> Failure("This trailer is no longer on YouTube.", false)
        101, 150 -> Failure("Its owner lets it play only on YouTube itself.", true)
        152, 153 -> Failure("YouTube didn’t let its player start here.", true)
        else -> Failure("YouTube’s player stopped (error $code).", true)
    }

    private val PAGE = """
<!DOCTYPE html>
<html><head>
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>
html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
#p{position:absolute;left:0;top:0;width:100%;height:100%;border:0}
</style>
</head><body>
<div id="p"></div>
<script>
var player=null;
function tell(f,a,b){try{var o=window.{BRIDGE};if(!o)return;if(f==='ready')o.ready();else if(f==='time')o.time(String(a),String(b));else o[f](String(a));}catch(e){}}
function onYouTubeIframeAPIReady(){
  player=new YT.Player('p',{
    width:'100%',height:'100%',videoId:'{KEY}',host:'{HOST}',
    playerVars:{autoplay:1,controls:1,rel:0,playsinline:1,iv_load_policy:3,fs:0,disablekb:1,
      origin:'{ORIGIN}',widget_referrer:'{ORIGIN}'},
    events:{
      onReady:function(e){tell('ready');e.target.playVideo();},
      onStateChange:function(e){tell('state',e.data);},
      onError:function(e){tell('error',e.data);},
      onApiChange:function(){captionsSay();setTimeout(captionsSay,1500);}
    }
  });
}
function captionsSay(){
  var l=[],now='';
  try{l=player.getOption('captions','tracklist')||[];var t=player.getOption('captions','track')||{};now=t.languageCode||'';}catch(e){}
  var out=[];for(var i=0;i<l.length;i++){var x=l[i]||{};out.push({code:x.languageCode||'',name:x.displayName||x.languageName||'',kind:x.kind||''});}
  tell('tracks',JSON.stringify({list:out,now:now}));
}
function captionsAsk(){try{player.loadModule('captions');}catch(e){}setTimeout(captionsSay,1200);}
function captionsOn(c){try{player.loadModule('captions');player.setOption('captions','track',{languageCode:c});}catch(e){}setTimeout(captionsSay,800);}
function captionsOff(){try{player.setOption('captions','track',{});}catch(e){}setTimeout(captionsSay,800);}
setInterval(function(){
  if(player&&player.getCurrentTime){tell('time',player.getCurrentTime()||0,player.getDuration()||0);}
},1000);
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()
}
