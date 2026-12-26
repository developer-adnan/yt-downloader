package app.ytdownloader

/** A link to one video. [youtubeId] is set for YouTube only. */
data class Link(val url: String, val youtubeId: String? = null) {
    val site get() = listOf("instagram", "tiktok", "facebook", "fb.watch").find { it in url.substringAfter("//").substringBefore('/') }
        ?.replace("fb.watch", "facebook") ?: "youtube"

    /** Cover pictures, best first. Other sites tell us theirs only after a lookup. */
    fun covers(info: VideoInfo?): List<String> =
        if (youtubeId != null) listOf(YouTube.art(youtubeId, "maxresdefault"), YouTube.art(youtubeId, "hqdefault")) else listOfNotNull(info?.thumb)
    fun thumb(info: VideoInfo?): String? = if (youtubeId != null) YouTube.art(youtubeId, "mqdefault") else info?.thumb
    fun frames(info: VideoInfo?): List<String?> =
        if (youtubeId != null) (1..3).map { YouTube.art(youtubeId, "mq$it") } else List(3) { info?.thumb }
}

data class VideoInfo(val title: String?, val seconds: Int, val thumb: String? = null, val error: String? = null)

object Links {
    private val YOUTUBE = Regex("""(?:youtu\.be/|youtube\.com/(?:watch\?(?:\S*?&)?v=|shorts/|live/|embed/))([\w-]{11})(?![\w-])""")
    private val URL = Regex("""https?://\S+""")
    // Pages that hold one video; feeds and profiles do not match. Same rules as the browser extension.
    private val OTHER = listOf(
        """https://(?:[\w-]+\.)?instagram\.com/(?:[\w.]+/)?(?:reels?|p|tv|share)/[\w-]+.*""",
        """https://(?:[\w-]+\.)?tiktok\.com/(?:@[^/]+/video/\d+|t/\w+).*""",
        """https://v[mt]\.tiktok\.com/\w+.*""",
        """https://fb\.watch/[\w-]+.*""",
        """https://(?:[\w-]+\.)?facebook\.com/(?:reel/\d+|share/(?:[vrp]/)?\w+|watch/?\?(?:\S*&)?v=\d+|video\.php\?|[^/]+/(?:videos|posts)/|groups/[^/]+/(?:posts|permalink)/|story\.php\?|permalink\.php\?).*""",
    ).map(::Regex)

    /** Finds the video in shared text, which may contain more than just the link. */
    fun find(text: String?): Link? {
        if (text == null) return null
        YOUTUBE.find(text)?.let { return Link(YouTube.watchUrl(it.groupValues[1]), it.groupValues[1]) }
        val url = URL.find(text)?.value?.replaceFirst("http://", "https://") ?: return null
        return if (OTHER.any { it.matches(url) }) Link(url) else null
    }
}
