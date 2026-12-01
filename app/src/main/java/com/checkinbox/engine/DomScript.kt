package com.checkinbox.engine

/**
 * 注入页面的 JS。采集、点击、取值都在页面里完成，判定放在 Kotlin 侧（可单测、可日志）。
 * 所有选择器与文本都经 [jsString] 转义后再拼进脚本，避免引号把脚本撑破。
 */
object DomScript {

    /** 采集可见可点元素，元素本体留在 window.__cbEls 里，供后续按索引点击。 */
    val COLLECT_CANDIDATES = """
        (function() {
          const out = [];
          const els = [];
          const nodes = document.querySelectorAll('a,button,[role="button"],div,span,li');
          let i = 0;
          for (const el of nodes) {
            if (i > 400) break;
            const rect = el.getBoundingClientRect();
            if (rect.width === 0 || rect.height === 0) continue;
            const style = window.getComputedStyle(el);
            if (style.visibility === 'hidden' || style.display === 'none' || style.opacity === '0') continue;
            const text = (el.innerText || el.getAttribute('aria-label') || '').trim().slice(0, 60);
            if (!text) continue;
            out.push({
              key: String(els.length),
              text: text,
              tag: el.tagName.toLowerCase(),
              inFirstScreen: rect.top < window.innerHeight,
              widthDp: Math.round(rect.width),
              heightDp: Math.round(rect.height),
              iconLike: el.querySelector('svg,img,i') !== null,
              inForm: el.closest('form') !== null,
              insideNav: el.closest('nav,header,footer') !== null
            });
            els.push(el);
            i++;
          }
          window.__cbEls = els;
          return JSON.stringify(out);
        })()
    """.trimIndent()

    fun clickIndex(index: Int): String =
        "(function(){const a=window.__cbEls||[];const el=a[" + index + "];if(!el)return 'MISS';el.click();return 'OK';})()"

    fun clickSelector(selector: String): String =
        "(function(){const el=document.querySelector(" + jsString(selector) + ");if(!el)return 'MISS';el.click();return 'OK';})()"

    fun exists(selector: String): String =
        "(function(){return document.querySelector(" + jsString(selector) + ")!==null;})()"

    fun inputSelector(selector: String, value: String): String =
        "(function(){const el=document.querySelector(" + jsString(selector) +
            ");if(!el)return 'MISS';el.focus();el.value=" + jsString(value) +
            ";el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));return 'OK';})()"

    fun scrollBy(px: Int): String = "window.scrollBy(0," + px + ");'OK'"

    val READ_BODY: String = "(document.body ? document.body.innerText : '').slice(0, 6000)"

    /** 录制模式：拦截点击，算出稳定选择器后交给 JS Bridge。 */
    val PICKER: String = """
        (function() {
          if (window.__cbPicker) return 'ON';
          window.__cbPicker = true;
          const stable = (c) => c && !/^(css-|sc-|jsx-|_)/.test(c) && c.length < 40 && !/[0-9a-f]{8,}/.test(c);
          const path = (el) => {
            if (el.id) return '#' + CSS.escape(el.id);
            const tid = el.getAttribute('data-testid');
            if (tid) return '[data-testid="' + tid + '"]';
            const td = el.getAttribute('data-test');
            if (td) return '[data-test="' + td + '"]';
            const tag = el.tagName.toLowerCase();
            const classes = Array.from(el.classList).filter(stable).slice(0, 2);
            if (classes.length) {
              const sel = tag + '.' + classes.map((c) => CSS.escape(c)).join('.');
              if (document.querySelectorAll(sel).length === 1) return sel;
            }
            let cur = el, parts = [];
            while (cur && cur.nodeType === 1 && parts.length < 6) {
              if (cur.id) { parts.unshift('#' + CSS.escape(cur.id)); break; }
              let idx = 1, sib = cur;
              while ((sib = sib.previousElementSibling)) { if (sib.tagName === cur.tagName) idx++; }
              parts.unshift(cur.tagName.toLowerCase() + ':nth-of-type(' + idx + ')');
              cur = cur.parentElement;
            }
            return parts.join(' > ');
          };
          document.addEventListener('click', function (e) {
            e.preventDefault();
            e.stopPropagation();
            const el = (e.target.closest && e.target.closest('a,button,[role="button"],div,span,li')) || e.target;
            const text = (el.innerText || el.getAttribute('aria-label') || '').trim().slice(0, 40);
            try { window.CbBridge.onPick(path(el), text); } catch (err) {}
          }, true);
          return 'ON';
        })()
    """.trimIndent()

    /** 把任意字符串变成合法的 JS 字符串字面量（含引号、换行、行分隔符）。 */
    fun jsString(raw: String): String {
        val sb = StringBuilder("\"")
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else -> if (ch < ' ') sb.append(String.format("\\u%04x", ch.code)) else sb.append(ch)
            }
        }
        return sb.append('"').toString()
    }
}
