package com.checkinbox.engine

/**
 * 注入页面的 JS。采集与点击两类动作，判定仍放在 Kotlin 侧，方便单测与日志追踪。
 */
object DomScript {

    val COLLECT_CANDIDATES = """
        (function() {
          const out = [];
          const nodes = document.querySelectorAll('a,button,[role="button"],div,span,li');
          let i = 0;
          for (const el of nodes) {
            if (i++ > 400) break;
            const rect = el.getBoundingClientRect();
            if (rect.width === 0 || rect.height === 0) continue;
            const style = window.getComputedStyle(el);
            if (style.visibility === 'hidden' || style.display === 'none' || style.opacity === '0') continue;
            const text = (el.innerText || el.getAttribute('aria-label') || '').trim().slice(0, 60);
            if (!text) continue;
            out.push({
              key: i,
              text: text,
              tag: el.tagName.toLowerCase(),
              inFirstScreen: rect.top < window.innerHeight,
              widthDp: Math.round(rect.width),
              heightDp: Math.round(rect.height),
              iconLike: el.querySelector('svg,img,i') !== null,
              inForm: el.closest('form') !== null,
              insideNav: el.closest('nav,header,footer') !== null
            });
          }
          return JSON.stringify(out);
        })()
    """.trimIndent()

    fun clickSelector(selector: String): String =
        "(function(){const el=document.querySelector(\"" + selector + "\");if(!el)return 'MISS';el.click();return 'OK';})()"

    fun readBodyText(): String = "document.body.innerText.slice(0, 4000)"
}
