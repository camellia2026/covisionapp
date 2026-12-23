package cn.edu.sicnu.scnujw.core.pickup

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.Code128Writer
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 从京东身份码 H5 里只取「码」这一块。
 *
 * 页面本身是完整卡片（手机号、提示、放大按钮），在窄屏上还会右侧被裁；这里用 JS 读出
 * 20 位身份码，并优先拿页面已经渲染好的条码图像（canvas/img 的 data URL），拿不到才用
 * ZXing 按 Code128 现生成。渲染仍是官方的，本模块不请求任何接口。
 */
data class ExtractedCode(
    val code: String,
    val barcode: Bitmap?,
)

object PickupCodeExtractor {

    /** 在页面上下文里执行，返回 JSON 字符串（外层还会被 evaluateJavascript 再包一层 JSON）。 */
    const val JS: String = """
(function(){
  try{
    var text = document.body ? document.body.innerText : '';
    text = text.replace(/\s+/g, '');
    var m = text.match(/JDM[A-Z0-9]{17}/);
    var code = m ? m[0] : '';
    var img = '';
    var imgs = document.images || [];
    for (var i = 0; i < imgs.length; i++) {
      var s = imgs[i].currentSrc || imgs[i].src || '';
      if (s.indexOf('data:image') === 0) { img = s; break; }
    }
    var canvas = '';
    var cvs = document.querySelectorAll('canvas');
    for (var j = 0; j < cvs.length; j++) {
      try {
        var d = cvs[j].toDataURL('image/png');
        if (d && d.length > 1000) { canvas = d; break; }
      } catch (e) {}
    }
    return JSON.stringify({code: code, img: img, canvas: canvas});
  } catch (e) {
    return JSON.stringify({code: '', img: '', canvas: '', err: String(e)});
  }
})();
"""

