package com.prismtv.core.play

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
 * Android matches its methods by name and count): ready(), state(n), error(n) and time(seconds, length) once a second.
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
      onError:function(e){tell('error',e.data);}
    }
  });
}
setInterval(function(){
  if(player&&player.getCurrentTime){tell('time',player.getCurrentTime()||0,player.getDuration()||0);}
},1000);
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()
}
