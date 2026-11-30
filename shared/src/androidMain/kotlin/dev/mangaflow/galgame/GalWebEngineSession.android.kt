package dev.mangaflow.galgame

/** These anchors belong to krkrsdl2 src/config/index.html.in, verified along with the installed shell. */
internal fun galWebSessionHtml(source: String): String {
    val entry = "instantiate_krkrsdl2_module(Module);"
    val hydrate = "Module['FS'].syncfs(true, function (err) {"
    check(source.contains("</head>") && source.contains(entry) && source.contains(hydrate)) {
        "此核心版本缺少已识别的存档和绘制接口。"
    }
    return source.replace("</head>", "$GalWebSessionHead</head>")
        .replace(entry, "kayoGalHost.bind(Module); $entry")
        .replace(hydrate, "$hydrate kayoGalHost.populated(err); if (err) return;")
}

private const val GalWebSessionHead = """
<style>
html,body { margin:0!important; height:100%; background:#080b10; color:#dde4ee; }
body { display:grid; place-items:center; overflow:hidden; }
body > a { display:none!important; }
#statusbar_container { position:absolute; top:0; width:100%; text-align:center; pointer-events:none; }
.emscripten_border { border:0!important; display:grid; place-items:center; min-width:0; }
canvas.emscripten { max-width:100vw; max-height:100vh; object-fit:contain; touch-action:none; }
</style>
<script>
(function () {
  'use strict';
  for (const name of ['RTCPeerConnection','webkitRTCPeerConnection','WebTransport']) {
    Object.defineProperty(window, name, { value:undefined, configurable:false, writable:false });
  }
  let engine, ready=false, hydrated=false, archiveRead=false, rendered=false, drawn=false, frameQueued=false, paused=true, error='';
  const raf=window.requestAnimationFrame.bind(window), caf=window.cancelAnimationFrame.bind(window);
  const contexts=new Set(), held=new Set(), mutedMedia=new Set(), waiting=new Map();
  let nextFrame=1;
  function schedule(id, frame) {
    frame.native=raf(time => {
      frame.native=null;
      if (paused) return;
      waiting.delete(id);
      frame.fn(time);
    });
  }
  window.requestAnimationFrame=function(fn) {
    const id=nextFrame++, frame={fn:fn,native:null};
    waiting.set(id,frame);
    if (!paused) schedule(id,frame);
    return id;
  };
  window.cancelAnimationFrame=function(id) {
    const frame=waiting.get(id);
    if (frame && frame.native !== null) caf(frame.native);
    waiting.delete(id);
  };
  // Capture SDL WebAudio contexts as they are constructed. Only resume sources paused by this host.
  for (const name of ['AudioContext','webkitAudioContext']) {
    const Original=window[name];
    if (!Original) continue;
    window[name]=new Proxy(Original,{construct(target,args) {
      const ctx=Reflect.construct(target,args);
      contexts.add(ctx);
      ctx.addEventListener('statechange',()=>{
        if (ctx.state==='closed') { contexts.delete(ctx); held.delete(ctx); }
        else if (paused && ctx.state==='running') { held.add(ctx); ctx.suspend().catch(()=>{}); }
      });
      if (paused && ctx.state==='running') { held.add(ctx); ctx.suspend().catch(()=>{}); }
      return ctx;
    }});
  }
  document.addEventListener('play',event=>{
    const el=event.target;
    if (paused && el instanceof HTMLMediaElement) { mutedMedia.add(el); el.pause(); }
  },true);
  function pause(value) {
    paused=Boolean(value);
    for (const [id,frame] of waiting) {
      if (paused && frame.native!==null) { caf(frame.native); frame.native=null; }
      if (!paused && frame.native===null) schedule(id,frame);
    }
    for (const ctx of contexts) {
      if (ctx.state==='closed') { contexts.delete(ctx); held.delete(ctx); continue; }
      if (paused && (ctx.state==='running' || held.has(ctx))) {
        held.add(ctx);
        ctx.suspend().catch(()=>{});
      } else if (!paused && held.delete(ctx)) ctx.resume().catch(()=>{});
    }
    for (const el of document.querySelectorAll('audio,video')) {
      if (paused && !el.paused) { mutedMedia.add(el); el.pause(); }
      if (!paused && mutedMedia.delete(el)) el.play().catch(()=>{});
    }
    if (!paused) confirmFrame();
  }
  function submit(ctx,count,gl) {
    if (!ready || !hydrated || !archiveRead || drawn || count<=0 || ctx.canvas!==engine.canvas ||
        !ctx.canvas.width || !ctx.canvas.height) return;
    // Off-screen targets and background clears aren't a presented game frame.
    if (gl && (ctx.isContextLost() || ctx.getParameter(ctx.FRAMEBUFFER_BINDING)!==null)) return;
    rendered=true;
    confirmFrame();
  }
  function confirmFrame() {
    if (!rendered || paused || drawn || frameQueued) return;
    frameQueued=true;
    raf(()=>raf(()=>{
      frameQueued=false;
      if (!paused && !document.hidden) { drawn=true; for (const undo of hooks) undo(); hooks.length=0; }
    }));
  }
  const hooks=[];
  function hook(proto,name,count,gl) {
    if (!proto || !Object.prototype.hasOwnProperty.call(proto,name)) return;
    const method=proto[name];
    if (typeof method!=='function') return;
    function wrapped() {
      const result=method.apply(this,arguments);
      submit(this,count===null?1:arguments[count],gl);
      return result;
    }
    proto[name]=wrapped;
    hooks.push(()=>{ if (proto[name]===wrapped) proto[name]=method; });
  }
  for (const ctx of [window.WebGLRenderingContext,window.WebGL2RenderingContext]) {
    if (!ctx) continue;
    for (const [name,count] of [['drawArrays',2],['drawElements',1],['drawArraysInstanced',2],['drawElementsInstanced',1]]) {
      hook(ctx.prototype,name,count,true);
    }
  }
  if (window.CanvasRenderingContext2D) {
    hook(CanvasRenderingContext2D.prototype,'putImageData',null,false);
    hook(CanvasRenderingContext2D.prototype,'drawImage',null,false);
  }
  let flushing=Promise.resolve(), sequence=0, result='';
  const api=Object.freeze({
    bind(m) {
      if (engine) return;
      engine=m;
      const original=m.onRuntimeInitialized;
      m.onRuntimeInitialized=function() {
        try { ready=hydrated && m.FS.stat('/data.xp3').size>0; } catch(e) { ready=false; }
        if (ready) {
          // The shell itself writes the downloaded XP3 before main. Require an actual engine read or mapping.
          const fs=m.FS, undo=[];
          for (const op of ['read','mmap']) {
            const previous=fs[op];
            if (typeof previous!=='function') continue;
            function witness(stream) {
              const value=previous.apply(this,arguments);
              if (stream && stream.path==='/data.xp3' && (op==='read' ? value>0 : value && value.ptr && arguments[1]>0)) {
                archiveRead=true;
                for (const restore of undo) restore();
              }
              return value;
            }
            fs[op]=witness;
            undo.push(()=>{ if (fs[op]===witness) fs[op]=previous; });
          }
        }
        if (original) original.apply(this,arguments);
      };
      const abort=m.onAbort;
      m.onAbort=function(reason) { error='游戏核心已中止。'; if (abort) abort.apply(this,arguments); };
    },
    populated(err) {
      hydrated=!err;
      if (err) error='读取内置存档失败，游戏尚未启动。';
    },
    pause,
    get drawn(){return drawn;},
    get error(){return error;},
    get sync(){return sequence+':'+result;},
    flush(id) {
      sequence=id;
      result='waiting';
      const sync=()=>new Promise(resolve=>{
        if (!engine || !hydrated) { resolve('unavailable'); return; }
        try {
          const fs=engine.FS, mount=fs.lookupPath('/libsdl/krkrsdl2').node.mount;
          if (!mount || mount.type!==engine.IDBFS) { resolve('unavailable'); return; }
          fs.syncfs(false, err=>resolve(err?'failed':'ok'));
        } catch(e) { resolve('failed'); }
      });
      // Every explicit flush waits for an earlier pause flush and owns its own callback.
      flushing=flushing.then(sync,sync).then(value=>{ if (sequence===id) result=value; });
    },
  });
  Object.defineProperty(window,'kayoGalHost',{value:api,configurable:false,writable:false});
})();
</script>
"""