    /** 解析 evaluateJavascript 的回调值；拿不到码也没有条码图时返回 null（调用方回退到整页）。 */
    fun parse(raw: String?): ExtractedCode? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val code = obj.optString("code")
            .uppercase()
            .filter { it in 'A'..'Z' || it in '0'..'9' }
            .takeIf { it.startsWith("JDM") && it.length == 20 }
            .orEmpty()
        val bitmap = decodeDataUrl(obj.optString("canvas"))
            ?: decodeDataUrl(obj.optString("img"))
            ?: code.takeIf { it.isNotEmpty() }?.let { code128(it) }
        if (code.isEmpty() && bitmap == null) return null
        return ExtractedCode(code, bitmap)
    }

    private fun decodeDataUrl(url: String): Bitmap? {
        if (url.isBlank() || !url.startsWith("data:image")) return null
        return runCatching {
            val comma = url.indexOf(',')
            if (comma < 0) return null
            val bytes = Base64.decode(url.substring(comma + 1), Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    /** 兜底：按 Code128-B 生成条码（与页面同为 Code128 时可直接被扫码枪读出）。 */
    fun code128(code: String, width: Int = 1400, height: Int = 360): Bitmap? = runCatching {
        val matrix = Code128Writer().encode(code, BarcodeFormat.CODE_128, width, height)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = if (matrix.get(x, y)) {
                    android.graphics.Color.BLACK
                } else {
                    android.graphics.Color.WHITE
                }
            }
        }
        Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /**
     * 菜鸟身份码页的轻量状态探测：只判断「码是否已经渲染 / 是否回到登录页 / 是否已认证」。
     *
     * 不在页面里做 canvas → data URL：身份码现在直接显示官方页，码的刷新交给页面自己；
     * App 只需要决定上半屏（官方页）和下半屏（待取列表）什么时候分栏。
     */
    const val CAINIAO_STATE_JS: String = """
(function(){
  try{
    var img = document.getElementById('auth-code-id');
    var code = !!(img && img.getClientRects().length > 0 &&
      (img.naturalWidth === undefined || img.naturalWidth > 0));
    var inputs = document.querySelectorAll('input,textarea');
    var login = false;
    for (var i = 0; i < inputs.length; i++) {
      if (inputs[i].getClientRects().length) { login = true; break; }
    }
    var body = document.body ? (document.body.innerText || '') : '';
    return JSON.stringify({
      code: code,
      login: login,
      certified: body.indexOf('已认证') >= 0
    });
  } catch (e) {
    return JSON.stringify({code: false, login: false, certified: false});
  }
})();
"""

    /** 把官方页的条码滚到上半屏中间；找不到 `#auth-code-id` 时退回「身份码」标题。 */
    const val CAINIAO_FOCUS_JS: String = """
(function(){
  try{
    var img = document.getElementById('auth-code-id');
    if (img) { img.scrollIntoView({block: 'center', inline: 'center'}); return 'ok'; }
    var all = document.querySelectorAll('*');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.children.length !== 0) continue;
      if ((el.textContent || '').replace(/\s+/g, '') === '身份码') {
        el.scrollIntoView({block: 'start'});
        return 'ok';
      }
    }
  }catch(e){}
  return 'no';
})();
"""

    /**
     * 淘宝身份码（`pages-fast.m.taobao.com/.../1011717/.../identity-code`）的状态探测。
     *
     * 该页是淘宝小程序 CSR 页面，不是菜鸟页的 `#auth-code-id`：按 CSS module 前缀
     * `identity--` / `rotate-wrap--` / `wraper--` / `code--` / `img--` 找条码容器，
     * 同时识别官方 `rotate-button`、登录表单、加载/错误文案。
     */
    const val TAOBAO_STATE_JS: String = """
(function(){
  try{
    // 2.2.2：**不再点页内的「返回」**。以前每秒点一次，等于每秒把码页顶掉一次 ——
    // 用户看到的就是「身份码出不来 / 只出个白壳」。页面停在 rotate 模式时由
    // CainiaoCodeLandscapeActivity 自己退出，不需要在这里代用户导航。
    // 「放大」只隐藏，横屏交给 App 的独立 Activity。
    var btns0 = document.querySelectorAll('button');
    for (var b0 = 0; b0 < btns0.length; b0++) {
      var bt0 = (btns0[b0].textContent || '').replace(/\s+/g, '');
      if (bt0 === '放大') { btns0[b0].style.display = 'none'; }
    }
    var body = document.body ? (document.body.innerText || '') : '';
    var containers = document.querySelectorAll(
      '[class*="identity--"],[class*="rotate-wrap--"],[class*="wraper--"],[class*="code--"]'
    );
    var code = false;
    for (var i = 0; i < containers.length; i++) {
      if (containers[i].querySelector('img,canvas,svg')) { code = true; break; }
    }
    if (!code && document.querySelector('img[class*="img--"]')) code = true;
    if (!code) {
      var bg = document.querySelector('[style*="background-image"]');
      if (bg && /data:image|\.png|\.jpe?g|\.svg/i.test(bg.getAttribute('style') || '')) code = true;
    }
    var rotate = !!document.querySelector('[class*="rotate-button"]');
    if (!rotate) {
      var btns = document.querySelectorAll('button');
      for (var j = 0; j < btns.length; j++) {
        var bt = (btns[j].textContent || '').replace(/\s+/g, '');
        if (bt === '放大' || bt === '返回' || bt === '旋转' ||
            bt === '横屏' || bt === '横屏展示' || bt === '横屏出示') { rotate = true; break; }
      }
    }
    if (!rotate) {
      var all = document.querySelectorAll('div,span,button,a');
      for (var j = 0; j < all.length; j++) {
        var t = (all[j].textContent || '').replace(/\s+/g, '');
        if (t === '旋转' || t === '横屏' || t === '横屏展示' || t === '横屏出示') { rotate = true; break; }
      }
    }
    var inputs = document.querySelectorAll('input,textarea');
    var login = false;
    for (var k = 0; k < inputs.length; k++) {
      if (inputs[k].getClientRects().length) { login = true; break; }
    }
    var href = location.href || '';
    if (/login|passport/i.test(href)) login = true;
    return JSON.stringify({
      code: code,
      rotate: rotate,
      login: login,
      loading: body.indexOf('正在加载') >= 0 || body.indexOf('加载中') >= 0 ||
               body.indexOf('手机信号较差') >= 0 || body.indexOf('请稍后再试') >= 0,
      error: body.indexOf('加载失败') >= 0 || body.indexOf('网络异常') >= 0 ||
             body.indexOf('请求失败') >= 0,
      bodyLen: body.length
    });
  } catch (e) {
    return JSON.stringify({code:false,rotate:false,login:false,loading:false,error:true,bodyLen:0});
  }
})();
"""

    /** 把淘宝身份码的条码图滚到视口中心（横屏全屏时条码在长页面下方）。 */
    const val TAOBAO_FOCUS_JS: String = """
(function(){
  try{
    var imgs = document.querySelectorAll('img');
    for (var i = 0; i < imgs.length; i++) {
      var s = imgs[i].getAttribute('src') || '';
      if (s.indexOf('data:image') === 0 && imgs[i].getBoundingClientRect().width > 40) {
        imgs[i].scrollIntoView({block: 'center', inline: 'center'});
        return 'ok';
      }
    }
    var c = document.querySelector(
      '[class*="identity--"],[class*="rotate-wrap--"],[class*="wraper--"],[class*="code--"]'
    );
    if (c) { c.scrollIntoView({block: 'center', inline: 'center'}); return 'ok'; }
  }catch(e){}
  return 'no';
})();
"""

    /** 隐藏官方页的「放大」。2.2.2 起不再点「返回」（见 [TAOBAO_STATE_JS] 的说明）。 */
    const val TAOBAO_HIDE_ZOOM_JS: String = """
(function(){
  try{
    var bs = document.querySelectorAll('button');
    for (var i = 0; i < bs.length; i++) {
      var t = (bs[i].textContent || '').replace(/\s+/g, '');
      if (t === '放大') { bs[i].style.display = 'none'; }
    }
  }catch(e){}
  return 'ok';
})();
"""

    /** 点淘宝页自带的 `rotate-button`（官方旋转/横屏逻辑，不是放大）。 */
    const val TAOBAO_ROTATE_JS: String = """
(function(){
  try{
    // 淘宝 1011717 页的官方旋转控件文案是「放大」/「返回」：点击后切换
    // width-origin → width-rotate + rotate-wrap（官方横屏布局），不是我们自己的缩放。
    var btns = document.querySelectorAll('button');
    for (var i = 0; i < btns.length; i++) {
      var bt = (btns[i].textContent || '').replace(/\s+/g, '');
      if (bt === '放大' || bt === '返回') { btns[i].click(); return 'ok'; }
    }
    var b = document.querySelector('[class*="rotate-button"]');
    if (b) { b.click(); return 'ok'; }
    var all = document.querySelectorAll('div,span,button,a');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      var t = (el.textContent || '').replace(/\s+/g, '');
      if (t !== '旋转' && t !== '横屏' && t !== '横屏展示' && t !== '横屏出示') continue;
      var p = el;
      for (var up = 0; up < 4 && p; up++) {
        var tag = (p.tagName || '').toUpperCase();
        if (tag === 'BUTTON' || tag === 'A' || p.onclick) { p.click(); return 'ok'; }
        p = p.parentElement;
      }
      el.click(); return 'ok';
    }
  }catch(e){}
  return 'no';
})();
"""

    /**
     * 官方页自带的「横屏」控件（不是「放大」）。
     *
     * 横屏 Activity 已经按系统横屏渲染；如果页面还提供一个明确的「横屏」按钮，
     * 就点它进入官方自己的横屏布局。找不到就保持页面当前布局，不替代成放大。
     */
    const val CAINIAO_LANDSCAPE_JS: String = """
(function(){
  try{
    var wants = ['横屏', '横屏展示', '横屏出示'];
    var all = document.querySelectorAll('*');
    for (var w = 0; w < wants.length; w++) {
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        if ((el.textContent || '').replace(/\s+/g, '') !== wants[w]) continue;
        var p = el;
        for (var up = 0; up < 5 && p; up++) {
          var tag = (p.tagName || '').toUpperCase();
          var role = p.getAttribute ? (p.getAttribute('role') || '') : '';
          if (tag === 'BUTTON' || tag === 'A' || role === 'button' || p.onclick) {
            p.click(); return 'ok';
          }
          p = p.parentElement;
        }
        el.click(); return 'ok';
      }
    }
  }catch(e){}
  return 'no';
})();
"""

    /** 切到「待取件」状态页签；返回命中的文案，点击失败时返回 `ok:false`。 */
    const val CAINIAO_TAB_PENDING_JS: String = """
(function(){
  try{
    function norm(s){ return (s || '').replace(/\s+/g, ''); }
    function click(el){
      var p = el;
      for (var up = 0; up < 5 && p; up++) {
        var tag = (p.tagName || '').toUpperCase();
        var role = p.getAttribute ? (p.getAttribute('role') || '') : '';
        var cls = (p.className && p.className.toString) ? p.className.toString() : '';
        if (tag === 'BUTTON' || tag === 'A' || role === 'tab' || role === 'button' ||
            p.onclick || /tab|item|nav|switch|segment/i.test(cls)) {
          p.click(); return true;
        }
        p = p.parentElement;
      }
      el.click(); return true;
    }
    var wants = ['待取件', '待取', '待取包裹'];
    var all = document.querySelectorAll('div,span,button,a,li,p');
    for (var w = 0; w < wants.length; w++) {
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        var t = norm(el.textContent);
        // 允许页签带计数，如「待取件2」「待取件（2）」
        if (t !== wants[w] && !(t.indexOf(wants[w]) === 0 && t.length <= wants[w].length + 4)) continue;
        click(el);
        return JSON.stringify({ok: true, label: wants[w]});
      }
    }
    return JSON.stringify({ok: false, label: ''});
  }catch(e){ return JSON.stringify({ok: false, label: '', err: String(e)}); }
})();
"""

    /** 切到「已签收（已取件）」状态页签；不同版本文案可能是「已签收」或「已取件」。 */
    const val CAINIAO_TAB_PICKED_JS: String = """
(function(){
  try{
    function norm(s){ return (s || '').replace(/\s+/g, ''); }
    function click(el){
      var p = el;
      for (var up = 0; up < 5 && p; up++) {
        var tag = (p.tagName || '').toUpperCase();
        var role = p.getAttribute ? (p.getAttribute('role') || '') : '';
        var cls = (p.className && p.className.toString) ? p.className.toString() : '';
        if (tag === 'BUTTON' || tag === 'A' || role === 'tab' || role === 'button' ||
            p.onclick || /tab|item|nav|switch|segment/i.test(cls)) {
          p.click(); return true;
        }
        p = p.parentElement;
      }
      el.click(); return true;
    }
    var wants = ['已签收', '已取件', '已取'];
    var all = document.querySelectorAll('div,span,button,a,li,p');
    for (var w = 0; w < wants.length; w++) {
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        var t = norm(el.textContent);
        // 允许页签带计数，如「已签收2」「已取件（2）」
        if (t !== wants[w] && !(t.indexOf(wants[w]) === 0 && t.length <= wants[w].length + 4)) continue;
        click(el);
        return JSON.stringify({ok: true, label: wants[w]});
      }
    }
    return JSON.stringify({ok: false, label: ''});
  }catch(e){ return JSON.stringify({ok: false, label: '', err: String(e)}); }
})();
"""

    /**
     * 待取包裹页：优先每张卡片一个 `[class*="package--"]`。
     *
     * 页面结构小改时，回退到「文本含『取件码』的最深层卡片节点」，避免整块列表
     * 因为一个类名变化就变成空；取件码本身仍由 [parseParcels] 从文本里解析。
     */
    const val CAINIAO_PARCELS_JS: String = """
(function(){
  try{
    function stationBefore(node){
      // 驿站名在卡片前面的分组标题里（不是卡片的祖先）：取文档顺序中卡片之前最后一个驿站名。
      var all = document.querySelectorAll('body *');
      var last = '';
      for (var i = 0; i < all.length; i++) {
        var el = all[i];
        if (el === node) break;
        if (el.contains(node)) continue;
        var t = (el.innerText || '').replace(/\s+/g, ' ').trim();
        if (t.length === 0 || t.length > 80) continue;
        var m = t.match(/[\u4e00-\u9fa5A-Za-z0-9（）()·\-]{2,24}(?:驿站|服务站|快递站|自提点)/);
        if (m) last = m[0];
      }
      return last;
    }
    function stationOf(node){
      var p = node;
      for (var up = 0; up < 4 && p; up++) {
        try {
          if (p.querySelectorAll && p.querySelectorAll('[class*="package--"]').length <= 1) {
            var t = (p.innerText || '').replace(/\s+/g, ' ').trim();
            var m = t.match(/[\u4e00-\u9fa5A-Za-z0-9（）()·\-]{2,24}(?:驿站|服务站|快递站|自提点)/);
            if (m) return m[0];
          }
        } catch (e) {}
        p = p.parentElement;
      }
      return '';
    }
    var items = [];
    var nodes = document.querySelectorAll('[class*="package--"]');
    for (var i = 0; i < nodes.length; i++) {
      var text = (nodes[i].innerText || '').replace(/\s+/g, ' ').trim();
      if (!text) continue;
      if (text.indexOf('还有包裹未显示') >= 0) continue;
      // 页面会同时渲染一份隐藏的副本（offsetParent=null 且 0x0）；1dp WebView 只保留可见副本。
      var nr = nodes[i].getBoundingClientRect();
      if (nodes[i].offsetParent === null && nr.width === 0 && nr.height === 0) continue;
      var st = stationBefore(nodes[i]) || stationOf(nodes[i]);
      items.push(st ? (text + ' ' + st) : text);
    }
    if (items.length === 0) {
      var all = document.querySelectorAll('div,li,section,article');
      for (var j = 0; j < all.length; j++) {
        var el = all[j];
        var t = (el.innerText || '').replace(/\s+/g, ' ').trim();
        if (t.length < 8 || t.length > 240) continue;
        if (t.indexOf('取件码') < 0) continue;
        var er = el.getBoundingClientRect();
        if (el.offsetParent === null && er.width === 0 && er.height === 0) continue;
        var childHas = false;
        for (var k = 0; k < el.children.length; k++) {
          if (((el.children[k].innerText || '')).indexOf('取件码') >= 0) { childHas = true; break; }
        }
        if (!childHas) {
          var st2 = stationBefore(el) || stationOf(el);
          items.push(st2 ? (t + ' ' + st2) : t);
        }
      }
    }
    var seen = {}, out = [];
    for (var m = 0; m < items.length; m++) {
      var key = items[m].replace(/\s+/g, '');
      if (!seen[key]) { seen[key] = 1; out.push(items[m]); }
    }
    return JSON.stringify({items: out.slice(0, 30)});
  } catch (e) {
    return JSON.stringify({items: []});
  }
})();
"""

    /**
     * 待取包裹页是否已经正常渲染：用页签判断「页面已就绪」，用错误文案判断
     * 「接口超时/白页」——官方页偶发接口超时，此时列表为空但确实有件，需要重载页面。
     */
    const val CAINIAO_PARCELS_STATE_JS: String = """
(function(){
  try{
    var body = document.body ? (document.body.innerText || '') : '';
    var hasTab = false;
    var all = document.querySelectorAll('div,span,button,a,li,p');
    for (var i = 0; i < all.length; i++) {
      var t = (all[i].textContent || '').replace(/\s+/g, '');
      if (t === '待取件' || (t.indexOf('待取件') === 0 && t.length <= 7)) { hasTab = true; break; }
    }
    return JSON.stringify({
      hasTab: hasTab,
      error: body.indexOf('接口超时') >= 0 || body.indexOf('加载失败') >= 0 ||
             body.indexOf('网络异常') >= 0 || body.indexOf('请求失败') >= 0 ||
             body.indexOf('服务异常') >= 0,
      bodyLen: body.length
    });
  } catch (e) {
    return JSON.stringify({hasTab: false, error: true, bodyLen: 0});
  }
})();
"""

    /**
     * 京东运费单列表页（`kd.jd.com/express/scannedCopies`）：先切到「我收」页签。
     * 默认页签是「我寄」，不切的话拿到的全是自己寄出去的件。
     */
    const val JD_TAB_RECEIVED_JS: String = """
(function(){
  var els = document.querySelectorAll('div,span,a');
  for (var i = 0; i < els.length; i++) {
    var el = els[i];
    if (el.children.length !== 0) continue;
    if ((el.innerText || '').trim().indexOf('我收') === 0) { el.click(); return 'ok'; }
  }
  return 'no';
})();
"""

    /** 京东运单卡片：`.order-list--item`，运单号在 `.item-header--id`，状态在 `.sender-desc-info`。 */
    const val JD_PARCELS_JS: String = """
(function(){
  try {
    var out = [];
    var nodes = document.querySelectorAll('.order-list--item');
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i];
      if (n.offsetParent === null) continue;
      var idEl = n.querySelector('.item-header--id');
      var stEl = n.querySelector('.sender-desc-info');
      var desc = [];
      var ds = n.querySelectorAll('.text-info--post');
      for (var j = 0; j < ds.length; j++) desc.push((ds[j].innerText || '').trim());
      var id = (idEl ? (idEl.innerText || '') : '').replace(/\s+/g, '');
      id = id.replace(/运单号[:：]/, '');
      var status = (stEl ? (stEl.innerText || '') : '').replace(/\s+/g, '');
      if (id) out.push({id: id, status: status, desc: desc.join(' | ')});
    }
    return JSON.stringify({items: out});
  } catch (e) {
    return JSON.stringify({items: []});
  }
})();
"""

    /** 京东单票详情页：页面直接写「取件码：JD32100」，服务站名与送达时间在同一段文案里。 */
    const val JD_DETAIL_JS: String = """
(function(){
  try {
    var t = (document.body.innerText || '').replace(/\s+/g, ' ');
    var m = t.match(/取件码[:：]\s*([A-Za-z0-9]{4,20})/);
    var s = t.match(/([\u4e00-\u9fa5A-Za-z0-9（）()·\-]{2,24}(?:服务站|驿站|自提点))/);
    var a = '';
    var am = t.match(/(?:提前[^ ]{0,8}送达\s*)?(\d{1,2}月\d{1,2}日\s*\d{1,2}[:：]\d{2})/);
    if (am) a = am[0];
    if (!a) {
      var bm = t.match(/((?:今日|今天|昨日|昨天)\s*(?:\d{1,2}[:：]\d{2})?\s*到站)/);
      if (bm) a = bm[0];
    }
    return JSON.stringify({code: m ? m[1] : '', station: s ? s[1] : '', arrival: a});
  } catch (e) {
    return JSON.stringify({code: '', station: '', arrival: ''});
  }
})();
"""

    fun parseJdParcels(raw: String?): List<JdParcel> {
        val obj = jsonObject(raw) ?: return emptyList()
        val arr = obj.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val item = arr.optJSONObject(i) ?: return@mapNotNull null
            val waybill = item.optString("id").trim()
            if (waybill.isEmpty() || !WAYBILL_RE.matches(waybill)) return@mapNotNull null
            val desc = item.optString("desc").trim()
            JdParcel(
                waybill = waybill,
                status = item.optString("status").trim(),
                desc = desc,
                station = STATION_BRACKET_RE.find(desc)?.groupValues?.getOrNull(1)
                    ?: STATION_RE.find(desc)?.value.orEmpty(),
                // 列表卡片有时直接带取件码；详情页仍会覆盖成更完整的值。
                code = JD_CODE_RE.find(desc)?.groupValues?.getOrNull(1).orEmpty(),
            )
        }
    }

    fun parseJdDetail(raw: String?): JdDetail? {
        val obj = jsonObject(raw) ?: return null
        val code = obj.optString("code").trim()
        if (code.isEmpty()) return null
        return JdDetail(
            code = code,
            station = obj.optString("station").trim(),
            arrival = obj.optString("arrival").trim(),
        )
    }

    fun parseCainiaoState(raw: String?): CainiaoPageState? {
        val obj = jsonObject(raw) ?: return null
        return CainiaoPageState(
            codeVisible = obj.optBoolean("code"),
            loginVisible = obj.optBoolean("login"),
            certified = obj.optBoolean("certified"),
        )
    }

    fun parseTaobaoState(raw: String?): TaobaoPageState? {
        val obj = jsonObject(raw) ?: return null
        return TaobaoPageState(
            codeVisible = obj.optBoolean("code"),
            rotateAvailable = obj.optBoolean("rotate"),
            loginVisible = obj.optBoolean("login"),
            loading = obj.optBoolean("loading"),
            error = obj.optBoolean("error"),
            bodyLen = obj.optInt("bodyLen"),
        )
    }

    fun parseCainiaoParcelsState(raw: String?): CainiaoParcelsState? {
        val obj = jsonObject(raw) ?: return null
        return CainiaoParcelsState(
            hasTab = obj.optBoolean("hasTab"),
            error = obj.optBoolean("error"),
            bodyLen = obj.optInt("bodyLen"),
        )
    }

    /**
     * 顺丰官网运单页：只读页面与页面自己发出的请求，不额外调私有接口。
     *
     * 官网页是 SPA，登录后运单/取件码要么在 DOM 里，要么在 `waybill`/`route` 接口的回包里；
     * 脚本先挂 fetch/XHR 钩子（后续翻页/刷新能抓到），再扫一遍当前 DOM。返回：
     * `{login, items:[{waybill,code,desc}], waybills:[...]}`。
     *
     * 顺丰**身份码不在这里**：官网「我的」没有入口，身份码只在微信「驿收发」小程序内。
     */
    const val SF_JS: String = """
(function(){
  try{
    if(!window.__scnuSf){
      var bag={items:{}};
      window.__scnuSf=bag;
      var add=function(wb,code,desc){
        code=(code||'').trim(); if(!code) return;
        wb=(wb||'').toUpperCase();
        var key=(wb||'-')+'|'+code;
        if(!bag.items[key]) bag.items[key]={waybill:wb,code:code,desc:(desc||'').slice(0,140)};
      };
      var walk=function(o,d){
        if(!o||d>6) return;
        if(typeof o==='string'){
          var m=o.match(/(?:取件码|提货码|取货码|取件密码|开箱码|凭码)[:：\s]*([A-Za-z0-9-]{3,16})/);
          if(m) add('',m[1],o);
          return;
        }
        if(typeof o!=='object') return;
        var wb=o.waybillNo||o.waybillno||o.mailNo||o.waybillCode||'';
        var pc=o.pickupCode||o.pickupcode||o.fetchCode||o.takeCode||o.pickupNo||'';
        if(pc) add(wb,pc,o.pickupAddr||o.remark||o.latestRoute||'');
        for(var k in o){ if(Object.prototype.hasOwnProperty.call(o,k)) walk(o[k],d+1); }
      };
      var of=window.fetch;
      if(of){
        window.fetch=function(){
          var p=of.apply(this,arguments);
          try{
            p.then(function(r){
              try{
                if(/waybill|route/i.test(r.url||'')){
                  r.clone().json().then(function(j){walk(j,0);}).catch(function(){});
                }
              }catch(e){}
            });
          }catch(e){}
          return p;
        };
      }
      var ox=XMLHttpRequest.prototype.open, os=XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open=function(m,u){ this.__scnuU=u; return ox.apply(this,arguments); };
      XMLHttpRequest.prototype.send=function(){
        var x=this;
        x.addEventListener('load',function(){
          try{
            if(/waybill|route/i.test(x.__scnuU||'')) walk(JSON.parse(x.responseText),0);
          }catch(e){}
        });
        return os.apply(this,arguments);
      };
    }
    var bag=window.__scnuSf;
    var text=document.body?document.body.innerText:'';
    var lines=text.split(/\n+/);
    var waybills={};
    for(var i=0;i<lines.length;i++){
      var line=lines[i]||'';
      var w=line.match(/SF\d{10,15}/i);
      if(w) waybills[w[0].toUpperCase()]=1;
      var m=line.match(/(?:取件码|提货码|取货码|取件密码|开箱码|凭码)[:：\s]*([A-Za-z0-9-]{3,16})/);
      if(m){
        var wb=w?w[0].toUpperCase():'';
        bag.items[(wb||'-')+'|'+m[1]]={waybill:wb,code:m[1],desc:line.slice(0,140)};
      }
    }
    var items=[]; for(var k in bag.items){ if(Object.prototype.hasOwnProperty.call(bag.items,k)) items.push(bag.items[k]); }
    var wbs=[]; for(var k2 in waybills){ if(Object.prototype.hasOwnProperty.call(waybills,k2)) wbs.push(k2); }
    var login=(document.cookie.indexOf('loginUser=')>=0)||/我的订单|退出登录|待取件|运单查询/.test(text);
    return JSON.stringify({login:login,items:items.slice(0,20),waybills:wbs.slice(0,50)});
  }catch(e){
    return JSON.stringify({login:false,items:[],waybills:[],err:String(e)});
  }
})();
"""

    /** 解析 [SF_JS] 的返回值；[waybills] 用于「已登录但还没露取件码」时估件数。 */
    fun parseSf(raw: String?): SfSnapshot {
        val obj = jsonObject(raw) ?: return SfSnapshot(false, emptyList(), emptyList())
        val items = obj.optJSONArray("items")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                val code = item.optString("code").trim()
                if (code.isEmpty() || !SF_CODE_RE.matches(code)) return@mapNotNull null
                SfPickup(
                    waybill = item.optString("waybill").trim().uppercase(),
                    code = code,
                    desc = item.optString("desc").trim(),
                )
            }
        }.orEmpty()
        val waybills = obj.optJSONArray("waybills")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).trim().uppercase().takeIf(String::isNotEmpty) }
        }.orEmpty()
        return SfSnapshot(
            loggedIn = obj.optBoolean("login"),
            pickups = items.distinctBy { it.waybill + "|" + it.code }.take(20),
            waybills = waybills.distinct().take(50),
        )
    }

    fun parseParcels(raw: String?): List<ParcelItem> {
        val obj = jsonObject(raw) ?: return emptyList()
        val arr = obj.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val text = arr.optString(i).trim()
            if (text.isEmpty()) null else toParcel(text)
        }.distinctBy { it.displayKey }
    }

    private fun toParcel(text: String): ParcelItem {
        val company = COMPANIES.firstOrNull { text.contains(it, ignoreCase = true) }.orEmpty()
        val code = CODE_RE.find(text)?.value.orEmpty()
        val station = STATION_RE.find(text)?.value.orEmpty()
        val shelf = SHELF_RE.find(text)?.groupValues?.getOrNull(1).orEmpty()
        val arrival = ARRIVAL_RE.find(text)?.value?.trim().orEmpty()
        return ParcelItem(company, code, station, shelf, text, arrival = arrival)
    }

    private fun jsonObject(raw: String?): JSONObject? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
        return runCatching { JSONObject(json) }.getOrNull()
    }

    private val COMPANIES = listOf(
        "京东", "顺丰", "中通", "圆通", "申通", "韵达", "极兔", "邮政", "EMS", "德邦", "百世", "菜鸟",
    )
    /** 京东运单号：JDVC/JDX/JD + 数字，或纯数字长单号。 */
    private val WAYBILL_RE = Regex("""(?:JD[A-Z]{0,3}\d{8,}|[A-Z]{2,4}\d{8,}|\d{10,})""")
    private val STATION_BRACKET_RE = Regex("""【([^】]{2,30}(?:服务站|驿站|自提点))】""")
    private val CODE_RE = Regex("""[A-Za-z0-9]{1,4}(?:-[A-Za-z0-9]{1,4}){1,3}""")
    private val STATION_RE = Regex("""[\u4e00-\u9fa5A-Za-z0-9（）()·\-]{2,24}(?:驿站|服务站|快递站|自提点)""")
    private val SHELF_RE = Regex("""(?:货架|架位|号架)[:：]?\s*([A-Za-z0-9\-]{1,10})""")
    /** 到站时间描述：带日期前缀的「今日到站 / 11月16日15:30到站」，避免命中页面帮助文案。 */
    private val ARRIVAL_RE = Regex(
        """(?:今日|今天|昨日|昨天|\d{1,2}月\d{1,2}日|\d{1,2}[-/]\d{1,2})\s*(?:\d{1,2}[:：]\d{2})?\s*到站""",
    )
    /** 京东列表/详情里的取件码：`取件码：JD32100`。 */
    private val JD_CODE_RE = Regex("""取件码[:：]?\s*([A-Za-z0-9]{4,20})""")
    /** 顺丰取件码：数字/字母与连字符（如 `1-2-3`、`A12`、`123456`）。 */
    private val SF_CODE_RE = Regex("""[A-Za-z0-9][A-Za-z0-9\-]{2,15}""")
}

