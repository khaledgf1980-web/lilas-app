package ly.rawabi.app

/** سكربت يُحقن في صفحة المنظومة: الطباعة، حفظ الملفات، وربط زر الخروج بالتطبيق */
object Inject {
    fun script(staff: Boolean): String = """
(function(){
  if(window.__rwb) return; window.__rwb = 1;
  var B = window.AndroidApp; if(!B) return;
  var STAFF = $staff;

  /* الطباعة */
  window.print = function(){ try{ B.print(); }catch(e){} };
  function hookFrame(f){
    try{
      var w = f.contentWindow; if(!w || w.__rwp) return; w.__rwp = 1;
      w.print = function(){ try{ B.printHtml('<!DOCTYPE html>' + f.contentDocument.documentElement.outerHTML); }catch(e){} };
    }catch(e){}
  }
  new MutationObserver(function(ms){
    ms.forEach(function(m){ m.addedNodes && m.addedNodes.forEach(function(n){
      if(n.tagName === 'IFRAME'){ hookFrame(n); setTimeout(function(){ hookFrame(n); }, 50); n.addEventListener('load', function(){ hookFrame(n); }); }
    }); });
  }).observe(document.documentElement, {childList:true, subtree:true});

  /* حفظ الملفات المولَّدة في الصفحة (PDF / Excel / CSV) */
  var BLOBS = {};
  var oco = URL.createObjectURL;
  URL.createObjectURL = function(o){ var u = oco.apply(URL, arguments); try{ if(o instanceof Blob) BLOBS[u] = o; }catch(e){} return u; };
  function sendBlob(b, name){ var fr = new FileReader(); fr.onload = function(){ B.saveData(name || 'file', fr.result); }; fr.readAsDataURL(b); }
  function save(href, name){
    if(href.indexOf('data:') === 0){ B.saveData(name || 'file', href); return; }
    if(BLOBS[href]){ sendBlob(BLOBS[href], name); return; }
    fetch(href).then(function(r){ return r.blob(); }).then(function(b){ sendBlob(b, name); }).catch(function(){});
  }
  function isLocal(h){ return h && (h.indexOf('blob:') === 0 || h.indexOf('data:') === 0); }
  var oclick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function(){
    var h = this.href || '';
    if(isLocal(h)){ save(h, this.getAttribute('download') || ''); return; }
    return oclick.apply(this, arguments);
  };
  document.addEventListener('click', function(e){
    var a = e.target && e.target.closest ? e.target.closest('a[href]') : null; if(!a) return;
    var h = a.href || '';
    if(isLocal(h)){ e.preventDefault(); e.stopPropagation(); save(h, a.getAttribute('download') || ''); }
  }, true);

  /* زر تسجيل الخروج داخل المنظومة يمسح بيانات الدخول من التطبيق */
  if(STAFF){
    var hook = function(){
      try{
        if(typeof window.logout === 'function' && !window.logout.__n){
          var f = function(){ B.logout(); }; f.__n = 1; window.logout = f;
        }
      }catch(e){}
      var lg = document.getElementById('lg_u');
      if(lg && lg.offsetParent !== null) B.sessionLost();
    };
    hook(); setInterval(hook, 1500);
  }
})();
"""
}
