package com.checkinbox.engine

/**
 * 生成"Firefox 书签录制"用的 bookmarklet（DESIGN §6 的第四入口）。
 *
 * 为什么是书签：系统 Firefox 的 Cookie 与页面上下文都拿不到（硬边界），
 * 只能在目标页面里跑一段我们自己写的 JS，再把结果传回来。
 * 传回来的通道用剪贴板：书签点击时页面仍是前台，`navigator.clipboard.writeText` 可用；
 * 用户切回签到盒后由前台读取剪贴板（Android 10+ 只允许前台应用读，正好对上）。
 *
 * 刻意不用 alert/confirm/prompt/window.open：Fenix 自 130 起这些都会坏（bug 1811582），
 * 提示改用自绘浮层。整段脚本压成一行，书签 URL 里不能有换行。
 */
object FirefoxBookmarkBuilder {

    const val PREFIX = "javascript:"

    /**
     * 选择器生成规则与 [SelectorFactory] 保持一致：
     * #id > [data-testid] > [data-test] > tag.class1.class2 > tag:nth-of-type(n)。
     */
    private val SCRIPT = """
(function(){
if(window.__cboxRec){window.__cboxRec();return;}
var A='data-cbox-rec';
var sty=document.createElement('style');
sty.setAttribute(A,'1');
sty.textContent='*{cursor:crosshair!important}[data-cbox-hl]{outline:2px solid #007aff!important;outline-offset:1px!important}';
document.head.appendChild(sty);
function rm(){var n=document.querySelectorAll('['+A+']');for(var i=0;i<n.length;i++){if(n[i].parentNode)n[i].parentNode.removeChild(n[i]);}document.removeEventListener('click',onClick,true);document.removeEventListener('pointerdown',onDown,true);document.removeEventListener('mouseover',onOver,true);document.removeEventListener('keydown',onKey,true);window.__cboxRec=null;}
function toast(m){var d=document.createElement('div');d.setAttribute(A,'1');d.textContent=m;d.style.cssText='position:fixed;left:12px;right:12px;bottom:24px;z-index:2147483647;background:#1c1c1e;color:#fff;font:15px/1.5 -apple-system,sans-serif;padding:12px 16px;border-radius:12px;text-align:center;box-shadow:0 6px 24px rgba(0,0,0,.35)';document.body.appendChild(d);setTimeout(function(){if(d.parentNode)d.parentNode.removeChild(d);},4200);}
function onKey(e){if(e.key==='Escape'){rm();toast('已取消录制');}}
function onOver(e){var p=document.querySelectorAll('[data-cbox-hl]');for(var i=0;i<p.length;i++)p[i].removeAttribute('data-cbox-hl');if(e.target&&e.target.setAttribute)e.target.setAttribute('data-cbox-hl','1');}
function onDown(e){e.preventDefault();}
function sid(s){return /^[A-Za-z_][A-Za-z0-9_-]*$/.test(s);}
function unst(c){return /^(css-|sc-|jsx-|_|[a-zA-Z0-9]{1,2}\d|[a-f0-9]{6,})/.test(c);}
function sel(el){if(sid(el.id||''))return '#'+el.id;var t=el.getAttribute('data-testid');if(t)return '[data-testid="'+t+'"]';var t2=el.getAttribute('data-test');if(t2)return '[data-test="'+t2+'"]';var tag=el.tagName.toLowerCase();var cs=[];var cl=el.classList||[];for(var i=0;i<cl.length;i++){var c=cl[i];if(c&&sid(c)&&!unst(c))cs.push(c);}cs=cs.slice(0,2);if(cs.length)return tag+cs.map(function(c){return '.'+c;}).join('');var idx=1,p=el;while((p=p.previousElementSibling)){if(p.tagName===el.tagName)idx++;}return tag+':nth-of-type('+idx+')';}
function mk(s){var h=location.hostname;return {schema:1,id:'recorded-'+h,version:1,updatedAt:Date.now(),source:'recorded',match:[h],loginCheck:{urlPattern:'',selectors:[]},actions:[{type:'click',selector:s,value:'',ms:0,optional:false}],result:{success:['签到成功','已签到'],already:['今日已签到','明天再来','已经签到过'],needLogin:['请登录','登录已过期','未登录']},fallback:{autoDetect:true,keywords:['签到','打卡','领取','check in','checkin']},timeoutMs:15000};}
function b64(s){var u=encodeURIComponent(s);var r='';for(var i=0;i<u.length;i++){var c=u.charAt(i);if(c==='%'){r+=String.fromCharCode(parseInt(u.substr(i+1,2),16));i+=2;}else{r+=c;}}return btoa(r).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');}
function copied(ok){toast(ok?'已复制录制结果：切回签到盒 → 设置 → 规则库 → 从剪贴板导入':'复制失败，请长按选中文字后手动复制');}
function fallbackCopy(t){var ta=document.createElement('textarea');ta.setAttribute(A,'1');ta.value=t;ta.style.cssText='position:fixed;top:0;left:0;opacity:0;';document.body.appendChild(ta);ta.focus();ta.select();var ok=false;try{ok=document.execCommand('copy');}catch(e){}if(ta.parentNode)ta.parentNode.removeChild(ta);copied(ok);}
function copy(t){var payload='CBOX1:'+b64(t);if(navigator.clipboard&&navigator.clipboard.writeText){navigator.clipboard.writeText(payload).then(function(){copied(true);},function(){fallbackCopy(payload);});}else{fallbackCopy(payload);}}
function onClick(e){e.preventDefault();e.stopPropagation();var el=e.target;if(!el||!el.tagName)return;var s=sel(el);rm();copy(JSON.stringify(mk(s)));}
window.__cboxRec=rm;
document.addEventListener('click',onClick,true);
document.addEventListener('pointerdown',onDown,true);
document.addEventListener('mouseover',onOver,true);
document.addEventListener('keydown',onKey,true);
toast('点一下要签到的按钮（Esc 取消）');
})();
"""

    /** 整段脚本压成一行：书签 URL 里不能有换行。 */
    val code: String = SCRIPT.trimIndent()
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")

    /** 直接粘进 Firefox 书签地址栏的完整内容。 */
    fun bookmarklet(): String = PREFIX + code

    /** 详情页/规则库里给用户看的步骤，与 bookmarklet 的实际行为一一对应。 */
    fun steps(): List<String> = listOf(
        "复制下面的代码",
        "Firefox 打开书签管理，新建一个书签，把代码粘贴到「网址」里",
        "打开要签到的网站并登录，点这个书签",
        "页面上点一下要签到的按钮，结果会进剪贴板",
        "切回签到盒，在规则库点「从剪贴板导入录制」"
    )
}