/** 顺丰运单页读到的一条取件码（只来自官方页面，不生成身份码）。 */
data class SfPickup(
    val waybill: String,
    val code: String,
    val desc: String,
)

/** 顺丰页的一次快照：是否登录 + 已露出的取件码 + 页面上的运单号。 */
data class SfSnapshot(
    val loggedIn: Boolean,
    val pickups: List<SfPickup>,
    val waybills: List<String>,
) {
    /** 待取件数：有取件码按码计，否则按运单号计。 */
    val pending: Int get() = if (pickups.isNotEmpty()) pickups.size else waybills.size
}

/** 菜鸟身份码页的可见性状态；只用来决定分栏，不承载条码图像。 */
data class CainiaoPageState(
    val codeVisible: Boolean,
    val loginVisible: Boolean,
    val certified: Boolean,
) {
    /** 已登录且能给出身份码（或至少已认证）：可以显示下半屏待取列表。 */
    val ready: Boolean get() = codeVisible || (!loginVisible && certified)
}

/** 淘宝身份码页（1011717 小程序 webview）的状态；元素类型以真机 DOM 为准。 */
data class TaobaoPageState(
    val codeVisible: Boolean,
    val rotateAvailable: Boolean,
    val loginVisible: Boolean,
    val loading: Boolean,
    val error: Boolean,
    val bodyLen: Int,
) {
    val ready: Boolean get() = codeVisible
}

