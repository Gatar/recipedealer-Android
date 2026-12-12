package com.gatar.recipedealer.web

import com.gatar.recipedealer.model.CaptureJson
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Reads what a loaded social video page offers ([SocialMedia]): the platform's own caption, ready-made subtitles
 * (TikTok ASR, YouTube auto-captions) or the address of the audio / video for speech-to-text. Runs in the page
 * (subtitles are fetched with the page's cookies and tokens); the result is polled, as evaluateJavascript cannot
 * wait for a promise.
 */
class SocialPage(private val page: PageController) {
    data class Media(
        val caption: String? = null,
        /** The video's own title (YouTube); captions there often start with a link. */
        val title: String? = null,
        /** What is said in the video, from the platform's subtitles. */
        val transcript: String? = null,
        val audioUrl: String? = null,
        val videoUrl: String? = null,
        val note: String? = null,
    )

    /** [withMedia] false (server switch): only caption and title from the page data, no subtitles, audio or video. */
    suspend fun media(platform: SocialMedia.Platform, withMedia: Boolean = true, timeoutMs: Long = 15_000): Media? {
        page.eval("$SCRIPT('${platform.name}', $withMedia); true")
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            val raw = page.eval("window.__rdSocial || ''")
            val inner = raw?.let { runCatching { CaptureJson.parseToJsonElement(it).jsonPrimitive.contentOrNull }.getOrNull() }
            if (!inner.isNullOrEmpty()) return parse(inner)
            delay(300)
        }
        return null
    }

    private fun parse(json: String): Media? {
        val o = runCatching { CaptureJson.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        fun str(key: String) = (o[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val transcript = str("vtt")?.let(SocialMedia::vttToText) ?: str("json3")?.let(SocialMedia::json3ToText)
        return Media(str("caption"), str("title"), transcript?.takeIf { it.isNotBlank() }, str("audioUrl"), str("videoUrl"), str("note"))
    }

    private companion object {
        /**
         * One function taking the platform name and whether media may be read; stores its JSON result in
         * `window.__rdSocial`.
         */
        val SCRIPT = """
(function (platform, withMedia) {
  window.__rdSocial = null;
  var o = {};
  function done() { window.__rdSocial = JSON.stringify(o); }
  function html() { return document.documentElement.innerHTML; }
  function jsonString(h, at) {
    var s = h.indexOf(':"', at) + 1, j = s + 1;
    while (j < h.length && !(h[j] === '"' && h[j - 1] !== '\\')) j++;
    return JSON.parse(h.slice(s, j + 1));
  }
  function videoSrc() {
    return [].slice.call(document.querySelectorAll('video')).map(function (v) { return v.currentSrc || v.src; })
      .filter(function (u) { return /^https:/.test(u || ''); })[0];
  }
  try {
    if (!withMedia && (platform === 'INSTAGRAM' || platform === 'FACEBOOK')) { o.note = 'media off'; return done(); }
    if (platform === 'INSTAGRAM') {
      var h = html(), i = h.indexOf('video_dash_manifest');
      if (i > 0) {
        var doc = new DOMParser().parseFromString(jsonString(h, i), 'text/xml');
        var reps = [].slice.call(doc.getElementsByTagName('Representation'));
        var a = reps.filter(function (r) {
          return (r.getAttribute('mimeType') || r.parentNode.getAttribute('mimeType') || '').indexOf('audio') === 0;
        })[0];
        var b = a && a.getElementsByTagName('BaseURL')[0];
        if (b) o.audioUrl = b.textContent;
      }
      if (!o.audioUrl) {
        var v = h.indexOf('video_versions');
        var m = v > 0 && h.slice(v, v + 4000).match(/"url":"(https:[^"]+)"/);
        if (m) o.videoUrl = JSON.parse('"' + m[1] + '"');
      }
      if (!o.audioUrl && !o.videoUrl) o.note = 'no player data';
      return done();
    }
    if (platform === 'FACEBOOK') {
      o.videoUrl = videoSrc();
      if (!o.videoUrl) {
        var f = html().match(/"(?:browser_native_sd_url|playable_url)":"(https:[^"]+)"/);
        if (f) o.videoUrl = JSON.parse('"' + f[1] + '"');
      }
      if (!o.videoUrl) o.note = 'no video url';
      return done();
    }
    if (platform === 'TIKTOK') {
      var it = null;
      var e = document.getElementById('__UNIVERSAL_DATA_FOR_REHYDRATION__');
      if (e) {
        var d = JSON.parse(e.textContent).__DEFAULT_SCOPE__ || {};
        var det = d['webapp.reflow.video.detail'] || d['webapp.video-detail'];
        it = det && det.itemInfo && det.itemInfo.itemStruct;
      }
      if (withMedia) o.videoUrl = videoSrc();
      if (!it) { o.note = 'no item data'; return done(); }
      o.caption = it.desc;
      if (!withMedia) { o.note = 'media off'; return done(); }
      var subs = (it.video && it.video.subtitleInfos) || [];
      var sub = subs.filter(function (s) { return s.Source === 'ASR' && s.Url; })[0] || subs.filter(function (s) { return s.Url; })[0];
      if (!sub) { o.note = 'no subtitles'; return done(); }
      fetch(sub.Url).then(function (r) { return r.text(); })
        .then(function (t) { o.vtt = t; done(); }, function (x) { o.note = 'subtitles: ' + x; done(); });
      return;
    }
    if (platform === 'YOUTUBE') {
      var r = window.ytInitialPlayerResponse || {};
      o.caption = r.videoDetails && r.videoDetails.shortDescription;
      o.title = r.videoDetails && r.videoDetails.title;
      if (!withMedia) { o.note = 'media off'; return done(); }
      var tracks = ((r.captions || {}).playerCaptionsTracklistRenderer || {}).captionTracks || [];
      var track = tracks.filter(function (t) { return t.kind === 'asr'; })[0] || tracks[0];
      if (!track) { o.note = 'no captions'; return done(); }
      var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
      var video = document.querySelector('video');
      if (video) { video.muted = true; var pl = video.play(); if (pl && pl.catch) pl.catch(function () {}); }
      // the captions request needs the player's token: switch captions on and take the URL the player used
      try { p.loadModule('captions'); } catch (x) {}
      try { p.setOption('captions', 'track', { languageCode: track.languageCode, kind: track.kind }); } catch (x) {}
      try { if (p.toggleSubtitlesOn) p.toggleSubtitlesOn(); } catch (x) {}
      var started = Date.now();
      (function wait() {
        var url = performance.getEntriesByType('resource').map(function (x) { return x.name; })
          .filter(function (n) { return n.indexOf('/api/timedtext') >= 0; })[0];
        if (!url && Date.now() - started < 10000) return setTimeout(wait, 300);
        if (video) video.pause();
        if (!url) { o.note = 'captions not loaded'; return done(); }
        url = /[?&]fmt=/.test(url) ? url.replace(/([?&])fmt=[^&]*/, '${'$'}1fmt=json3') : url + '&fmt=json3';
        fetch(url).then(function (x) { return x.text(); })
          .then(function (t) { o.json3 = t; done(); }, function (x) { o.note = 'captions: ' + x; done(); });
      })();
      return;
    }
    done();
  } catch (err) {
    o.note = 'error: ' + err;
    done();
  }
})"""
    }
}
