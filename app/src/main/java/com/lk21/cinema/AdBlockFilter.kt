package com.lk21.cinema

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

object AdBlockFilter {
    private val BLOCKED_SUFFIXES = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "popads.net", "popcash.net", "propellerads.com", "propellerclick.com", "exoclick.com", "exosrv.com",
        "juicyads.com", "trafficjunky.net", "hilltopads.net", "clickadu.com", "clickadilla.com",
        "adsterra.com", "highperformanceformat.com", "profitablegate.com", "effectivegatecpm.com",
        "tsyndicate.com", "acscdn.com", "a-ads.com", "adnxs.com", "adsco.re", "adskeeper.co.uk",
        "mgid.com", "taboola.com", "outbrain.com", "revcontent.com", "histats.com",
        "mc.yandex.ru", "onclickalgo.com", "onclkds.com", "pushame.com", "pushwhy.com",
        "dolohen.com", "alwingulla.com", "inpagepush.com", "betteradsystem.com", "bidgear.com",
        "galaksion.com", "monetag.com", "richads.com", "trafficstars.com", "ero-advertising.com",
        "yellowishgather.com", "donasi.assetsy.de", "adcash.com", "bidvertiser.com", "undertone.com",
        "dtscout.com", "realsrv.com", "popunder.net", "admaven.com", "pubfuture.com", "yandex.ru",
        "decafeligiblyhad.com", "pixel.morphify.net", "googletagmanager.com", "google-analytics.com",
        "doubleverify.com", "scorecardresearch.com"
    )

    fun isBlockedAdHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val h = host.lowercase()
        for (suffix in BLOCKED_SUFFIXES) {
            if (h == suffix || h.endsWith(".$suffix")) return true
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    fun baseDomain(url: String?): String {
        val host = try { Uri.parse(url).host?.lowercase() } catch (_: Exception) { null } ?: return ""
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val tld2 = setOf("co", "com", "net", "org", "ac", "go", "my")
        return if (parts[parts.size - 2] in tld2 && parts.size >= 3) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    fun isSameSite(allowedBase: String, targetUrl: String?): Boolean {
        if (allowedBase.isBlank() || targetUrl.isNullOrBlank()) return true
        return baseDomain(targetUrl) == allowedBase
    }

    /**
     * Neutralizes target=_blank links, beforeunload traps, and invisible clickjacking ad overlays
     * without monkey-patching native globals (so players checking window.open.toString() keep working).
     */
    const val ANTI_POPUP_JS = """
        (function() {
          try {
            window.onbeforeunload = null;
            function scrub(root) {
              if (!root || !root.querySelectorAll) return;
              var hijack = root.getElementById ? root.getElementById('uyeouyeo') : null;
              if (hijack) hijack.remove();
              root.querySelectorAll('a[target="_blank"]').forEach(function(a) {
                a.removeAttribute('target');
              });
              root.querySelectorAll('a').forEach(function(a) {
                var st = window.getComputedStyle(a);
                if ((st.position === 'fixed' || st.position === 'absolute') &&
                    a.offsetWidth > window.innerWidth * 0.6 &&
                    a.offsetHeight > window.innerHeight * 0.6) {
                  a.remove();
                }
              });
            }
            scrub(document);
            if (!window.__lk21AntiPopup) {
              window.__lk21AntiPopup = true;
              document.addEventListener('click', function(e) {
                var a = e.target && e.target.closest ? e.target.closest('a') : null;
                if (a && a.getAttribute('target') === '_blank') {
                  a.removeAttribute('target');
                }
              }, true);
              new MutationObserver(function() { scrub(document); })
                .observe(document.documentElement || document, { childList: true, subtree: true });
            }
          } catch(e) {}
        })();
    """

    const val FORCE_FULLSCREEN_JS = """
        (function() {
          if (window.__mSend) { window.__mSend('forceFullscreen'); return true; }
          function tryFs(doc) {
            var vids = Array.from(doc.querySelectorAll('video'));
            vids.sort(function(a,b){ return (b.clientWidth*b.clientHeight) - (a.clientWidth*a.clientHeight); });
            if (vids.length) {
              var v = vids[0];
              if (v.requestFullscreen) { v.requestFullscreen(); return true; }
              if (v.webkitRequestFullscreen) { v.webkitRequestFullscreen(); return true; }
              if (v.webkitEnterFullscreen) { v.webkitEnterFullscreen(); return true; }
            }
            var frames = doc.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              try {
                if (frames[i].contentDocument && tryFs(frames[i].contentDocument)) return true;
              } catch(e) {}
            }
            if (frames.length) {
              var f = Array.from(frames).sort(function(a,b){ return (b.clientWidth*b.clientHeight) - (a.clientWidth*a.clientHeight); })[0];
              if (f && f.requestFullscreen) { f.requestFullscreen(); return true; }
            }
            return false;
          }
          return tryFs(document);
        })();
    """

    private const val FIND_VIDEO_JS = """
        function pickVideo(doc) {
          if (!doc) return null;
          var vids = Array.from(doc.querySelectorAll('video'));
          if (vids.length) {
            vids.sort(function(a, b) {
              var aScore = (a.readyState > 0 ? 1e9 : 0) + (a.duration > 0 ? 1e8 : 0) + ((a.clientWidth || 0) * (a.clientHeight || 0));
              var bScore = (b.readyState > 0 ? 1e9 : 0) + (b.duration > 0 ? 1e8 : 0) + ((b.clientWidth || 0) * (b.clientHeight || 0));
              return bScore - aScore;
            });
            return vids[0];
          }
          var frames = doc.querySelectorAll('iframe');
          for (var i = 0; i < frames.length; i++) {
            try {
              var found = frames[i].contentDocument ? pickVideo(frames[i].contentDocument) : null;
              if (found) return found;
            } catch(e) {}
          }
          return null;
        }
    """

    const val POLL_PLAYER_STATE_JS = """
        (function() {
          try {
            if (window.__mState) return JSON.stringify(window.__mState);
            $FIND_VIDEO_JS
            var v = pickVideo(document);
            if (!v) return JSON.stringify({ found: false });
            var cur = (v.currentTime && isFinite(v.currentTime)) ? Math.floor(v.currentTime * 1000) : 0;
            var dur = (v.duration && isFinite(v.duration)) ? Math.floor(v.duration * 1000) : 0;
            return JSON.stringify({
              found: true,
              playing: !v.paused && !v.ended,
              timeMs: cur,
              durMs: dur,
              rate: v.playbackRate || 1.0,
              ready: (v.readyState || 0) >= 1 || dur > 0 || cur > 0 || !v.paused
            });
          } catch(e) {
            return JSON.stringify({ found: false });
          }
        })();
    """

    const val HIDE_WEB_CONTROLS_JS = """
        (function() {
          if (window.__mSend) { window.__mSend('hideControls'); return; }
          var css = '.jw-controls,.jw-display,.jw-controlbar,.vjs-control-bar,.vjs-big-play-button,.plyr__controls,.plyr__control--overlaid{opacity:0!important;pointer-events:none!important;}video::-webkit-media-controls{display:none!important;}';
          function apply(doc) {
            if (!doc || !doc.head) return;
            if (!doc.getElementById('mirunema-hide-ctrl')) {
              var st = doc.createElement('style');
              st.id = 'mirunema-hide-ctrl';
              st.textContent = css;
              doc.head.appendChild(st);
            }
            var frames = doc.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              try { if (frames[i].contentDocument) apply(frames[i].contentDocument); } catch(e) {}
            }
          }
          apply(document);
        })();
    """

    const val SHOW_WEB_CONTROLS_JS = """
        (function() {
          if (window.__mSend) { window.__mSend('showControls'); return; }
          function clear(doc) {
            if (!doc) return;
            var el = doc.getElementById ? doc.getElementById('mirunema-hide-ctrl') : null;
            if (el) el.remove();
            var frames = doc.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              try { if (frames[i].contentDocument) clear(frames[i].contentDocument); } catch(e) {}
            }
          }
          clear(document);
        })();
    """

    const val AUTO_START_PLAY_JS = """
        (function() {
          try {
            if (window.__mSend) {
              if (window.__mState && window.__mState.playing && (window.__mState.timeMs || 0) > 0) return 'PLAYING';
              window.__mSend('autoStart');
              return 'TRIGGERED';
            }
            $FIND_VIDEO_JS
            var existing = pickVideo(document);
            if (existing && !existing.paused && !existing.ended && (existing.currentTime || 0) > 0) {
              return 'PLAYING';
            }
            function tryWindow(win) {
              if (!win) return false;
              try {
                if (win.jwplayer && typeof win.jwplayer === 'function') {
                  var p = win.jwplayer();
                  if (p && p.play) {
                    p.play(true);
                    return true;
                  }
                }
              } catch(e) {}
              try {
                var doc = win.document;
                if (doc) {
                  var sels = '.jw-display-icon-container, .jw-icon-display, .vjs-big-play-button, .plyr__control--overlaid, button[aria-label*="Play" i]';
                  var btns = doc.querySelectorAll(sels);
                  for (var i = 0; i < btns.length; i++) {
                    var el = btns[i];
                    if (el && !(el.closest && el.closest('a')) && (el.offsetWidth > 0 || el.offsetHeight > 0)) {
                      el.click();
                      return true;
                    }
                  }
                  var frames = doc.querySelectorAll('iframe');
                  for (var j = 0; j < frames.length; j++) {
                    try {
                      if (frames[j].contentWindow && tryWindow(frames[j].contentWindow)) return true;
                    } catch(e) {}
                  }
                }
              } catch(e) {}
              return false;
            }
            var triggered = tryWindow(window);
            var vid = pickVideo(document);
            if (vid && (vid.currentSrc || vid.src) && (vid.paused || vid.ended)) {
              try {
                var pr = vid.play();
                if (pr && pr.catch) pr.catch(function(){});
                triggered = true;
              } catch(e) {}
            }
            return triggered ? 'TRIGGERED' : 'NONE';
          } catch(e) { return 'NONE'; }
        })();
    """

    const val TOGGLE_PLAY_JS = """
        (function() {
          try {
            if (window.__mSend) {
              window.__mSend('togglePlay');
              return (window.__mState && window.__mState.playing) ? 'PAUSED' : 'PLAYING';
            }
            function toggleJw(win) {
              if (!win) return '';
              try {
                if (win.jwplayer && typeof win.jwplayer === 'function') {
                  var p = win.jwplayer();
                  if (p && p.getState) {
                    var st = String(p.getState() || '').toLowerCase();
                    if (st === 'playing' || st === 'buffering') {
                      if (p.pause) p.pause(true);
                      return 'PAUSED';
                    } else {
                      if (p.play) p.play(true);
                      return 'PLAYING';
                    }
                  }
                }
              } catch(e) {}
              var frames = win.document ? win.document.querySelectorAll('iframe') : [];
              for (var i = 0; i < frames.length; i++) {
                try {
                  if (frames[i].contentWindow) {
                    var r = toggleJw(frames[i].contentWindow);
                    if (r) return r;
                  }
                } catch(e) {}
              }
              return '';
            }
            var jwRes = toggleJw(window);
            if (jwRes) return jwRes;
            $FIND_VIDEO_JS
            var v = pickVideo(document);
            if (!v) return '';
            if (v.paused || v.ended) {
              var p = v.play();
              if (p && p.catch) p.catch(function(){});
              return 'PLAYING';
            } else {
              v.pause();
              return 'PAUSED';
            }
          } catch(e) { return ''; }
        })();
    """

    fun seekVideoJs(deltaSec: Int): String = """
        (function() {
          try {
            if (window.__mSend) { window.__mSend('seekDelta', $deltaSec); return '1'; }
            $FIND_VIDEO_JS
            var v = pickVideo(document);
            if (!v) return '';
            var wasPlaying = !v.paused && !v.ended;
            var cur = (v.currentTime && isFinite(v.currentTime)) ? v.currentTime : 0;
            var target = Math.max(0, cur + ($deltaSec));
            if (v.duration && isFinite(v.duration) && v.duration > 1) {
              target = Math.min(target, Math.max(0, v.duration - 1));
            }
            v.currentTime = target;
            if (wasPlaying) {
              var resume = function() {
                try {
                  var p = v.play();
                  if (p && p.catch) p.catch(function(){});
                } catch(e) {}
              };
              resume();
              v.addEventListener('seeked', resume, { once: true });
            }
            return Math.floor(target * 1000) + ':' + (wasPlaying ? '1' : '0');
          } catch(e) { return ''; }
        })();
    """

    fun seekToExactJs(sec: Double, preservePlay: Boolean = true): String = """
        (function() {
          try {
            if (window.__mSend) { window.__mSend('seekExact', $sec, $preservePlay); return true; }
            $FIND_VIDEO_JS
            var v = pickVideo(document);
            if (!v) return false;
            var wasPlaying = !v.paused && !v.ended;
            var target = Math.max(0, $sec);
            if (v.duration && isFinite(v.duration) && v.duration > 1) {
              target = Math.min(target, Math.max(0, v.duration - 1));
            }
            v.currentTime = target;
            if ($preservePlay && wasPlaying) {
              var resume = function() {
                try {
                  var p = v.play();
                  if (p && p.catch) p.catch(function(){});
                } catch(e) {}
              };
              resume();
              v.addEventListener('seeked', resume, { once: true });
            }
            return true;
          } catch(e) { return false; }
        })();
    """

    fun setPlaybackRateJs(rate: Float): String = """
        (function() {
          try {
            if (window.__mSend) { window.__mSend('setRate', $rate); return true; }
            $FIND_VIDEO_JS
            var v = pickVideo(document);
            if (!v) return false;
            v.playbackRate = $rate;
            return true;
          } catch(e) { return false; }
        })();
    """

    const val GET_VIDEO_TIME_JS = """
        (function() {
          function findTime(doc) {
            var v = doc.querySelector('video');
            if (v && (v.currentTime > 0 || v.duration > 0)) {
              return Math.floor((v.currentTime || 0) * 1000) + ':' + Math.floor((v.duration || 0) * 1000);
            }
            var frames = doc.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              try {
                if (frames[i].contentDocument) {
                  var r = findTime(frames[i].contentDocument);
                  if (r) return r;
                }
              } catch(e) {}
            }
            return '';
          }
          return findTime(document);
        })();
    """

    fun seekToExactJs(sec: Long): String = """
        (function() {
          function seekTo(doc) {
            var v = doc.querySelector('video');
            if (v) { v.currentTime = $sec; return true; }
            var frames = doc.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              try { if (frames[i].contentDocument && seekTo(frames[i].contentDocument)) return true; } catch(e) {}
            }
            return false;
          }
          seekTo(document);
        })();
    """

    const val JW_GET_QUALITIES_JS = """
        (function() {
          if (window.__mQualities) return window.__mQualities;
          function findLevels(win) {
            try {
              if (win.jwplayer && typeof win.jwplayer === 'function') {
                var p = win.jwplayer();
                if (p && p.getQualityLevels) {
                  var lvls = p.getQualityLevels() || [];
                  var cur = p.getCurrentQuality ? p.getCurrentQuality() : 0;
                  if (lvls.length) {
                    return JSON.stringify({
                      current: cur,
                      levels: lvls.map(function(l, i) { return { index: i, label: l.label || ('Level ' + i) }; })
                    });
                  }
                }
              }
            } catch(e) {}
            var frames = win.document ? win.document.querySelectorAll('iframe') : [];
            for (var i = 0; i < frames.length; i++) {
              try {
                if (frames[i].contentWindow) {
                  var res = findLevels(frames[i].contentWindow);
                  if (res) return res;
                }
              } catch(e) {}
            }
            return '';
          }
          return findLevels(window);
        })();
    """

    fun jwSetQualityJs(index: Int): String = """
        (function() {
          if (window.__mSend) { window.__mSend('setQuality', $index); return true; }
          function setLevel(win) {
            try {
              if (win.jwplayer && typeof win.jwplayer === 'function') {
                var p = win.jwplayer();
                if (p && p.setCurrentQuality) { p.setCurrentQuality($index); return true; }
              }
            } catch(e) {}
            var frames = win.document ? win.document.querySelectorAll('iframe') : [];
            for (var i = 0; i < frames.length; i++) {
              try {
                if (frames[i].contentWindow && setLevel(frames[i].contentWindow)) return true;
              } catch(e) {}
            }
            return false;
          }
          return setLevel(window);
        })();
    """

    /**
     * Injected into wrapped cross-origin embed iframes (CAST/P2P/HYDRAX) via shouldInterceptRequest
     * so Mirunema's OSD, auto-play, seek, speed, quality, and ad-scrubbing work inside the iframe.
     */
    const val IFRAME_BRIDGE_JS = """
        (function() {
          if (window.__mirunemaBridge) return;
          window.__mirunemaBridge = true;
          try {
            window.onbeforeunload = null;
            function scrub(root) {
              if (!root || !root.querySelectorAll) return;
              var hijack = root.getElementById ? root.getElementById('uyeouyeo') : null;
              if (hijack) hijack.remove();
              root.querySelectorAll('a[target="_blank"]').forEach(function(a) { a.removeAttribute('target'); });
              root.querySelectorAll('a').forEach(function(a) {
                var st = window.getComputedStyle(a);
                if ((st.position === 'fixed' || st.position === 'absolute') &&
                    a.offsetWidth > window.innerWidth * 0.6 &&
                    a.offsetHeight > window.innerHeight * 0.6) {
                  a.remove();
                }
              });
            }
            document.addEventListener('DOMContentLoaded', function() {
              scrub(document);
              try {
                new MutationObserver(function() { scrub(document); })
                  .observe(document.documentElement || document, { childList: true, subtree: true });
              } catch(e) {}
            });
          } catch(e) {}

          $FIND_VIDEO_JS

          function getJw() {
            try {
              if (window.jwplayer && typeof window.jwplayer === 'function') {
                var p = window.jwplayer();
                if (p && (p.play || p.getState)) return p;
              }
            } catch(e) {}
            return null;
          }

          var lastTimeMs = -1;
          var stallSince = 0;
          var stallNudgeLevel = 0;

          function readState() {
            var v = pickVideo(document);
            var jw = getJw();
            if (!v && !jw) return { __mirunema: 'state', found: false };
            var cur = (v && v.currentTime && isFinite(v.currentTime)) ? Math.floor(v.currentTime * 1000) : 0;
            var dur = (v && v.duration && isFinite(v.duration)) ? Math.floor(v.duration * 1000) : 0;
            var playing = v ? (!v.paused && !v.ended) : false;
            var rate = (v && v.playbackRate) ? v.playbackRate : 1.0;
            var buffering = false;
            if (v && playing && (v.readyState || 0) < 3) {
              buffering = true;
            }
            if (jw) {
              try {
                if (dur <= 0 && jw.getDuration) {
                  var jd = jw.getDuration();
                  if (jd && isFinite(jd) && jd > 0) dur = Math.floor(jd * 1000);
                }
                if (cur <= 0 && jw.getPosition) {
                  var jp = jw.getPosition();
                  if (jp && isFinite(jp) && jp > 0) cur = Math.floor(jp * 1000);
                }
                if (jw.getState) {
                  var st = String(jw.getState() || '').toLowerCase();
                  if (st === 'buffering') buffering = true;
                  if (!v) playing = (st === 'playing');
                }
              } catch(e) {}
            }
            var now = Date.now();
            var stalledSec = 0;
            if (playing && (buffering || (cur === lastTimeMs && cur > 0))) {
              if (!stallSince) stallSince = now;
              stalledSec = Math.floor((now - stallSince) / 1000);
              if (stalledSec >= 2) buffering = true;
              if (stalledSec >= 7 && stallNudgeLevel === 0) {
                stallNudgeLevel = 1;
                try {
                  if (jw && jw.play) jw.play(true);
                  else if (v) { var pr1 = v.play(); if (pr1 && pr1.catch) pr1.catch(function(){}); }
                } catch(e) {}
              } else if (stalledSec >= 12 && stallNudgeLevel === 1) {
                stallNudgeLevel = 2;
                try {
                  if (v && isFinite(v.currentTime)) {
                    v.currentTime = v.currentTime + 0.1;
                    var pr2 = v.play(); if (pr2 && pr2.catch) pr2.catch(function(){});
                  } else if (jw && jw.seek && cur > 0) {
                    jw.seek((cur / 1000) + 0.1);
                  }
                } catch(e) {}
              }
            } else {
              stallSince = 0;
              stallNudgeLevel = 0;
            }
            lastTimeMs = cur;
            return {
              __mirunema: 'state',
              found: true,
              playing: playing,
              buffering: buffering,
              stalledSec: stalledSec,
              timeMs: cur,
              durMs: dur,
              rate: rate,
              ready: (v && (v.readyState || 0) >= 1) || dur > 0 || cur > 0 || playing
            };
          }

          var lastQualJson = '';
          function pushState() {
            try {
              var s = readState();
              if (window.parent && window.parent !== window) {
                window.parent.postMessage(s, '*');
                var jw = getJw();
                if (jw && jw.getQualityLevels) {
                  var lvls = jw.getQualityLevels() || [];
                  if (lvls.length) {
                    var cur = jw.getCurrentQuality ? jw.getCurrentQuality() : 0;
                    var q = JSON.stringify({
                      current: cur,
                      levels: lvls.map(function(l, i) { return { index: i, label: l.label || ('Level ' + i) }; })
                    });
                    if (q !== lastQualJson) {
                      lastQualJson = q;
                      window.parent.postMessage({ __mirunema: 'qualities', data: q }, '*');
                    }
                  }
                }
              }
            } catch(e) {}
          }

          var autoDone = false;
          var autoTries = 0;
          function tryAutoStart() {
            if (autoDone) return;
            var v = pickVideo(document);
            if (v && !v.paused && !v.ended && (v.currentTime || 0) > 0) {
              autoDone = true;
              return;
            }
            var jw = getJw();
            if (jw && jw.play) {
              try { jw.play(true); } catch(e) {}
            }
            try {
              var sels = '.jw-display-icon-container, .jw-icon-display, .vjs-big-play-button, .plyr__control--overlaid, button[aria-label*="Play" i]';
              var btns = document.querySelectorAll(sels);
              for (var i = 0; i < btns.length; i++) {
                var el = btns[i];
                if (el && !(el.closest && el.closest('a')) && (el.offsetWidth > 0 || el.offsetHeight > 0)) {
                  el.click();
                  break;
                }
              }
            } catch(e) {}
            v = pickVideo(document);
            if (v && (v.currentSrc || v.src || v.readyState > 0) && (v.paused || v.ended)) {
              try {
                var pr = v.play();
                if (pr && pr.catch) pr.catch(function(){});
              } catch(e) {}
            }
          }

          var autoTimer = setInterval(function() {
            if (autoDone || autoTries >= 16) { clearInterval(autoTimer); return; }
            autoTries++;
            tryAutoStart();
          }, 600);

          setInterval(pushState, 350);

          window.addEventListener('message', function(e) {
            var d = e && e.data;
            if (!d || !d.__mirunemaCmd) return;
            var cmd = d.__mirunemaCmd;
            try {
              if (cmd === 'autoStart') {
                tryAutoStart();
              } else if (cmd === 'togglePlay') {
                autoDone = true;
                var jw = getJw();
                var handled = false;
                if (jw && jw.getState) {
                  var st = String(jw.getState() || '').toLowerCase();
                  if (st === 'playing' || st === 'buffering') { if (jw.pause) jw.pause(true); }
                  else { if (jw.play) jw.play(true); }
                  handled = true;
                }
                if (!handled) {
                  var v = pickVideo(document);
                  if (v) {
                    if (v.paused || v.ended) { var p = v.play(); if (p && p.catch) p.catch(function(){}); }
                    else { v.pause(); }
                  }
                }
                setTimeout(pushState, 40);
              } else if (cmd === 'seekDelta' || cmd === 'seekExact') {
                var v = pickVideo(document);
                if (v) {
                  var wasPlaying = !v.paused && !v.ended;
                  var cur = (v.currentTime && isFinite(v.currentTime)) ? v.currentTime : 0;
                  var target = (cmd === 'seekDelta') ? Math.max(0, cur + Number(d.a1 || 0)) : Math.max(0, Number(d.a1 || 0));
                  if (v.duration && isFinite(v.duration) && v.duration > 1) {
                    target = Math.min(target, Math.max(0, v.duration - 1));
                  }
                  var preserve = (cmd === 'seekDelta') ? true : (d.a2 !== false);
                  v.currentTime = target;
                  if (preserve && wasPlaying) {
                    var resume = function() {
                      try { var pr = v.play(); if (pr && pr.catch) pr.catch(function(){}); } catch(err) {}
                    };
                    resume();
                    v.addEventListener('seeked', resume, { once: true });
                  }
                }
                setTimeout(pushState, 40);
              } else if (cmd === 'setRate') {
                var rate = Number(d.a1 || 1);
                var v = pickVideo(document);
                if (v) v.playbackRate = rate;
                var jw = getJw();
                if (jw && jw.setPlaybackRate) jw.setPlaybackRate(rate);
              } else if (cmd === 'hideControls') {
                if (document.head && !document.getElementById('mirunema-hide-ctrl')) {
                  var st = document.createElement('style');
                  st.id = 'mirunema-hide-ctrl';
                  st.textContent = '.jw-controls,.jw-display,.jw-controlbar,.vjs-control-bar,.vjs-big-play-button,.plyr__controls,.plyr__control--overlaid{opacity:0!important;pointer-events:none!important;}video::-webkit-media-controls{display:none!important;}';
                  document.head.appendChild(st);
                }
              } else if (cmd === 'showControls') {
                var el = document.getElementById('mirunema-hide-ctrl');
                if (el) el.remove();
              } else if (cmd === 'setQuality') {
                var jw = getJw();
                if (jw && jw.setCurrentQuality) jw.setCurrentQuality(Number(d.a1 || 0));
              } else if (cmd === 'forceFullscreen') {
                var v = pickVideo(document);
                if (v) {
                  if (v.requestFullscreen) v.requestFullscreen();
                  else if (v.webkitRequestFullscreen) v.webkitRequestFullscreen();
                  else if (v.webkitEnterFullscreen) v.webkitEnterFullscreen();
                }
              }
            } catch(err) {}
          });
        })();
    """
}