/** 待取包裹页的渲染状态：页签是否出现、是否在报接口错误。 */
data class CainiaoParcelsState(
    val hasTab: Boolean,
    val error: Boolean,
    val bodyLen: Int,
)

data class ParcelItem(
    val company: String,
    val code: String,
    val station: String,
    val shelf: String,
    val raw: String,
    /** 京东用：运单号（菜鸟列表不显示，留空）。 */
    val waybill: String = "",
    /** 到站时间描述（如「今日到站」「11月16日15:30到站」）。 */
    val arrival: String = "",
) {
    /** 展示去重键：页面可能同时渲染隐藏副本，取件码/驿站/运单相同即视为同一件。 */
    val displayKey: String
        get() = listOf(company, code, station, waybill, arrival).joinToString("|")
}

/** 京东运单列表里的一条：`status` 为「待自提」「已送达」这类官方文案。 */
data class JdParcel(
    val waybill: String,
    val status: String,
    val desc: String,
    val station: String = "",
    /** 列表卡片直接带出的取件码；没有时为空，由详情页补。 */
    val code: String = "",
) {
    val pending: Boolean get() = status.contains("待自提")
    val picked: Boolean get() = status.contains("已送达")
}

/** 京东单票详情页抽出来的取件信息。 */
data class JdDetail(
    val code: String,
    val station: String,
    /** 到站/送达时间描述。 */
    val arrival: String = "",
)
